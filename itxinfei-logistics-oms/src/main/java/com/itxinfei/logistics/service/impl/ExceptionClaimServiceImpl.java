package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.itxinfei.logistics.common.utils.PageQuery;
import com.itxinfei.logistics.DTO.ExceptionClaimCompensateDTO;
import com.itxinfei.logistics.DTO.ExceptionClaimConfirmDTO;
import com.itxinfei.logistics.DTO.ExceptionClaimQueryDTO;
import com.itxinfei.logistics.DTO.ExceptionClaimRegisterDTO;
import com.itxinfei.logistics.entity.OmsExceptionClaim;
import com.itxinfei.logistics.entity.Order;
import com.itxinfei.logistics.enums.exception.CompensateType;
import com.itxinfei.logistics.enums.exception.ExceptionClaimStatus;
import com.itxinfei.logistics.enums.exception.ExceptionClaimType;
import com.itxinfei.logistics.enums.exception.ResponsibleParty;
import com.itxinfei.logistics.enums.exception.ResponsibilityReason;
import com.itxinfei.logistics.mapper.OmsExceptionClaimMapper;
import com.itxinfei.logistics.service.IExceptionClaimService;
import com.itxinfei.logistics.service.IOrderService;
import com.itxinfei.logistics.state.StateTransitionValidator;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 异常理赔服务实现（EXC-01）。
 *
 * <p>口径：三段式登记→定责→赔付；状态流转一律调用 {@link StateTransitionValidator}；
 * deadline 阈值外部化（{@code itxinfei-logistics.exception-claim.deadline-days}，默认 30）。</p>
 */
@Slf4j
@Service
public class ExceptionClaimServiceImpl extends ServiceImpl<OmsExceptionClaimMapper, OmsExceptionClaim>
        implements IExceptionClaimService {

    /**
     * 未结状态（超期判定只对未结单有效）
     */
    private static final List<Integer> OPEN_STATUSES = List.of(
            ExceptionClaimStatus.REGISTERED.getCode(),
            ExceptionClaimStatus.RESPONSIBILITY_CONFIRMED.getCode());

    @Value("${itxinfei-logistics.exception-claim.deadline-days:30}")
    private int deadlineDays;

    @Autowired
    private StateTransitionValidator stateTransitionValidator;

    @Autowired
    @Lazy
    private IOrderService orderService;

    @Override
    public OmsExceptionClaim register(ExceptionClaimRegisterDTO dto, Long operatorId) {
        if (dto == null || dto.getOrderId() == null) {
            throw new IllegalArgumentException("订单ID不能为空");
        }
        if (!StringUtils.hasText(dto.getExceptionType())) {
            throw new IllegalArgumentException("异常类型不能为空");
        }
        if (!ExceptionClaimType.isValid(dto.getExceptionType())) {
            throw new IllegalArgumentException("异常类型非法（破损/拒收/地址错误/车辆故障/货物损失/延误/其他）");
        }
        if (dto.getRemark() != null && dto.getRemark().length() > 500) {
            throw new IllegalArgumentException("备注不能超过500字");
        }
        Order order = orderService.getById(dto.getOrderId());
        if (order == null) {
            throw new IllegalArgumentException("订单不存在");
        }

        LocalDateTime now = LocalDateTime.now();
        OmsExceptionClaim entity = new OmsExceptionClaim();
        entity.setOrderId(dto.getOrderId());
        entity.setTranOrderId(dto.getTranOrderId());
        // 归一化为枚举名，避免前端传小写/混合大小写导致统计与校验口径漂移
        entity.setExceptionType(ExceptionClaimType.lookup(dto.getExceptionType()).name());
        entity.setStatus(ExceptionClaimStatus.REGISTERED.getCode());
        entity.setDeadline(now.plusDays(deadlineDays));
        entity.setRemark(dto.getRemark() == null ? null : dto.getRemark().trim());
        entity.setRegisterBy(operatorId);
        entity.setRegisterTime(now);
        save(entity);
        fillDisplayNames(entity);
        log.info("[异常理赔] 登记成功: orderId={}, type={}, id={}, deadline={}",
                dto.getOrderId(), entity.getExceptionType(), entity.getId(), entity.getDeadline());
        return entity;
    }

    @Override
    public IPage<OmsExceptionClaim> page(ExceptionClaimQueryDTO query, Integer page, Integer pageSize) {
        Page<OmsExceptionClaim> iPage = new Page<>(PageQuery.normalizePage(page, pageSize),
                PageQuery.normalizeSize(page, pageSize));
        LambdaQueryWrapper<OmsExceptionClaim> wrapper = new LambdaQueryWrapper<>();
        if (query != null) {
            wrapper.eq(query.getOrderId() != null, OmsExceptionClaim::getOrderId, query.getOrderId());
            wrapper.eq(query.getStatus() != null, OmsExceptionClaim::getStatus, query.getStatus());
            wrapper.eq(StringUtils.hasText(query.getResponsibleParty()),
                    OmsExceptionClaim::getResponsibleParty,
                    StringUtils.hasText(query.getResponsibleParty())
                            ? ResponsibleParty.lookup(query.getResponsibleParty()).name() : null);
            wrapper.eq(StringUtils.hasText(query.getExceptionType()),
                    OmsExceptionClaim::getExceptionType,
                    StringUtils.hasText(query.getExceptionType())
                            ? ExceptionClaimType.lookup(query.getExceptionType()).name() : null);
            // 仅看超期：SQL 先按「未结 + deadline 已过」收敛，再在内存里补齐展示字段
            if (Boolean.TRUE.equals(query.getOverdue())) {
                wrapper.in(OmsExceptionClaim::getStatus, OPEN_STATUSES);
                wrapper.lt(OmsExceptionClaim::getDeadline, LocalDateTime.now());
            }
        }
        wrapper.orderByDesc(OmsExceptionClaim::getCreateTime);
        IPage<OmsExceptionClaim> result = page(iPage, wrapper);
        result.getRecords().forEach(this::fillDisplayNames);
        return result;
    }

    @Override
    public OmsExceptionClaim confirmResponsibility(Long id, ExceptionClaimConfirmDTO dto, Long operatorId) {
        if (id == null) {
            throw new IllegalArgumentException("理赔单ID不能为空");
        }
        if (dto == null || !StringUtils.hasText(dto.getResponsibleParty())) {
            throw new IllegalArgumentException("责任方不能为空");
        }
        if (!ResponsibleParty.isValid(dto.getResponsibleParty())) {
            throw new IllegalArgumentException("责任方非法（司机/快递员/网点/承运商/客户）");
        }
        if (!StringUtils.hasText(dto.getResponsibilityReason())) {
            throw new IllegalArgumentException("定责理由不能为空");
        }
        if (!ResponsibilityReason.isValid(dto.getResponsibilityReason())) {
            throw new IllegalArgumentException("定责理由非法（须取枚举白名单，禁自由文本）");
        }

        OmsExceptionClaim existing = getById(id);
        if (existing == null) {
            throw new IllegalArgumentException("理赔单不存在");
        }
        assertTransitionAllowed(existing, ExceptionClaimStatus.RESPONSIBILITY_CONFIRMED);

        String party = ResponsibleParty.lookup(dto.getResponsibleParty()).name();
        String reason = ResponsibilityReason.lookup(dto.getResponsibilityReason()).name();
        OmsExceptionClaim update = new OmsExceptionClaim();
        update.setId(id);
        update.setResponsibleParty(party);
        update.setResponsibilityReason(reason);
        update.setStatus(ExceptionClaimStatus.RESPONSIBILITY_CONFIRMED.getCode());
        update.setConfirmBy(operatorId);
        update.setConfirmTime(LocalDateTime.now());
        boolean ok = updateById(update);
        if (!ok) {
            throw new IllegalStateException("定责失败：更新未生效");
        }
        log.info("[异常理赔] 定责完成: id={}, party={}, reason={}", id, party, reason);
        return getById(id);
    }

    @Override
    public OmsExceptionClaim compensate(Long id, ExceptionClaimCompensateDTO dto, Long operatorId) {
        if (id == null) {
            throw new IllegalArgumentException("理赔单ID不能为空");
        }
        if (dto == null || dto.getCompensateAmount() == null) {
            throw new IllegalArgumentException("赔付金额不能为空");
        }
        if (dto.getCompensateAmount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("赔付金额必须大于0");
        }
        if (dto.getCompensateAmount().compareTo(new BigDecimal("99999999.99")) > 0) {
            throw new IllegalArgumentException("赔付金额超出上限");
        }
        if (!StringUtils.hasText(dto.getCompensateType())) {
            throw new IllegalArgumentException("赔付方式不能为空");
        }
        if (!CompensateType.isValid(dto.getCompensateType())) {
            throw new IllegalArgumentException("赔付方式非法（运费减免/线下转账登记）");
        }
        if (dto.getRemark() != null && dto.getRemark().length() > 500) {
            throw new IllegalArgumentException("赔付说明不能超过500字");
        }

        OmsExceptionClaim existing = getById(id);
        if (existing == null) {
            throw new IllegalArgumentException("理赔单不存在");
        }
        assertTransitionAllowed(existing, ExceptionClaimStatus.COMPENSATED);

        String type = CompensateType.lookup(dto.getCompensateType()).name();
        OmsExceptionClaim update = new OmsExceptionClaim();
        update.setId(id);
        update.setCompensateAmount(dto.getCompensateAmount());
        update.setCompensateType(type);
        if (StringUtils.hasText(dto.getRemark())) {
            update.setRemark(dto.getRemark().trim());
        }
        update.setStatus(ExceptionClaimStatus.COMPENSATED.getCode());
        update.setCompensateBy(operatorId);
        update.setCompensateTime(LocalDateTime.now());
        boolean ok = updateById(update);
        if (!ok) {
            throw new IllegalStateException("赔付失败：更新未生效");
        }
        log.info("[异常理赔] 赔付确认: id={}, amount={}, type={}", id, dto.getCompensateAmount(), type);
        return getById(id);
    }

    @Override
    public boolean cancel(Long id, Long operatorId) {
        if (id == null) {
            throw new IllegalArgumentException("理赔单ID不能为空");
        }
        OmsExceptionClaim existing = getById(id);
        if (existing == null) {
            throw new IllegalArgumentException("理赔单不存在");
        }
        assertTransitionAllowed(existing, ExceptionClaimStatus.CANCELLED);

        OmsExceptionClaim update = new OmsExceptionClaim();
        update.setId(id);
        update.setStatus(ExceptionClaimStatus.CANCELLED.getCode());
        update.setCancelBy(operatorId);
        update.setCancelTime(LocalDateTime.now());
        boolean ok = updateById(update);
        if (ok) {
            log.info("[异常理赔] 已取消: id={}, cancelBy={}", id, operatorId);
        }
        return ok;
    }

    /**
     * 统一的状态闸门：不允许的流转直接抛 400 语义异常。
     *
     * <p>对已取消/已赔付单再次定责、赔付，或倒退/跳变，状态机一律拒绝（DoD：CANCELLED 单不可被定责）。</p>
     */
    private void assertTransitionAllowed(OmsExceptionClaim existing, ExceptionClaimStatus target) {
        boolean allowed = stateTransitionValidator.validateExceptionClaimTransition(
                existing.getStatus(), target.getCode());
        if (!allowed) {
            ExceptionClaimStatus current = ExceptionClaimStatus.lookup(existing.getStatus());
            throw new IllegalArgumentException(String.format("当前状态[%s]不允许流转到[%s]",
                    current == null ? existing.getStatus() : current.getName(), target.getName()));
        }
    }

    /**
     * 填充展示字段：状态名/责任方名/赔付方式名/定责理由名 + 超期标记（读时计算）
     */
    private void fillDisplayNames(OmsExceptionClaim entity) {
        ExceptionClaimStatus status = ExceptionClaimStatus.lookup(entity.getStatus());
        entity.setStatusName(status == null ? null : status.getName());
        ResponsibleParty party = ResponsibleParty.lookup(entity.getResponsibleParty());
        entity.setResponsiblePartyName(party == null ? null : party.getLabel());
        CompensateType type = CompensateType.lookup(entity.getCompensateType());
        entity.setCompensateTypeName(type == null ? null : type.getLabel());
        ResponsibilityReason reason = ResponsibilityReason.lookup(entity.getResponsibilityReason());
        entity.setResponsibilityReasonName(reason == null ? null : reason.getLabel());
        entity.setOverdue(OPEN_STATUSES.contains(entity.getStatus())
                && entity.getDeadline() != null
                && entity.getDeadline().isBefore(LocalDateTime.now()));
    }
}

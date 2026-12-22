package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.itxinfei.logistics.DTO.ComplaintCreateDTO;
import com.itxinfei.logistics.DTO.ComplaintProcessDTO;
import com.itxinfei.logistics.DTO.ComplaintQueryDTO;
import com.itxinfei.logistics.DTO.ExceptionClaimRegisterDTO;
import com.itxinfei.logistics.common.utils.PageQuery;
import com.itxinfei.logistics.entity.OmsComplaintOrder;
import com.itxinfei.logistics.enums.exception.ComplaintStatus;
import com.itxinfei.logistics.enums.exception.ComplaintType;
import com.itxinfei.logistics.enums.exception.ExceptionClaimType;
import com.itxinfei.logistics.enums.exception.ResponsibleParty;
import com.itxinfei.logistics.mapper.OmsComplaintOrderMapper;
import com.itxinfei.logistics.service.IComplaintService;
import com.itxinfei.logistics.service.IExceptionClaimService;
import com.itxinfei.logistics.service.IOrderService;
import com.itxinfei.logistics.state.StateTransitionValidator;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;

/**
 * 客服工单服务实现（C19）。
 *
 * <p>口径：发起→受理→处理(定责)→关闭；状态流转一律调 {@link StateTransitionValidator#validateComplaintTransition}；
 * deadline 外部化（{@code itxinfei-logistics.complaint.deadline-days}，默认 7）。破损工单转理赔复用 {@link IExceptionClaimService}。</p>
 */
@Slf4j
@Service
public class ComplaintServiceImpl extends ServiceImpl<OmsComplaintOrderMapper, OmsComplaintOrder>
        implements IComplaintService {

    /** 未结状态（超期判定只对未结有效） */
    private static final List<Integer> OPEN_STATUSES = List.of(
            ComplaintStatus.PENDING.getCode(),
            ComplaintStatus.PROCESSING.getCode());

    @Value("${itxinfei-logistics.complaint.deadline-days:7}")
    private int deadlineDays;

    @Autowired
    private StateTransitionValidator stateTransitionValidator;

    @Autowired
    @Lazy
    private IOrderService orderService;

    @Autowired
    @Lazy
    private IExceptionClaimService exceptionClaimService;

    @Override
    public OmsComplaintOrder create(ComplaintCreateDTO dto, Long operatorId) {
        if (dto == null || !StringUtils.hasText(dto.getType())) {
            throw new IllegalArgumentException("工单类型不能为空");
        }
        if (!ComplaintType.isValid(dto.getType())) {
            throw new IllegalArgumentException("工单类型非法（服务态度/时效延误/信息不符/乱收费/丢件/破损/其他）");
        }
        if (!StringUtils.hasText(dto.getTitle())) {
            throw new IllegalArgumentException("标题不能为空");
        }
        if (dto.getTitle().length() > 128) {
            throw new IllegalArgumentException("标题不能超过128字");
        }
        if (!StringUtils.hasText(dto.getDescription())) {
            throw new IllegalArgumentException("诉求描述不能为空");
        }
        if (dto.getDescription().length() > 1000) {
            throw new IllegalArgumentException("诉求描述不能超过1000字");
        }
        // 关联订单可选，但填了必须存在
        if (dto.getOrderId() != null && orderService.getById(dto.getOrderId()) == null) {
            throw new IllegalArgumentException("关联运单不存在");
        }

        LocalDateTime now = LocalDateTime.now();
        OmsComplaintOrder entity = new OmsComplaintOrder();
        entity.setOrderId(dto.getOrderId());
        // 归一化枚举名，防前端大小写漂移
        entity.setType(ComplaintType.lookup(dto.getType()).name());
        entity.setTitle(dto.getTitle().trim());
        entity.setDescription(dto.getDescription().trim());
        entity.setAttachments(StringUtils.hasText(dto.getAttachments()) ? dto.getAttachments() : null);
        entity.setPriority(dto.getPriority() == null ? 2 : dto.getPriority());
        entity.setSource(dto.getSource() == null ? 1 : dto.getSource());
        entity.setStatus(ComplaintStatus.PENDING.getCode());
        entity.setDeadline(now.plusDays(deadlineDays));
        entity.setOrderNo("TMP-" + System.nanoTime()); // 占位过 DB NOT NULL，落库后回填雪花号
        entity.setCreateBy(operatorId);
        entity.setCreateTime(now);
        save(entity);
        entity.setOrderNo("CP" + entity.getId());
        lambdaUpdate().set(OmsComplaintOrder::getOrderNo, entity.getOrderNo())
                .eq(OmsComplaintOrder::getId, entity.getId()).update();
        fillDisplayNames(entity);
        log.info("[客服工单] 发起成功: orderNo={}, type={}, id={}, deadline={}",
                entity.getOrderNo(), entity.getType(), entity.getId(), entity.getDeadline());
        return entity;
    }

    @Override
    public IPage<OmsComplaintOrder> page(ComplaintQueryDTO query, Integer page, Integer pageSize) {
        Page<OmsComplaintOrder> iPage = new Page<>(PageQuery.normalizePage(page, pageSize),
                PageQuery.normalizeSize(page, pageSize));
        IPage<OmsComplaintOrder> result = page(iPage, buildQueryWrapper(query));
        result.getRecords().forEach(this::fillDisplayNames);
        return result;
    }

    private LambdaQueryWrapper<OmsComplaintOrder> buildQueryWrapper(ComplaintQueryDTO query) {
        LambdaQueryWrapper<OmsComplaintOrder> wrapper = new LambdaQueryWrapper<>();
        if (query != null) {
            wrapper.eq(query.getOrderId() != null, OmsComplaintOrder::getOrderId, query.getOrderId());
            wrapper.eq(query.getStatus() != null, OmsComplaintOrder::getStatus, query.getStatus());
            wrapper.eq(query.getSource() != null, OmsComplaintOrder::getSource, query.getSource());
            wrapper.eq(StringUtils.hasText(query.getType()), OmsComplaintOrder::getType,
                    StringUtils.hasText(query.getType()) ? ComplaintType.lookup(query.getType()).name() : null);
            wrapper.eq(StringUtils.hasText(query.getResponsibleParty()), OmsComplaintOrder::getResponsibleParty,
                    StringUtils.hasText(query.getResponsibleParty())
                            ? ResponsibleParty.lookup(query.getResponsibleParty()).name() : null);
            wrapper.eq(query.getCreateBy() != null, OmsComplaintOrder::getCreateBy, query.getCreateBy());
            if (Boolean.TRUE.equals(query.getOverdue())) {
                wrapper.in(OmsComplaintOrder::getStatus, OPEN_STATUSES);
                wrapper.lt(OmsComplaintOrder::getDeadline, LocalDateTime.now());
            }
        }
        wrapper.orderByDesc(OmsComplaintOrder::getCreateTime);
        return wrapper;
    }

    @Override
    public OmsComplaintOrder detail(Long id) {
        OmsComplaintOrder entity = getById(id);
        if (entity == null) {
            throw new IllegalArgumentException("工单不存在");
        }
        fillDisplayNames(entity);
        return entity;
    }

    @Override
    public OmsComplaintOrder accept(Long id, Long handlerId) {
        if (id == null) {
            throw new IllegalArgumentException("工单ID不能为空");
        }
        OmsComplaintOrder existing = getById(id);
        if (existing == null) {
            throw new IllegalArgumentException("工单不存在");
        }
        assertTransitionAllowed(existing, ComplaintStatus.PROCESSING);

        OmsComplaintOrder update = new OmsComplaintOrder();
        update.setId(id);
        update.setHandlerId(handlerId);
        update.setStatus(ComplaintStatus.PROCESSING.getCode());
        if (!updateById(update)) {
            throw new IllegalStateException("受理失败：更新未生效");
        }
        log.info("[客服工单] 已受理: id={}, handlerId={}", id, handlerId);
        return getById(id);
    }

    @Override
    public OmsComplaintOrder process(Long id, ComplaintProcessDTO dto, Long operatorId) {
        if (id == null) {
            throw new IllegalArgumentException("工单ID不能为空");
        }
        if (dto == null || !StringUtils.hasText(dto.getResponsibleParty())) {
            throw new IllegalArgumentException("定责方不能为空");
        }
        if (!ResponsibleParty.isValid(dto.getResponsibleParty())) {
            throw new IllegalArgumentException("定责方非法（司机/快递员/网点/承运商/客户）");
        }
        String party = ResponsibleParty.lookup(dto.getResponsibleParty()).name();
        if (ResponsibleParty.DRIVER.name().equals(party) && dto.getResponsibleDriverId() == null) {
            throw new IllegalArgumentException("责任方为司机时必须指定定责司机ID");
        }
        if (!StringUtils.hasText(dto.getHandleResult())) {
            throw new IllegalArgumentException("处理结论不能为空");
        }
        if (dto.getHandleResult().length() > 1000) {
            throw new IllegalArgumentException("处理结论不能超过1000字");
        }
        OmsComplaintOrder existing = getById(id);
        if (existing == null) {
            throw new IllegalArgumentException("工单不存在");
        }
        assertTransitionAllowed(existing, ComplaintStatus.RESOLVED);

        OmsComplaintOrder update = new OmsComplaintOrder();
        update.setId(id);
        update.setResponsibleParty(party);
        // 非司机责任方不写归因司机，避免 KPI 误计
        update.setResponsibleDriverId(ResponsibleParty.DRIVER.name().equals(party)
                ? dto.getResponsibleDriverId() : null);
        update.setHandleResult(dto.getHandleResult().trim());
        update.setStatus(ComplaintStatus.RESOLVED.getCode());
        update.setUpdateBy(operatorId);
        update.setUpdateTime(LocalDateTime.now());
        if (!updateById(update)) {
            throw new IllegalStateException("处理失败：更新未生效");
        }
        log.info("[客服工单] 已处理定责: id={}, party={}, driverId={}",
                id, party, dto.getResponsibleDriverId());
        return getById(id);
    }

    @Override
    public OmsComplaintOrder close(Long id, Long operatorId) {
        if (id == null) {
            throw new IllegalArgumentException("工单ID不能为空");
        }
        OmsComplaintOrder existing = getById(id);
        if (existing == null) {
            throw new IllegalArgumentException("工单不存在");
        }
        assertTransitionAllowed(existing, ComplaintStatus.CLOSED);

        OmsComplaintOrder update = new OmsComplaintOrder();
        update.setId(id);
        update.setStatus(ComplaintStatus.CLOSED.getCode());
        update.setCloseTime(LocalDateTime.now());
        update.setUpdateBy(operatorId);
        update.setUpdateTime(LocalDateTime.now());
        if (!updateById(update)) {
            throw new IllegalStateException("关闭失败：更新未生效");
        }
        log.info("[客服工单] 已关闭: id={}", id);
        return getById(id);
    }

    @Override
    public boolean cancel(Long id, Long operatorId) {
        if (id == null) {
            throw new IllegalArgumentException("工单ID不能为空");
        }
        OmsComplaintOrder existing = getById(id);
        if (existing == null) {
            throw new IllegalArgumentException("工单不存在");
        }
        assertTransitionAllowed(existing, ComplaintStatus.CANCELLED);

        OmsComplaintOrder update = new OmsComplaintOrder();
        update.setId(id);
        update.setStatus(ComplaintStatus.CANCELLED.getCode());
        update.setUpdateBy(operatorId);
        update.setUpdateTime(LocalDateTime.now());
        boolean ok = updateById(update);
        if (ok) {
            log.info("[客服工单] 已取消: id={}, operatorId={}", id, operatorId);
        }
        return ok;
    }

    @Override
    public OmsComplaintOrder toClaim(Long id, Long operatorId) {
        if (id == null) {
            throw new IllegalArgumentException("工单ID不能为空");
        }
        OmsComplaintOrder existing = getById(id);
        if (existing == null) {
            throw new IllegalArgumentException("工单不存在");
        }
        if (!ComplaintType.DAMAGE.name().equals(existing.getType())) {
            throw new IllegalArgumentException("仅「货物破损」工单可转理赔");
        }
        if (existing.getOrderId() == null) {
            throw new IllegalArgumentException("破损工单缺少关联运单，无法转理赔");
        }
        if (existing.getClaimId() != null) {
            throw new IllegalArgumentException("该工单已转理赔，不能重复操作");
        }
        ExceptionClaimRegisterDTO register = new ExceptionClaimRegisterDTO();
        register.setOrderId(existing.getOrderId());
        register.setExceptionType(ExceptionClaimType.GOODS_DAMAGED.name());
        register.setRemark("由客服工单 " + existing.getOrderNo() + " 转理赔");
        com.itxinfei.logistics.entity.OmsExceptionClaim claim =
                exceptionClaimService.register(register, operatorId);

        lambdaUpdate().set(OmsComplaintOrder::getClaimId, claim.getId())
                .eq(OmsComplaintOrder::getId, id).update();
        log.info("[客服工单] 转理赔成功: complaintId={}, claimId={}", id, claim.getId());
        return getById(id);
    }

    @Override
    public List<Map<String, Object>> countClosedByDriverInMonth(String month) {
        if (!StringUtils.hasText(month)) {
            throw new IllegalArgumentException("统计月份不能为空");
        }
        YearMonth ym;
        try {
            ym = YearMonth.parse(month.trim());
        } catch (Exception e) {
            throw new IllegalArgumentException("月份格式应为 yyyy-MM");
        }
        LocalDateTime from = ym.atDay(1).atStartOfDay();
        LocalDateTime to = ym.atEndOfMonth().atTime(23, 59, 59);
        return baseMapper.countClosedByDriverInMonth(from, to);
    }

    /** 状态闸门：不允许的流转抛 400 语义异常（与 ExceptionClaimServiceImpl 同纪律）。 */
    private void assertTransitionAllowed(OmsComplaintOrder existing, ComplaintStatus target) {
        boolean allowed = stateTransitionValidator.validateComplaintTransition(
                existing.getStatus(), target.getCode());
        if (!allowed) {
            ComplaintStatus current = ComplaintStatus.lookup(existing.getStatus());
            throw new IllegalArgumentException(String.format("当前状态[%s]不允许流转到[%s]",
                    current == null ? existing.getStatus() : current.getName(), target.getName()));
        }
    }

    /** 填充展示字段：状态名/类型名 + 超期标记（读时计算）。 */
    private void fillDisplayNames(OmsComplaintOrder entity) {
        ComplaintStatus status = ComplaintStatus.lookup(entity.getStatus());
        entity.setStatusName(status == null ? null : status.getName());
        ComplaintType type = ComplaintType.lookup(entity.getType());
        entity.setTypeName(type == null ? null : type.getLabel());
    }
}

package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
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
import com.itxinfei.logistics.enums.OrderDeliveryMode;
import com.itxinfei.logistics.enums.OrderStatus;
import com.itxinfei.logistics.mapper.OmsExceptionClaimMapper;
import com.itxinfei.logistics.service.IExceptionClaimService;
import com.itxinfei.logistics.service.IOrderService;
import com.itxinfei.logistics.service.IOutletStockOutboxService;
import com.itxinfei.logistics.state.StateTransitionValidator;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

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

    /**
     * 导出单次行数上限，防一次性拉全表打爆内存/响应
     */
    public static final int EXPORT_LIMIT = 5000;

    @Value("${itxinfei-logistics.exception-claim.deadline-days:30}")
    private int deadlineDays;

    @Autowired
    private StateTransitionValidator stateTransitionValidator;

    @Autowired
    @Lazy
    private IOrderService orderService;

    /**
     * K1 网点库存待发箱（《107》§SPEC-3.3）：退回自提点时登记 +1，与本方法同事务
     */
    @Autowired
    private IOutletStockOutboxService outletStockOutboxService;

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
        IPage<OmsExceptionClaim> result = page(iPage, buildQueryWrapper(query));
        result.getRecords().forEach(this::fillDisplayNames);
        return result;
    }

    /**
     * 列表/导出共用的筛选条件构造（口径唯一，禁止两处各写一份）
     */
    private LambdaQueryWrapper<OmsExceptionClaim> buildQueryWrapper(ExceptionClaimQueryDTO query) {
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
        return wrapper;
    }

    @Override
    public List<Map<String, Object>> exportRows(ExceptionClaimQueryDTO query) {
        LambdaQueryWrapper<OmsExceptionClaim> wrapper = buildQueryWrapper(query);
        wrapper.last("LIMIT " + EXPORT_LIMIT);
        return list(wrapper).stream().map(entity -> {
            fillDisplayNames(entity);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("理赔ID", String.valueOf(entity.getId()));
            row.put("订单ID", String.valueOf(entity.getOrderId()));
            row.put("运单ID", entity.getTranOrderId() == null ? "" : String.valueOf(entity.getTranOrderId()));
            row.put("异常类型", entity.getExceptionType());
            row.put("状态", entity.getStatusName());
            row.put("责任方", entity.getResponsiblePartyName() == null ? "" : entity.getResponsiblePartyName());
            row.put("定责理由", entity.getResponsibilityReasonName() == null ? "" : entity.getResponsibilityReasonName());
            row.put("赔付金额", entity.getCompensateAmount() == null ? "" : entity.getCompensateAmount().toPlainString());
            row.put("赔付方式", entity.getCompensateTypeName() == null ? "" : entity.getCompensateTypeName());
            row.put("是否超期", Boolean.TRUE.equals(entity.getOverdue()) ? "是" : "否");
            row.put("结案时限", entity.getDeadline() == null ? "" : entity.getDeadline().toString());
            row.put("登记时间", entity.getRegisterTime() == null ? "" : entity.getRegisterTime().toString());
            row.put("登记人", entity.getRegisterBy() == null ? "" : String.valueOf(entity.getRegisterBy()));
            row.put("定责时间", entity.getConfirmTime() == null ? "" : entity.getConfirmTime().toString());
            row.put("定责人", entity.getConfirmBy() == null ? "" : String.valueOf(entity.getConfirmBy()));
            row.put("赔付时间", entity.getCompensateTime() == null ? "" : entity.getCompensateTime().toString());
            row.put("赔付人", entity.getCompensateBy() == null ? "" : String.valueOf(entity.getCompensateBy()));
            row.put("取消时间", entity.getCancelTime() == null ? "" : entity.getCancelTime().toString());
            row.put("备注", entity.getRemark() == null ? "" : entity.getRemark());
            return row;
        }).collect(Collectors.toList());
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
        // 条件更新（CAS）：仅当仍为登记态才落库，并发定责只有一条能成功，防重复留痕
        boolean ok = conditionalStatusUpdate(id, update, ExceptionClaimStatus.REGISTERED.getCode());
        if (!ok) {
            throw new IllegalArgumentException("定责失败：理赔单状态已被其他操作变更，请刷新后重试");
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
        // 条件更新（CAS）：仅当仍为已定责态才落库，并发双击赔付只有一条能成功，防重复赔付
        boolean ok = conditionalStatusUpdate(id, update, ExceptionClaimStatus.RESPONSIBILITY_CONFIRMED.getCode());
        if (!ok) {
            throw new IllegalArgumentException("赔付失败：理赔单状态已被其他操作变更，请刷新后重试");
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
        // 条件更新（CAS）：仅当仍为登记态才落库，并发定责/赔付后再取消会被挡下
        boolean ok = conditionalStatusUpdate(id, update, ExceptionClaimStatus.REGISTERED.getCode());
        if (!ok) {
            throw new IllegalArgumentException("取消失败：理赔单状态已被其他操作变更，请刷新后重试");
        }
        log.info("[异常理赔] 已取消: id={}, cancelBy={}", id, operatorId);
        return true;
    }

    /**
     * 带旧状态条件的更新（CAS）。
     *
     * <p>先查后改在并发下会丢更新：两个请求都读到 REGISTERED，后提交的覆盖前者。
     * 把旧状态作为 WHERE 条件交给数据库原子判定，影响行数为 0 即说明期间状态已变。</p>
     */
    private boolean conditionalStatusUpdate(Long id, OmsExceptionClaim update, Integer expectedStatus) {
        LambdaUpdateWrapper<OmsExceptionClaim> wrapper = new LambdaUpdateWrapper<>();
        wrapper.eq(OmsExceptionClaim::getId, id)
                .eq(OmsExceptionClaim::getStatus, expectedStatus);
        return baseMapper.update(update, wrapper) > 0;
    }

    /**
     * 退回自提点（K1，《107》§SPEC-3.3）。
     *
     * <p>口径（2026-12-21 拍板）：包裹回到网点 → 库存 <b>+1</b>（与入库同向）；
     * 订单 拒收(11) → 派送中(9)，走 {@code OrderServiceImpl#updateById} 的状态机校验；
     * claim 状态不变（登记/已定责均可发起），仅写退回留痕；已触发的签收后结算不回退。</p>
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public OmsExceptionClaim returnToOutlet(Long id, Long operatorId) {
        if (id == null) {
            throw new IllegalArgumentException("理赔单ID不能为空");
        }
        OmsExceptionClaim existing = getById(id);
        if (existing == null) {
            throw new IllegalArgumentException("理赔单不存在");
        }
        if (existing.getReturnTime() != null) {
            throw new IllegalArgumentException("该理赔已退回过自提点，不能重复退回");
        }
        if (!OPEN_STATUSES.contains(existing.getStatus())) {
            throw new IllegalArgumentException("仅登记/已定责的理赔可发起退回");
        }
        Order order = orderService.getById(existing.getOrderId());
        if (order == null) {
            throw new IllegalArgumentException("订单不存在");
        }
        boolean selfPick = OrderDeliveryMode.PICKUP_POINT_SELF_PICK.getCode().equals(order.getDeliveryMode());
        if (!selfPick || order.getPickupOrgId() == null) {
            throw new IllegalArgumentException("仅自提点自取订单可退回网点");
        }
        if (!OrderStatus.REJECTION.getCode().equals(order.getStatus())) {
            throw new IllegalArgumentException("仅拒收状态的订单可退回自提点（当前[" + order.getStatus() + "]）");
        }

        // 库存 +1：与本方法同事务登记待发箱，提交后由补偿任务投递到 auth
        outletStockOutboxService.publish(order.getPickupOrgId(), 1);

        // 订单 拒收(11) → 派送中(9)，重新安排派送/客户自取
        Order statusUpdate = new Order();
        statusUpdate.setId(order.getId());
        statusUpdate.setStatus(OrderStatus.DISPATCHING.getCode());
        orderService.updateById(statusUpdate);

        lambdaUpdate()
                .set(OmsExceptionClaim::getReturnOrgId, order.getPickupOrgId())
                .set(OmsExceptionClaim::getReturnBy, operatorId)
                .set(OmsExceptionClaim::getReturnTime, LocalDateTime.now())
                .eq(OmsExceptionClaim::getId, id)
                .update();
        log.info("[异常理赔] 已退回自提点: id={}, orgId={}, operatorId={}", id, order.getPickupOrgId(), operatorId);
        return getById(id);
    }

    @Override
    public List<OmsExceptionClaim> monthDetail(String month, List<String> partyNames) {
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

        LambdaQueryWrapper<OmsExceptionClaim> wrapper = new LambdaQueryWrapper<OmsExceptionClaim>()
                // 只有定责才能归因：登记态还没有责任方，已取消更不算
                .in(OmsExceptionClaim::getStatus,
                        ExceptionClaimStatus.RESPONSIBILITY_CONFIRMED.getCode(),
                        ExceptionClaimStatus.COMPENSATED.getCode())
                .isNotNull(OmsExceptionClaim::getResponsibleParty)
                .ge(OmsExceptionClaim::getCreateTime, from)
                .le(OmsExceptionClaim::getCreateTime, to)
                .orderByAsc(OmsExceptionClaim::getCreateTime);
        if (partyNames != null && !partyNames.isEmpty()) {
            wrapper.in(OmsExceptionClaim::getResponsibleParty, partyNames);
        }
        return list(wrapper);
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

package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.itxinfei.logistics.DTO.ComplaintCompensateDTO;
import com.itxinfei.logistics.DTO.ComplaintCreateDTO;
import com.itxinfei.logistics.DTO.ComplaintProcessDTO;
import com.itxinfei.logistics.DTO.ComplaintQueryDTO;
import com.itxinfei.logistics.DTO.ComplaintRejectDTO;
import com.itxinfei.logistics.DTO.ComplaintStatsDTO;
import com.itxinfei.logistics.DTO.ExceptionClaimRegisterDTO;
import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.common.utils.PageQuery;
import com.itxinfei.logistics.entity.OmsComplaintKpiOutbox;
import com.itxinfei.logistics.entity.OmsComplaintOrder;
import com.itxinfei.logistics.enums.exception.ComplaintSlaPolicy;
import com.itxinfei.logistics.enums.exception.ComplaintStatus;
import com.itxinfei.logistics.enums.exception.ComplaintType;
import com.itxinfei.logistics.enums.exception.ExceptionClaimType;
import com.itxinfei.logistics.enums.exception.ResponsibleParty;
import com.itxinfei.logistics.mapper.OmsComplaintKpiOutboxMapper;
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
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 客服工单服务实现（C19，《86》§7.3 6 态重做）。
 *
 * <p>SUBMITTED → ACCEPTED → FAULT_CONFIRMED → COMPENSATED → CLOSED；SUBMITTED/ACCEPTED → REJECTED。
 * 状态流转一律调 {@link StateTransitionValidator#validateComplaintTransition}；
 * deadline 外部化（{@code itxinfei-logistics.complaint.deadline-days}，默认 7），
 * SLA 截止时间按 {@link ComplaintSlaPolicy} 场景分级计算。
 * 关闭同事务落 KPI 本地消息表（outbox），由 Job 触发 work 侧 rebuild 覆盖校正。</p>
 */
@Slf4j
@Service
public class ComplaintServiceImpl extends ServiceImpl<OmsComplaintOrderMapper, OmsComplaintOrder>
        implements IComplaintService {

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

    @Autowired
    private OmsComplaintKpiOutboxMapper kpiOutboxMapper;

    /** 非关键路径通知：投递失败不打断主业务 */
    @Autowired(required = false)
    private com.itxinfei.logistics.feign.NotifyFeign notifyFeign;

    /** KPI 覆盖式重算（关闭同事务发本地消息，Job 触发本 Feign） */
    @Autowired(required = false)
    private com.itxinfei.logistics.feign.DriverKpiFeign driverKpiFeign;

    /** 升级通知链：逗号分隔「级别:接收人sys_user.id」，如 1:101,2:102 */
    @Value("${complaint.escalation.chain:}")
    private String escalationChain;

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

        String reasonType = ComplaintType.lookup(dto.getType()).name();
        ComplaintSlaPolicy slaPolicy = ComplaintSlaPolicy.infer(dto.getComplaintScene(), reasonType);
        LocalDateTime now = LocalDateTime.now();
        OmsComplaintOrder entity = new OmsComplaintOrder();
        entity.setOrderId(dto.getOrderId());
        entity.setReasonType(reasonType);
        entity.setTitle(dto.getTitle().trim());
        entity.setDescription(dto.getDescription().trim());
        entity.setAttachments(StringUtils.hasText(dto.getAttachments()) ? dto.getAttachments() : null);
        entity.setPriority(dto.getPriority() == null ? 2 : dto.getPriority());
        entity.setSource(dto.getSource() == null ? 1 : dto.getSource());
        entity.setStatus(ComplaintStatus.SUBMITTED.getCode());
        entity.setDeadline(now.plusDays(deadlineDays));
        entity.setComplaintScene(slaPolicy.name());
        entity.setSlaDeadline(slaPolicy.deadlineFrom(now));
        entity.setSlaBreached(0);
        entity.setEscalationLevel(0);
        entity.setOrderNo("TMP-" + System.nanoTime()); // 占位过 DB NOT NULL，落库后回填雪花号
        entity.setCreateBy(operatorId);
        entity.setCreateTime(now);
        save(entity);
        entity.setOrderNo("CP" + entity.getId());
        lambdaUpdate().set(OmsComplaintOrder::getOrderNo, entity.getOrderNo())
                .eq(OmsComplaintOrder::getId, entity.getId()).update();
        fillDisplayNames(entity);
        log.info("[客服工单] 发起成功: orderNo={}, reasonType={}, id={}, slaScene={}, slaDeadline={}",
                entity.getOrderNo(), entity.getReasonType(), entity.getId(),
                entity.getComplaintScene(), entity.getSlaDeadline());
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
            wrapper.eq(StringUtils.hasText(query.getType()), OmsComplaintOrder::getReasonType,
                    StringUtils.hasText(query.getType()) ? ComplaintType.lookup(query.getType()).name() : null);
            wrapper.eq(StringUtils.hasText(query.getResponsibleParty()), OmsComplaintOrder::getFaultDirection,
                    StringUtils.hasText(query.getResponsibleParty())
                            ? ResponsibleParty.lookup(query.getResponsibleParty()).name() : null);
            wrapper.eq(StringUtils.hasText(query.getComplaintScene()), OmsComplaintOrder::getComplaintScene,
                    query.getComplaintScene());
            wrapper.eq(query.getEscalationLevel() != null, OmsComplaintOrder::getEscalationLevel,
                    query.getEscalationLevel());
            wrapper.eq(query.getCreateBy() != null, OmsComplaintOrder::getCreateBy, query.getCreateBy());
            if (Boolean.TRUE.equals(query.getOverdue())) {
                wrapper.in(OmsComplaintOrder::getStatus, ComplaintStatus.OPEN_CODES);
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
        requireId(id);
        OmsComplaintOrder existing = getById(id);
        if (existing == null) {
            throw new IllegalArgumentException("工单不存在");
        }
        assertTransitionAllowed(existing, ComplaintStatus.ACCEPTED);

        OmsComplaintOrder update = new OmsComplaintOrder();
        update.setId(id);
        update.setHandlerId(handlerId);
        update.setStatus(ComplaintStatus.ACCEPTED.getCode());
        if (!updateById(update)) {
            throw new IllegalStateException("受理失败：更新未生效");
        }
        log.info("[客服工单] 已受理: id={}, handlerId={}", id, handlerId);
        return getById(id);
    }

    @Override
    public OmsComplaintOrder fault(Long id, ComplaintProcessDTO dto, Long operatorId) {
        requireId(id);
        if (dto == null || !StringUtils.hasText(dto.getResponsibleParty())) {
            throw new IllegalArgumentException("定责方不能为空");
        }
        if (!ResponsibleParty.isValid(dto.getResponsibleParty())) {
            throw new IllegalArgumentException("定责方非法（司机/快递员/网点/承运商/客户）");
        }
        String direction = ResponsibleParty.lookup(dto.getResponsibleParty()).name();
        if (ResponsibleParty.DRIVER.name().equals(direction) && dto.getResponsibleDriverId() == null) {
            throw new IllegalArgumentException("责任方为司机时必须指定定责司机ID");
        }
        String faultDetail = firstText(dto.getFaultDetail(), dto.getHandleResult());
        if (!StringUtils.hasText(faultDetail)) {
            throw new IllegalArgumentException("定责明细不能为空");
        }
        if (faultDetail.length() > 1000) {
            throw new IllegalArgumentException("定责明细不能超过1000字");
        }
        OmsComplaintOrder existing = getById(id);
        if (existing == null) {
            throw new IllegalArgumentException("工单不存在");
        }
        assertTransitionAllowed(existing, ComplaintStatus.FAULT_CONFIRMED);

        OmsComplaintOrder update = new OmsComplaintOrder();
        update.setId(id);
        update.setFaultDirection(direction);
        // 非司机责任方不写归因司机，避免 KPI 误计
        update.setResponsibleDriverId(ResponsibleParty.DRIVER.name().equals(direction)
                ? dto.getResponsibleDriverId() : null);
        update.setFaultDetail(faultDetail.trim());
        update.setStatus(ComplaintStatus.FAULT_CONFIRMED.getCode());
        update.setUpdateBy(operatorId);
        update.setUpdateTime(LocalDateTime.now());
        if (!updateById(update)) {
            throw new IllegalStateException("定责失败：更新未生效");
        }
        log.info("[客服工单] 已定责: id={}, direction={}, driverId={}",
                id, direction, dto.getResponsibleDriverId());
        return getById(id);
    }

    @Override
    public OmsComplaintOrder process(Long id, ComplaintProcessDTO dto, Long operatorId) {
        return fault(id, dto, operatorId);
    }

    @Override
    public OmsComplaintOrder compensate(Long id, ComplaintCompensateDTO dto, Long operatorId) {
        requireId(id);
        OmsComplaintOrder existing = getById(id);
        if (existing == null) {
            throw new IllegalArgumentException("工单不存在");
        }
        assertTransitionAllowed(existing, ComplaintStatus.COMPENSATED);

        OmsComplaintOrder update = new OmsComplaintOrder();
        update.setId(id);
        update.setStatus(ComplaintStatus.COMPENSATED.getCode());
        if (dto != null) {
            if (StringUtils.hasText(dto.getHandleResult())) {
                if (dto.getHandleResult().length() > 1000) {
                    throw new IllegalArgumentException("赔付结论不能超过1000字");
                }
                update.setHandleResult(dto.getHandleResult().trim());
            }
            if (dto.getExceptionClaimId() != null) {
                update.setExceptionClaimId(dto.getExceptionClaimId());
            }
        }
        update.setUpdateBy(operatorId);
        update.setUpdateTime(LocalDateTime.now());
        if (!updateById(update)) {
            throw new IllegalStateException("赔付登记失败：更新未生效");
        }
        log.info("[客服工单] 已赔付: id={}, claimId={}", id, update.getExceptionClaimId());
        return getById(id);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public OmsComplaintOrder close(Long id, Long operatorId) {
        requireId(id);
        OmsComplaintOrder existing = getById(id);
        if (existing == null) {
            throw new IllegalArgumentException("工单不存在");
        }
        assertTransitionAllowed(existing, ComplaintStatus.CLOSED);

        LocalDateTime now = LocalDateTime.now();
        OmsComplaintOrder update = new OmsComplaintOrder();
        update.setId(id);
        update.setStatus(ComplaintStatus.CLOSED.getCode());
        update.setResolveTime(now);
        update.setUpdateBy(operatorId);
        update.setUpdateTime(now);
        if (!updateById(update)) {
            throw new IllegalStateException("关闭失败：更新未生效");
        }
        // KPI 双轨：关闭同事务写本地消息表，Job 触发 work rebuild 覆盖校正；两处条件同源于 countClosedByDriverInMonth
        if (ResponsibleParty.DRIVER.name().equals(existing.getFaultDirection())
                && existing.getResponsibleDriverId() != null) {
            String month = YearMonth.from(now).toString();
            OmsComplaintKpiOutbox outbox = new OmsComplaintKpiOutbox();
            outbox.setComplaintId(id);
            outbox.setDriverId(existing.getResponsibleDriverId());
            outbox.setStatMonth(month);
            outbox.setStatus(OmsComplaintKpiOutbox.PENDING);
            outbox.setRetryCount(0);
            outbox.setCreateTime(now);
            outbox.setUpdateTime(now);
            kpiOutboxMapper.insert(outbox);
        }
        log.info("[客服工单] 已关闭: id={}, faultDirection={}, driverId={}",
                id, existing.getFaultDirection(), existing.getResponsibleDriverId());
        return getById(id);
    }

    @Override
    public OmsComplaintOrder reject(Long id, ComplaintRejectDTO dto, Long operatorId) {
        requireId(id);
        if (dto == null || !StringUtils.hasText(dto.getRejectReason())) {
            throw new IllegalArgumentException("驳回原因不能为空");
        }
        if (dto.getRejectReason().length() > 500) {
            throw new IllegalArgumentException("驳回原因不能超过500字");
        }
        OmsComplaintOrder existing = getById(id);
        if (existing == null) {
            throw new IllegalArgumentException("工单不存在");
        }
        assertTransitionAllowed(existing, ComplaintStatus.REJECTED);

        OmsComplaintOrder update = new OmsComplaintOrder();
        update.setId(id);
        update.setStatus(ComplaintStatus.REJECTED.getCode());
        update.setRejectReason(dto.getRejectReason().trim());
        update.setUpdateBy(operatorId);
        update.setUpdateTime(LocalDateTime.now());
        if (!updateById(update)) {
            throw new IllegalStateException("驳回失败：更新未生效");
        }
        log.info("[客服工单] 已驳回: id={}, reason={}", id, update.getRejectReason());
        return getById(id);
    }

    @Override
    public boolean cancel(Long id, Long operatorId) {
        ComplaintRejectDTO dto = new ComplaintRejectDTO();
        dto.setRejectReason("客户撤销");
        reject(id, dto, operatorId);
        return true;
    }

    @Override
    public OmsComplaintOrder toClaim(Long id, Long operatorId) {
        requireId(id);
        OmsComplaintOrder existing = getById(id);
        if (existing == null) {
            throw new IllegalArgumentException("工单不存在");
        }
        if (!ComplaintType.DAMAGE.name().equals(existing.getReasonType())) {
            throw new IllegalArgumentException("仅「货物破损」工单可转理赔");
        }
        if (existing.getOrderId() == null) {
            throw new IllegalArgumentException("破损工单缺少关联运单，无法转理赔");
        }
        if (existing.getExceptionClaimId() != null) {
            throw new IllegalArgumentException("该工单已转理赔，不能重复操作");
        }
        ExceptionClaimRegisterDTO register = new ExceptionClaimRegisterDTO();
        register.setOrderId(existing.getOrderId());
        register.setExceptionType(ExceptionClaimType.GOODS_DAMAGED.name());
        register.setRemark("由客服工单 " + existing.getOrderNo() + " 转理赔");
        com.itxinfei.logistics.entity.OmsExceptionClaim claim =
                exceptionClaimService.register(register, operatorId);

        lambdaUpdate().set(OmsComplaintOrder::getExceptionClaimId, claim.getId())
                .eq(OmsComplaintOrder::getId, id).update();
        log.info("[客服工单] 转理赔成功: complaintId={}, claimId={}", id, claim.getId());
        return getById(id);
    }

    @Override
    public List<OmsComplaintOrder> listSlaOpen() {
        return baseMapper.selectList(new LambdaQueryWrapper<OmsComplaintOrder>()
                .in(OmsComplaintOrder::getStatus, ComplaintStatus.OPEN_CODES)
                .isNotNull(OmsComplaintOrder::getSlaDeadline));
    }

    @Override
    public Map<String, Object> runSlaMonitor() {
        LocalDateTime now = LocalDateTime.now();
        // Job 线程无 HTTP 租户上下文：先绕租户插件扫全表，再按工单自身 tenantId 分组绑定上下文处理。
        // 不能直接调 listSlaOpen()——普通 selectList 会被拼成 tenant_id=0 漏扫真实租户数据
        // （2026-12-26 单体 E2E general_log 实锤：库内有 tenant_id=1 未结工单，Job 却 scanned=0）。
        List<OmsComplaintOrder> open = baseMapper.selectSlaOpenAllTenants();
        int escalated = 0;
        Map<Long, List<OmsComplaintOrder>> byTenant = open.stream()
                .collect(java.util.stream.Collectors.groupingBy(
                        o -> o.getTenantId() == null ? 0L : o.getTenantId()));
        for (Map.Entry<Long, List<OmsComplaintOrder>> entry : byTenant.entrySet()) {
            Long tenantId = entry.getKey();
            TenantContextHolder.setTenantId(tenantId);
            try {
                for (OmsComplaintOrder order : entry.getValue()) {
                    int target = ComplaintSlaPolicy.computeEscalationLevel(
                            now, order.getCreateTime(), order.getSlaDeadline());
                    int current = order.getEscalationLevel() == null ? 0 : order.getEscalationLevel();
                    // 幂等：只升不降，重复扫描不重复升级
                    if (target <= current) {
                        continue;
                    }
                    ComplaintSlaPolicy policy = ComplaintSlaPolicy.lookup(order.getComplaintScene());
                    String role = target == 1
                            ? (policy == null ? "客服组长" : policy.getFirstEscalationRole())
                            : (policy == null ? "客服总监" : policy.getSecondEscalationRole());
                    OmsComplaintOrder update = new OmsComplaintOrder();
                    update.setId(order.getId());
                    update.setEscalationLevel(target);
                    update.setSlaBreached(target);
                    update.setUpdateTime(now);
                    if (!updateById(update)) {
                        continue;
                    }
                    escalated++;
                    log.warn("[客服工单SLA] 升级: tenantId={}, orderNo={}, level={}, role={}, slaDeadline={}",
                            tenantId, order.getOrderNo(), target, role, order.getSlaDeadline());
                    notifyEscalation(order.getId(), target, role);
                }
            } finally {
                TenantContextHolder.clear();
            }
        }
        return Map.of("scanned", open.size(), "escalated", escalated, "tenants", byTenant.size());
    }

    /** 按 complaint.escalation.chain 配置投递站内信；未配置则仅日志留痕，不臆造收件人 */
    private void notifyEscalation(Long complaintId, int level, String role) {
        if (notifyFeign == null || !StringUtils.hasText(escalationChain)) {
            return;
        }
        for (String entry : escalationChain.split(",")) {
            String[] pair = entry.trim().split(":");
            if (pair.length != 2 || !String.valueOf(level).equals(pair[0].trim())) {
                continue;
            }
            try {
                Long receiverId = Long.valueOf(pair[1].trim());
                notifyFeign.push(1, receiverId, 1, "COMPLAINT_SLA", complaintId,
                        "SLA_LEVEL_" + level, "客服工单SLA升级",
                        "工单 " + complaintId + " 需升级至" + role + "优先处理", false);
            } catch (Exception e) {
                log.warn("[客服工单SLA] 站内信投递失败(非关键路径): complaintId={}, level={}", complaintId, level);
            }
        }
    }

    @Override
    public Map<String, Object> retryKpiOutbox() {
        // 跨租户扫待补偿消息，再按租户分组绑定上下文：update 与 KPI rebuild Feign 都在对应租户内执行，
        // 否则普通 selectList 被拼成 tenant_id=0 漏扫，且跨租户共用一个月份集合会只按最后一个租户 rebuild。
        List<OmsComplaintKpiOutbox> pending = kpiOutboxMapper.selectPendingAllTenants();
        if (pending.isEmpty()) {
            return Map.of("pending", 0, "done", 0, "months", 0, "failed", 0, "tenants", 0);
        }
        Map<Long, List<OmsComplaintKpiOutbox>> byTenant = pending.stream()
                .collect(java.util.stream.Collectors.groupingBy(
                        item -> item.getTenantId() == null ? 0L : item.getTenantId()));
        int done = 0;
        int failed = 0;
        java.util.Set<String> monthsAll = new java.util.LinkedHashSet<>();
        for (Map.Entry<Long, List<OmsComplaintKpiOutbox>> entry : byTenant.entrySet()) {
            Long tenantId = entry.getKey();
            TenantContextHolder.setTenantId(tenantId);
            try {
                // 租户内月份去重，每月只 rebuild 一次（覆盖式，不重复累加）
                java.util.Set<String> months = new java.util.LinkedHashSet<>();
                for (OmsComplaintKpiOutbox item : entry.getValue()) {
                    months.add(item.getStatMonth());
                    monthsAll.add(item.getStatMonth());
                    OmsComplaintKpiOutbox update = new OmsComplaintKpiOutbox();
                    update.setId(item.getId());
                    update.setRetryCount((item.getRetryCount() == null ? 0 : item.getRetryCount()) + 1);
                    update.setUpdateTime(LocalDateTime.now());
                    update.setStatus(OmsComplaintKpiOutbox.DONE);
                    kpiOutboxMapper.updateById(update);
                    done++;
                }
                for (String month : months) {
                    if (driverKpiFeign == null) {
                        log.warn("[客服工单KPI] work Feign 不可用，租户{}月份 {} 待月末 rebuild 校正",
                                tenantId, month);
                        continue;
                    }
                    try {
                        com.itxinfei.logistics.common.utils.Result result = driverKpiFeign.rebuild(month);
                        if (result == null || !Integer.valueOf(0).equals(result.get("code"))) {
                            failed++;
                            log.warn("[客服工单KPI] rebuild 失败: tenantId={}, month={}, result={}",
                                    tenantId, month, result);
                        }
                    } catch (Exception e) {
                        failed++;
                        log.warn("[客服工单KPI] rebuild 异常: tenantId={}, month={}", tenantId, month, e);
                    }
                }
            } finally {
                TenantContextHolder.clear();
            }
        }
        return Map.of("pending", pending.size(), "done", done, "months", monthsAll.size(),
                "failed", failed, "tenants", byTenant.size());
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

    /**
     * 统计报表（《86》§SPEC-5.1，Q-X64）。取数全部下沉到 Mapper 的聚合 SQL，本方法只做组装与除零保护。
     * 口径细节见 {@link ComplaintStatsDTO} 类注释；超期未处理按状态 1~4（2026-12-26 拍板）。
     */
    @Override
    public ComplaintStatsDTO stats(String fromMonth, String toMonth) {
        YearMonth now = YearMonth.now();
        YearMonth from = parseMonth(fromMonth, now.minusMonths(5));
        YearMonth to = parseMonth(toMonth, now);
        if (from.isAfter(to)) {
            throw new IllegalArgumentException("起始月不能晚于结束月");
        }
        // 左闭右开：to 的下个月月初
        LocalDateTime start = from.atDay(1).atStartOfDay();
        LocalDateTime end = to.plusMonths(1).atDay(1).atStartOfDay();

        ComplaintStatsDTO dto = new ComplaintStatsDTO();
        dto.setFromMonth(from.toString());
        dto.setToMonth(to.toString());

        // 月度趋势：新建按 create_time、关闭按 resolve_time，两侧归月后合并
        Map<String, Long> createdByMonth = toCountMap(baseMapper.countCreatedByMonth(start, end));
        Map<String, Long> closedByMonth = toCountMap(baseMapper.countClosedByMonth(start, end));
        List<ComplaintStatsDTO.MonthTrend> trend = new ArrayList<>();
        for (YearMonth m = from; !m.isAfter(to); m = m.plusMonths(1)) {
            ComplaintStatsDTO.MonthTrend row = new ComplaintStatsDTO.MonthTrend();
            row.setMonth(m.toString());
            row.setCreated(createdByMonth.getOrDefault(m.toString(), 0L));
            row.setClosed(closedByMonth.getOrDefault(m.toString(), 0L));
            trend.add(row);
        }
        dto.setMonthlyTrend(trend);
        long totalCreated = trend.stream().mapToLong(ComplaintStatsDTO.MonthTrend::getCreated).sum();
        long closedCount = trend.stream().mapToLong(ComplaintStatsDTO.MonthTrend::getClosed).sum();
        dto.setTotalCreated(totalCreated);
        dto.setClosedCount(closedCount);
        dto.setClosedRate(totalCreated == 0 ? java.math.BigDecimal.ZERO
                : java.math.BigDecimal.valueOf(closedCount * 100.0 / totalCreated)
                        .setScale(1, java.math.RoundingMode.HALF_UP));

        // 处理时长 P50/P95（分钟）
        dto.setHandleMinutesP50(percentileMinutes(start, end, 0.5));
        dto.setHandleMinutesP95(percentileMinutes(start, end, 0.95));

        // 责任方分布（占比分母为区间内新建量）
        List<Map<String, Object>> partyRows = baseMapper.countByResponsibleParty(start, end);
        List<ComplaintStatsDTO.PartyRatio> dist = new ArrayList<>();
        for (Map<String, Object> row : partyRows) {
            ComplaintStatsDTO.PartyRatio item = new ComplaintStatsDTO.PartyRatio();
            item.setParty(row.get("party") == null ? null : String.valueOf(row.get("party")));
            long cnt = toLong(row.get("cnt"));
            item.setCount(cnt);
            item.setRatio(totalCreated == 0 ? java.math.BigDecimal.ZERO
                    : java.math.BigDecimal.valueOf(cnt * 100.0 / totalCreated)
                            .setScale(1, java.math.RoundingMode.HALF_UP));
            dist.add(item);
        }
        dist.sort((a, b) -> Long.compare(b.getCount(), a.getCount()));
        dto.setResponsiblePartyDist(dist);

        // 超期未处理（deadline 已过且未结，状态 1~4）
        List<Map<String, Object>> overdue = baseMapper.countOverdueUnprocessed();
        dto.setOverdueUnprocessed(overdue.isEmpty() ? 0L : toLong(overdue.get(0).get("cnt")));
        return dto;
    }

    private static YearMonth parseMonth(String text, YearMonth fallback) {
        if (!StringUtils.hasText(text)) {
            return fallback;
        }
        try {
            return YearMonth.parse(text.trim());
        } catch (Exception e) {
            throw new IllegalArgumentException("月份格式应为 yyyy-MM");
        }
    }

    private static Map<String, Long> toCountMap(List<Map<String, Object>> rows) {
        Map<String, Long> map = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            Object month = row.get("month");
            if (month != null) {
                map.put(String.valueOf(month), toLong(row.get("cnt")));
            }
        }
        return map;
    }

    private Long percentileMinutes(LocalDateTime from, LocalDateTime to, double percentile) {
        List<Map<String, Object>> rows = baseMapper.selectHandleMinutesPercentile(from, to, percentile);
        if (rows.isEmpty() || rows.get(0).get("value") == null) {
            return null;
        }
        return toLong(rows.get(0).get("value"));
    }

    private static long toLong(Object value) {
        if (value instanceof Number n) {
            return n.longValue();
        }
        return value == null ? 0L : Long.parseLong(String.valueOf(value));
    }

    private static void requireId(Long id) {
        if (id == null) {
            throw new IllegalArgumentException("工单ID不能为空");
        }
    }

    private static String firstText(String primary, String fallback) {
        return StringUtils.hasText(primary) ? primary : fallback;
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

    /** 填充展示字段：状态名/类型名（读时按枚举翻译）。 */
    private void fillDisplayNames(OmsComplaintOrder entity) {
        ComplaintStatus status = ComplaintStatus.lookup(entity.getStatus());
        entity.setStatusName(status == null ? null : status.getName());
        ComplaintType type = ComplaintType.lookup(entity.getReasonType());
        entity.setTypeName(type == null ? null : type.getLabel());
    }
}

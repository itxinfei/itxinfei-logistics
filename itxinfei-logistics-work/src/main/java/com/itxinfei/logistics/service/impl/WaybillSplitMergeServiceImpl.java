package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.itxinfei.logistics.DTO.OrderCargoDto;
import com.itxinfei.logistics.DTO.OrderDTO;
import com.itxinfei.logistics.DTO.TransportSplitMergeLogDTO;
import com.itxinfei.logistics.DTO.WaybillSplitDTO;
import com.itxinfei.logistics.common.config.dynamic.DynamicConfigService;
import com.itxinfei.logistics.common.utils.PageQuery;
import com.itxinfei.logistics.common.utils.PageResponse;
import com.itxinfei.logistics.entity.TransportOrder;
import com.itxinfei.logistics.entity.TransportSplitMergeLog;
import com.itxinfei.logistics.enums.transportorder.TransportAggregateStatus;
import com.itxinfei.logistics.enums.transportorder.TransportOrderSchedulingStatus;
import com.itxinfei.logistics.enums.transportorder.TransportOrderStatus;
import com.itxinfei.logistics.feign.CargoFeign;
import com.itxinfei.logistics.feign.OrderFeign;
import com.itxinfei.logistics.mapper.TransportSplitMergeLogMapper;
import com.itxinfei.logistics.service.IWaybillSplitMergeService;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 运单拆合单服务实现（ORD-05）
 *
 * <p>口径（《82-订单拆合单PRD》§PRD-3.3 / §PRD-7 / §PRD-8）：
 * ① 不动运单 6 状态机，仅维护 parent_id/merge_status（normal/merged/split_child，禁止第四值）；
 * ② 默认仅待调度运单可合拆（开关 {@code waybill.merge.allow.status}=pending|all）；
 * ③ 合单=多个待调度运单归入一个主单；拆单=解除合并组，全部还原 normal；
 *    拆件=一张待调度运单拆成 N 张子运单（一单多运单），父单 aggregate_status 由子单聚合；
 * ④ D-50 同线路合单三要素（线路/时效/目的网点）因订单表字段不全，
 *    降级为「同当前网点 + 同收件区县」校验，维度受 {@code waybill.merge.check.dimensions} 控制
 *    （route/slaTier 字段未补齐前仅 site/district 生效，见 §PRD-7 决策 3）；
 * ⑤ 所有规则参数（最大子单数/原因必填/数量校验模式/校验维度/允许状态）读 sys_config，
 *    经 {@link DynamicConfigService} 约 30s 热生效，缺 key 回落默认值；
 * ⑥ 全程留痕 work_transport_split_merge_log。</p>
 */
@Slf4j
@Service
public class WaybillSplitMergeServiceImpl extends ServiceImpl<TransportSplitMergeLogMapper, TransportSplitMergeLog>
        implements IWaybillSplitMergeService {

    private static final String MERGE_STATUS_NORMAL = "normal";
    private static final String MERGE_STATUS_MAIN = "merged";
    private static final String MERGE_STATUS_CHILD = "split_child";

    private static final int OP_TYPE_MERGE = 1;
    private static final int OP_TYPE_SPLIT = 2;

    private static final String D50_REMARK =
            "D-50 降级校验：同当前网点+同收件区县（订单表线路/时效/目的网点字段不全，待字段落地后升级）";

    /** 配置键（《82》§PRD-8） */
    private static final String CFG_MERGE_TASK_MODE = "waybill.merge.task.mode";
    private static final String CFG_MERGE_CHECK_DIMENSIONS = "waybill.merge.check.dimensions";
    private static final String CFG_SPLIT_MAX_CHILDREN = "waybill.split.max.children";
    private static final String CFG_SPLIT_REASON_REQUIRED = "waybill.split.reason.required";
    private static final String CFG_SPLIT_QUANTITY_CHECK = "waybill.split.quantity.check";
    private static final String CFG_MERGE_ALLOW_STATUS = "waybill.merge.allow.status";

    private static final String DIM_SITE = "site";
    private static final String DIM_DISTRICT = "district";
    private static final String DEFAULT_DIMENSIONS = "site,district";
    private static final String DEFAULT_ALLOW_STATUS = "pending";
    private static final String ALLOW_STATUS_ALL = "all";
    private static final int DEFAULT_MAX_CHILDREN = 10;
    private static final String QUANTITY_CHECK_STRICT = "strict";

    private static final int REASON_MAX_LENGTH = 255;

    @Autowired
    @Lazy
    private com.itxinfei.logistics.service.ITransportOrderService transportOrderService;

    @Autowired
    private OrderFeign orderFeign;

    /**
     * 货物申报值查询（拆件合计校验用）。允许缺省——无装配场景跳过校验并告警，不阻断拆件。
     */
    @Autowired(required = false)
    private CargoFeign cargoFeign;

    /**
     * 动态配置（sys_config，30s TTL）。允许缺省——无库/单测场景回落默认值。
     */
    @Autowired(required = false)
    private DynamicConfigService dynamicConfigService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    /**
     * 编程式短事务（与 file-server AttachmentService 同口径）：
     * 合单把「OMS 远程核对」放在事务外，只把条件更新写段纳入事务（R-oms-arch-001 / R-work 专项）。
     */
    private TransactionTemplate txTemplate() {
        return new TransactionTemplate(transactionManager);
    }

    @Override
    public void merge(Long mainId, List<Long> childIds, String operatorName) {
        if (mainId == null) {
            throw new IllegalArgumentException("主运单ID不能为空");
        }
        if (childIds == null || childIds.isEmpty()) {
            throw new IllegalArgumentException("请选择要合并的子运单");
        }
        List<Long> distinctChildIds = childIds.stream().filter(Objects::nonNull).distinct().collect(Collectors.toList());
        if (distinctChildIds.contains(mainId)) {
            throw new IllegalArgumentException("主运单不能同时作为子运单");
        }

        // 全量读取（主单+子单），一次校验存在性/调度状态/合并状态
        List<Long> allIds = new ArrayList<>(distinctChildIds);
        allIds.add(mainId);
        Map<Long, TransportOrder> orderMap = transportOrderService.listByIds(allIds).stream()
                .collect(Collectors.toMap(TransportOrder::getId, Function.identity()));
        if (orderMap.size() < allIds.size()) {
            throw new IllegalArgumentException("存在无效运单（不存在或已删除）");
        }
        for (TransportOrder to : orderMap.values()) {
            if (!allowAnySchedulingStatus()
                    && !TransportOrderSchedulingStatus.TO_BE_SCHEDULED.getCode().equals(to.getSchedulingStatus())) {
                throw new IllegalArgumentException("运单[" + to.getId() + "]已调度，仅待调度运单可合单");
            }
            if (!MERGE_STATUS_NORMAL.equals(to.getMergeStatus())) {
                throw new IllegalArgumentException("运单[" + to.getId() + "]已存在于其他合并组，不可重复合单");
            }
            // 已拆件的父单（aggregate_status 或 split_reason 有值）不可再合单（拆合互斥）
            if (to.getAggregateStatus() != null || StringUtils.isNotBlank(to.getSplitReason())) {
                throw new IllegalArgumentException("运单[" + to.getId() + "]已拆件，不可参与合单");
            }
        }

        // D-50 降级校验：维度读配置（默认 同当前网点 + 同收件区县）——远程调用留在事务外
        checkSameDestination(orderMap);

        // 主单置 merged，子单挂父单。写段单独短事务：
        // 条件更新：仅「待调度 + normal」可改，校验影响行数——与调度/重复合单并发时不再覆盖他人状态（P1-#9）
        txTemplate().executeWithoutResult(status -> {
            boolean mainOk = transportOrderService.lambdaUpdate()
                    .eq(TransportOrder::getId, mainId)
                    .eq(TransportOrder::getSchedulingStatus, TransportOrderSchedulingStatus.TO_BE_SCHEDULED.getCode())
                    .eq(TransportOrder::getMergeStatus, MERGE_STATUS_NORMAL)
                    .set(TransportOrder::getMergeStatus, MERGE_STATUS_MAIN)
                    .update();
            if (!mainOk) {
                throw new IllegalArgumentException("主运单[" + mainId + "]状态已被并发操作变更，请刷新后重试");
            }
            for (Long childId : distinctChildIds) {
                boolean childOk = transportOrderService.lambdaUpdate()
                        .eq(TransportOrder::getId, childId)
                        .eq(TransportOrder::getSchedulingStatus, TransportOrderSchedulingStatus.TO_BE_SCHEDULED.getCode())
                        .eq(TransportOrder::getMergeStatus, MERGE_STATUS_NORMAL)
                        .set(TransportOrder::getParentId, mainId)
                        .set(TransportOrder::getMergeStatus, MERGE_STATUS_CHILD)
                        .update();
                if (!childOk) {
                    throw new IllegalArgumentException("子运单[" + childId + "]状态已被并发操作变更，请刷新后重试");
                }
                logOp(OP_TYPE_MERGE, mainId, childId, null, operatorName, D50_REMARK);
            }
        });
        log.info("[运单拆合] 合单完成: main={}, children={}, operator={}", mainId, distinctChildIds, operatorName);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void split(Long mainId, String operatorName) {
        if (mainId == null) {
            throw new IllegalArgumentException("主运单ID不能为空");
        }
        TransportOrder main = transportOrderService.getById(mainId);
        if (main == null) {
            throw new IllegalArgumentException("运单不存在或已删除");
        }
        if (!MERGE_STATUS_MAIN.equals(main.getMergeStatus())) {
            throw new IllegalArgumentException("该运单不是合并组主单，不可拆单");
        }
        if (!allowAnySchedulingStatus()
                && !TransportOrderSchedulingStatus.TO_BE_SCHEDULED.getCode().equals(main.getSchedulingStatus())) {
            throw new IllegalArgumentException("合并组已进入调度，不可拆单");
        }
        List<TransportOrder> children = transportOrderService.list(new LambdaQueryWrapper<TransportOrder>()
                .eq(TransportOrder::getParentId, mainId)
                .eq(TransportOrder::getMergeStatus, MERGE_STATUS_CHILD));

        // 主单还原（parent_id 置 null 须走 UpdateWrapper 显式 set，updateById 默认忽略 null 字段）；
        // 条件更新 merge_status=merged + 待调度，防并发重复拆单覆盖
        boolean mainOk = transportOrderService.lambdaUpdate()
                .eq(TransportOrder::getId, mainId)
                .eq(TransportOrder::getSchedulingStatus, TransportOrderSchedulingStatus.TO_BE_SCHEDULED.getCode())
                .eq(TransportOrder::getMergeStatus, MERGE_STATUS_MAIN)
                .set(TransportOrder::getParentId, null)
                .set(TransportOrder::getMergeStatus, MERGE_STATUS_NORMAL)
                .update();
        if (!mainOk) {
            throw new IllegalArgumentException("主运单[" + mainId + "]状态已被并发操作变更，请刷新后重试");
        }
        // 子单还原
        for (TransportOrder child : children) {
            boolean childOk = transportOrderService.lambdaUpdate()
                    .eq(TransportOrder::getId, child.getId())
                    .eq(TransportOrder::getMergeStatus, MERGE_STATUS_CHILD)
                    .eq(TransportOrder::getParentId, mainId)
                    .set(TransportOrder::getParentId, null)
                    .set(TransportOrder::getMergeStatus, MERGE_STATUS_NORMAL)
                    .update();
            if (!childOk) {
                throw new IllegalArgumentException("子运单[" + child.getId() + "]状态已被并发操作变更，请刷新后重试");
            }
            logOp(OP_TYPE_SPLIT, mainId, child.getId(), child.getParentId(), operatorName, D50_REMARK);
        }
        log.info("[运单拆合] 拆单完成: main={}, children={}, operator={}", mainId,
                children.stream().map(TransportOrder::getId).collect(Collectors.toList()), operatorName);
    }

    @Override
    public List<TransportOrder> splitOrder(Long id, WaybillSplitDTO splitDTO, String operatorName) {
        if (id == null) {
            throw new IllegalArgumentException("运单ID不能为空");
        }
        if (splitDTO == null || splitDTO.getChildren() == null || splitDTO.getChildren().isEmpty()) {
            throw new IllegalArgumentException("子单明细不能为空");
        }

        // ① 子单数量：至少 2 张，上限读配置（缺省 10）
        List<WaybillSplitDTO.SplitChild> children = splitDTO.getChildren();
        int maxChildren = cfgInt(CFG_SPLIT_MAX_CHILDREN, DEFAULT_MAX_CHILDREN);
        if (maxChildren < 2) {
            maxChildren = DEFAULT_MAX_CHILDREN;
        }
        if (children.size() < 2) {
            throw new IllegalArgumentException("拆件至少需生成 2 张子运单");
        }
        if (children.size() > maxChildren) {
            throw new IllegalArgumentException("单次拆件最多生成 " + maxChildren + " 张子运单");
        }

        // ② 拆分原因：按配置决定必填（默认 true）
        String reason = StringUtils.trimToNull(splitDTO.getReason());
        if (cfgBool(CFG_SPLIT_REASON_REQUIRED, true) && reason == null) {
            throw new IllegalArgumentException("拆件原因必填");
        }
        if (reason != null && reason.length() > REASON_MAX_LENGTH) {
            throw new IllegalArgumentException("拆件原因不能超过 " + REASON_MAX_LENGTH + " 个字符");
        }

        // ③ 父运单校验：存在 / normal / 调度状态 / 未拆过
        TransportOrder parent = transportOrderService.getById(id);
        if (parent == null) {
            throw new IllegalArgumentException("运单不存在或已删除");
        }
        if (!MERGE_STATUS_NORMAL.equals(parent.getMergeStatus())) {
            throw new IllegalArgumentException("该运单已参与合单或已拆件，不可再拆件");
        }
        if (!allowAnySchedulingStatus()
                && !TransportOrderSchedulingStatus.TO_BE_SCHEDULED.getCode().equals(parent.getSchedulingStatus())) {
            throw new IllegalArgumentException("运单[" + id + "]已调度，仅待调度运单可拆件");
        }
        long existingChildren = transportOrderService.count(new LambdaQueryWrapper<TransportOrder>()
                .eq(TransportOrder::getParentId, id)
                .eq(TransportOrder::getMergeStatus, MERGE_STATUS_CHILD));
        if (existingChildren > 0) {
            throw new IllegalArgumentException("该运单已拆件，不可重复拆件");
        }

        // ④ 子单明细校验 + 汇总（事务外，含 oms 远程查询）
        int totalQuantity = 0;
        BigDecimal totalWeight = BigDecimal.ZERO;
        for (int i = 0; i < children.size(); i++) {
            WaybillSplitDTO.SplitChild child = children.get(i);
            if (child == null || child.getQuantity() == null || child.getQuantity() <= 0) {
                throw new IllegalArgumentException("第 " + (i + 1) + " 张子单件数必须为正整数");
            }
            if (child.getWeight() == null || child.getWeight().compareTo(BigDecimal.ZERO) <= 0) {
                throw new IllegalArgumentException("第 " + (i + 1) + " 张子单重量必须大于 0");
            }
            child.setWeight(child.getWeight().setScale(3, RoundingMode.HALF_UP));
            totalQuantity += child.getQuantity();
            totalWeight = totalWeight.add(child.getWeight());
        }
        checkDeclaredQuantity(parent, totalQuantity, totalWeight);

        // ⑤ 写段：短事务，父单条件更新 + 逐条生成子运单 + 留痕；任一步失败整体回滚
        String finalReason = reason;
        List<TransportOrder> created = txTemplate().execute(status -> {
            boolean parentOk = transportOrderService.lambdaUpdate()
                    .eq(TransportOrder::getId, id)
                    .eq(TransportOrder::getSchedulingStatus, parent.getSchedulingStatus())
                    .eq(TransportOrder::getMergeStatus, MERGE_STATUS_NORMAL)
                    .set(TransportOrder::getSplitReason, finalReason)
                    .set(TransportOrder::getAggregateStatus, TransportAggregateStatus.IN_PROGRESS)
                    .update();
            if (!parentOk) {
                throw new IllegalArgumentException("运单[" + id + "]状态已被并发操作变更，请刷新后重试");
            }
            List<TransportOrder> result = new ArrayList<>();
            for (WaybillSplitDTO.SplitChild childDto : children) {
                TransportOrder child = new TransportOrder();
                child.setOrderId(parent.getOrderId());
                child.setParentId(id);
                child.setMergeStatus(MERGE_STATUS_CHILD);
                child.setSplitReason(finalReason);
                child.setSplitQuantity(childDto.getQuantity());
                child.setSplitWeight(childDto.getWeight());
                // saveTransportOrder 负责 status=CREATED、schedulingStatus=待调度、createTime
                transportOrderService.saveTransportOrder(child);
                result.add(child);
                logOp(OP_TYPE_SPLIT, id, child.getId(), null, operatorName,
                        finalReason == null ? "拆件" : "拆件：" + finalReason);
            }
            return result;
        });
        List<TransportOrder> safeCreated = created == null ? new ArrayList<>() : created;
        log.info("[运单拆合] 拆件完成: parent={}, children={}, operator={}", id,
                safeCreated.stream().map(TransportOrder::getId).collect(Collectors.toList()), operatorName);
        return safeCreated;
    }

    @Override
    public PageResponse<TransportSplitMergeLogDTO> pageLog(Integer page, Integer pageSize) {
        int p = PageQuery.normalizePage(page, pageSize);
        int s = PageQuery.normalizeSize(page, pageSize);
        IPage<TransportSplitMergeLog> logPage = page(new Page<>(p, s),
                new LambdaQueryWrapper<TransportSplitMergeLog>()
                        .orderByDesc(TransportSplitMergeLog::getCreateTime)
                        .orderByDesc(TransportSplitMergeLog::getId));
        List<TransportSplitMergeLogDTO> items = logPage.getRecords().stream().map(entity -> {
            TransportSplitMergeLogDTO dto = new TransportSplitMergeLogDTO();
            BeanUtils.copyProperties(entity, dto);
            return dto;
        }).collect(Collectors.toList());
        return PageResponse.<TransportSplitMergeLogDTO>builder()
                .items(items).pagesize(s).page(p)
                .counts(logPage.getTotal()).pages(logPage.getPages()).build();
    }

    /**
     * 拆件数量校验：子单件数/重量合计与订单申报值（oms_order_cargo 汇总）比对。
     *
     * <p>申报值缺失（订单无货物记录 / Feign 未装配或异常）时跳过校验并告警（fail-open）；
     * 校验模式读 {@code waybill.split.quantity.check}：strict 不等拒绝，warn 仅告警放行。</p>
     */
    private void checkDeclaredQuantity(TransportOrder parent, int totalQuantity, BigDecimal totalWeight) {
        if (parent.getOrderId() == null) {
            log.warn("[运单拆合] 父运单[{}]无关联订单，跳过拆件数量校验", parent.getId());
            return;
        }
        if (cargoFeign == null) {
            log.warn("[运单拆合] CargoFeign 未装配，跳过拆件数量校验（父运单 {}）", parent.getId());
            return;
        }
        List<OrderCargoDto> cargos;
        try {
            cargos = cargoFeign.findAll(null, String.valueOf(parent.getOrderId()));
        } catch (Exception e) {
            log.warn("[运单拆合] 查询订单[{}]货物申报值失败，跳过拆件数量校验（fail-open）: {}",
                    parent.getOrderId(), e.getMessage());
            return;
        }
        if (cargos == null || cargos.isEmpty()) {
            log.warn("[运单拆合] 订单[{}]无货物申报记录，跳过拆件数量校验", parent.getOrderId());
            return;
        }
        long declaredQuantity = 0;
        BigDecimal declaredWeight = BigDecimal.ZERO;
        for (OrderCargoDto cargo : cargos) {
            if (cargo == null) {
                continue;
            }
            if (cargo.getQuantity() != null) {
                declaredQuantity += cargo.getQuantity();
            }
            BigDecimal weight = cargo.getTotalWeight() != null ? cargo.getTotalWeight() : cargo.getWeight();
            if (weight != null) {
                declaredWeight = declaredWeight.add(weight);
            }
        }
        if (declaredQuantity <= 0 && declaredWeight.compareTo(BigDecimal.ZERO) <= 0) {
            log.warn("[运单拆合] 订单[{}]货物申报件数/重量均为空，跳过拆件数量校验", parent.getOrderId());
            return;
        }
        boolean quantityDiff = declaredQuantity > 0 && declaredQuantity != totalQuantity;
        boolean weightDiff = declaredWeight.compareTo(BigDecimal.ZERO) > 0
                && declaredWeight.compareTo(totalWeight) != 0;
        if (!quantityDiff && !weightDiff) {
            return;
        }
        String msg = "子单合计（件数 " + totalQuantity + "，重量 " + totalWeight.toPlainString()
                + "）与订单申报值（件数 " + declaredQuantity + "，重量 " + declaredWeight.toPlainString() + "）不一致";
        if (QUANTITY_CHECK_STRICT.equalsIgnoreCase(cfg(CFG_SPLIT_QUANTITY_CHECK, QUANTITY_CHECK_STRICT))) {
            throw new IllegalArgumentException(msg);
        }
        log.warn("[运单拆合] {}（warn 模式放行）", msg);
    }

    /**
     * D-50 降级校验：组内订单按配置维度校验（默认「同当前网点 + 同收件区县」）。
     * 订单缺失（Feign 降级/查无）视为校验不通过，阻断合单避免错并异路货件。
     */
    private void checkSameDestination(Map<Long, TransportOrder> orderMap) {
        // 读取校验维度：site / district 生效；route / slaTier 字段未补齐前忽略并告警
        String raw = cfg(CFG_MERGE_CHECK_DIMENSIONS, DEFAULT_DIMENSIONS);
        Set<String> dimensions = Arrays.stream(raw.split(","))
                .map(s -> s.trim().toLowerCase())
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toCollection(LinkedHashSet::new));
        boolean checkSite = dimensions.contains(DIM_SITE);
        boolean checkDistrict = dimensions.contains(DIM_DISTRICT);
        if (!checkSite && !checkDistrict) {
            log.warn("[运单拆合] 合单校验维度配置[{}]无已落地项，回落默认 {}", raw, DEFAULT_DIMENSIONS);
            checkSite = true;
            checkDistrict = true;
        }
        boolean hasUnsupported = dimensions.stream()
                .anyMatch(d -> !DIM_SITE.equals(d) && !DIM_DISTRICT.equals(d));
        if (hasUnsupported) {
            log.warn("[运单拆合] 合单校验维度含未落地字段（route/slaTier），本轮忽略: {}", raw);
        }

        List<String> orderIds = orderMap.values().stream()
                .map(TransportOrder::getOrderId)
                .filter(Objects::nonNull)
                .map(String::valueOf)
                .distinct()
                .collect(Collectors.toList());
        if (orderIds.isEmpty()) {
            throw new IllegalArgumentException("运单缺少关联订单，无法执行合单校验");
        }
        List<OrderDTO> orders = orderFeign.findByIds(orderIds);
        if (orders == null || orders.size() < orderIds.size()) {
            throw new IllegalArgumentException("存在无法核对的关联订单，合单校验不通过");
        }
        Map<String, OrderDTO> dtoMap = orders.stream()
                .collect(Collectors.toMap(OrderDTO::getId, Function.identity(), (a, b) -> a));
        Long destOrgId = null;
        String destCountyId = null;
        boolean first = true;
        for (TransportOrder to : orderMap.values()) {
            OrderDTO dto = to.getOrderId() == null ? null : dtoMap.get(String.valueOf(to.getOrderId()));
            if (dto == null) {
                throw new IllegalArgumentException("运单[" + to.getId() + "]的关联订单无法获取，合单校验不通过");
            }
            Long orgId = parseLong(dto.getCurrentAgencyId());
            String countyId = StringUtils.defaultString(dto.getReceiverCountyId());
            if (first) {
                destOrgId = orgId;
                destCountyId = countyId;
                first = false;
                continue;
            }
            if (checkSite && !Objects.equals(destOrgId, orgId)) {
                throw new IllegalArgumentException("合单校验不通过（D-50 降级口径）：组内运单目的网点不一致");
            }
            if (checkDistrict && !Objects.equals(destCountyId, countyId)) {
                throw new IllegalArgumentException("合单校验不通过（D-50 降级口径）：组内运单收件区县不一致");
            }
        }
    }

    /**
     * 是否放宽调度状态限制（{@code waybill.merge.allow.status}=all 时允许非待调度运单合拆）。
     * 默认 pending：维持「已调度不可拆合」红线（《82》§PRD-6.1 验收）。
     */
    private boolean allowAnySchedulingStatus() {
        return ALLOW_STATUS_ALL.equalsIgnoreCase(cfg(CFG_MERGE_ALLOW_STATUS, DEFAULT_ALLOW_STATUS));
    }

    private String cfg(String key, String defaultValue) {
        if (dynamicConfigService == null) {
            return defaultValue;
        }
        try {
            String value = dynamicConfigService.get(key, defaultValue);
            return StringUtils.isBlank(value) ? defaultValue : value.trim();
        } catch (Exception e) {
            log.warn("[运单拆合] 读取配置 {} 失败，回落默认值 {}: {}", key, defaultValue, e.getMessage());
            return defaultValue;
        }
    }

    private int cfgInt(String key, int defaultValue) {
        try {
            return Integer.parseInt(cfg(key, String.valueOf(defaultValue)));
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    private boolean cfgBool(String key, boolean defaultValue) {
        String value = cfg(key, String.valueOf(defaultValue));
        return "true".equalsIgnoreCase(value) || "1".equals(value);
    }

    private Long parseLong(String value) {
        if (StringUtils.isBlank(value)) {
            return null;
        }
        try {
            return Long.valueOf(value);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * 拆合留痕（失败不阻断业务——留痕表写入异常仅告警，保持与主流程解耦）
     */
    private void logOp(int opType, Long mainId, Long memberOrderId, Long oldParentId,
                       String operatorName, String remark) {
        try {
            TransportSplitMergeLog logEntity = new TransportSplitMergeLog();
            logEntity.setOpType(opType);
            logEntity.setMainOrderId(mainId);
            logEntity.setMemberOrderId(memberOrderId);
            logEntity.setOldParentId(oldParentId);
            logEntity.setRemark(StringUtils.defaultIfBlank(remark, D50_REMARK));
            logEntity.setOperatorName(StringUtils.defaultIfBlank(operatorName, "系统"));
            logEntity.setCreateTime(LocalDateTime.now());
            save(logEntity);
        } catch (Exception e) {
            log.error("[运单拆合] 留痕写入失败（不阻断业务）: main={}, member={}", mainId, memberOrderId, e);
        }
    }
}

/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/logistics
 * 描述：EMS 快递管理服务实现（收件批量建单 / 分拣路由 / 发运交接）
 */
package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.itxinfei.logistics.DTO.EmsBatchIntakeDTO;
import com.itxinfei.logistics.DTO.EmsRuleDTO;
import com.itxinfei.logistics.DTO.OrderCargoDto;
import com.itxinfei.logistics.DTO.OrderDTO;
import com.itxinfei.logistics.DTO.TaskPickupDispatchDTO;
import com.itxinfei.logistics.common.exception.BizException;
import com.itxinfei.logistics.converter.OrderCargoConverter;
import com.itxinfei.logistics.converter.OrderConverter;
import com.itxinfei.logistics.entity.EmsHandoverRecord;
import com.itxinfei.logistics.entity.EmsIntakeRecord;
import com.itxinfei.logistics.entity.EmsSortResult;
import com.itxinfei.logistics.entity.EmsSortRule;
import com.itxinfei.logistics.enums.pickuptask.PickupDispatchTaskType;
import com.itxinfei.logistics.feign.PickupDispatchTaskFeign;
import com.itxinfei.logistics.mapper.EmsHandoverRecordMapper;
import com.itxinfei.logistics.mapper.EmsIntakeRecordMapper;
import com.itxinfei.logistics.mapper.EmsSortResultMapper;
import com.itxinfei.logistics.mapper.EmsSortRuleMapper;
import com.itxinfei.logistics.service.IEmsService;
import com.itxinfei.logistics.service.IOrderCargoService;
import com.itxinfei.logistics.service.IOrderService;
import com.itxinfei.logistics.common.utils.PageQuery;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.concurrent.ThreadLocalRandom;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * EMS 快递管理域服务实现（EMS-01~03）。
 *
 * <p>口径要点：收件登记逐单调用既有订单链路（calculateAmount → toEntity → saveOrder → 货物明细），
 * 运单号 = 订单号（雪花 ID 字符串），收件清单与运单一一对应；建单失败的行不入清单并记日志；
 * 分拣按启用规则（目的地前缀 startsWith、priority 小者先）命中线路装车清单，重跑幂等覆盖；
 * 发运交接按线路汇总已分拣未交接运单，落交接单并回写交接状态（派件流转复用 DIS，不在本域新建状态机）。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EmsServiceImpl implements IEmsService {

    private final EmsIntakeRecordMapper intakeMapper;
    private final EmsSortRuleMapper ruleMapper;
    private final EmsSortResultMapper resultMapper;
    private final EmsHandoverRecordMapper handoverMapper;
    private final IOrderService orderService;
    private final IOrderCargoService orderCargoService;
    private final OrderConverter orderConverter;
    private final OrderCargoConverter orderCargoConverter;
    private final PickupDispatchTaskFeign pickupDispatchTaskFeign;

    /** ---------- EMS-01 批量收件登记 ---------- */

    @Override
    @Transactional(rollbackFor = Exception.class)
    public List<EmsIntakeRecord> batchIntake(EmsBatchIntakeDTO dto) {
        if (dto == null || dto.getItems() == null || dto.getItems().isEmpty()) {
            throw BizException.validFail("收件明细不能为空");
        }
        int orderType = dto.getOrderType() == null ? 1 : dto.getOrderType();
        int pickupType = dto.getPickupType() == null ? 2 : dto.getPickupType();
        List<EmsIntakeRecord> records = new ArrayList<>(dto.getItems().size());
        for (EmsBatchIntakeDTO.Item item : dto.getItems()) {
            records.add(intakeOne(dto, item, orderType, pickupType));
        }
        log.info("[EMS收件] 批量登记完成: 入={}, 成功={}, stationId={}",
            dto.getItems().size(), records.size(), dto.getStationId());
        return records;
    }

    /** 单件收件：建运单（订单）+ 货物明细 + 收件清单留痕 */
    private EmsIntakeRecord intakeOne(EmsBatchIntakeDTO dto, EmsBatchIntakeDTO.Item item,
                                      int orderType, int pickupType) {
        // 1. 组装订单入参并走既有链路（Drools 试算 → 落库）
        OrderDTO orderDTO = new OrderDTO();
        orderDTO.setOrderType(orderType);
        orderDTO.setPickupType(pickupType);
        orderDTO.setSenderName(item.getSenderName());
        orderDTO.setSenderPhone(item.getSenderPhone());
        orderDTO.setSenderAddress(item.getSenderAddress());
        orderDTO.setReceiverName(item.getReceiverName());
        orderDTO.setReceiverPhone(item.getReceiverPhone());
        orderDTO.setReceiverAddress(item.getReceiverAddress());
        OrderCargoDto cargoDto = new OrderCargoDto();
        cargoDto.setName(StringUtils.hasText(item.getCargoName()) ? item.getCargoName() : "快递包裹");
        cargoDto.setQuantity(item.getPieceCount() == null ? 1 : item.getPieceCount());
        cargoDto.setWeight(item.getGrossWeight());
        orderDTO.setOrderCargoDto(cargoDto);
        Map<String, Object> calc = orderService.calculateAmount(orderDTO);
        if (calc == null || calc.get("orderDto") == null || !calc.containsKey("amount")) {
            log.warn("[EMS收件] 建单失败（运费试算异常），该单不入清单: receiver={}, addr={}",
                item.getReceiverName(), item.getReceiverAddress());
            return null;
        }
        orderDTO = (OrderDTO) calc.get("orderDto");
        if ("sender error msg".equals(orderDTO.getSenderAddress())
                || "receiver error msg".equals(orderDTO.getReceiverAddress())) {
            log.warn("[EMS收件] 地址校验失败，订单未入库: receiver={}, addr={}",
                item.getReceiverName(), item.getReceiverAddress());
            return null;
        }
        // 2. 订单入库（复用既有状态机：建单即进入 1 待取件或网点自寄路径）
        orderDTO.setEstimatedArrivalTime(LocalDateTime.now().plus(2, ChronoUnit.DAYS));
        com.itxinfei.logistics.entity.Order savedOrder = orderService.saveOrder(orderConverter.toEntity(orderDTO));
        Long savedOrderId = savedOrder == null ? null : savedOrder.getId();

        // 3. 货物明细（缺失总重量按 重量×数量 兜底，与既有链路同口径）
        OrderCargoDto finalDto = orderDTO.getOrderCargoDto();
        if (finalDto != null) {
            com.itxinfei.logistics.entity.OrderCargo cargo = orderCargoConverter.toEntity(finalDto);
            cargo.setId(null);
            cargo.setOrderId(savedOrderId);
            cargo.setTransportOrderId(null);
            if (cargo.getTotalWeight() == null && cargo.getWeight() != null && cargo.getQuantity() != null) {
                cargo.setTotalWeight(cargo.getWeight().multiply(BigDecimal.valueOf(cargo.getQuantity())));
            }
            orderCargoService.saveSelective(cargo);
        }

        // 4. 收件清单留痕：运单号=订单号口径，一单一记录
        EmsIntakeRecord record = new EmsIntakeRecord();
        record.setWaybillNo(String.valueOf(savedOrderId));
        record.setOrderId(savedOrderId);
        record.setStationId(dto.getStationId());
        record.setCourierId(dto.getCourierId());
        record.setGrossWeight(item.getGrossWeight());
        record.setPieceCount(item.getPieceCount() == null ? 1 : item.getPieceCount());
        record.setReceiverName(item.getReceiverName());
        record.setReceiverPhone(item.getReceiverPhone());
        record.setDestinationText(item.getDestinationText());
        record.setSortStatus(0);
        record.setHandoverStatus(0);
        record.setCreateTime(LocalDateTime.now());
        record.setDeleted(0);
        intakeMapper.insert(record);
        return record;
    }

    @Override
    public Page<EmsIntakeRecord> intakePage(int page, int pageSize, String waybillNo, Integer sortStatus) {
        LambdaQueryWrapper<EmsIntakeRecord> wrapper = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(waybillNo)) {
            wrapper.eq(EmsIntakeRecord::getWaybillNo, waybillNo);
        }
        if (sortStatus != null) {
            wrapper.eq(EmsIntakeRecord::getSortStatus, sortStatus);
        }
        wrapper.orderByDesc(EmsIntakeRecord::getCreateTime);
        return intakeMapper.selectPage(new Page<>(PageQuery.normalizePage(page, pageSize), PageQuery.normalizeSize(page, pageSize)), wrapper);
    }

    /** ---------- EMS-02 分拣路由规则 ---------- */

    @Override
    public Page<EmsSortRule> rulePage(int page, int pageSize, String ruleName, Integer status) {
        LambdaQueryWrapper<EmsSortRule> wrapper = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(ruleName)) {
            wrapper.like(EmsSortRule::getRuleName, ruleName);
        }
        if (status != null) {
            wrapper.eq(EmsSortRule::getStatus, status);
        }
        wrapper.orderByAsc(EmsSortRule::getPriority).orderByDesc(EmsSortRule::getUpdateTime);
        return ruleMapper.selectPage(new Page<>(PageQuery.normalizePage(page, pageSize), PageQuery.normalizeSize(page, pageSize)), wrapper);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public EmsSortRule saveRule(EmsRuleDTO dto) {
        if (!StringUtils.hasText(dto.getRuleName()) || !StringUtils.hasText(dto.getDestinationPrefix())
                || dto.getLineId() == null) {
            throw BizException.validFail("规则名称/目的地前缀/命中线路不能为空");
        }
        EmsSortRule rule = new EmsSortRule();
        if (dto.getId() != null) {
            rule = ruleMapper.selectById(dto.getId());
            if (rule == null) {
                throw BizException.validFail("路由规则不存在");
            }
        }
        rule.setRuleName(dto.getRuleName());
        rule.setDestinationPrefix(dto.getDestinationPrefix());
        rule.setLineId(dto.getLineId());
        rule.setTimeLevel(dto.getTimeLevel() == null ? 1 : dto.getTimeLevel());
        rule.setPriority(dto.getPriority() == null ? 100 : dto.getPriority());
        rule.setStatus(dto.getStatus() == null ? 1 : dto.getStatus());
        rule.setRemark(dto.getRemark());
        rule.setUpdateTime(LocalDateTime.now());
        if (dto.getId() == null) {
            rule.setCreateTime(LocalDateTime.now());
            rule.setDeleted(0);
            ruleMapper.insert(rule);
        } else {
            ruleMapper.updateById(rule);
        }
        return rule;
    }

    @Override
    public boolean toggleRuleStatus(Long id, Integer status) {
        LambdaUpdateWrapper<EmsSortRule> wrapper = new LambdaUpdateWrapper<>();
        wrapper.eq(EmsSortRule::getId, id).set(EmsSortRule::getStatus, status)
            .set(EmsSortRule::getUpdateTime, LocalDateTime.now());
        return ruleMapper.update(null, wrapper) > 0;
    }

    /** ---------- EMS-02 分拣执行 ---------- */

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int sortAll() {
        // 1. 启用的路由规则：priority 小者先，destinationPrefix 长者优先（先匹配更具体的）
        List<EmsSortRule> rules = ruleMapper.selectList(new LambdaQueryWrapper<EmsSortRule>()
            .eq(EmsSortRule::getStatus, 1)
            .orderByAsc(EmsSortRule::getPriority));
        if (rules.isEmpty()) {
            log.warn("[EMS分拣] 无启用路由规则，未生成任何装车清单");
            return 0;
        }
        // 目的地前缀长度降序：更具体的前缀优先命中
        rules.sort(Comparator.comparingInt((EmsSortRule r) -> r.getDestinationPrefix().length()).reversed()
            .thenComparing(EmsSortRule::getPriority));

        // 2. 待分拣收件清单
        List<EmsIntakeRecord> pending = intakeMapper.selectList(new LambdaQueryWrapper<EmsIntakeRecord>()
            .eq(EmsIntakeRecord::getSortStatus, 0)
            .orderByAsc(EmsIntakeRecord::getCreateTime));
        if (pending.isEmpty()) {
            return 0;
        }

        // 3. 批量预取（R-oms-arch-003）：替代逐单 count/selectOne/update 造成的 N+1
        // 各线路已有装车基数一次 GROUP BY 取回；本批已分配数在内存累加，load_no = 基数 + 批次内序号
        Map<Long, Integer> lineBaseCounts = countByLines();
        Map<String, EmsSortResult> existingByWaybill = selectExistingByWaybills(pending);
        Map<Long, Integer> lineRunning = new HashMap<>();
        List<Long> sortedIntakeIds = new ArrayList<>(pending.size());

        // 4. 规则匹配：目的地文本 → 首条命中规则（前缀 startsWith 匹配）
        int sorted = 0;
        for (EmsIntakeRecord intake : pending) {
            EmsSortRule hit = null;
            String dest = intake.getDestinationText() == null ? "" : intake.getDestinationText();
            for (EmsSortRule rule : rules) {
                if (dest.startsWith(rule.getDestinationPrefix())) {
                    hit = rule;
                    break;
                }
            }
            if (hit == null) {
                // 无命中规则：保持待分拣，不阻断主流程（规则未覆盖的目的地可由人工补规则后重跑）
                log.info("[EMS分拣] 运单无命中规则，保持待分拣: waybillNo={}, dest={}",
                    intake.getWaybillNo(), dest);
                continue;
            }
            // 装车序号：同线路内按规则优先级递增（同线路多规则时按命中规则 priority）
            int offset = lineRunning.merge(hit.getLineId(), 1, Integer::sum);
            int loadNo = lineBaseCounts.getOrDefault(hit.getLineId(), 0) + offset;
            upsertSortResult(intake, hit, loadNo, existingByWaybill);
            sortedIntakeIds.add(intake.getId());
            sorted++;
        }
        // 5. 回写分拣状态：一次 IN 批量 update（分批防 SQL 过长），语义与逐单回写一致（同一事务）
        writeBackSortStatus(sortedIntakeIds);
        log.info("[EMS分拣] 分拣完成: 待分拣={}, 已分拣={}, 规则数={}",
            pending.size(), sorted, rules.size());
        return sorted;
    }

    /** 各线路已有装车基数（R-oms-arch-003）：一次 GROUP BY 取回，等价于原逐单 selectCount 的合计 */
    private Map<Long, Integer> countByLines() {
        Map<Long, Integer> counts = new HashMap<>();
        for (Map<String, Object> row : resultMapper.countGroupByLine()) {
            Object lineId = row.get("line_id");
            Object total = row.get("total");
            if (lineId instanceof Number id && total instanceof Number cnt) {
                counts.put(id.longValue(), cnt.intValue());
            }
        }
        return counts;
    }

    /** 批量预查本批运单的既有装车结果（R-oms-arch-003）：一次 IN，替代逐单 selectOne LIMIT 1；同运单多行取首条 */
    private Map<String, EmsSortResult> selectExistingByWaybills(List<EmsIntakeRecord> pending) {
        List<String> waybillNos = pending.stream()
            .map(EmsIntakeRecord::getWaybillNo)
            .filter(no -> no != null && !no.isBlank())
            .distinct().toList();
        Map<String, EmsSortResult> existing = new HashMap<>();
        if (waybillNos.isEmpty()) {
            return existing;
        }
        for (EmsSortResult result : resultMapper.selectList(new LambdaQueryWrapper<EmsSortResult>()
                .in(EmsSortResult::getWaybillNo, waybillNos))) {
            existing.putIfAbsent(result.getWaybillNo(), result);
        }
        return existing;
    }

    /** 幂等写入装车清单：同运单重跑覆盖（uk_waybill），未命中行的旧记录保留 */
    private void upsertSortResult(EmsIntakeRecord intake, EmsSortRule rule, int loadNo,
                                   Map<String, EmsSortResult> existingByWaybill) {
        EmsSortResult existing = existingByWaybill.get(intake.getWaybillNo());
        EmsSortResult result = existing != null ? existing : new EmsSortResult();
        result.setWaybillNo(intake.getWaybillNo());
        result.setOrderId(intake.getOrderId());
        result.setRuleId(rule.getId());
        result.setLineId(rule.getLineId());
        result.setLoadNo(loadNo);
        result.setSortTime(LocalDateTime.now());
        result.setDeleted(0);
        if (existing == null) {
            result.setCreateTime(LocalDateTime.now());
            try {
                resultMapper.insert(result);
            } catch (DuplicateKeyException e) {
                // 同运单并发分拣撞 uk_waybill：回读既有行按幂等更新，不整批中断
                EmsSortResult concurrent = resultMapper.selectOne(new LambdaQueryWrapper<EmsSortResult>()
                    .eq(EmsSortResult::getWaybillNo, intake.getWaybillNo()).last("LIMIT 1"));
                if (concurrent != null) {
                    result.setId(concurrent.getId());
                    resultMapper.updateById(result);
                }
            }
        } else {
            resultMapper.updateById(result);
        }
    }

    /** 批量回写分拣状态（R-oms-arch-003）：一次 IN update，每批 500 条防 SQL 过长 */
    private void writeBackSortStatus(List<Long> intakeIds) {
        if (intakeIds.isEmpty()) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        for (int i = 0; i < intakeIds.size(); i += 500) {
            List<Long> batch = intakeIds.subList(i, Math.min(i + 500, intakeIds.size()));
            LambdaUpdateWrapper<EmsIntakeRecord> wrapper = new LambdaUpdateWrapper<>();
            wrapper.in(EmsIntakeRecord::getId, batch)
                .set(EmsIntakeRecord::getSortStatus, 1)
                .set(EmsIntakeRecord::getUpdateTime, now);
            intakeMapper.update(null, wrapper);
        }
    }

    @Override
    public Page<EmsSortResult> sortResultPage(int page, int pageSize, Long lineId) {
        LambdaQueryWrapper<EmsSortResult> wrapper = new LambdaQueryWrapper<>();
        if (lineId != null) {
            wrapper.eq(EmsSortResult::getLineId, lineId);
        }
        wrapper.orderByAsc(EmsSortResult::getLineId).orderByAsc(EmsSortResult::getLoadNo);
        return resultMapper.selectPage(new Page<>(PageQuery.normalizePage(page, pageSize), PageQuery.normalizeSize(page, pageSize)), wrapper);
    }

    /** ---------- EMS-03 发运交接 ---------- */

    @Override
    @Transactional(rollbackFor = Exception.class)
    public EmsHandoverRecord handover(Long lineId, Long fromStationId, Long toStationId,
                                      Long handoverBy, String remark) {
        if (lineId == null || fromStationId == null || toStationId == null) {
            throw BizException.validFail("线路与交出/接收网点不能为空");
        }
        // 交接对象：本线路分拣完成且未交接的运单
        List<EmsSortResult> loads = resultMapper.selectList(new LambdaQueryWrapper<EmsSortResult>()
            .eq(EmsSortResult::getLineId, lineId)
            .orderByAsc(EmsSortResult::getLoadNo));
        if (loads.isEmpty()) {
            throw BizException.validFail("该线路无装车清单，请先执行分拣");
        }
        List<String> waybillNos = loads.stream().map(EmsSortResult::getWaybillNo).toList();
        // 汇总总重并收集收件记录（交接后按 orderId 生成派件任务）
        BigDecimal totalWeight = BigDecimal.ZERO;
        List<EmsIntakeRecord> intakes = new ArrayList<>(waybillNos.size());
        for (String waybillNo : waybillNos) {
            EmsIntakeRecord intake = intakeMapper.selectOne(new LambdaQueryWrapper<EmsIntakeRecord>()
                .eq(EmsIntakeRecord::getWaybillNo, waybillNo).last("LIMIT 1"));
            if (intake != null) {
                intakes.add(intake);
                if (intake.getGrossWeight() != null) {
                    totalWeight = totalWeight.add(intake.getGrossWeight());
                }
            }
        }
        // 交接单留痕（同线路重复交接生成新单，历史单不可覆盖）
        EmsHandoverRecord handover = new EmsHandoverRecord();
        handover.setHandoverNo(nextHandoverNo(waybillNos.size()));
        handover.setLineId(lineId);
        handover.setWaybillCount(waybillNos.size());
        handover.setTotalWeight(totalWeight);
        handover.setFromStationId(fromStationId);
        handover.setToStationId(toStationId);
        handover.setHandoverBy(handoverBy);
        handover.setHandoverTime(LocalDateTime.now());
        handover.setRemark(remark);
        handover.setCreateTime(LocalDateTime.now());
        handover.setDeleted(0);
        // uk_handover_no：同毫秒同单量并发会撞号，换随机段重试，保证交接不丢
        for (int attempt = 1; ; attempt++) {
            try {
                handoverMapper.insert(handover);
                break;
            } catch (DuplicateKeyException e) {
                if (attempt >= 3) {
                    log.info("[EMS交接] 单号连续撞键: lineId={}, no={}", lineId, handover.getHandoverNo());
                    throw BizException.validFail("交接单号冲突，请重试");
                }
                log.info("[EMS交接] 单号撞键换号重试: 第{}次, no={}", attempt, handover.getHandoverNo());
                handover.setHandoverNo(nextHandoverNo(waybillNos.size()));
            }
        }
        // 回写交接状态
        LambdaUpdateWrapper<EmsIntakeRecord> wrapper = new LambdaUpdateWrapper<>();
        wrapper.in(EmsIntakeRecord::getWaybillNo, waybillNos)
            .set(EmsIntakeRecord::getHandoverStatus, 1)
            .set(EmsIntakeRecord::getUpdateTime, LocalDateTime.now());
        intakeMapper.update(null, wrapper);
        // EMS-03：交接后为每张运单生成 DISPATCH 派件任务（幂等查重，单条失败不阻断交接）
        int dispatchTaskCreated = createDispatchTasks(intakes, toStationId);
        handover.setDispatchTaskCreated(dispatchTaskCreated);
        log.info("[EMS交接] 发运交接完成: handoverNo={}, lineId={}, waybills={}, weight={}, dispatchTaskCreated={}",
            handover.getHandoverNo(), lineId, waybillNos.size(), totalWeight, dispatchTaskCreated);
        return handover;
    }

    /** 为已交接运单生成派件任务：同订单同类型已存在则跳过；work 不可用/单条异常只记日志不阻断交接 */
    private int createDispatchTasks(List<EmsIntakeRecord> intakes, Long toStationId) {
        int created = 0;
        for (EmsIntakeRecord intake : intakes) {
            if (intake.getOrderId() == null) {
                continue;
            }
            try {
                TaskPickupDispatchDTO existing = pickupDispatchTaskFeign.findByOrderId(
                    intake.getOrderId(), PickupDispatchTaskType.DISPATCH.getCode());
                if (existing != null) {
                    continue;
                }
                TaskPickupDispatchDTO task = new TaskPickupDispatchDTO();
                task.setOrderId(intake.getOrderId());
                task.setTaskType(PickupDispatchTaskType.DISPATCH.getCode());
                task.setOrgId(toStationId);
                task.setReceiverName(intake.getReceiverName());
                TaskPickupDispatchDTO saved = pickupDispatchTaskFeign.save(task);
                if (saved != null) {
                    created++;
                }
            } catch (Exception e) {
                log.warn("[EMS交接] 生成派件任务失败（不阻断交接）: orderId={}, err={}",
                    intake.getOrderId(), e.getMessage());
            }
        }
        return created;
    }

    @Override
    public Page<EmsHandoverRecord> handoverPage(int page, int pageSize, Long lineId) {
        LambdaQueryWrapper<EmsHandoverRecord> wrapper = new LambdaQueryWrapper<>();
        if (lineId != null) {
            wrapper.eq(EmsHandoverRecord::getLineId, lineId);
        }
        wrapper.orderByDesc(EmsHandoverRecord::getHandoverTime).orderByDesc(EmsHandoverRecord::getId);
        return handoverMapper.selectPage(new Page<>(PageQuery.normalizePage(page, pageSize), PageQuery.normalizeSize(page, pageSize)), wrapper);
    }

    /** 交接单号：HW + 毫秒 + 4 位单量 + 4 位随机，规避同毫秒同单量并发撞 uk_handover_no */
    private String nextHandoverNo(int waybillCount) {
        return "HW" + System.currentTimeMillis()
            + String.format("%04d", waybillCount)
            + String.format("%04d", ThreadLocalRandom.current().nextInt(10000));
    }
}

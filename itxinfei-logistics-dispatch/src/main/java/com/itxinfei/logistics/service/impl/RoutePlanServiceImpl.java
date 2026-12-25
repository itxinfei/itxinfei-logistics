package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.itxinfei.logistics.DTO.OrderCargoDto;
import com.itxinfei.logistics.DTO.OrderDTO;
import com.itxinfei.logistics.DTO.RoutePlanDetailDTO;
import com.itxinfei.logistics.DTO.RoutePlanGenerateDTO;
import com.itxinfei.logistics.DTO.transportline.TransportLineDto;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.entity.RoutePlanEntity;
import com.itxinfei.logistics.entity.RoutePlanOrderEntity;
import com.itxinfei.logistics.enums.OrderStatus;
import com.itxinfei.logistics.feign.OrderFeign;
import com.itxinfei.logistics.feign.transportline.TransportLineFeign;
import com.itxinfei.logistics.mapper.RoutePlanMapper;
import com.itxinfei.logistics.service.IRoutePlanOrderService;
import com.itxinfei.logistics.service.IRoutePlanService;
import com.itxinfei.logistics.utils.IdConvert;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

/**
 * 人工排线 / 波次服务实现（FEAT-006）
 *
 * <p>排序口径（调度约定，写死在代码里、可对账）：
 * <ol>
 *   <li>时效优先：承诺到达时间早的先送（estimatedArrivalTime 升序，空值排最后）；</li>
 *   <li>大件优先：重量大的先装（重货在下、后卸，totalWeight 降序；重量相同看体积降序）；</li>
 *   <li>稳定兜底：订单id 升序，保证同一批数据每次排线结果一致。</li>
 * </ol>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RoutePlanServiceImpl extends ServiceImpl<RoutePlanMapper, RoutePlanEntity> implements IRoutePlanService {

    private static final DateTimeFormatter PLAN_NO_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    private final IRoutePlanOrderService routePlanOrderService;
    private final OrderFeign orderFeign;
    private final TransportLineFeign transportLineFeign;

    /**
     * 编程式短事务（与 oms PayServiceImpl / file-server AttachmentService 同口径）：
     * 排线的「OMS 查单 + base 查线路」远程调用留在事务外，只把方案+明细落库纳入短事务（R-oms-arch-001 同源整改）。
     */
    @org.springframework.beans.factory.annotation.Autowired
    private org.springframework.transaction.PlatformTransactionManager transactionManager;

    private org.springframework.transaction.support.TransactionTemplate txTemplate() {
        return new org.springframework.transaction.support.TransactionTemplate(transactionManager);
    }

    /** 落库段：方案 + 明细同一事务，任一步失败整体回滚 */
    private void persistPlan(RoutePlanEntity plan, List<OrderDTO> orders) {
        txTemplate().executeWithoutResult(status -> {
            this.save(plan);
            List<RoutePlanOrderEntity> items = new ArrayList<>(orders.size());
            int seq = 1;
            for (OrderDTO order : orders) {
                RoutePlanOrderEntity item = new RoutePlanOrderEntity();
                item.setPlanId(plan.getId());
                item.setSeq(seq++);
                item.setOrderId(IdConvert.toLong(order.getId()));
                item.setOrderNo(order.getId());
                item.setReceiverName(order.getReceiverName());
                item.setReceiverAddress(order.getReceiverAddress());
                item.setCreateTime(new Date());
                items.add(item);
            }
            routePlanOrderService.saveBatch(items);
        });
    }

    /**
     * 单次排线订单条数上限（P1）：原实现按前端传入的订单列表整批 findByIds + saveBatch，
     * 无上限时一次误操作可拖垮 Feign 与数据库（长事务、大 SQL）。超出直接拒绝并提示分批。
     */
    @org.springframework.beans.factory.annotation.Value("${route.plan.max-order-count:500}")
    private int maxOrderCount;

    @Override
    public RoutePlanDetailDTO generate(RoutePlanGenerateDTO dto) {
        if (dto == null || CollectionUtils.isEmpty(dto.getOrderIds())) {
            throw new XfException("请先选择待排线订单");
        }
        List<String> orderIds = dto.getOrderIds().stream()
                .filter(StringUtils::hasText).map(String::trim).distinct()
                .collect(Collectors.toList());
        if (orderIds.isEmpty()) {
            throw new XfException("请先选择待排线订单");
        }
        if (orderIds.size() > maxOrderCount) {
            throw new XfException("单次排线最多 " + maxOrderCount + " 单，当前 " + orderIds.size()
                    + " 单，请分批提交（可在 route.plan.max-order-count 调整上限）");
        }

        List<OrderDTO> orders = orderFeign.findByIds(orderIds);
        if (CollectionUtils.isEmpty(orders)) {
            throw new XfException("订单不存在或已变更状态");
        }
        // 只允许对「网点入库(4)」的待调度订单排线：与调度看板一键派单同口径，
        // 避免把运输中/已签收的单据排进新波次
        List<String> notPending = orders.stream()
                .filter(o -> !OrderStatus.OUTLETS_WAREHOUSE.getCode().equals(o.getStatus()))
                .map(OrderDTO::getId)
                .collect(Collectors.toList());
        if (!notPending.isEmpty()) {
            throw new XfException("订单" + notPending + "不是待调度状态（网点入库），不能排线");
        }
        String startOrgId = orders.get(0).getCurrentAgencyId();
        if (!StringUtils.hasText(startOrgId)) {
            throw new XfException("订单缺少当前入库网点，无法确定排线起点");
        }

        TransportLineDto line = matchLine(dto.getLineId(), startOrgId);
        if (line == null) {
            throw new XfException("起始网点没有可用线路，请先在「运输线路」维护");
        }

        sortOrders(orders);

        RoutePlanEntity plan = new RoutePlanEntity();
        plan.setPlanNo(generatePlanNo());
        plan.setLineId(IdConvert.toLong(line.getId()));
        plan.setStartOrgId(IdConvert.toLong(startOrgId));
        plan.setEndOrgId(IdConvert.toLong(line.getEndAgencyId()));
        plan.setStatus(RoutePlanEntity.STATUS_DRAFT);
        plan.setOrderCount(orders.size());
        plan.setTotalDistance(line.getDistance());
        plan.setRemark(dto.getRemark());
        plan.setCreateTime(new Date());
        plan.setUpdateTime(new Date());
        try {
            persistPlan(plan, orders);
        } catch (DuplicateKeyException e) {
            // plan_no 秒级+4位随机理论足够；真撞号就换一个重试一次，不把脏数据抛给调度
            log.warn("[排线] 编号撞号，重试生成: {}", plan.getPlanNo());
            plan.setId(null);
            plan.setPlanNo(generatePlanNo());
            persistPlan(plan, orders);
        }
        log.info("[排线] 生成排线[{}] 线路={} 订单数={} 预计里程={}",
                plan.getPlanNo(), line.getName(), plan.getOrderCount(), plan.getTotalDistance());
        return detail(plan.getId());
    }

    @Override
    public RoutePlanDetailDTO detail(Long id) {
        RoutePlanEntity plan = this.getById(id);
        if (plan == null) {
            throw new XfException("排线不存在或已删除");
        }
        List<RoutePlanOrderEntity> orders = routePlanOrderService.list(
                new LambdaQueryWrapper<RoutePlanOrderEntity>()
                        .eq(RoutePlanOrderEntity::getPlanId, id)
                        .orderByAsc(RoutePlanOrderEntity::getSeq));
        RoutePlanDetailDTO result = new RoutePlanDetailDTO();
        result.setPlan(plan);
        result.setOrders(orders);
        return result;
    }

    @Override
    public Page<RoutePlanEntity> page(Page<RoutePlanEntity> page, Integer status, Long lineId) {
        return this.page(page, new LambdaQueryWrapper<RoutePlanEntity>()
                .eq(status != null, RoutePlanEntity::getStatus, status)
                .eq(lineId != null, RoutePlanEntity::getLineId, lineId)
                .orderByDesc(RoutePlanEntity::getCreateTime));
    }

    @Override
    public void cancel(Long id, String reason) {
        RoutePlanEntity plan = this.getById(id);
        if (plan == null) {
            throw new XfException("排线不存在或已删除");
        }
        if (RoutePlanEntity.STATUS_CANCELLED == plan.getStatus()) {
            throw new XfException("该排线已取消，请勿重复操作");
        }
        if (RoutePlanEntity.STATUS_ASSIGNED == plan.getStatus()) {
            throw new XfException("排线已指派，请使用「整批撤回」而不是直接取消");
        }
        // 条件更新（CAS）：仅当状态仍未变成已取消/已指派时才落地，避免与指派/撤回并发时把终态改掉（R-dispatch-006）。
        // 范式与本类 markAssigned/markWithdrawn 一致。
        LambdaUpdateWrapper<RoutePlanEntity> update = new LambdaUpdateWrapper<>();
        update.eq(RoutePlanEntity::getId, id)
                .ne(RoutePlanEntity::getStatus, RoutePlanEntity.STATUS_CANCELLED)
                .ne(RoutePlanEntity::getStatus, RoutePlanEntity.STATUS_ASSIGNED)
                .set(RoutePlanEntity::getStatus, RoutePlanEntity.STATUS_CANCELLED)
                .set(RoutePlanEntity::getRemark, reason)
                .set(RoutePlanEntity::getUpdateTime, new Date());
        if (!this.update(update)) {
            throw new XfException("排线状态已变化，请刷新后重试");
        }
        log.info("[排线] 排线[{}]已取消：{}", plan.getPlanNo(), reason);
    }

    @Override
    public void markAssigned(Long id, Long workPlanId, Long workTaskId, Long truckId) {
        RoutePlanEntity plan = this.getById(id);
        if (plan == null) {
            throw new XfException("排线不存在或已删除");
        }
        if (RoutePlanEntity.STATUS_ASSIGNED == plan.getStatus()) {
            throw new XfException("排线[" + plan.getPlanNo() + "]已指派，请勿重复指派");
        }
        if (RoutePlanEntity.STATUS_CANCELLED == plan.getStatus()) {
            throw new XfException("排线[" + plan.getPlanNo() + "]已取消，不能指派");
        }
        if (workPlanId == null || truckId == null) {
            throw new XfException("指派结果缺少配载方案或承运车辆，无法回填排线");
        }
        LambdaUpdateWrapper<RoutePlanEntity> update = new LambdaUpdateWrapper<>();
        update.eq(RoutePlanEntity::getId, id)
                .eq(RoutePlanEntity::getStatus, RoutePlanEntity.STATUS_DRAFT)
                .set(RoutePlanEntity::getStatus, RoutePlanEntity.STATUS_ASSIGNED)
                .set(RoutePlanEntity::getAssignTruckId, truckId)
                .set(RoutePlanEntity::getWorkPlanId, workPlanId)
                .set(workTaskId != null, RoutePlanEntity::getWorkTaskId, workTaskId)
                .set(RoutePlanEntity::getAssignTime, new Date())
                .set(RoutePlanEntity::getUpdateTime, new Date());
        if (!this.update(update)) {
            throw new XfException("排线状态已变化，请刷新后重试");
        }
        log.info("[排线] 排线[{}]整批指派完成: 车辆={}, 配载方案={}, 运输任务={}",
                plan.getPlanNo(), truckId, workPlanId, workTaskId);
    }

    @Override
    public void markWithdrawn(Long id, String reason) {
        RoutePlanEntity plan = this.getById(id);
        if (plan == null) {
            throw new XfException("排线不存在或已删除");
        }
        if (RoutePlanEntity.STATUS_ASSIGNED != plan.getStatus()) {
            throw new XfException("只有已指派的排线才能整批撤回，当前状态：" + plan.getStatus());
        }
        LambdaUpdateWrapper<RoutePlanEntity> update = new LambdaUpdateWrapper<>();
        update.eq(RoutePlanEntity::getId, id)
                .eq(RoutePlanEntity::getStatus, RoutePlanEntity.STATUS_ASSIGNED)
                .set(RoutePlanEntity::getStatus, RoutePlanEntity.STATUS_DRAFT)
                .set(RoutePlanEntity::getAssignTruckId, null)
                .set(RoutePlanEntity::getAssignTime, null)
                .set(RoutePlanEntity::getWorkPlanId, null)
                .set(RoutePlanEntity::getWorkTaskId, null)
                .set(RoutePlanEntity::getRemark, "整批撤回：" + (StringUtils.hasText(reason) ? reason.trim() : "调度撤回"))
                .set(RoutePlanEntity::getUpdateTime, new Date());
        if (!this.update(update)) {
            throw new XfException("排线状态已变化，请刷新后重试");
        }
        log.info("[排线] 排线[{}]已整批撤回：{}", plan.getPlanNo(), reason);
    }

    /**
     * 匹配线路：显式指定则按 id 取；否则取起始网点首条启用线路（与调度看板派单口径一致）。
     */
    private TransportLineDto matchLine(String lineId, String startOrgId) {
        if (StringUtils.hasText(lineId)) {
            TransportLineDto line = transportLineFeign.fineById(lineId.trim());
            if (line == null) {
                throw new XfException("指定线路不存在：" + lineId);
            }
            return line;
        }
        List<TransportLineDto> lines = transportLineFeign.findAll(null, null, null);
        if (CollectionUtils.isEmpty(lines)) {
            return null;
        }
        return lines.stream()
                .filter(line -> line != null && Objects.equals(startOrgId, line.getStartAgencyId()))
                .filter(line -> line.getStatus() == null || line.getStatus() == 1)
                .findFirst().orElse(null);
    }

    /**
     * 排序：时效优先 → 大件优先 → 订单id 升序（稳定、可对账）
     */
    private void sortOrders(List<OrderDTO> orders) {
        orders.sort((a, b) -> {
            int c = Comparator.nullsLast(LocalDateTime::compareTo)
                    .compare(a.getEstimatedArrivalTime(), b.getEstimatedArrivalTime());
            if (c != 0) {
                return c;
            }
            c = Double.compare(cargoWeight(b), cargoWeight(a));
            if (c != 0) {
                return c;
            }
            c = Double.compare(cargoVolume(b), cargoVolume(a));
            if (c != 0) {
                return c;
            }
            return Long.compare(nvlOrderId(a), nvlOrderId(b));
        });
    }

    private double cargoWeight(OrderDTO order) {
        OrderCargoDto cargo = order.getOrderCargoDto();
        if (cargo == null) {
            return 0D;
        }
        if (cargo.getTotalWeight() != null && cargo.getTotalWeight().signum() > 0) {
            return cargo.getTotalWeight().doubleValue();
        }
        return cargo.getWeight() == null ? 0D : Math.max(cargo.getWeight().doubleValue(), 0D);
    }

    private double cargoVolume(OrderDTO order) {
        OrderCargoDto cargo = order.getOrderCargoDto();
        if (cargo == null) {
            return 0D;
        }
        if (cargo.getTotalVolume() != null && cargo.getTotalVolume().signum() > 0) {
            return cargo.getTotalVolume().doubleValue();
        }
        return cargo.getVolume() == null ? 0D : Math.max(cargo.getVolume().doubleValue(), 0D);
    }

    private long nvlOrderId(OrderDTO order) {
        Long id = IdConvert.toLong(order.getId());
        return id == null ? Long.MAX_VALUE : id;
    }

    private String generatePlanNo() {
        return "RP" + LocalDateTime.now().format(PLAN_NO_TIME)
                + String.format("%04d", ThreadLocalRandom.current().nextInt(10000));
    }
}

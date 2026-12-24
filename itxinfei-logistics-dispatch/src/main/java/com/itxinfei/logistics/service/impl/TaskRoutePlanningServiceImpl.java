package com.itxinfei.logistics.service.impl;
import com.alibaba.fastjson2.JSON;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.itxinfei.logistics.DTO.*;
import com.itxinfei.logistics.DTO.transportline.TransportLineDto;
import com.itxinfei.logistics.entity.CacheLineDetailEntity;
import com.itxinfei.logistics.entity.CacheLineEntity;
import com.itxinfei.logistics.entity.CacheLineUseEntity;
import com.itxinfei.logistics.enums.OrderStatus;
import com.itxinfei.logistics.enums.ScheduleParams;
import com.itxinfei.logistics.feign.OrderFeign;
import com.itxinfei.logistics.feign.transportline.TransportLineFeign;
import com.itxinfei.logistics.service.ICacheLineDetailService;
import com.itxinfei.logistics.service.ICacheLineService;
import com.itxinfei.logistics.service.ICacheLineUseService;
import com.itxinfei.logistics.service.IScheduleExceptionOrderService;
import com.itxinfei.logistics.service.ITaskRoutePlanningService;
import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.utils.IdConvert;
import com.itxinfei.logistics.utils.RouteScoring;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * 路线规划service
 *
 * <p>性能审计（H5）改造：原 {@code findLine} 递归对每个节点调 {@code findDirectLine} + {@code findStartLine}，
 * 同一机构作为不同路径的中间节点被访问多次时查询完全重复；{@code execute} 对每个新订单分组独立调一次
 * {@code findLine}，单轮可达约 2000 次 Feign。且 {@code superiorStarts} 用 List 线性查找 O(n²)，
 * 递归无深度上限（线路成环会栈溢出）。</p>
 *
 * <p>改造要点：
 * 1. {@code findStartLine} / {@code findDirectLine} 结果分别用 {@code ConcurrentHashMap} 缓存
 *    （按 start / start|end 组合），同一起点/起终点只查一次 transportLineFeign；
 * 2. {@code superiorStarts} 改 {@code Set<String>}，递归时 {@code new HashSet<>(superiorStarts)} 传入，
 *    避免跨分支污染，查找 O(1)；
 * 3. {@code findLine} 递归加最大深度（默认 20），超过直接返回无解，防栈溢出/成环。
 * 保留现有"找最优线路"的语义不变。</p>
 */
@Slf4j
@Service
public class TaskRoutePlanningServiceImpl implements ITaskRoutePlanningService {
    @Autowired
    private TransportLineFeign transportLineFeign;
    @Autowired
    private ICacheLineService cacheLineService;
    @Autowired
    private ICacheLineDetailService cacheLineDetailService;
    @Autowired
    private ICacheLineUseService cacheLineUseService;
    @Autowired
    private IScheduleExceptionOrderService scheduleExceptionOrderService;
    @Autowired
    private OrderFeign orderFeign;

    /**
     * 起始线路缓存：key=租户|起点机构id，value=该起点发出的所有线路。
     * 同一 job 内只查一次 transportLineFeign.list；{@code execute()} 入口整体清空，缓存不跨 job 累积（R-dispatch-0019）。
     */
    private final Map<String, List<TransportLineDto>> startLineCache = new ConcurrentHashMap<>();

    /**
     * 直达线路缓存：key=租户|起点|终点，value=两机构间的直达线路。
     * 同上：job 内去重、job 间隔离。
     */
    private final Map<String, List<TransportLineDto>> directLineCache = new ConcurrentHashMap<>();

    /**
     * 缓存 key 统一带租户前缀（R-dispatch-0019）。
     *
     * <p>本类是单例 Bean，两个 Map 是实例字段：若只按 start|end 做 key，
     * 多租户并发跑 job 时会把 A 租户查到的线路结果直接喂给 B 租户（数据错配，非仅性能问题）。
     * key 里必须带当前线程的租户ID。</p>
     */
    private static String cacheKey(String... parts) {
        Long tenantId = TenantContextHolder.getTenantId();
        StringBuilder sb = new StringBuilder(32).append(tenantId == null ? "0" : tenantId);
        for (String part : parts) {
            sb.append('|').append(part);
        }
        return sb.toString();
    }

    /**
     * 线路 DFS 最大递归深度，超过视为成环/过深，直接返回无解，防止栈溢出。
     */
    private static final int MAX_LINE_DEPTH = 20;

    /**
     * 路线规划
     * @param orderClassifyGroupDTOS
     * @param orgId
     * @param jobId
     * @param logId
     * @param params
     * @return
     */
    public List<OrderLineSimpleDTO> execute(List<OrderClassifyGroupDTO> orderClassifyGroupDTOS, Long orgId, Long jobId, Long logId, String params) {
        // 缓存只在本次 job 内有效：入口清空，避免上一次 job 的结果（含别的租户）继续参与本次规划（R-dispatch-0019）
        startLineCache.clear();
        directLineCache.clear();
        List<OrderLineDTO> orderLineDTOS = new ArrayList<>();
        orderClassifyGroupDTOS.stream().filter(item -> "ERROR".equals(item.getKey())).forEach(item -> {
            // 无法调度订单：登记异常，供运营人员人工处理（幂等登记）
            List<String> errorOrderIds = item.getOrders();
            log.info("异常订单{}条", errorOrderIds.size());
            for (String errorOrderId : errorOrderIds) {
                try {
                    // D3：登记前先判订单是否已离开待调度池（已推进/已取消），
                    // 已离开说明异常已消除（人工补全机构后已被正常调度），把历史 PENDING 登记
                    // 收敛为已处理，避免重试任务每 10 分钟反复捞起该机构。
                    if (isOrderAlreadyLeftPendingPool(errorOrderId)) {
                        scheduleExceptionOrderService.markHandledByOrderId(
                            errorOrderId, "订单已离开待调度池，异常自动消除");
                        continue;
                    }
                    scheduleExceptionOrderService.registerExceptionOrder(
                        errorOrderId, orgId, "起始/目的机构信息缺失，无法完成线路规划");
                } catch (Exception e) {
                    log.error("[异常调度] 订单[{}]异常登记失败", errorOrderId, e);
                }
            }
        });
        // 新订单调度
        orderClassifyGroupDTOS.stream().filter(item -> (item.isNew() && !"ERROR".equals(item.getKey()))).forEach(item -> {
            log.info("开始计算线路 {} -> {}", item.getStartOrgId(), item.getEndOrgId());
            // 查找到所有相关线路 （存在无法通行的情况，）
            // findLine 递归内部全程走 itxinfei-logistics-base String 边界，仅在入口把 disp 内部 Long 机构转 String
            RoutePlanningDTO routePlanningDTO = findLine(0, IdConvert.toStr(orgId), IdConvert.toStr(item.getStartOrgId()), IdConvert.toStr(item.getEndOrgId()), new HashSet<>());
            log.info("RoutePlanningDTO:{}", JSON.toJSONString(routePlanningDTO));
            // 查找到的线路分析，拆分，聚合。
            AnalysisRoutePlanningDTO analysisRoutePlanningDTO = new AnalysisRoutePlanningDTO(routePlanningDTO, item.getStartOrgId(), item.getEndOrgId()).build();
            Map<CacheLineEntity, List<CacheLineDetailEntity>> map = analysisRoutePlanningDTO.get();
            log.info("CacheLine:{}", JSON.toJSONString(map));
            log.info("线路分析完成：{}", map);
            // 与数据库中的数据和并
            map = mergeLine(map);
            // 选举出当前默认线路的第一阶段线路
            CacheLineDetailEntity cacheLineDetailEntity = defaultLine(map, params);
            if (cacheLineDetailEntity == null) {
                log.warn("线路获取异常");
                return;
            }
            // 线路关联 订单信息
            relationOrder(cacheLineDetailEntity, item.getId());
            // 返回线路信息
            orderLineDTOS.add(new OrderLineDTO(cacheLineDetailEntity, item));
        });
        // 中转订单调度
        orderClassifyGroupDTOS.stream().filter(item -> (!item.isNew() && !"ERROR".equals(item.getKey()))).forEach(item -> {
            log.info("开始查找线路 {} -> {}", item.getStartOrgId(), item.getEndOrgId());
            Long id = item.getId();
            // 根据orderId 查到之前的线路
            CacheLineDetailEntity cacheLineDetailEntity = findBeforeLine(id, orgId);
            if (cacheLineDetailEntity == null) {
                // 【健壮性】历史线路缺失时跳过该订单分组，避免将 null 传入下游导致 NPE 中断整轮调度
                log.warn("中转订单分组[{}]无历史线路信息，跳过该分组，待人工处理", id);
                return;
            }
            // 返回线路信息
            orderLineDTOS.add(new OrderLineDTO(cacheLineDetailEntity, item));
        });

        // 构建模型
        List<OrderLineSimpleDTO> orderLineSimpleDTOS = buildOrderLineSimpleDTOS(orderLineDTOS);

        return orderLineSimpleDTOS;
    }

    /**
     * 判断订单是否已离开待调度池（D3）
     *
     * <p>ERROR 分组只可能来自待调度池（网点入库(4)）的订单；若订单当前已不是 4
     * （推进到后续状态或被取消），说明它已被处理，无需再作为异常单重试。
     * 查询失败或订单缺失时保守返回 false（不误收敛真实异常）。</p>
     *
     * @param orderId 订单ID（itxinfei-logistics-oms String 边界）
     * @return 已离开待调度池返回 true
     */
    private boolean isOrderAlreadyLeftPendingPool(String orderId) {
        OrderDTO orderDto = orderFeign.findById(orderId);
        if (orderDto == null || orderDto.getStatus() == null) {
            return false;
        }
        return !OrderStatus.OUTLETS_WAREHOUSE.getCode().equals(orderDto.getStatus());
    }

    /**
     * 构建精简订单分类模型
     * 根据不同线路的第一个中转点在此分配
     * 例：北京到上海  北京到深圳 两个种类订单，第一个中转点都会经过沿途的天津转运中心，那么这两个种类的订单就合成一类
     *
     * @param orderLineDTOS
     * @return
     */
    private List<OrderLineSimpleDTO> buildOrderLineSimpleDTOS(List<OrderLineDTO> orderLineDTOS) {
        Map<Long, List<OrderClassifyGroupDTO>> orderClassifyGroupDTOMap = new HashMap<>();
        Map<Long, CacheLineDetailEntity> cacheLineDetailEntityMap = new HashMap<>();
        orderLineDTOS.forEach(orderLineDTO -> {
            CacheLineDetailEntity cacheLineDetail = orderLineDTO.getCacheLineDetailEntity();
            OrderClassifyGroupDTO orderClassify = orderLineDTO.getOrderClassifyGroupDTO();

            List<OrderClassifyGroupDTO> orderClassifyGroup = new ArrayList<>();
            if (orderClassifyGroupDTOMap.containsKey(cacheLineDetail.getTransportLineId())) {
                orderClassifyGroupDTOMap.get(cacheLineDetail.getTransportLineId()).add(orderClassify);
            } else {
                orderClassifyGroup.add(orderClassify);
                orderClassifyGroupDTOMap.put(cacheLineDetail.getTransportLineId(), orderClassifyGroup);
            }
            cacheLineDetailEntityMap.put(cacheLineDetail.getTransportLineId(), cacheLineDetail);
        });

        List<OrderLineSimpleDTO> orderLineSimpleDTOS = new ArrayList<>();
        cacheLineDetailEntityMap.forEach((transportLineId, cacheLineDetail) -> {
            CacheLineDetailEntity copy = new CacheLineDetailEntity();
            copy.setStartOrgId(cacheLineDetail.getStartOrgId());
            copy.setEndOrgId(cacheLineDetail.getEndOrgId());
            copy.setTransportLineId(cacheLineDetail.getTransportLineId());
            copy.setSort(cacheLineDetail.getSort());
            orderLineSimpleDTOS.add(new OrderLineSimpleDTO(copy, orderClassifyGroupDTOMap.get(transportLineId)));
        });
        return orderLineSimpleDTOS;
    }

    /**
     * 中转订单 查询之前计算好的线路
     *
     * @param id
     * @param orgId
     * @return
     */
    private CacheLineDetailEntity findBeforeLine(Long id, Long orgId) {
        log.info("查找之前使用的线路，分组id：{},机构id：{}", id, orgId);
        LambdaQueryWrapper<CacheLineUseEntity> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(CacheLineUseEntity::getClassifyId, id);
        // 历史重跑可能已存在多行关系，getOne 命中多行会抛异常；显式 limit 1 保证读取容错（R-dispatch-005）
        wrapper.last("limit 1");
        CacheLineUseEntity cacheLineUseEntity = cacheLineUseService.getOne(wrapper);
        log.info("查询到分组使用的线路信息:{}", cacheLineUseEntity);
        // 【健壮性】历史线路使用记录可能不存在（如数据缺失/被清理），返回 null 交由调用方容错
        if (cacheLineUseEntity == null) {
            log.warn("中转订单分组[{}]未找到历史线路使用记录，跳过本次路线规划", id);
            return null;
        }
        Long cacheLineId = cacheLineUseEntity.getCacheLineId();
        LambdaQueryWrapper<CacheLineDetailEntity> detailWrapper = new LambdaQueryWrapper<>();
        detailWrapper.eq(CacheLineDetailEntity::getCacheLineId, cacheLineId);
        detailWrapper.eq(CacheLineDetailEntity::getStartOrgId, orgId);
        detailWrapper.last("limit 1");
        CacheLineDetailEntity cacheLineDetailEntity = cacheLineDetailService.getOne(detailWrapper);
        log.info("获取当前阶段路线信息:{}", cacheLineDetailEntity);
        return cacheLineDetailEntity;
    }

    /**
     * 关联线路与订单
     *
     * @param cacheLineDetailEntity
     * @param id
     */
    private void relationOrder(CacheLineDetailEntity cacheLineDetailEntity, Long id) {
        // 幂等：同一分组重复规划时不再追加关系行，否则存量多行会让 findBeforeLine#getOne 直接抛异常（R-dispatch-005）
        LambdaQueryWrapper<CacheLineUseEntity> existWrapper = new LambdaQueryWrapper<>();
        existWrapper.eq(CacheLineUseEntity::getClassifyId, id).last("limit 1");
        if (cacheLineUseService.getOne(existWrapper) != null) {
            log.info("分组[{}]已存在线路使用记录，跳过重复关联写入", id);
            return;
        }
        CacheLineUseEntity cacheLineUseEntity = new CacheLineUseEntity();
        cacheLineUseEntity.setCacheLineId(cacheLineDetailEntity.getCacheLineId());
        cacheLineUseEntity.setClassifyId(id);
        cacheLineUseService.save(cacheLineUseEntity);
    }

    /**
     * 根据定时任务参数选举默认线路
     *
     * @param map
     * @param params
     * @return
     */
    private CacheLineDetailEntity defaultLine(Map<CacheLineEntity, List<CacheLineDetailEntity>> map, String params) {
        if (map.size() == 0) {
            return null;
        }
        List<CacheLineEntity> routes = new ArrayList<>(map.keySet());
        if (routes.size() == 1) {
            return map.get(routes.get(0)).get(0);
        }
        // 单维度参数保留原行为（向后兼容）
        if (ScheduleParams.DISTANCE.getValue().equals(params)) {
            routes.sort(Comparator.comparing(CacheLineEntity::getDistance));
        } else if (ScheduleParams.COST.getValue().equals(params)) {
            routes.sort(Comparator.comparing(CacheLineEntity::getCost));
        } else if (ScheduleParams.ESTIMATEDTIME.getValue().equals(params)) {
            routes.sort(Comparator.comparing(CacheLineEntity::getEstimatedTime, Comparator.nullsLast(Integer::compareTo)));
        } else if (ScheduleParams.TRANSFER.getValue().equals(params)) {
            routes.sort(Comparator.comparing(CacheLineEntity::getTransferCount, Comparator.nullsLast(Integer::compareTo)));
        } else {
            // WEIGHTED / null / 未知参数：走综合加权评分（默认等权四维度）
            routes = RouteScoring.rank(routes, null);
        }
        return map.get(routes.get(0)).get(0);
    }

    /**
     * 合并线路 若数据库中的线路与计算线路一致 则使用数据库中的线路 若不一致则新建线路
     *
     * @param map
     */
    private Map<CacheLineEntity, List<CacheLineDetailEntity>> mergeLine(Map<CacheLineEntity, List<CacheLineDetailEntity>> map) {
        Set<Map.Entry<CacheLineEntity, List<CacheLineDetailEntity>>> entrySet = map.entrySet();
        Map<String, List<Map.Entry<CacheLineEntity, List<CacheLineDetailEntity>>>> groupMap = new HashMap<>();
        entrySet.forEach(entry -> {
            String key = entry.getKey().getStartOrgId() + "" + entry.getKey().getEndOrgId();
            if (groupMap.containsKey(key)) {
                groupMap.get(key).add(entry);
            } else {
                List<Map.Entry<CacheLineEntity, List<CacheLineDetailEntity>>> list = new ArrayList<>();
                list.add(entry);
                groupMap.put(key, list);
            }
        });
        Map<String, Integer> deleteLindVerifyKey = new HashMap<>();
        for (Map.Entry<String, List<Map.Entry<CacheLineEntity, List<CacheLineDetailEntity>>>> stringListEntry : groupMap.entrySet()) {
            // 同一 起始，终点的线路（多种方案）
            List<Map.Entry<CacheLineEntity, List<CacheLineDetailEntity>>> list = stringListEntry.getValue();
            Long notEqualsLineStart = null;
            Long notEqualsLineEnd = null;
            for (Map.Entry<CacheLineEntity, List<CacheLineDetailEntity>> cacheLineEntityListEntry : list) {
                CacheLineEntity cacheLineEntity = cacheLineEntityListEntry.getKey();
                Long cacheLineId = cacheLineService.check(cacheLineEntity.getVerifyKey());
                if (cacheLineId == null) {
                    // 线路不一致，
                    notEqualsLineStart = cacheLineEntity.getStartOrgId();
                    notEqualsLineEnd = cacheLineEntity.getEndOrgId();
                }
            }
            if (notEqualsLineStart != null && notEqualsLineEnd != null) {
                // 线路存在不一致情况，统一作废原线路。
                Integer version = cacheLineService.deleteOldAndGetNewVersion(notEqualsLineStart, notEqualsLineEnd);
                for (Map.Entry<CacheLineEntity, List<CacheLineDetailEntity>> cacheLineEntityListEntry : list) {
                    //记录 作废的线路
                    deleteLindVerifyKey.put(cacheLineEntityListEntry.getKey().getVerifyKey(), version);
                }
            }

        }


        for (Map.Entry<CacheLineEntity, List<CacheLineDetailEntity>> cacheLineEntityListEntry : map.entrySet()) {
            CacheLineEntity cacheLineEntity = cacheLineEntityListEntry.getKey();
            List<CacheLineDetailEntity> cacheLineDetailEntities = cacheLineEntityListEntry.getValue();
            if (deleteLindVerifyKey.containsKey(cacheLineEntity.getVerifyKey())) {
                //已经作废的线路  新增
                cacheLineEntity.setVersion(deleteLindVerifyKey.get(cacheLineEntity.getVerifyKey()));
                // 先保存主表回填雪花ID，再回填明细的 cacheLineId 后批量保存
                cacheLineService.save(cacheLineEntity);
                cacheLineDetailEntities.forEach(item -> item.setCacheLineId(cacheLineEntity.getId()));
                cacheLineDetailService.saveBatch(cacheLineDetailEntities);
                map.put(cacheLineEntity, cacheLineDetailEntities);
            } else {
                // 未作废 查询
                Long cacheLineId = cacheLineService.check(cacheLineEntity.getVerifyKey());
                cacheLineEntity.setId(cacheLineId);
                LambdaQueryWrapper<CacheLineDetailEntity> wrapper = new LambdaQueryWrapper<>();
                wrapper.eq(CacheLineDetailEntity::getCacheLineId, cacheLineId);
                cacheLineDetailEntities = cacheLineDetailService.list(wrapper);
                map.put(cacheLineEntity, cacheLineDetailEntities);
            }
        }

        return map;
    }

    /**
     * 递归查找线路
     *
     * @param depth          查找深度
     * @param start          开始机构
     * @param end            结束结构
     * @param superiorStarts 上级开始机构集合（含当前节点），用于过滤回头/成环线路
     * @return
     */
    private RoutePlanningDTO findLine(int depth, String agencyId, String start, String end, Set<String> superiorStarts) {
        return findLine(depth, agencyId, start, end, superiorStarts, MAX_LINE_DEPTH);
    }

    /**
     * 递归查找线路（带最大深度防栈溢出）。
     *
     * @param depth          查找深度
     * @param start          开始机构
     * @param end            结束结构
     * @param superiorStarts 上级开始机构集合（含当前节点），用于过滤回头/成环线路
     * @param maxDepth       最大递归深度，超过直接返回无解
     * @return
     */
    private RoutePlanningDTO findLine(int depth, String agencyId, String start, String end, Set<String> superiorStarts, int maxDepth) {
        if (depth > maxDepth) {
            log.warn("[{}] 线路递归深度[{}]已超过上限[{}]，终止本次DFS分支（防栈溢出/成环）", agencyId, depth, maxDepth);
            return new RoutePlanningDTO(depth);
        }
        RoutePlanningDTO routePlanningDTO = new RoutePlanningDTO(++depth);
        List<String> feasibleIds = new ArrayList<>();
        List<TransportLineDto> transportLineDtos = findDirectLine(start, end, agencyId);
        log.info("【{}】查找直达路线【{}】->【{}】：{}条 深度:{}", agencyId, start, end, transportLineDtos == null ? 0 : transportLineDtos.size(), depth);
        if (transportLineDtos != null && transportLineDtos.size() > 0) {
            routePlanningDTO.addFeasible(transportLineDtos);
            feasibleIds.addAll(transportLineDtos.stream().map(item -> item.getId()).collect(Collectors.toList()));
        }

        transportLineDtos = findStartLine(start, agencyId);
        // 基于父分支的 superiorStarts 复制一份并加入当前节点，避免跨分支污染（每分支独立）；
        // 同时使"终点不能是上级或在上级的机构"的过滤为 O(1)。
        Set<String> nextSuperior = new HashSet<>(superiorStarts);
        nextSuperior.add(start);
        // 1 过滤已经直达的路线，2 过滤上一级的机构（本次查询到的路线 终点不能是上一级或者在上级的机构，若不过滤，理论上会出现死循环）
        transportLineDtos = transportLineDtos.stream()
                .filter(item -> ((!feasibleIds.contains(item.getId())) && (!nextSuperior.contains(item.getEndAgencyId()))))
                .collect(Collectors.toList());
        log.info("【{}】查找起始机构路线【{}】->【{}】：{}条 深度:{}", agencyId, start, end, transportLineDtos.size(), depth);
        if (transportLineDtos.size() > 0) {
            routePlanningDTO.add(transportLineDtos);
            for (TransportLineDto transportLineDto : transportLineDtos) {
                String endAgencyId = transportLineDto.getEndAgencyId();
                RoutePlanningDTO routePlanningDTOD = findLine(depth, agencyId, endAgencyId, end, nextSuperior, maxDepth);
                routePlanningDTO.put(transportLineDto.getId(), routePlanningDTOD);
            }
        }
        return routePlanningDTO;
    }

    /**
     * 查找直达线路（结果缓存：同一 (start,end) 只查一次 Feign）
     *
     * @return
     */
    private List<TransportLineDto> findDirectLine(String start, String end, String agencyId) {
        String key = cacheKey(start, end);
        return directLineCache.computeIfAbsent(key, k -> {
            TransportLineDto transportLineDto = new TransportLineDto();
            transportLineDto.setStartAgencyId(start);
            transportLineDto.setEndAgencyId(end);
            //transportLineDto.setAgencyId(agencyId);
            transportLineDto.setStatus(1);
            return transportLineFeign.list(transportLineDto);
        });
    }

    /**
     * 查找起始线路（结果缓存：同一 startAgency 只查一次 Feign）
     *
     * @param startAgency
     * @return
     */
    private List<TransportLineDto> findStartLine(String startAgency, String agencyId) {
        return startLineCache.computeIfAbsent(cacheKey(startAgency), k -> {
            TransportLineDto transportLineDto = new TransportLineDto();
            transportLineDto.setStartAgencyId(startAgency);
            //transportLineDto.setAgencyId(agencyId);
            transportLineDto.setStatus(1);
            return transportLineFeign.list(transportLineDto);
        });
    }
}

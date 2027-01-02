package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.itxinfei.logistics.client.StayLoadContextClient;
import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.common.context.TenantResolver;
import com.itxinfei.logistics.common.gps.StayContextSelector;
import com.itxinfei.logistics.common.gps.StayLoadCandidate;
import com.itxinfei.logistics.common.gps.StayPointCandidate;
import com.itxinfei.logistics.common.gps.StayTypeEnum;
import com.itxinfei.logistics.common.gps.StayTypeClassifier;
import com.itxinfei.logistics.config.GpsAlertSettings;
import com.itxinfei.logistics.entity.StayPoint;
import com.itxinfei.logistics.mapper.StayPointMapper;
import com.itxinfei.logistics.service.IStayPointService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 轨迹停留点 Service 实现（《93》M7 第一批）
 *
 * <p><b>去重口径</b>：状态值 = {@code "停留起始秒:上次刷新毫秒"}，存在 Redis（不可用时降级本地 Map）。
 * 三种情况：无标记 → 插入；标记同一起始秒且距上次刷新超过间隔 → 更新；不同起始秒 → 旧停留已结束，
 * 插入新行。DB 唯一键是最后一道兜底（Redis 抖动/多实例时可能出现并发同插，由 uk 拦住）。</p>
 *
 * <p><b>为什么失败一律静默</b>：停留落库是增强项，调用方在 GPS 消费链路里，落库异常绝不能打断
 * 轨迹落库与告警主流程——所有异常在本类内吞掉并记日志。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@Slf4j
@Service
public class StayPointServiceImpl extends ServiceImpl<StayPointMapper, StayPoint> implements IStayPointService {

    /** 停留去重标记键前缀：xf:logistics:track:stay:{tenantId}:{truckId} */
    private static final String REDIS_KEY_STAY = "xf:logistics:track:stay:";

    /**
     * 固定东八区偏移，仅用于把 startTime 折算成秒值做去重标记。
     * 不去读系统时区：标记只在同一部署内做相等比较，跨时区漂移不影响判定结果。
     */
    private static final ZoneOffset ZONE_OFFSET = ZoneOffset.ofHours(8);

    /** Redis 模板：未引入 data-redis starter 时为 null，走本地降级 */
    @Autowired(required = false)
    private StringRedisTemplate redisTemplate;

    private final GpsAlertSettings gpsAlertSettings;

    /** 跨域上下文客户端（work 任务相位 + auth 网点覆盖），查询失败降级为无上下文 */
    private final StayLoadContextClient stayLoadContextClient;

    /** Redis 不可用时的本地降级标记（key → "起始秒:刷新毫秒"） */
    private final Map<String, String> localState = new ConcurrentHashMap<>();

    public StayPointServiceImpl(GpsAlertSettings gpsAlertSettings,
                                StayLoadContextClient stayLoadContextClient) {
        this.gpsAlertSettings = gpsAlertSettings;
        this.stayLoadContextClient = stayLoadContextClient;
    }

    @Override
    public void persistRealtime(StayPointCandidate candidate) {
        if (candidate == null || !gpsAlertSettings.trackStayEnabled()) {
            return;
        }
        if (candidate.startTime() == null || candidate.endTime() == null) {
            log.debug("[停留点] 时间缺失，跳过持久化: truckId={}", candidate.truckId());
            return;
        }
        try {
            String stateKey = REDIS_KEY_STAY + resolveTenantId() + ":" + candidate.truckId();
            long startEpochSecond = candidate.startTime().toEpochSecond(ZONE_OFFSET);
            long now = System.currentTimeMillis();
            String state = getState(stateKey);
            if (state == null) {
                insertIgnoreDuplicate(candidate);
                putState(stateKey, startEpochSecond + ":" + now);
                return;
            }
            String[] parts = state.split(":");
            long savedStart = parseLong(parts, 0);
            long savedUpdate = parseLong(parts, 1);
            if (savedStart == startEpochSecond) {
                // 同一停留仍在持续：按间隔刷新，避免每个轨迹点一次 UPDATE
                long intervalMillis = gpsAlertSettings.trackStayUpdateIntervalSeconds() * 1000L;
                if (now - savedUpdate >= intervalMillis) {
                    refreshExisting(candidate);
                    putState(stateKey, startEpochSecond + ":" + now);
                }
                return;
            }
            // 标记是上一段停留的残留：插入新行并覆盖标记
            insertIgnoreDuplicate(candidate);
            putState(stateKey, startEpochSecond + ":" + now);
        } catch (Exception e) {
            log.warn("[停留点] 实时持久化失败（已降级，不影响轨迹主链路）: truckId={}, err={}",
                    candidate.truckId(), e.getMessage());
        }
    }

    @Override
    public List<StayPoint> listByTruck(String truckId, LocalDateTime start, LocalDateTime end) {
        LambdaQueryWrapper<StayPoint> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(StayPoint::getTruckId, truckId);
        if (start != null) {
            wrapper.ge(StayPoint::getStartTime, start);
        }
        if (end != null) {
            wrapper.le(StayPoint::getStartTime, end);
        }
        wrapper.orderByAsc(StayPoint::getStartTime);
        return list(wrapper);
    }

    @Override
    public List<StayPoint> listByOrderNo(String orderNo, LocalDateTime start, LocalDateTime end) {
        if (orderNo == null || orderNo.isBlank()) {
            return List.of();
        }
        LambdaQueryWrapper<StayPoint> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(StayPoint::getRelatedOrderId, orderNo.trim());
        if (start != null) {
            wrapper.ge(StayPoint::getStartTime, start);
        }
        if (end != null) {
            wrapper.le(StayPoint::getStartTime, end);
        }
        wrapper.orderByAsc(StayPoint::getStartTime);
        return list(wrapper);
    }

    /** 首次插入：构造实体 + 分类；唯一键冲突时转为刷新既有行 */
    private void insertIgnoreDuplicate(StayPointCandidate candidate) {
        StayPoint entity = buildEntity(candidate);
        try {
            save(entity);
        } catch (DuplicateKeyException e) {
            // 并发或 Redis 失效导致同键重复插入：转为刷新，不抛给调用方
            log.debug("[停留点] 命中唯一键，转刷新: truckId={}, startTime={}",
                    candidate.truckId(), candidate.startTime());
            refreshExisting(candidate);
        }
    }

    /** 刷新既有停留行的滚动字段（end_time/时长/类型/订单归属），按唯一键定位 */
    private void refreshExisting(StayPointCandidate candidate) {
        StayPoint existing = findByKey(candidate.truckId(), candidate.startTime());
        if (existing == null) {
            // 极窄窗口：查询与插入之间存在并发删除等，直接补插
            save(buildEntity(candidate));
            return;
        }
        Classification classification = resolveClassification(candidate);
        Long duration = StayTypeClassifier.durationSeconds(candidate);
        existing.setEndTime(candidate.endTime());
        existing.setDurationSeconds(duration == null ? null : duration.intValue());
        existing.setStayType(classification.result().type().name());
        existing.setInferenceRule(classification.result().ruleCode());
        // 首次落库时跨域上下文还没就绪（任务锚点未回填）会留空，这里补一次
        if (existing.getRelatedOrderId() == null && classification.orderNo() != null) {
            existing.setRelatedOrderId(classification.orderNo());
        }
        updateById(existing);
    }

    /** 按唯一键查一行（多租户条件由插件自动追加） */
    private StayPoint findByKey(String truckId, LocalDateTime startTime) {
        LambdaQueryWrapper<StayPoint> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(StayPoint::getTruckId, truckId)
                .eq(StayPoint::getStartTime, startTime)
                .last("limit 1");
        return getOne(wrapper);
    }

    private StayPoint buildEntity(StayPointCandidate candidate) {
        StayPoint entity = new StayPoint();
        entity.setTruckId(String.valueOf(candidate.truckId()));
        entity.setPlate(candidate.plate());
        entity.setStartTime(candidate.startTime());
        entity.setEndTime(candidate.endTime());
        Long duration = StayTypeClassifier.durationSeconds(candidate);
        entity.setDurationSeconds(duration == null ? null : duration.intValue());
        entity.setCenterLng(candidate.centerLng());
        entity.setCenterLat(candidate.centerLat());
        Classification classification = resolveClassification(candidate);
        entity.setStayType(classification.result().type().name());
        entity.setInferenceRule(classification.result().ruleCode());
        entity.setRelatedOrderId(classification.orderNo());
        // manual_override/deleted 走 DB 默认值（MP 不写 null 列）
        return entity;
    }

    /** 一次定性同时拿到类型与订单归属，避免同一窗口重复打 work */
    private record Classification(StayTypeClassifier.Result result, String orderNo) {
    }

    /**
     * 定性：接入跨域上下文（M7 第二批）——work 任务时间锚点推导装/卸相位，auth 网点坐标判覆盖；
     * 同时按「最近候选」取订单号回填 related_order_id（M7 收尾）。
     *
     * <p>取数失败（work/auth 不可用、租户缺失、车辆ID非法）一律退回无上下文判定，
     * 只可能少判 LOADING/UNLOADING/POSSIBLE_LOAD 且订单号留空，不会让停留落库失败。</p>
     */
    private Classification resolveClassification(StayPointCandidate candidate) {
        StayLoadContextClient.WindowContext context = fetchContext(candidate);
        List<StayLoadCandidate> candidates =
                context == null ? List.of() : context.candidates();
        String orderNo = StayContextSelector.selectOrderNo(
                candidates, candidate.centerLng(), candidate.centerLat());
        if (context == null) {
            return new Classification(StayTypeClassifier.classify(candidate, null, null), orderNo);
        }
        StayTypeClassifier.LoadContext load = StayContextSelector.select(
                candidates, candidate.centerLng(), candidate.centerLat());
        StayTypeClassifier.StationContext station =
                new StayTypeClassifier.StationContext(context.nearStation());
        return new Classification(StayTypeClassifier.classify(candidate, load, station), orderNo);
    }

    /** 取跨域上下文；车辆ID非数字时返回 null（历史脏数据不阻断） */
    private StayLoadContextClient.WindowContext fetchContext(StayPointCandidate candidate) {
        long truckId;
        try {
            truckId = Long.parseLong(candidate.truckId());
        } catch (NumberFormatException e) {
            return null;
        }
        return stayLoadContextClient.fetchWindowContext(resolveTenantId(), truckId,
                candidate.startTime(), candidate.endTime(),
                candidate.centerLng(), candidate.centerLat());
    }

    private void putState(String key, String value) {
        long ttlSeconds = Math.max(1L, gpsAlertSettings.trackStayCacheTtlMinutes()) * 60L;
        if (redisTemplate != null) {
            try {
                redisTemplate.opsForValue().set(key, value, ttlSeconds, java.util.concurrent.TimeUnit.SECONDS);
                return;
            } catch (Exception e) {
                log.debug("[停留点] Redis 写入失败，回落本地标记: key={}, err={}", key, e.getMessage());
            }
        }
        localState.put(key, value);
    }

    private String getState(String key) {
        if (redisTemplate != null) {
            try {
                String value = redisTemplate.opsForValue().get(key);
                if (value != null && !value.isEmpty()) {
                    return value;
                }
            } catch (Exception e) {
                log.debug("[停留点] Redis 读取失败，回落本地标记: key={}, err={}", key, e.getMessage());
            }
        }
        return localState.get(key);
    }

    private static long parseLong(String[] parts, int index) {
        if (parts.length <= index) {
            return 0L;
        }
        try {
            return Long.parseLong(parts[index].trim());
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    /** 租户解析：优先线程上下文，回落 TenantResolver（与消费者出站客户端同口径） */
    private long resolveTenantId() {
        Long tenantId = TenantContextHolder.getTenantId();
        if (tenantId == null) {
            tenantId = TenantResolver.getTenantId();
        }
        return tenantId == null ? 0L : tenantId;
    }

    /** 供夜间回填 Job 复用实体语义（保持枚举与规则码单一真源） */
    static StayTypeEnum typeOf(String name) {
        return StayTypeEnum.ofName(name);
    }
}

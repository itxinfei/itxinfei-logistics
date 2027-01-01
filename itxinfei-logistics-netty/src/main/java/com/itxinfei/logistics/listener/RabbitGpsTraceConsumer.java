package com.itxinfei.logistics.listener;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.itxinfei.logistics.client.ScopeBaseClient;
import com.itxinfei.logistics.client.TruckBaseClient;
import com.itxinfei.logistics.client.WorkCourierRouteClient;
import com.itxinfei.logistics.client.WorkTaskTransportClient;
import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.common.geo.GeoMath;
import com.itxinfei.logistics.common.utils.PolygonFence;
import com.itxinfei.logistics.config.GpsAlertSettings;
import com.itxinfei.logistics.common.gps.StayPointCandidate;
import com.itxinfei.logistics.event.GpsLocationUpdatedEvent;
import com.itxinfei.logistics.controller.support.IdConverter;
import com.itxinfei.logistics.entity.AlarmRecord;
import com.itxinfei.logistics.entity.LocationEntity;
import com.itxinfei.logistics.entity.LocationRecord;
import com.itxinfei.logistics.enums.AlarmTypeEnum;
import com.itxinfei.logistics.enums.BusinessType;
import com.itxinfei.logistics.enums.CoordSystem;
import com.itxinfei.logistics.enums.LocationSource;
import com.itxinfei.logistics.mapper.AlarmRecordMapper;
import com.itxinfei.logistics.service.CourierRouteDeviatePublisher;
import com.itxinfei.logistics.service.GpsAlertService;
import com.itxinfei.logistics.service.ILocationRecordService;
import com.itxinfei.logistics.service.IStayPointService;
import com.itxinfei.logistics.utils.CoordTransform;
import com.itxinfei.logistics.utils.GpsLocationValidator;
import com.rabbitmq.client.Channel;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.core.Message;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * GPS轨迹数据 RabbitMQ 消费端
 *
 * 处理逻辑:
 * 1. 接收GPS位置数据
 * 2. 坐标统一转换为 BD09
 * 3. 存储轨迹点
 * 4. 异常检测（超速、偏离路线、长时间停留）
 * 5. 车辆心跳（在线/离线闭环）
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-10-09
 */
@Slf4j
@Component
public class RabbitGpsTraceConsumer {

    @Autowired
    private ILocationRecordService locationRecordService;

    /** 实时位置事件发布器（《89》§4.2；单体进程内直达 SSE，微服务额外经 RabbitMQ 转发） */
    @Autowired
    private ApplicationEventPublisher eventPublisher;

    @Autowired
    private GpsAlertService gpsAlertService;

    @Autowired
    private TruckBaseClient truckBaseClient;

    /**
     * base 电子围栏客户端（M5：进出围栏判定的数据源，带 60s 本地缓存）
     */
    @Autowired
    private ScopeBaseClient scopeBaseClient;

    /**
     * work 运输任务客户端（《79》卡 H-3：终点半径判定 + 到场自动打卡）
     */
    @Autowired
    private WorkTaskTransportClient workTaskTransportClient;

    /**
     * work 末端路线客户端（《109》§SPEC-3：偏离判定取计划走廊，带 60s 缓存）
     */
    @Autowired
    private WorkCourierRouteClient workCourierRouteClient;

    /**
     * 快递员偏离事件发布器（best effort，失败不影响轨迹落库）
     */
    @Autowired
    private CourierRouteDeviatePublisher courierRouteDeviatePublisher;

    /**
     * 停留点持久化（M7）：命中停留即写 iot_track_stay_point，best-effort，失败不影响轨迹主链路
     */
    @Autowired
    private IStayPointService stayPointService;

    /** 告警 Mapper：停留区间内是否有「车辆故障」上报（stay_type=FAULT 判定依据） */
    @Autowired
    private AlarmRecordMapper alarmRecordMapper;

    /**
     * 连续超围栏计数与「已到场打卡」标记的状态载体（P1 #5）。
     *
     * <p>原先是两个 static {@code ConcurrentHashMap}，只在本进程生效。P2 #16 给该队列开
     * concurrency（多线程消费）之后，同一队列会并发消费，且多实例部署时各实例各算各的计数：
     * 轻则偏航判定抖动/重复告警，重则每实例都 POST 一次到场打卡（虽 work 侧按
     * {@code actual_arrival_time IS NULL} 幂等，但白打远程调用）。故迁到 Redis，键带 6 小时 TTL
     * 自动过期，任务结束后不残留。</p>
     *
     * <p>取舍：{@link #TRACE_CACHE} 仍保留本地——它只是单车轨迹的滑动检测窗口，
     * RabbitMQ 重平衡只会损失窗口连续性，不影响正确性，为它引入 Redis 复杂度不划算。</p>
     *
     * <p>降级口径：Redis 未装配或抖动时退回下面的本地 Map，宁可偶尔漏一次远程短路，
     * 也不让判定链路整体失效。</p>
     */
    private static final String REDIS_KEY_FENCE_COUNTER = "xf:logistics:gps:fence:cnt:";
    private static final String REDIS_KEY_ARRIVAL_STAMPED = "xf:logistics:gps:arrival:stamped:";

    /**
     * 电子围栏进出状态键（M5）：值为 1=在栏内 / 0=在栏外。
     *
     * <p>与 {@link #REDIS_KEY_FENCE_COUNTER} 是两回事，勿复用：后者数的是「连续超终点半径次数」，
     * 服务于偏航告警与到场打卡；本键记的是多边形围栏的内外状态翻转。</p>
     */
    private static final String REDIS_KEY_FENCE_STATE = "xf:logistics:gps:fence:state:";

    /**
     * 快递员连续偏离计划走廊计数键（《109》§SPEC-3）。
     *
     * <p>与 {@link #REDIS_KEY_FENCE_COUNTER} 分开：后者数的是「重卡离运输任务终点半径」，
     * 本键数的是「快递员离自己末端计划走廊」，业务对象与阈值都不同，混用会互相清零。</p>
     */
    private static final String REDIS_KEY_COURIER_DEVIATE_COUNTER = "xf:logistics:gps:courier:deviate:cnt:";

    /**
     * 心跳离线扫描的分布式租约键（A-1）。
     *
     * <p>{@link #scanOfflineTrucks()} 是 {@code @Scheduled}，netty 容器每实例各跑一份：
     * 扩容/多 pod 后每个实例都会调 base 的 markOffline 并落一条 VEHICLE_OFFLINE 告警。
     * 离线判定本身幂等，但告警会按实例数翻倍。用 Redis 租约把「全局每周期只扫一轮」钉死：
     * 拿不到租约的实例本轮直接跳过；持锁实例宕机后租约靠 TTL 自然过期，下一轮自动接管。</p>
     */
    private static final String REDIS_KEY_OFFLINE_SCAN_LOCK = "xf:logistics:gps:offline-scan:lock";

    /** 扫描周期（毫秒）：租约时长与之对齐，保证上一轮未结束时别的实例抢不到锁 */
    @Value("${gps.alert.offline-scan-interval-ms:60000}")
    private long offlineScanIntervalMs;

    /** 本地状态保留时长：6 小时（与 Redis TTL 同值），任务结束后不再占内存 */
    private static final long FENCE_STATE_TTL_MS = 6 * 60 * 60 * 1000L;

    /** Redis 模板：未引入 data-redis starter 时为 null，走本地降级 */
    @Autowired(required = false)
    private org.springframework.data.redis.core.StringRedisTemplate redisTemplate;

    /** Redis 不可用时的本地降级计数 */
    private final Map<Long, Integer> localFenceCounter = new ConcurrentHashMap<>();

    /** Redis 不可用时的本地降级「已打卡」标记 */
    private final Map<Long, Long> localArrivalStamped = new ConcurrentHashMap<>();

    /** Redis 不可用时的本地降级围栏内外状态（key=source:id，value=true 在栏内） */
    private final Map<String, Boolean> localFenceState = new ConcurrentHashMap<>();

    /** Redis 不可用时的本地降级「快递员连续偏离计数」 */
    private final Map<Long, Integer> localCourierDeviateCounter = new ConcurrentHashMap<>();

    /**
     * 围栏解析缓存：key=source:id → 该围栏各环的 PolygonFence。
     * 仅在 ScopeBaseClient 快照引用变化时重建，避免逐轨迹点重复解析 JSON。
     */
    private volatile List<ScopeBaseClient.FenceView> fenceSnapshot = List.of();
    private volatile Map<String, List<PolygonFence>> fencePolygons = Map.of();

    /** 告警阈值运行期读取（sys_config 热生效，见 GpsAlertSettings） */
    @Autowired
    private GpsAlertSettings gpsAlertSettings;

    /**
     * 轨迹点内存缓存（按车辆/快递员ID分组）
     */
    private static final int MAX_CACHE_KEYS = 5000;
    private static final Map<String, List<LocationEntity>> TRACE_CACHE =
            Collections.synchronizedMap(new LinkedHashMap<String, List<LocationEntity>>(MAX_CACHE_KEYS, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, List<LocationEntity>> eldest) {
                    return size() > MAX_CACHE_KEYS;
                }
            });

    private static final int MAX_CACHE_SIZE = 1000;
    private static final AtomicLong TRACE_COUNT = new AtomicLong(0);
    private static final long CACHE_EXPIRE_MINUTES = 60;

    private static final ScheduledExecutorService CLEANUP_EXECUTOR = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "gps-trace-cache-cleanup");
        t.setDaemon(true);
        return t;
    });

    /**
     * 默认租户ID：消息体未带 tenantId 时回落（HTTP 入口网关注入、TCP 入口报文自带/兜底）
     */
    @Value("${gps.tenant.default-id:1}")
    private long defaultTenantId;

    /**
     * 异常检测线程池（R-netty-005）：把「跨服务 Feign + 告警落库」的检测工作从 MQ 消费线程挪走。
     * 未装配时（单测/降级）退化为同步执行，行为与改造前一致。
     */
    @Autowired(required = false)
    private ThreadPoolExecutor gpsAnomalyExecutor;

    /**
     * 心跳更新最小间隔（毫秒，R-netty-005）：秒级上报下每点都 HTTP 调 base 更新心跳，
     * 消费线程被远程调用拖住；按时间窗合并——离线判定阈值是分钟级，窗口取 30s 对判定精度无影响。
     * 失败也刷新时间戳（best-effort），避免下游抖动时退化成每秒一次重试。
     */
    @Value("${gps.heartbeat.update-interval-ms:30000}")
    private long heartbeatUpdateIntervalMs;

    /** 车辆 → 上次成功发起心跳更新的时间戳（用于合并窗口） */
    private final Map<String, Long> lastHeartbeatUpdate = new ConcurrentHashMap<>();

    /** 心跳时间戳缓存容量上限：超限整体清空，防伪造 ID 撑爆内存 */
    private static final int HEARTBEAT_CACHE_MAX = 20_000;

    /** 异常检测被线程池拒绝的累计次数（只记日志，不阻塞主链路） */
    private final AtomicLong anomalyRejected = new AtomicLong(0);

    // ===== A18 最小集（与《10》R2-3 轨迹防伪造硬闸对齐）：车辆标识实存校验 =====

    /**
     * 校验开关：默认开启（R-netty-003，2026-12 拍板收口），伪造车辆轨迹直接进入拒收路径；
     * 确需联调放行时经 Nacos/环境变量 {@code gps.truck-id-check.enabled=false} 显式关闭。
     * base 不可用时仍 fail-open 放行并告警（见 {@link #isTrustedBusinessId}），不因防御项打断正常上报。
     */
    @Value("${gps.truck-id-check.enabled:true}")
    private boolean truckIdCheckEnabled;

    /** 信任/不信任缓存 TTL：5 分钟内同车不重复远程查证（千级设备高频上报不会打爆 itxinfei-logistics-base） */
    private static final long TRUCK_CHECK_TTL_MS = 5 * 60 * 1000L;

    /** 缓存容量上限（防伪造方用随机 ID 撑爆内存；超限整体清空，下轮重新查证） */
    private static final int TRUCK_CHECK_CACHE_MAX = 10000;

    private static final Map<String, Long> TRUSTED_TRUCKS = new ConcurrentHashMap<>();
    private static final Map<String, Long> UNTRUSTED_TRUCKS = new ConcurrentHashMap<>();

    /**
     * 车辆标识实存校验：truck 类型报文的 businessId 必须对应真实存在的车辆，
     * 伪造 ID 的轨迹报文直接拒收。courier 类型属人员上报，归属校验属 P1 余项，本层放行。
     *
     * <p>防误伤设计：itxinfei-logistics-base 不可用（返回 null）时 fail-open 放行并告警——查证是防御项，
     * 不能反过来打断正常上报；非数字 ID 本地判伪，零远程调用。</p>
     */
    private boolean isTrustedBusinessId(LocationEntity location) {
        if (!truckIdCheckEnabled) {
            return true;
        }
        if (resolveBusinessType(location.getType()) != BusinessType.TRUCK.getCode()) {
            return true;
        }
        String truckId = location.getBusinessId();
        if (IdConverter.toLong(truckId) == null) {
            return false;
        }
        long now = System.currentTimeMillis();
        Long trustedAt = TRUSTED_TRUCKS.get(truckId);
        if (trustedAt != null && now - trustedAt < TRUCK_CHECK_TTL_MS) {
            return true;
        }
        Long untrustedAt = UNTRUSTED_TRUCKS.get(truckId);
        if (untrustedAt != null && now - untrustedAt < TRUCK_CHECK_TTL_MS) {
            return false;
        }
        Boolean exists = truckBaseClient.truckExists(truckId);
        if (exists == null) {
            log.warn("[GPS防伪造] itxinfei-logistics-base 不可用，fail-open 放行: truckId={}", truckId);
            return true;
        }
        if (TRUSTED_TRUCKS.size() >= TRUCK_CHECK_CACHE_MAX || UNTRUSTED_TRUCKS.size() >= TRUCK_CHECK_CACHE_MAX) {
            TRUSTED_TRUCKS.clear();
            UNTRUSTED_TRUCKS.clear();
        }
        (exists ? TRUSTED_TRUCKS : UNTRUSTED_TRUCKS).put(truckId, now);
        return exists;
    }

    static {
        CLEANUP_EXECUTOR.scheduleAtFixedRate(RabbitGpsTraceConsumer::cleanupExpiredCache, 1, 1, TimeUnit.HOURS);
    }

    private static void cleanupExpiredCache() {
        try {
            RabbitGpsTraceConsumer consumer = com.itxinfei.logistics.common.utils.SpringContextUtils.getBean(RabbitGpsTraceConsumer.class);
            consumer.doCleanup();
        } catch (Exception e) {
            log.error("[GPS清理] 定时清理任务执行失败", e);
        }
    }

    private void doCleanup() {
        long expireThreshold = System.currentTimeMillis() - CACHE_EXPIRE_MINUTES * 60 * 1000;
        TRACE_CACHE.keySet().removeIf(key -> {
            List<LocationEntity> points = TRACE_CACHE.get(key);
            if (points == null || points.isEmpty()) {
                return true;
            }
            LocationEntity last = points.get(points.size() - 1);
            try {
                long lastTime = LocalDateTime.parse(last.getCurrentTime(), TIME_FORMATTER)
                    .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli();
                return lastTime < expireThreshold;
            } catch (Exception e) {
                return false;
            }
        });
        log.info("[GPS清理] 内存缓存清理完成，剩余业务对象数: {}", TRACE_CACHE.size());

        // 围栏状态清理（《79》卡 H-3）：Redis 侧键带 6h TTL 自动过期，无需扫描删除；
        // 这里只清「Redis 不可用」时残留的本地降级状态，避免其无限增长
        long fenceStateThreshold = System.currentTimeMillis() - FENCE_STATE_TTL_MS;
        localFenceCounter.clear();
        localArrivalStamped.entrySet().removeIf(entry -> entry.getValue() < fenceStateThreshold);
        // 围栏内外状态是「相对状态」，离场/长期不再上报后留着只会误导：清空由下次观测重建
        localFenceState.clear();
        // 末端偏离计数同理：Redis 侧带 TTL 自动过期，本地降级表在此清空防无界增长
        localCourierDeviateCounter.clear();

        int retention = gpsAlertSettings.traceRetentionDays();
        if (retention > 0) {
            // 归档/删除是系统级任务（非某条消息触发），用默认租户上下文
            TenantContextHolder.setTenantId(defaultTenantId);
            try {
                int deleted = locationRecordService.cleanExpiredTraces(retention);
                if (deleted > 0) {
                    log.info("[GPS清理] 数据库过期轨迹清理完成，删除 {} 条", deleted);
                }
            } catch (Exception e) {
                log.error("[GPS清理] 数据库过期轨迹清理失败", e);
            } finally {
                TenantContextHolder.clear();
            }
        }
    }

    // ===== P1 #5 围栏协调态的 Redis 读写（含本地降级） =====

    /** 连续超围栏计数 +1，返回自增后的值 */
    private int fenceCounterIncr(Long taskId) {
        if (redisTemplate == null) {
            return localFenceCounter.merge(taskId, 1, Integer::sum);
        }
        try {
            Long value = redisTemplate.opsForValue().increment(REDIS_KEY_FENCE_COUNTER + taskId);
            redisTemplate.expire(REDIS_KEY_FENCE_COUNTER + taskId,
                    FENCE_STATE_TTL_MS, TimeUnit.MILLISECONDS);
            return value == null ? 1 : value.intValue();
        } catch (Exception e) {
            log.warn("[GPS围栏] Redis 计数失败，降级本地内存: taskId={}", taskId, e);
            return localFenceCounter.merge(taskId, 1, Integer::sum);
        }
    }

    /** 进圈清零偏航计数 */
    private void fenceCounterReset(Long taskId) {
        if (redisTemplate == null) {
            localFenceCounter.put(taskId, 0);
            return;
        }
        try {
            redisTemplate.opsForValue().set(REDIS_KEY_FENCE_COUNTER + taskId, "0",
                    java.time.Duration.ofMillis(FENCE_STATE_TTL_MS));
        } catch (Exception e) {
            log.warn("[GPS围栏] Redis 清零失败，降级本地内存: taskId={}", taskId, e);
            localFenceCounter.put(taskId, 0);
        }
    }

    /** 离场后移除计数，避免键长期驻留 */
    private void fenceCounterRemove(Long taskId) {
        if (redisTemplate == null) {
            localFenceCounter.remove(taskId);
            return;
        }
        try {
            redisTemplate.delete(REDIS_KEY_FENCE_COUNTER + taskId);
        } catch (Exception e) {
            log.warn("[GPS围栏] Redis 删除失败，降级本地内存: taskId={}", taskId, e);
            localFenceCounter.remove(taskId);
        }
    }

    /** 是否已打过「到场」标记（多实例共享，防重复 POST） */
    private boolean arrivalStampedContains(Long taskId) {
        if (redisTemplate == null) {
            return localArrivalStamped.containsKey(taskId);
        }
        try {
            return Boolean.TRUE.equals(
                    redisTemplate.hasKey(REDIS_KEY_ARRIVAL_STAMPED + taskId));
        } catch (Exception e) {
            log.warn("[GPS到场] Redis 查询失败，降级本地内存: taskId={}", taskId, e);
            return localArrivalStamped.containsKey(taskId);
        }
    }

    /** 打上「到场」标记并刷新 TTL */
    private void arrivalStampedPut(Long taskId) {
        long now = System.currentTimeMillis();
        if (redisTemplate == null) {
            localArrivalStamped.put(taskId, now);
            return;
        }
        try {
            redisTemplate.opsForValue().set(REDIS_KEY_ARRIVAL_STAMPED + taskId, String.valueOf(now),
                    java.time.Duration.ofMillis(FENCE_STATE_TTL_MS));
        } catch (Exception e) {
            log.warn("[GPS到场] Redis 写入失败，降级本地内存: taskId={}", taskId, e);
            localArrivalStamped.put(taskId, now);
        }
    }

    // ===== M5 电子围栏进出状态（Redis + 本地降级） =====

    /** 该围栏当前是否记为「在栏内」；无记录（首次观测）按栏外处理 */
    private boolean fenceStateIsInside(String fenceKey) {
        if (redisTemplate == null) {
            return Boolean.TRUE.equals(localFenceState.get(fenceKey));
        }
        try {
            return Boolean.TRUE.equals(redisTemplate.hasKey(REDIS_KEY_FENCE_STATE + fenceKey));
        } catch (Exception e) {
            log.warn("[围栏进出] Redis 查询失败，降级本地内存: fence={}", fenceKey, e);
            return Boolean.TRUE.equals(localFenceState.get(fenceKey));
        }
    }

    /** 写入围栏内外状态并刷新 TTL（键不存在＝栏外，存在＝栏内） */
    private void fenceStatePut(String fenceKey, boolean inside) {
        if (redisTemplate == null) {
            localFenceState.put(fenceKey, inside);
            return;
        }
        try {
            String key = REDIS_KEY_FENCE_STATE + fenceKey;
            if (inside) {
                redisTemplate.opsForValue().set(key, "1", java.time.Duration.ofMillis(FENCE_STATE_TTL_MS));
            } else {
                redisTemplate.delete(key);
            }
        } catch (Exception e) {
            log.warn("[围栏进出] Redis 写入失败，降级本地内存: fence={}, inside={}", fenceKey, inside, e);
            localFenceState.put(fenceKey, inside);
        }
    }

    @jakarta.annotation.PreDestroy
    public void destroy() {
        CLEANUP_EXECUTOR.shutdown();
    }

    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    // ===== 以下阈值全部外部化到 gps.alert.* 配置（2026-10-10 P0-5：红线"禁止硬编码阈值"） =====
    // 2026-12-10：字段级 @Value 改为 GpsAlertSettings 运行期读取，
    // 取值优先级 sys_config（管理端「参数配置」可改）→ yml/环境变量 → 代码默认值，改完 30 秒内生效免重启。

    /** 单条消息最大处理次数：超过即投死信，避免毒消息无限重投 */
    private static final int MAX_CONSUME_ATTEMPTS = 3;

    /** 重试间隔（毫秒）：短退避等瞬时抖动过去，又不长时间占着消费者 */
    private static final long RETRY_BACKOFF_MS = 200L;

    /**
     * 消费GPS轨迹数据（手动 ack）
     *
     * <p>失败处理口径：先原地重试 {@value #MAX_CONSUME_ATTEMPTS} 次（等 DB/网络瞬时抖动），
     * 仍失败则 {@code basicNack(requeue=false)}，经主队列 DLX 落入死信队列。
     * 不再无限重新入队——一条永远处理不了的消息会一直占用单消费者，把整条轨迹链路堵死。</p>
     */
    @RabbitListener(queues = "xinfei.gps.queue")
    public void consumeGpsTrace(Message message, Channel channel) {
        long deliveryTag = message.getMessageProperties().getDeliveryTag();
        boolean handled = false;
        for (int attempt = 1; attempt <= MAX_CONSUME_ATTEMPTS; attempt++) {
            try {
                doConsumeGpsTrace(message);
                handled = true;
                break;
            } catch (Exception e) {
                if (e instanceof PoisonMessageAckException) {
                    // 伪造报文：按已处理 ack 丢弃，不重试、不投死信
                    handled = true;
                    break;
                }
                log.error("[GPS落库] 第{}次处理失败: msg={}, err={}", attempt,
                        new String(message.getBody(), StandardCharsets.UTF_8), e.getMessage(), e);
                if (attempt < MAX_CONSUME_ATTEMPTS) {
                    sleepQuietly(RETRY_BACKOFF_MS);
                }
            }
        }
        if (handled) {
            try {
                channel.basicAck(deliveryTag, false);
                log.debug("[GPS落库] 处理成功并ack: deliveryTag={}", deliveryTag);
            } catch (Exception e) {
                log.error("[GPS落库] ack失败: deliveryTag={}", deliveryTag, e);
            }
            return;
        }
        try {
            channel.basicNack(deliveryTag, false, false);
        } catch (Exception ex) {
            log.error("[GPS落库] nack失败", ex);
        }
    }

    private void doConsumeGpsTrace(Message message) {
        LocationEntity location = JSON.parseObject(message.getBody(), LocationEntity.class);
        // A18 最小集：车辆 ID 必须真实存在，伪造报文 ack 丢弃（不重回队列，伪消息无重试价值）
        if (!isTrustedBusinessId(location)) {
            log.warn("[GPS防伪造] 拒收车辆ID不存在/非法的轨迹报文: businessId={}, source={}",
                    location.getBusinessId(), location.getSource());
            // 伪消息直接标记为已处理（ack），避免它每次重试都打一次远程查证
            throw new PoisonMessageAckException();
        }
        // 安全边界（《69》A18 同族）：TCP 设备无身份认证，报文携带的 tenantId 不可信，
        // 禁止据其设定多租户上下文，否则可跨租户写轨迹/告警。当前统一回落默认租户并告警；
        // 精确归属待 itxinfei-logistics-base 提供「按车辆反查租户」能力后收口。
        if (StringUtils.hasText(location.getTenantId())) {
            log.warn("[GPS消费] 报文携带 tenantId={} 已忽略（TCP 入口不可信），回落默认租户 {}",
                    location.getTenantId(), defaultTenantId);
        }
        TenantContextHolder.setTenantId(defaultTenantId);
        try {
            LocationRecord locationRecord = buildLocationRecord(location);
            if (locationRecord != null) {
                locationRecordService.save(locationRecord);
                // 落库成功后发布实时业务帧（《89》§4.2）：单体直达 SSE，微服务由 GpsRealtimePublisher 转发 RabbitMQ
                try {
                    eventPublisher.publishEvent(new GpsLocationUpdatedEvent(
                            String.valueOf(defaultTenantId),
                            locationRecord.getBusinessId(),
                            locationRecord.getBusinessType(),
                            locationRecord.getLongitude(),
                            locationRecord.getLatitude(),
                            null,
                            null,
                            locationRecord.getReportTime(),
                            locationRecord.getId(),
                            locationRecord.getLicensePlate()
                    ));
                } catch (Exception e) {
                    // 实时广播非关键路径，不得影响轨迹落库与 ack
                    log.warn("[GPS实时] 位置事件发布失败: businessId={}", locationRecord.getBusinessId(), e);
                }
            }
        } finally {
            // 线程会被容器复用，必须清理避免串租户
            TenantContextHolder.clear();
        }
    }

    /**
     * 伪报文专用信号：直接 ack 丢弃，不走重试（重试也无法变成合法报文）。
     */
    private static final class PoisonMessageAckException extends RuntimeException {
    }

    private static void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("GPS消费重试等待被中断", e);
        }
    }

    /**
     * 上报类型别名 → business_type 数字码，缺失/未知按车辆
     */
    private Integer resolveBusinessType(String type) {
        Integer code = BusinessType.codeOfAlias(type);
        return code != null ? code : BusinessType.TRUCK.getCode();
    }

    private LocationRecord buildLocationRecord(LocationEntity location) {
        String invalidMsg = GpsLocationValidator.validateRequired(location);
        if (invalidMsg != null) {
            log.warn("[GPS消费] 轨迹点校验未通过被丢弃: msg={}, raw={}", invalidMsg, JSON.toJSONString(location));
            return null;
        }

        String coordSystem = location.getCoordSystem();
        if (!StringUtils.hasText(coordSystem)) {
            // 缺省按 BD09 解释（设备侧语义）；落库前统一反解为 WGS84，勿改成存库目标
            location.setCoordSystem(CoordSystem.BD09.getCode());
        } else if (!CoordSystem.isValid(coordSystem)) {
            log.warn("[GPS消费] 坐标系非法被丢弃: businessId={}, coordSystem={}", location.getBusinessId(), coordSystem);
            return null;
        }

        String source = location.getSource();
        if (!StringUtils.hasText(source)) {
            location.setSource(LocationSource.MOBILE.getCode());
        } else if (!LocationSource.isValid(source)) {
            log.warn("[GPS消费] 来源非法被丢弃: businessId={}, source={}", location.getBusinessId(), source);
            return null;
        }

        double lng = Double.parseDouble(location.getLng().trim());
        double lat = Double.parseDouble(location.getLat().trim());
        CoordSystem cs = CoordSystem.of(location.getCoordSystem());
        // 统一 WGS84 落库（2026-10-17 拍板：存库 GPS 原生坐标，渲染边界按底图厂商转换）
        double[] wgs84;
        if (cs == CoordSystem.BD09) {
            wgs84 = CoordTransform.bd09ToWgs84(lng, lat);
        } else if (cs == CoordSystem.GCJ02) {
            wgs84 = CoordTransform.gcj02ToWgs84(lng, lat);
        } else {
            // WGS84 / CGCS2000（民用与 WGS84 无实际差异）原样
            wgs84 = new double[]{lng, lat};
        }
        location.setLng(CoordTransform.toFixed6(wgs84[0]));
        location.setLat(CoordTransform.toFixed6(wgs84[1]));
        location.setCoordSystem(CoordSystem.WGS84.getCode());

        String cacheKey = location.getBusinessId() + "#" + location.getType();
        List<LocationEntity> tracePoints = TRACE_CACHE.computeIfAbsent(cacheKey, k ->
            Collections.synchronizedList(new LinkedList<>()));
        // 锁只保护轨迹列表本身的读写；异常检测放到锁外执行——checkAnomalies 内含
        // 跨服务 Feign（work 终点坐标/到场打卡）与告警落库，留在锁内会让同一批轨迹点
        // 互相排队等远程调用，高并发下整条链路被拖慢。检测用不可变快照，避免并发读写。
        int detectWindow = Math.max(3, gpsAlertSettings.stayCheckWindow());
        List<LocationEntity> recentPoints;
        synchronized (tracePoints) {
            boolean sameAsLast = !tracePoints.isEmpty()
                    && isSameNaturalPoint(tracePoints.get(tracePoints.size() - 1), location);
            if (!sameAsLast) {
                tracePoints.add(location);
                if (tracePoints.size() > MAX_CACHE_SIZE) {
                    tracePoints.remove(0);
                }
            }
            int from = Math.max(0, tracePoints.size() - detectWindow);
            recentPoints = List.copyOf(tracePoints.subList(from, tracePoints.size()));
        }
        long count = TRACE_COUNT.incrementAndGet();
        log.debug("[GPS消费] 轨迹点接收(WGS84): businessId={}, lng={}, lat={}, source={}, 累计处理: {}",
                location.getBusinessId(), location.getLng(), location.getLat(), location.getSource(), count);
        submitAnomalyCheck(location, cacheKey, recentPoints);

        if ("truck".equalsIgnoreCase(location.getType())) {
            // 心跳按时间窗合并（R-netty-005）：窗口内不重复打远程，避免秒级上报把消费线程耗在 HTTP 上；
            // 离线扫描阈值是分钟级，30s 窗口对「是否离线」的判定无影响
            String truckId = location.getBusinessId();
            long now = System.currentTimeMillis();
            Long last = lastHeartbeatUpdate.get(truckId);
            if (last != null && now - last < heartbeatUpdateIntervalMs) {
                log.debug("[GPS心跳] 窗口内已更新，跳过本次远程调用: businessId={}", truckId);
            } else {
                boolean heartbeatOk = truckBaseClient.updateHeartbeat(truckId, LocalDateTime.now());
                lastHeartbeatUpdate.put(truckId, now);
                if (lastHeartbeatUpdate.size() >= HEARTBEAT_CACHE_MAX) {
                    lastHeartbeatUpdate.clear();
                }
                if (!heartbeatOk) {
                    log.warn("[GPS心跳] 车辆心跳更新失败（已降级，不影响轨迹落库）: businessId={}", truckId);
                }
            }
        }

        LocationRecord record = new LocationRecord();
        // id 走雪花不手动设置；tenant_id 由多租户插件补入
        record.setBusinessId(IdConverter.toLong(location.getBusinessId()));
        record.setBusinessType(resolveBusinessType(location.getType()));
        record.setName(location.getName());
        record.setPhone(location.getPhone());
        record.setLicensePlate(location.getLicensePlate());
        record.setLongitude(new BigDecimal(location.getLng()));
        record.setLatitude(new BigDecimal(location.getLat()));
        record.setReportTime(LocalDateTime.parse(location.getCurrentTime(), TIME_FORMATTER));
        record.setTeam(location.getTeam());
        record.setTransportTaskId(IdConverter.toLong(location.getTransportTaskId()));
        record.setCreateTime(LocalDateTime.now());
        // 坐标落库前已统一转换为 WGS84（存库口径，2026-10-17 拍板）
        record.setCoordSystem(CoordSystem.WGS84.getNumericCode());
        record.setSource(location.getSource());
        return record;
    }

    private boolean isSameNaturalPoint(LocationEntity a, LocationEntity b) {
        return a != null && b != null
                && java.util.Objects.equals(a.getBusinessId(), b.getBusinessId())
                && java.util.Objects.equals(a.getType(), b.getType())
                && java.util.Objects.equals(a.getCurrentTime(), b.getCurrentTime());
    }

    @Scheduled(fixedDelayString = "${gps.alert.offline-scan-interval-ms:60000}")
    public void scanOfflineTrucks() {
        // A-1 分布式租约：多实例部署时只让一个实例真正执行本轮扫描
        if (!tryAcquireOfflineScanLock()) {
            log.debug("[GPS心跳扫描] 其他实例已持有本轮租约，跳过");
            return;
        }
        // 系统级扫描（非某消息触发），用默认租户上下文后再调 itxinfei-logistics-base 与落离线告警
        TenantContextHolder.setTenantId(defaultTenantId);
        try {
            long heartbeatMinutes = gpsAlertSettings.heartbeatTimeoutMinutes();
            LocalDateTime threshold = LocalDateTime.now().minusMinutes(heartbeatMinutes);
            int affected = truckBaseClient.markOffline(threshold);
            if (affected < 0) {
                log.debug("[GPS心跳扫描] 调用 itxinfei-logistics-base 失败（已降级）");
            } else if (affected > 0) {
                log.info("[GPS心跳扫描] 离线车辆更新: {} 辆", affected);
                // P0-5 新增规则：心跳超时置离线落告警记录（无具体车辆明细，按批量记一条；
                // 去重由 AlarmRecordServiceImpl 的“无业务主体时间窗兜底”承担，防止每分钟刷屏）
                gpsAlertService.alert("VEHICLE_OFFLINE", (String) null,
                    String.format("车辆离线提醒: %d 辆车心跳超过 %d 分钟未上报，已置离线",
                        affected, heartbeatMinutes));
            }
        } catch (Exception e) {
            log.warn("[GPS心跳扫描] 扫描失败（已降级，不影响主流程）", e);
        } finally {
            TenantContextHolder.clear();
        }
    }

    /**
     * 尝试获取离线扫描租约：抢到返回 {@code true}。
     *
     * <p>租约时长取「扫描周期秒数」（下限 10s），且不主动删除、只靠 TTL 过期——
     * 这样全局每个扫描周期最多只有一轮真实扫描，同时实例宕机后下一轮能被别的实例接管。
     * Redis 未装配或抖动时降级为直接执行（本进程单实例口径，与围栏计数的降级口径一致）。</p>
     */
    private boolean tryAcquireOfflineScanLock() {
        if (redisTemplate == null) {
            log.debug("[GPS心跳扫描] Redis 未装配，跳过分布式租约（本地单实例口径）");
            return true;
        }
        long leaseSeconds = Math.max(10L, offlineScanIntervalMs / 1000L);
        try {
            Boolean acquired = redisTemplate.opsForValue().setIfAbsent(
                    REDIS_KEY_OFFLINE_SCAN_LOCK, "1", Duration.ofSeconds(leaseSeconds));
            return Boolean.TRUE.equals(acquired);
        } catch (Exception e) {
            log.warn("[GPS心跳扫描] 分布式租约不可用，本次直接执行（降级）", e);
            return true;
        }
    }

    /**
     * 异常检测异步提交（R-netty-005）。
     *
     * <p>检测链路含 work/base 跨服务 Feign 与告警落库，原先在 MQ 消费线程上逐点同步执行，
     * 秒级上报下远程调用耗时会直接转化为消费积压。改为投递到专用线程池：</p>
     * <ul>
     *   <li>检测用的是 {@code recentPoints} 不可变快照，不依赖锁内状态，异步执行结果一致；</li>
     *   <li>任务内自设默认租户上下文并在 finally 清理（线程复用，必须清，否则串租户）；</li>
     *   <li>池满时本点跳过检测并计数——漏一次 best-effort 告警，远低于拖垮轨迹消费链路的代价。</li>
     * </ul>
     */
    private void submitAnomalyCheck(LocationEntity location, String cacheKey, List<LocationEntity> tracePoints) {
        ThreadPoolExecutor executor = this.gpsAnomalyExecutor;
        if (executor == null) {
            // 未装配线程池（单测/降级）：保持原同步链路
            runAnomalyCheck(location, cacheKey, tracePoints);
            return;
        }
        try {
            executor.execute(() -> runAnomalyCheck(location, cacheKey, tracePoints));
        } catch (RejectedExecutionException e) {
            long rejected = anomalyRejected.incrementAndGet();
            log.warn("[GPS异常检测] 线程池已满，本点跳过检测（累计跳过 {}）: businessId={}",
                    rejected, location.getBusinessId());
        }
    }

    /** 在异常检测线程中执行：自带租户上下文，任何异常都不允许抛出到提交方 */
    private void runAnomalyCheck(LocationEntity location, String cacheKey, List<LocationEntity> tracePoints) {
        TenantContextHolder.setTenantId(defaultTenantId);
        try {
            checkAnomalies(location, cacheKey, tracePoints);
            // 进出围栏判定放在 checkAnomalies 之外：单轨迹点（缓存不足 2 点）也应当能判进/出，
            // 否则车辆第一次上报若正好跨越围栏，事件会被漏掉。
            checkFenceEntryExit(location);
            // 末端偏离判定同样不依赖「本车历史轨迹」，只依赖 work 的计划走廊，单点即可判
            checkCourierRouteDeviation(location);
        } catch (Exception e) {
            // 检测是增强项，异常只记录：此时轨迹已落库（或即将落库），不能反过来打断主流程
            log.warn("[GPS异常检测] 检测失败（已降级）: businessId={}", location.getBusinessId(), e);
        } finally {
            TenantContextHolder.clear();
        }
    }

    private void checkAnomalies(LocationEntity location, String cacheKey, List<LocationEntity> tracePoints) {
        if (tracePoints.size() < 2) {
            return;
        }
        LocationEntity prevPoint = tracePoints.get(tracePoints.size() - 2);
        checkSpeed(location, prevPoint);
        checkStayTooLong(location, cacheKey, tracePoints);
        checkGeoFence(location, tracePoints);
        checkFenceAndArrival(location);
    }

    /**
     * 围栏接入段：连续 N 次超出终点半径 → 偏航告警；进入半径 → 自动打卡（《79》卡 H-3 / TRK-01+TRK-04）
     *
     * <p>与 {@link #checkGeoFence} 的区别，别混：本方法判的是"离这张任务的终点有多远"（点到点半径，
     * 业务口径 500m）；{@code checkGeoFence} 判的是"当前点离自己前两点连成的线段有多远"（轨迹漂移），
     * 两者数据来源与阈值都不同，告警文案也刻意分开。</p>
     *
     * <p>为什么只对 truck 生效：courier 的取派件任务不带运输任务ID的到站语义，
     * 其"到场"由派件任务状态推进承担，不在本卡范围。</p>
     *
     * <p>性能：终点坐标走 {@link WorkTaskTransportClient} 的 5 分钟缓存，绝大多数点在本地命中，
     * 不产生跨服务调用；已完成打卡的任务经 {@link #arrivalStampedContains} 短路，不会反复 POST。</p>
     */
    private void checkFenceAndArrival(LocationEntity location) {
        if (!"truck".equalsIgnoreCase(location.getType())) {
            return;
        }
        Long taskId = IdConverter.toLong(location.getTransportTaskId());
        if (taskId == null) {
            return;
        }
        double curLng = parseDouble(location.getLng());
        double curLat = parseDouble(location.getLat());
        if (Double.isNaN(curLng) || Double.isNaN(curLat)) {
            return;
        }
        try {
            WorkTaskTransportClient.ArrivalTarget target = workTaskTransportClient.fetchArrivalTarget(taskId);
            if (target == null || !target.hasCoordinate()) {
                // work 不可用或任务缺终点坐标：跳过判定，不影响轨迹落库（fail-open）
                return;
            }
            double distanceMeters = calculateDistance(
                    curLat, curLng,
                    target.deliverLatitude().doubleValue(), target.deliverLongitude().doubleValue()) * 1000;
            double radiusMeters = gpsAlertSettings.arriveRadiusMeters();

            if (distanceMeters <= radiusMeters) {
                // 进圈：清偏航计数
                fenceCounterRemove(taskId);
                if (target.alreadyArrived() || arrivalStampedContains(taskId)) {
                    arrivalStampedPut(taskId);
                    return;
                }
                boolean stamped = workTaskTransportClient.markArrive(taskId);
                if (stamped) {
                    arrivalStampedPut(taskId);
                    log.info("[GPS到场打卡] 运输任务[{}]距终点{}m 内自动打卡（不替代 POD）",
                            taskId, Math.round(distanceMeters));
                }
                return;
            }

            int outsideTimes = fenceCounterIncr(taskId);
            int deviateTimes = gpsAlertSettings.fenceDeviateTimes();
            if (outsideTimes >= deviateTimes) {
                // 触发后把计数归零：下一轮需要重新连续 N 次才再报，
                // 既不会每点刷屏，也不会在真的持续偏航时只报一次
                fenceCounterReset(taskId);
                gpsAlertService.alert("DEVIATE_ROUTE", location,
                        String.format("围栏偏航提醒: 连续%d次超出终点半径（距终点%.0fm，阈值%.0fm），运输任务=%s，位置=(%s, %s)",
                                outsideTimes, distanceMeters, radiusMeters, taskId,
                                location.getLng(), location.getLat()));
            }
        } catch (Exception e) {
            // 判定链路任何异常都不允许打断轨迹落库
            log.warn("[GPS到场] 围栏/到场判定异常（已降级）: taskId={}", taskId, e);
        }
    }

    /**
     * 电子围栏进出判定（M5 / 《91》§SPEC-3.3）。
     *
     * <p>口径：对每一条围栏算「本点是否在栏内」，与上一次记录的状态比对；仅<b>状态翻转</b>时告警
     * （外→内 = {@code ENTER_FENCE(6)}，内→外 = {@code EXIT_FENCE(7)}）。首次观测默认按栏外，
     * 因此车辆带着在栏状态首次上报时会补一条进入告警——宁多一条，不漏报。
     *
     * <p>性能：围栏走 {@link ScopeBaseClient} 的 60s 全量缓存；JSON → {@link PolygonFence}
     * 的解析结果按快照引用缓存，只有缓存刷新才重建。判定本身 O(围栏数 × 环数)，dev 实测 29 条。
     *
     * <p>降级：base 不可用时缓存为空即直接返回；单点坐标缺失/非法跳过；任何异常只 log，
     * 绝不允许打断轨迹落库。
     */
    private void checkFenceEntryExit(LocationEntity location) {
        double lng = parseDouble(location.getLng());
        double lat = parseDouble(location.getLat());
        if (Double.isNaN(lng) || Double.isNaN(lat)) {
            return;
        }
        List<ScopeBaseClient.FenceView> fences = scopeBaseClient.getFences();
        if (fences.isEmpty()) {
            return;
        }
        Map<String, List<PolygonFence>> polygons = fencePolygons;
        if (fences != fenceSnapshot) {
            polygons = rebuildFencePolygons(fences);
            fenceSnapshot = fences;
            fencePolygons = polygons;
        }
        for (Map.Entry<String, List<PolygonFence>> entry : polygons.entrySet()) {
            boolean inside = false;
            for (PolygonFence fence : entry.getValue()) {
                if (fence.contains(lng, lat)) {
                    inside = true;
                    break;
                }
            }
            boolean wasInside = fenceStateIsInside(entry.getKey());
            if (inside == wasInside) {
                continue;
            }
            fenceStatePut(entry.getKey(), inside);
            Long fenceId = fenceIdOf(entry.getKey());
            String plate = location.getLicensePlate() == null ? location.getBusinessId() : location.getLicensePlate();
            String message = String.format("%s提醒: 车辆/快递员=%s, 围栏=%s, 位置=(%s, %s)",
                    inside ? "进入围栏" : "离开围栏", plate, entry.getKey(), location.getLng(), location.getLat());
            gpsAlertService.alert(inside ? "ENTER_FENCE" : "EXIT_FENCE", location, fenceId, message);
        }
    }

    /** 快照变化时重建解析缓存：逐围栏逐环构造 PolygonFence，坏环跳过（不因单条脏数据整体失效） */
    private Map<String, List<PolygonFence>> rebuildFencePolygons(List<ScopeBaseClient.FenceView> fences) {
        Map<String, List<PolygonFence>> parsed = new HashMap<>();
        for (ScopeBaseClient.FenceView fence : fences) {
            if (!fence.hasPoints()) {
                continue;
            }
            List<PolygonFence> rings = new ArrayList<>();
            for (int ringIndex = 0; ringIndex < fence.mutiPoints().size(); ringIndex++) {
                JSONArray ring = fence.mutiPoints().getJSONArray(ringIndex);
                if (ring == null || ring.size() < 3) {
                    continue;
                }
                try {
                    rings.add(new PolygonFence(toRingMaps(ring)));
                } catch (Exception e) {
                    log.warn("[围栏进出] 围栏 {} 第 {} 环坐标非法，已跳过: {}", fence.key(), ringIndex, e.getMessage());
                }
            }
            if (!rings.isEmpty()) {
                parsed.put(fence.key(), rings);
            }
        }
        return parsed;
    }

    /** JSONArray 环 → PolygonFence 需要的 List<Map>（键固定 lng/lat） */
    private static List<Map> toRingMaps(JSONArray ring) {
        List<Map> points = new ArrayList<>(ring.size());
        for (int i = 0; i < ring.size(); i++) {
            JSONObject point = ring.getJSONObject(i);
            if (point == null) {
                continue;
            }
            Map<String, Object> map = new HashMap<>(2);
            map.put("lng", point.get("lng"));
            map.put("lat", point.get("lat"));
            points.add(map);
        }
        return points;
    }

    /** 从状态键 "source:id" 取回原始围栏id（落库用）；解析失败返回 null */
    private static Long fenceIdOf(String fenceKey) {
        int idx = fenceKey.indexOf(':');
        if (idx < 0) {
            return null;
        }
        try {
            return Long.parseLong(fenceKey.substring(idx + 1));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * 超速检测的时间差下限（秒）：低于该值视为设备上报噪声/时钟漂移，跳过检测。
     * 根因（2026-12-10 修复）：原实现只要求 timeDiffSeconds > 0，GPS 逐点噪声在
     * 1~2 秒窗口内被放大成 1000+ km/h 的假超速告警（如"速度=1215.1km/h"）。
     * 车辆位移 300 米在 1 秒内物理不可能成立，属设备/链路缺陷而非真实超速。
     */
    private static final long SPEED_MIN_TIME_DIFF_SECONDS = 10L;

    private void checkSpeed(LocationEntity current, LocationEntity previous) {
        if (current.getLng() == null || current.getLat() == null
                || previous.getLng() == null || previous.getLat() == null) {
            return;
        }
        try {
            double currentLng = Double.parseDouble(current.getLng());
            double currentLat = Double.parseDouble(current.getLat());
            double prevLng = Double.parseDouble(previous.getLng());
            double prevLat = Double.parseDouble(previous.getLat());
            double distanceKm = calculateDistance(prevLat, prevLng, currentLat, currentLng);
            long timeDiffSeconds = parseTimeDiffSeconds(current.getCurrentTime(), previous.getCurrentTime());
            if (timeDiffSeconds >= SPEED_MIN_TIME_DIFF_SECONDS && timeDiffSeconds < 300) {
                double speedKmh = (distanceKm / timeDiffSeconds) * 3600;
                double limitKmh = gpsAlertSettings.speedLimitKmh();
                if (speedKmh > limitKmh) {
                    gpsAlertService.alert("SPEED_OVER", current,
                        String.format("超速提醒: 速度=%.1fkm/h, 阈值=%.0fkm/h, 位置=(%s, %s)",
                            speedKmh, limitKmh, current.getLng(), current.getLat()));
                }
            }
        } catch (NumberFormatException e) {
            log.debug("[GPS消费] 坐标或时间格式解析失败，跳过超速检测");
        }
    }

    private void checkStayTooLong(LocationEntity current, String cacheKey, List<LocationEntity> tracePoints) {
        int checkSize = Math.min(gpsAlertSettings.stayCheckWindow(), tracePoints.size());
        if (checkSize < 2) {
            return;
        }
        List<LocationEntity> recentPoints = tracePoints.subList(tracePoints.size() - checkSize, tracePoints.size());
        LocationEntity first = recentPoints.get(0);
        LocationEntity last = recentPoints.get(checkSize - 1);
        try {
            long stayMinutes = ChronoUnit.MINUTES.between(
                LocalDateTime.parse(first.getCurrentTime(), TIME_FORMATTER),
                LocalDateTime.parse(last.getCurrentTime(), TIME_FORMATTER)
            );
            double lngDiff = Math.abs(Double.parseDouble(last.getLng()) - Double.parseDouble(first.getLng()));
            double latDiff = Math.abs(Double.parseDouble(last.getLat()) - Double.parseDouble(first.getLat()));
            long stayLimitMinutes = gpsAlertSettings.stayThresholdMinutes();
            double positionTolerance = gpsAlertSettings.stayPositionThreshold();
            if (stayMinutes > stayLimitMinutes
                    && lngDiff < positionTolerance
                    && latDiff < positionTolerance) {
                gpsAlertService.alert("STAY_TOO_LONG", current,
                        String.format("长时间停留提醒: 停留时长=%d分钟, 位置=(%s, %s)",
                        stayMinutes, current.getLng(), current.getLat()));
                // M7：停留命中即持久化（只对车辆；快递员无停留点表语义），best-effort
                persistStayPoint(current, recentPoints, first, last);
            }
        } catch (Exception e) {
            log.debug("[GPS消费] 时间格式解析失败，跳过停留检测");
        }
    }

    /**
     * 停留点持久化（M7 第一批）：把命中停留的窗口事实交给 {@link IStayPointService}，
     * 由它做去重、滚动刷新与类型推断。
     *
     * <p>坐标说明：{@code recentPoints} 里的点已在 {@link #buildLocationRecord} 落库边界统一为
     * WGS84（入参对象被就地改写后进了 TRACE_CACHE），所以窗口平均中心直接就是存库口径，
     * 不需要再走一次坐标系转换。</p>
     *
     * <p>为什么整段吞异常：本方法在 GPS 消费链路的异步检测线程里，落库失败只应该少一条停留记录，
     * 绝不能向上冒泡打断轨迹落库与后续告警判定。</p>
     */
    private void persistStayPoint(LocationEntity current, List<LocationEntity> window,
                                  LocationEntity first, LocationEntity last) {
        if (!"truck".equalsIgnoreCase(current.getType())) {
            return;
        }
        try {
            LocalDateTime startTime = LocalDateTime.parse(first.getCurrentTime(), TIME_FORMATTER);
            LocalDateTime endTime = LocalDateTime.parse(last.getCurrentTime(), TIME_FORMATTER);
            double[] center = averageCenter(window);
            int faultCount = countVehicleBreakdowns(current.getBusinessId(), startTime, endTime);
            stayPointService.persistRealtime(new StayPointCandidate(
                    current.getBusinessId(),
                    current.getLicensePlate(),
                    startTime,
                    endTime,
                    center[0],
                    center[1],
                    faultCount));
        } catch (Exception e) {
            log.debug("[GPS消费] 停留点持久化跳过（best-effort）: businessId={}, err={}",
                    current.getBusinessId(), e.getMessage());
        }
    }

    /** 窗口坐标平均值（WGS84）；空窗口返回 NaN，调用方需容忍 */
    private double[] averageCenter(List<LocationEntity> window) {
        double sumLng = 0.0;
        double sumLat = 0.0;
        int count = 0;
        for (LocationEntity point : window) {
            double lng = parseDouble(point.getLng());
            double lat = parseDouble(point.getLat());
            if (Double.isNaN(lng) || Double.isNaN(lat)) {
                continue;
            }
            sumLng += lng;
            sumLat += lat;
            count++;
        }
        if (count == 0) {
            return new double[]{Double.NaN, Double.NaN};
        }
        return new double[]{sumLng / count, sumLat / count};
    }

    /**
     * 停留区间内的「车辆故障」上报条数（alarm_type=13，VEHICLE_BREAKDOWN）。
     *
     * <p>规格 §SPEC-3.6 写的 FAULT(2) 与现状不符——码 2 是 STAY_TOO_LONG（停留本身），
     * 真正的一线上报故障码是 13；照抄规格会把每次停留都判成故障。这里以枚举为准。</p>
     */
    private int countVehicleBreakdowns(String truckId, LocalDateTime start, LocalDateTime end) {
        Long id = IdConverter.toLong(truckId);
        if (id == null || start == null || end == null) {
            return 0;
        }
        LambdaQueryWrapper<AlarmRecord> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(AlarmRecord::getTruckId, id)
                .eq(AlarmRecord::getAlarmType, AlarmTypeEnum.VEHICLE_BREAKDOWN.getCode())
                .ge(AlarmRecord::getAlarmTime, start)
                .le(AlarmRecord::getAlarmTime, end);
        Long count = alarmRecordMapper.selectCount(wrapper);
        return count == null ? 0 : count.intValue();
    }

    private void checkGeoFence(LocationEntity location, List<LocationEntity> tracePoints) {
        if (tracePoints == null || tracePoints.size() < 3) {
            return;
        }
        double curLng = parseDouble(location.getLng());
        double curLat = parseDouble(location.getLat());
        if (Double.isNaN(curLng) || Double.isNaN(curLat)) {
            return;
        }
        LocationEntity p1 = tracePoints.get(tracePoints.size() - 3);
        LocationEntity p2 = tracePoints.get(tracePoints.size() - 2);
        double p1Lng = parseDouble(p1.getLng());
        double p1Lat = parseDouble(p1.getLat());
        double p2Lng = parseDouble(p2.getLng());
        double p2Lat = parseDouble(p2.getLat());
        if (Double.isNaN(p1Lng) || Double.isNaN(p1Lat) || Double.isNaN(p2Lng) || Double.isNaN(p2Lat)) {
            return;
        }
        double deviateKm = distancePointToSegmentKm(curLng, curLat, p1Lng, p1Lat, p2Lng, p2Lat);
        double deviateLimitKm = gpsAlertSettings.deviateThresholdKm();
        if (deviateKm > deviateLimitKm) {
            gpsAlertService.alert("DEVIATE_ROUTE", location,
                String.format("偏离路线提醒: 距历史轨迹%.1fkm, 阈值%.1fkm, 位置=(%s, %s), 运输任务=%s",
                    deviateKm, deviateLimitKm, location.getLng(), location.getLat(),
                    location.getTransportTaskId()));
        }
    }

    /**
     * 末端偏离判定（《109》§SPEC-3 / M3 缺口 6）。
     *
     * <p>口径：取 work 返回的「当前剩余停靠点」作计划走廊，算本轨迹点到走廊的最短距离；
     * 连续 N 个点超过阈值（默认 500m）即发 {@code COURIER_ROUTE_DEVIATE}，由 dispatch 重排。</p>
     *
     * <p>为什么只对 courier 生效：{@code checkFenceAndArrival} 的终点半径语义只适用于干线运输任务
     * （truck + transportTaskId）；快递员的"计划"是手中取派件任务的执行顺序，两者不是一回事。</p>
     *
     * <p>坐标系：{@code sys_org} 坐标按百度 BD09（与 {@code BaiduGeoClient.geocode/drivingDistance} 同口径），
     * 而轨迹落库前已统一为 WGS84，判定前先把轨迹点转 BD09，否则国内有 ~500m 系统性偏移会持续误报。
     * 若日后确认网点坐标改为 GCJ-02，只需把这里的 {@code wgs84ToBd09} 换成 {@code wgs84ToGcj02}。</p>
     *
     * <p>降级：开关关闭、无 courierId、坐标非法、work 不可用、路线为空——一律跳过，
     * 绝不影响轨迹落库与其余检测。</p>
     */
    private void checkCourierRouteDeviation(LocationEntity location) {
        if (!gpsAlertSettings.courierRouteRecalcEnabled()) {
            return;
        }
        if (!"courier".equalsIgnoreCase(location.getType())) {
            return;
        }
        Long courierId = IdConverter.toLong(location.getBusinessId());
        if (courierId == null) {
            return;
        }
        double lng = parseDouble(location.getLng());
        double lat = parseDouble(location.getLat());
        if (Double.isNaN(lng) || Double.isNaN(lat)) {
            return;
        }
        try {
            List<WorkCourierRouteClient.RoutePoint> route =
                    workCourierRouteClient.fetchRoutePoints(courierId);
            double minMeters = minDistanceToCorridorMeters(lng, lat, route);
            if (minMeters < 0) {
                // 没有可用走廊（无任务/全无坐标）：判不了就不判
                return;
            }
            double threshold = gpsAlertSettings.courierDeviateThresholdMeters();
            if (minMeters <= threshold) {
                courierDeviateCounterReset(courierId);
                return;
            }
            int times = courierDeviateCounterIncr(courierId);
            int needTimes = gpsAlertSettings.courierDeviateTimes();
            if (times >= needTimes) {
                // 归零：下一轮需重新连续 N 次才再触发，既防每点刷屏，也不在持续偏离时只报一次
                courierDeviateCounterReset(courierId);
                String message = String.format(
                        "快递员偏离计划路线: 连续%d次距计划走廊%.0fm（阈值%.0fm），位置=(%s, %s)",
                        times, minMeters, threshold, location.getLng(), location.getLat());
                courierRouteDeviatePublisher.publishDeviation(
                        courierId, IdConverter.toLong(location.getTransportTaskId()), minMeters, message);
            }
        } catch (Exception e) {
            log.warn("[末端偏离] 判定异常（已降级）: courierId={}", courierId, e);
        }
    }

    /**
     * 轨迹点到计划走廊的最短距离（米）。
     *
     * @return 最短距离；走廊不可用（空/无有效坐标）返回 -1
     */
    private double minDistanceToCorridorMeters(double lng, double lat,
                                               List<WorkCourierRouteClient.RoutePoint> route) {
        if (route == null || route.isEmpty()) {
            return -1;
        }
        // 统一到 BD09 再比：sys_org 坐标为百度口径，轨迹为 WGS84
        double[] bd09 = CoordTransform.wgs84ToBd09(lng, lat);
        double pointLng = bd09[0];
        double pointLat = bd09[1];

        List<double[]> corridor = new ArrayList<>();
        for (WorkCourierRouteClient.RoutePoint point : route) {
            double pLng = parseDouble(point.lng());
            double pLat = parseDouble(point.lat());
            if (Double.isNaN(pLng) || Double.isNaN(pLat)) {
                continue;
            }
            corridor.add(new double[]{pLng, pLat});
        }
        if (corridor.isEmpty()) {
            return -1;
        }
        if (corridor.size() == 1) {
            return GeoMath.haversineMeters(pointLng, pointLat, corridor.get(0)[0], corridor.get(0)[1]);
        }
        double min = Double.MAX_VALUE;
        for (int i = 0; i + 1 < corridor.size(); i++) {
            double[] from = corridor.get(i);
            double[] to = corridor.get(i + 1);
            double meters = GeoMath.pointToSegmentMeters(pointLng, pointLat, from[0], from[1], to[0], to[1]);
            if (meters < min) {
                min = meters;
            }
        }
        return min;
    }

    /** 快递员连续偏离计数 +1（Redis 优先，本地降级） */
    private int courierDeviateCounterIncr(Long courierId) {
        if (redisTemplate == null) {
            return localCourierDeviateCounter.merge(courierId, 1, Integer::sum);
        }
        try {
            Long value = redisTemplate.opsForValue().increment(REDIS_KEY_COURIER_DEVIATE_COUNTER + courierId);
            redisTemplate.expire(REDIS_KEY_COURIER_DEVIATE_COUNTER + courierId,
                    FENCE_STATE_TTL_MS, TimeUnit.MILLISECONDS);
            return value == null ? 1 : value.intValue();
        } catch (Exception e) {
            log.warn("[末端偏离] Redis 计数失败，降级本地内存: courierId={}", courierId, e);
            return localCourierDeviateCounter.merge(courierId, 1, Integer::sum);
        }
    }

    /** 归零/移除快递员连续偏离计数 */
    private void courierDeviateCounterReset(Long courierId) {
        if (redisTemplate == null) {
            localCourierDeviateCounter.put(courierId, 0);
            return;
        }
        try {
            redisTemplate.delete(REDIS_KEY_COURIER_DEVIATE_COUNTER + courierId);
            localCourierDeviateCounter.remove(courierId);
        } catch (Exception e) {
            log.warn("[末端偏离] Redis 清零失败，降级本地内存: courierId={}", courierId, e);
            localCourierDeviateCounter.put(courierId, 0);
        }
    }

    private double parseDouble(String value) {
        try {
            return Double.parseDouble(value);
        } catch (Exception e) {
            return Double.NaN;
        }
    }

    private double distancePointToSegmentKm(double px, double py, double ax, double ay, double bx, double by) {
        double latScale = 111.0;
        double lngScale = 111.0 * Math.cos(Math.toRadians((py + ay + by) / 3.0));
        double pX = px * lngScale, pY = py * latScale;
        double aX = ax * lngScale, aY = ay * latScale;
        double bX = bx * lngScale, bY = by * latScale;
        double abX = bX - aX, abY = bY - aY;
        double apX = pX - aX, apY = pY - aY;
        double abLenSq = abX * abX + abY * abY;
        if (abLenSq <= 0) {
            return Math.sqrt(apX * apX + apY * apY);
        }
        double t = (apX * abX + apY * abY) / abLenSq;
        t = Math.max(0, Math.min(1, t));
        double footX = aX + t * abX;
        double footY = aY + t * abY;
        double dx = pX - footX, dy = pY - footY;
        return Math.sqrt(dx * dx + dy * dy);
    }

    private long parseTimeDiffSeconds(String currentTimeStr, String prevTimeStr) {
        try {
            LocalDateTime current = LocalDateTime.parse(currentTimeStr, TIME_FORMATTER);
            LocalDateTime prev = LocalDateTime.parse(prevTimeStr, TIME_FORMATTER);
            return ChronoUnit.SECONDS.between(prev, current);
        } catch (Exception e) {
            log.debug("[GPS消费] 时间解析失败: current={}, prev={}", currentTimeStr, prevTimeStr);
            return -1;
        }
    }

    private double calculateDistance(double lat1, double lng1, double lat2, double lng2) {
        double earthRadius = 6371.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLng = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        return earthRadius * c;
    }

    public String getTraceCacheStats() {
        return String.format("轨迹点总数: %d, 缓存业务对象数: %d", TRACE_COUNT.get(), TRACE_CACHE.size());
    }
}

package com.itxinfei.logistics.service;

import com.itxinfei.logistics.DTO.DriverJobDTO;
import com.itxinfei.logistics.entity.RoutePlanEntity;
import com.itxinfei.logistics.event.DriverRouteChangeNotice;
import com.itxinfei.logistics.event.RouteRecalcKeys;
import com.itxinfei.logistics.feign.NotifyFeign;
import com.itxinfei.logistics.metrics.RouteRecalcMetrics;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 司机端改道通知（M3《113》§SPEC-3.2.1，口径：站内信 + Redis 待推箱）。
 *
 * <p>路线重算生效后调用一次，做两件事：</p>
 * <ol>
 *   <li>把改道摘要写进 Redis 待推箱 {@code lastRouteUpdate:{driverId}}（TTL 7 天），
 *       司机端重连/再进 App 拉最后一次改道用于补发弹窗；</li>
 *   <li>经 {@link NotifyFeign} 投一条调度指令类站内信（type=2、需回执），
 *       消息中心展示与「确认收到」都在既有站内信体系内完成。</li>
 * </ol>
 *
 * <p>两步都是「尽量送达」语义：任何异常只告警不抛——线路已经切成功了，
 * 不能因为通知失败让调度端看到生效异常。司机解析不到时同样跳过（排线未关联作业单）。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
@Slf4j
@Service
public class DriverRouteNotifyService {

    /** 接收人类型：sys_user（auth 侧口径） */
    private static final int RECEIVER_TYPE_USER = 1;
    /** 消息类别：调度指令（auth 侧口径） */
    private static final int TYPE_DISPATCH_CMD = 2;

    @Autowired
    private com.itxinfei.logistics.feign.DriverJobFeign driverJobFeign;

    @Autowired
    private NotifyFeign notifyFeign;

    @Autowired
    private StringRedisTemplate redisTemplate;

    /** 与 MQ 监听器同款的 Jackson 3 mapper */
    @Autowired
    @Qualifier("jacksonJsonMapper")
    private ObjectMapper objectMapper;

    /** M3 业务指标：站内信投递成功/失败计数（待推箱失败不计入，口径见 RouteRecalcMetrics） */
    @Autowired
    private RouteRecalcMetrics routeRecalcMetrics;

    /**
     * 投递改道通知（待推箱 + 站内信）
     *
     * @param plan          已生效的排线（line_id 在库中已切、route_version 已递增；入参实体是生效前装载的）
     * @param routeVersion  生效后的版本号（由调用方算好，避免用实体的旧值）
     * @param oldDistance   原线路里程(km)，可空
     * @param newDistance   新线路里程(km)，可空
     * @param oldMinutes    原线路预计时长(分钟)，可空
     * @param newMinutes    新线路预计时长(分钟)，可空
     * @param reason        触发原因码
     */
    public void notifyRouteChanged(RoutePlanEntity plan, Integer routeVersion,
                                  BigDecimal oldDistance, BigDecimal newDistance,
                                  Integer oldMinutes, Integer newMinutes, String reason) {
        Long driverId = resolveDriverId(plan);
        if (driverId == null) {
            log.warn("[改道通知] 未解析到司机，跳过: planId={}, workTaskId={}", plan.getId(), plan.getWorkTaskId());
            return;
        }
        // plan 是生效前装载的实体：line_id 仍是原线路，pending_line_id 是新生效线路
        DriverRouteChangeNotice notice = new DriverRouteChangeNotice(
                plan.getId(), plan.getPlanNo(), routeVersion,
                plan.getLineId(), plan.getPendingLineId(),
                reduction(oldDistance, newDistance),
                reduction(oldMinutes, newMinutes),
                reason, LocalDateTime.now());

        writePendingBox(driverId, notice);
        pushInSite(driverId, notice);
    }

    /**
     * 写 Redis 待推箱：key {@code lastRouteUpdate:{driverId}}，值为通知 JSON
     */
    private void writePendingBox(Long driverId, DriverRouteChangeNotice notice) {
        try {
            String key = RouteRecalcKeys.LAST_ROUTE_UPDATE_KEY_PREFIX + driverId;
            redisTemplate.opsForValue().set(key, objectMapper.writeValueAsString(notice),
                    RouteRecalcKeys.LAST_ROUTE_UPDATE_TTL);
        } catch (Exception e) {
            log.warn("[改道通知] 待推箱写入失败（不阻断）: driverId={}", driverId, e);
        }
    }

    /**
     * 投站内信：type=2 调度指令、businessType=ROUTE_RECALCULATED、node=ROUTE_CHANGED、需回执
     */
    private void pushInSite(Long driverId, DriverRouteChangeNotice notice) {
        try {
            Boolean pushed = notifyFeign.push(RECEIVER_TYPE_USER, driverId, TYPE_DISPATCH_CMD,
                    RouteRecalcKeys.BUSINESS_TYPE_ROUTE_CHANGED, notice.routePlanId(),
                    RouteRecalcKeys.NODE_ROUTE_CHANGED, notice.titleText(), notice.contentText(), true);
            routeRecalcMetrics.recordPushSuccess();
            log.info("[改道通知] 站内信投递结果: driverId={}, planId={}, pushed={}",
                    driverId, notice.routePlanId(), pushed);
        } catch (Exception e) {
            routeRecalcMetrics.recordPushFail();
            log.warn("[改道通知] 站内信投递异常（不阻断）: driverId={}, planId={}",
                    driverId, notice.routePlanId(), e);
        }
    }

    /**
     * 解析排线对应的司机（sys_user.id）：按运输任务查司机作业单，取第一条有 driverId 的
     */
    private Long resolveDriverId(RoutePlanEntity plan) {
        if (plan.getWorkTaskId() == null) {
            return null;
        }
        try {
            List<DriverJobDTO> jobs = driverJobFeign.findAllByTaskTransportIds(List.of(plan.getWorkTaskId()));
            if (jobs == null || jobs.isEmpty()) {
                return null;
            }
            return jobs.stream()
                    .map(DriverJobDTO::getDriverId)
                    .filter(java.util.Objects::nonNull)
                    .findFirst()
                    .orElse(null);
        } catch (Exception e) {
            log.warn("[改道通知] 查询司机作业单失败（降级跳过）: planId={}, workTaskId={}",
                    plan.getId(), plan.getWorkTaskId(), e);
            return null;
        }
    }

    /** 节省量 = 原 - 新；任一为空或结果为负都返回 null（负值说明新路线更长，文案不渲染） */
    private BigDecimal reduction(BigDecimal oldVal, BigDecimal newVal) {
        if (oldVal == null || newVal == null) {
            return null;
        }
        BigDecimal diff = oldVal.subtract(newVal);
        return diff.signum() > 0 ? diff : null;
    }

    private Integer reduction(Integer oldVal, Integer newVal) {
        if (oldVal == null || newVal == null) {
            return null;
        }
        int diff = oldVal - newVal;
        return diff > 0 ? diff : null;
    }
}

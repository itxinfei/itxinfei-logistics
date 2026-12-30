package com.itxinfei.logistics.service;

import com.alibaba.fastjson2.JSON;
import com.itxinfei.logistics.controller.support.IdConverter;
import com.itxinfei.logistics.config.GpsAlertSettings;
import com.itxinfei.logistics.entity.AlarmRecord;
import com.itxinfei.logistics.event.RouteRecalcRequiredEvent;
import com.itxinfei.logistics.entity.LocationEntity;
import com.itxinfei.logistics.enums.AlarmTypeEnum;
import com.itxinfei.logistics.utils.TextTruncator;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

/**
 * GPS 异常告警服务
 *
 * <p>超速、长时间停留等异常检测结果统一通过本组件发出告警。
 * 告警通道（可扩展）：
 * <ol>
 *   <li><b>日志</b>：始终记录 error 级别告警日志；</li>
 *   <li><b>落库</b>：写入 iot_alarm_record（best effort，失败仅 log，不影响 GPS 主消费链路；
 *       同一运输任务 + 告警类型存在未处理记录时不重复插入）；</li>
 *   <li><b>HTTP Webhook</b>：配置 {@code gps.alert.webhook-url} 后，将告警推送到外部通知网关
 *       （可对接钉钉/企业微信/自建通知中心，再由网关转发邮件/短信）。</li>
 * </ol>
 * 未配置 Webhook 时仅记录日志与落库，不影响主流程。</p>
 */
@Slf4j
@Component
public class GpsAlertService {

    /**
     * 告警阈值运行期读取（告警开关 / Webhook 地址走 sys_config，管理端可改，30 秒内生效）
     */
    @Autowired
    private GpsAlertSettings gpsAlertSettings;

    /**
     * 告警落库 Service
     */
    @Autowired
    private IAlarmRecordService alarmRecordService;

    /**
     * 路径重算触发事件发布器（M3）：偏离/ETA 告警「新落库」才发，避免幂等窗口内重复触发
     */
    @Autowired
    private RouteAlarmEventPublisher routeAlarmEventPublisher;

    /** Webhook 推送用：必须带超时，外部 URL 挂起不能拖死 MQ 消费线程（R-netty-002） */
    private final RestTemplate restTemplate = buildRestTemplate();

    private static RestTemplate buildRestTemplate() {
        org.springframework.http.client.SimpleClientHttpRequestFactory factory =
                new org.springframework.http.client.SimpleClientHttpRequestFactory();
        // 与 TruckBaseClient 同口径：连接 3s / 读取 5s
        factory.setConnectTimeout(3000);
        factory.setReadTimeout(5000);
        return new RestTemplate(factory);
    }

    /**
     * 告警内容列长度（iot_alarm_record.alarm_content 为 VARCHAR(255)）
     */
    private static final int ALARM_CONTENT_MAX_LENGTH = 255;

    /**
     * 发出告警（带轨迹上下文，推荐使用；无围栏维度）
     *
     * @param alertType 告警类型（SPEED_OVER、STAY_TOO_LONG、DEVIATE_ROUTE、VEHICLE_OFFLINE、ENTER_FENCE、EXIT_FENCE）
     * @param location  触发告警的轨迹点（提供运输任务、车辆/司机、经纬度上下文）
     * @param message   告警内容
     */
    public void alert(String alertType, LocationEntity location, String message) {
        alert(alertType, location, null, message);
    }

    /**
     * 发出告警（带围栏维度，进出围栏专用）
     *
     * @param fenceId 触发告警的围栏id（base_org_scope.id / base_courier_scope.id）；
     *                非围栏告警传 null
     */
    public void alert(String alertType, LocationEntity location, Long fenceId, String message) {
        String businessId = location == null ? null : location.getBusinessId();

        // 1. 日志告警（始终记录）
        log.error("[GPS告警] type={}, businessId={}, fenceId={}, message={}", alertType, businessId, fenceId, message);

        // 总开关关闭时连落库一起停，避免「关了还在写表」（R-netty-017）
        if (!gpsAlertSettings.enabled()) {
            return;
        }

        // 2. 落库告警（best effort：失败只 log，不影响 GPS 主消费链路）
        boolean inserted = persistAlarm(alertType, location, fenceId, message);

        // 2.1 路径重算触发（M3）：仅「新落库的」偏离/ETA 告警发事件，幂等窗口内的重复命中不发
        if (inserted && routeAlarmEventPublisher.supportsRecalc(alertType) && location != null) {
            Long taskId = IdConverter.toLong(location.getTransportTaskId());
            // businessId 按上报类型可能是车辆或司机（courier），重算只用任务维度关联排线，另一个仅作展示
            Long truckOrDriverId = IdConverter.toLong(location.getBusinessId());
            routeAlarmEventPublisher.publishRequired(taskId, truckOrDriverId, alertType,
                    message, null);
        }

        // 3. HTTP Webhook 推送（可选）
        pushWebhook(alertType, businessId, message);
    }

    /** Webhook 推送：外部地址挂起不能拖死 MQ 消费线程（R-netty-002），失败只记不抛 */
    private void pushWebhook(String alertType, String businessId, String message) {
        String webhookUrl = gpsAlertSettings.webhookUrl();
        if (webhookUrl == null || webhookUrl.trim().isEmpty()) {
            return;
        }
        try {
            Map<String, Object> payload = new HashMap<>();
            payload.put("alertType", alertType);
            payload.put("businessId", businessId);
            payload.put("message", message);
            payload.put("time", LocalDateTime.now().toString());

            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            HttpEntity<String> entity = new HttpEntity<>(JSON.toJSONString(payload), headers);
            restTemplate.postForEntity(webhookUrl, entity, String.class);
            log.info("[GPS告警] Webhook 推送成功: type={}, businessId={}", alertType, businessId);
        } catch (Exception e) {
            log.warn("[GPS告警] Webhook 推送失败: type={}, businessId={}", alertType, businessId, e);
        }
    }

    /**
     * 发出告警（无轨迹上下文，兼容旧调用）
     *
     * @param alertType  告警类型（如 SPEED_OVER、STAY_TOO_LONG）
     * @param businessId 业务ID（车辆/快递员ID）
     * @param message    告警内容
     */
    public void alert(String alertType, String businessId, String message) {
        alert(alertType, buildSimpleContext(businessId), message);
    }

    /**
     * 预计时效偏离告警（《79》卡 H-2 / DSP-05 ETA）
     *
     * <p>与 {@code DEVIATE_ROUTE} 是<b>两个独立类型</b>：本方法是时间维度（计划到达时间已过仍不到），
     * 偏航是空间维度（车没走在计划的路上）。二者可同时成立，合并会丢掉"是绕路还是堵车"的判断依据。</p>
     *
     * <p>无坐标：ETA 告警来自任务计划数据而非某个轨迹点，所以只带任务/车辆标识，
     * 经纬度留空（{@code iot_alarm_record} 允许为空，告警中心展示时按任务跳转）。</p>
     *
     * @param transportTaskId 运输任务ID
     * @param truckId         车辆ID（可空：任务未派车时只记任务维度）
     * @param message         告警内容
     * @return true=本次新落库；false=命中"同任务同类型未处理"幂等（或落库失败，均无需重试）
     */
    public boolean alertEtaDeviation(Long transportTaskId, Long truckId, String message) {
        log.error("[GPS告警] type=ETA_DEVIATION, taskId={}, message={}", transportTaskId, message);
        // 总开关关闭时连落库一起停，与 alert() 同口径，避免「关了还在写表」（R-netty-017）
        if (!gpsAlertSettings.enabled()) {
            return false;
        }
        try {
            LocalDateTime now = LocalDateTime.now();
            AlarmRecord record = new AlarmRecord();
            record.setAlarmType(AlarmTypeEnum.ETA_DEVIATION.getCode());
            record.setAlarmContent(TextTruncator.truncate(message, ALARM_CONTENT_MAX_LENGTH));
            record.setAlarmTime(now);
            record.setStatus(0);
            record.setCreateTime(now);
            record.setTransportTaskId(transportTaskId);
            record.setTruckId(truckId);
            boolean inserted = alarmRecordService.saveIfNotDuplicate(record);
            if (inserted) {
                routeAlarmEventPublisher.publishRequired(transportTaskId, truckId,
                        RouteRecalcRequiredEvent.REASON_ETA, record.getAlarmContent(), null);
            }
            return inserted;
        } catch (Exception e) {
            // 与轨迹告警同口径：落库失败只记录，不影响调用方（dispatch 任务是批量扫描）
            log.warn("[GPS告警] ETA 偏离告警落库失败（已降级）: taskId={}", transportTaskId, e);
            return false;
        }
    }

    /**
     * 将仅有 businessId 的旧调用包装为轨迹上下文
     *
     * @param businessId 业务ID
     * @return 最小上下文（businessId 同时作为车辆/司机id，类型未知时不区分）
     */
    private LocationEntity buildSimpleContext(String businessId) {
        if (businessId == null || businessId.trim().isEmpty()) {
            return null;
        }
        LocationEntity location = new LocationEntity();
        location.setBusinessId(businessId);
        return location;
    }

    /**
     * 告警落库：组装 AlarmRecord 并走幂等写入，任何异常都只 log 不抛出
     *
     * @param alertType 告警类型（语义码，见 {@link AlarmTypeEnum}）
     * @param location  轨迹点上下文（可为 null）
     * @param fenceId   围栏id（仅 ENTER_FENCE/EXIT_FENCE，其余传 null）
     * @param message   告警内容
     * @return true=本次是新落库（调用方据此决定是否触发下游动作）；false=幂等命中/落库失败/类型未知
     */
    private boolean persistAlarm(String alertType, LocationEntity location, Long fenceId, String message) {
        try {
            // 枚举漏配时 codeOfKey 返回 null；alarm_type 为非空列，直接落库会 insert 失败被吞成
            // 「告警消失」。这里显式拦下并记录，避免静默丢失。
            Integer alarmTypeCode = AlarmTypeEnum.codeOfKey(alertType);
            if (alarmTypeCode == null) {
                log.warn("[GPS告警] 未知告警类型，跳过落库: type={}, businessId={}", alertType,
                        location == null ? null : location.getBusinessId());
                return false;
            }
            LocalDateTime now = LocalDateTime.now();
            AlarmRecord record = new AlarmRecord();
            record.setAlarmType(alarmTypeCode);
            record.setFenceId(fenceId);
            record.setAlarmContent(TextTruncator.truncate(message, ALARM_CONTENT_MAX_LENGTH));
            record.setAlarmTime(now);
            record.setStatus(0);
            record.setCreateTime(now);
            if (location != null) {
                record.setTransportTaskId(IdConverter.toLong(location.getTransportTaskId()));
                // businessId 按上报类型区分车辆/司机；类型缺失时优先按车辆记录
                if ("courier".equalsIgnoreCase(location.getType())) {
                    record.setDriverId(IdConverter.toLong(location.getBusinessId()));
                } else {
                    record.setTruckId(IdConverter.toLong(location.getBusinessId()));
                }
                record.setLongitude(parseDecimal(location.getLng()));
                record.setLatitude(parseDecimal(location.getLat()));
            }
            boolean inserted = alarmRecordService.saveIfNotDuplicate(record);
            if (inserted) {
                log.info("[GPS告警] 告警已落库: id={}, type={}", record.getId(), alertType);
            }
            return inserted;
        } catch (Exception e) {
            // 落库失败不影响 GPS 主消费链路，仅记录
            log.warn("[GPS告警] 告警落库失败（已降级，不影响主流程）: type={}", alertType, e);
            return false;
        }
    }

    /**
     * 安全解析为 BigDecimal，失败或入参为空时返回 null
     *
     * @param value 数字字符串
     * @return BigDecimal 值或 null
     */
    private BigDecimal parseDecimal(String value) {
        if (value == null || value.trim().isEmpty()) {
            return null;
        }
        try {
            return new BigDecimal(value.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}

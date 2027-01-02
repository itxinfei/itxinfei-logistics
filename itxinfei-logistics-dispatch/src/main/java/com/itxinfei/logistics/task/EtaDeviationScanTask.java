package com.itxinfei.logistics.task;

import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.common.context.TenantJobSupport;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.NettyAlarmFeign;
import com.itxinfei.logistics.feign.TransportTaskFeign;
import com.xxl.job.core.context.XxlJobHelper;
import com.xxl.job.core.handler.annotation.XxlJob;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 预计时效偏离扫描任务（《79》卡 H-2 / DSP-05 ETA）
 *
 * <p><b>干什么</b>：定时找出"计划到达时间已经过了、车还没到"的在途运输任务，
 * 逐条通知 itxinfei-logistics-netty 落一条 {@code ETA_DEVIATION} 告警，
 * 管理端告警中心即可看到"哪张任务预计要晚点"。</p>
 *
 * <p><b>为什么分三段</b>（work 出数据 → dispatch 判口径 → netty 落库）：
 * 任务表归 work、任务域口径（迟多久算异常）归调度、告警表归轨迹域。
 * 谁的表谁写，避免两个服务对同一张表各写一套去重逻辑。</p>
 *
 * <p><b>与偏航告警（DEVIATE_ROUTE）的关系</b>：两类互不触发、可同时存在。
 * 偏航由 netty 消费 GPS 轨迹时按"离线计划路线"判定（空间），
 * 本任务按"计划到达时间"判定（时间）。合并会看不出是绕路还是堵车/装卸慢。</p>
 *
 * <p><b>Cron 配置</b>：xxl-job-admin 控制台按 JobHandler {@code etaDeviationScanTask}
 * 配置（执行器组沿用 xinfei-dispatch，建议每 30 分钟一次）。
 * 重复执行安全：netty 侧按"同任务 + 同类型 + 未处理"去重，已提醒过的任务不会重复刷屏。</p>
 */
@Slf4j
@Component
public class EtaDeviationScanTask {

    @Autowired
    private TransportTaskFeign transportTaskFeign;

    @Autowired
    private NettyAlarmFeign nettyAlarmFeign;

    /**
     * 超时阈值（分钟）：计划到达时间早于 now - 该值即判为偏离。
     *
     * <p>外部化原因：不同业务线对大件/干线/城配的容忍度不同（城配 30 分钟可能就要报，
     * 干线跨省 2 小时才算异常），写死在代码里必然被要求改一次发一次版。
     * 可用 Nacos/环境变量 {@code ITXINFEI_LOGISTICS_ETA_THRESHOLD_MINUTES} 覆盖。</p>
     */
    @Value("${itxinfei-logistics.eta.deviation-threshold-minutes:60}")
    private long deviationThresholdMinutes;

    /**
     * 单次扫描上限：与 work 端 500 对齐，防止历史脏任务一次性刷出海量告警。
     */
    @Value("${itxinfei-logistics.eta.scan-limit:500}")
    private int scanLimit;

    @XxlJob("etaDeviationScanTask")
    public void runJob() {
        if (!TenantJobSupport.canRun("etaDeviationScanTask")) {
            XxlJobHelper.handleSuccess("无租户上下文，严格模式下跳过本轮");
            return;
        }
        try {
            List<Map<String, Object>> overdue = transportTaskFeign.etaOverdue(deviationThresholdMinutes, scanLimit);
            if (overdue == null || overdue.isEmpty()) {
                log.info("[ETA偏离] 阈值{}分钟，本轮无超期在途任务", deviationThresholdMinutes);
                XxlJobHelper.handleSuccess("无超期任务（阈值 " + deviationThresholdMinutes + " 分钟）");
                return;
            }

            int newAlarms = 0;
            int duplicated = 0;
            int failed = 0;
            for (Map<String, Object> row : overdue) {
                Long taskId = toLong(row.get("taskId"));
                if (taskId == null) {
                    // 数据异常不该让整轮中断，跳过并计数
                    failed++;
                    continue;
                }
                Long tenantId = toLong(row.get("tenantId"));
                if (tenantId == null || tenantId <= 0) {
                    // work 侧未回填租户：宁可记失败也不让 netty 落进回落租户 0（脏数据）
                    failed++;
                    log.warn("[ETA偏离] 任务{}缺租户标识，跳过本轮", taskId);
                    continue;
                }
                Long truckId = toLong(row.get("truckId"));
                Long delayMinutes = toLong(row.get("delayMinutes"));
                Object planArrivalTime = row.get("planArrivalTime");
                try {
                    // 本任务跨租户扫描（work 侧 @InterceptorIgnore 取全量候选），
                    // 必须逐条绑定租户，出站 Feign 才会带正确的 tenantId 头，
                    // netty 的 iot_alarm_record.tenant_id 才不会落成解析器回落值。
                    TenantContextHolder.setTenantId(tenantId);
                    Result result = nettyAlarmFeign.etaDeviation(taskId, truckId, delayMinutes,
                            planArrivalTime == null ? null : String.valueOf(planArrivalTime));
                    if (result == null || !Integer.valueOf(0).equals(result.get("code"))) {
                        failed++;
                        continue;
                    }
                    // netty 返回 data=true 表示本次新落库，false 表示命中"同任务未处理"幂等
                    if (Boolean.TRUE.equals(result.get("data"))) {
                        newAlarms++;
                    } else {
                        duplicated++;
                    }
                } catch (Exception e) {
                    // 单条失败不影响其余任务；本轮结束后若有失败，任务标记为失败以便控制台可见
                    failed++;
                    log.warn("[ETA偏离] 任务{}告警落库失败", taskId, e);
                } finally {
                    // 线程复用会串租户：无论成功/失败/幂等，本轮上下文必须清干净
                    TenantContextHolder.clear();
                }
            }

            String summary = String.format("超期任务=%d，新增告警=%d，已提醒过=%d，失败=%d（阈值 %d 分钟）",
                    overdue.size(), newAlarms, duplicated, failed, deviationThresholdMinutes);
            log.info("[ETA偏离] 扫描完成：{}", summary);
            if (failed > 0) {
                // 有失败就让控制台红一次：ETA 漏报等于运营看不到晚点，不能静默
                XxlJobHelper.handleFail(summary);
            } else {
                XxlJobHelper.handleSuccess(summary);
            }
        } catch (Exception e) {
            log.error("[ETA偏离] 任务异常", e);
            XxlJobHelper.handleFail("ETA 偏离任务异常：" + e.getMessage());
        }
    }

    /**
     * 数值安全转换：Feign 反序列化出来可能为 Integer/Long/String，统一收口。
     *
     * @param value 原始值
     * @return 转换后的 Long，无法转换返回 null
     */
    private Long toLong(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return number.longValue();
        }
        try {
            return Long.valueOf(String.valueOf(value).trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}

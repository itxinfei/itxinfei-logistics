package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.common.utils.Result;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 告警内部 Feign（《79》卡 H-2 / DSP-05 ETA），对接 itxinfei-logistics-netty /alarm。
 *
 * <p><b>为什么 dispatch 只调 netty 落告警、不自己写 iot_alarm_record</b>：
 * 该表属轨迹域（netty 是唯一写方）。dispatch 负责"按业务口径判定谁晚点了"，
 * netty 负责"按告警域口径落库与去重"，各自只写自己的表，避免两个服务对同一张表
 * 各写一套去重逻辑，久了必然出现互相打脸的重复告警。</p>
 *
 * <p>netty 没有 service-api 模块，因此沿用本仓既有做法在 dispatch 内本地声明 Feign
 * （同域的 {@code NettyTraceFeign} 已于 2026-12-26 上移 common，供 work 侧复用）。</p>
 */
@FeignClient(name = "itxinfei-logistics-netty", path = "/alarm")
public interface NettyAlarmFeign {

    /**
     * 落一条预计时效偏离告警。
     *
     * <p>幂等由 netty 侧保证：同 transportTaskId + ETA_DEVIATION + 未处理即去重，
     * 所以本方法可以被定时任务每轮重复调用，不会产生重复告警。</p>
     *
     * @param transportTaskId 运输任务ID
     * @param truckId         车辆ID（任务未派车可空）
     * @param delayMinutes    已超时分钟数
     * @param planArrivalTime 计划到达时间（字符串，仅用于告警文案，可空）
     * @return netty 统一返回体，data 为是否新落库
     */
    @PostMapping("/internal/eta-deviation")
    Result etaDeviation(@RequestParam("transportTaskId") Long transportTaskId,
                        @RequestParam(value = "truckId", required = false) Long truckId,
                        @RequestParam("delayMinutes") Long delayMinutes,
                        @RequestParam(value = "planArrivalTime", required = false) String planArrivalTime);
}

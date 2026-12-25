package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.DTO.DriverExceptionReportDTO;
import com.itxinfei.logistics.common.utils.Result;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;

/**
 * 在途异常上报 Feign 客户端（指向 itxinfei-logistics-netty）
 *
 * <p>司机端 D-57 在途异常上报：异常记录落在 itxinfei-logistics-netty 的 iot_alarm_record，
 * 司机端<b>不能直连内部服务</b>，须经此 Feign 走内部调用。</p>
 */
@FeignClient(name = "itxinfei-logistics-netty")
public interface DriverExceptionReportFeign {

    /**
     * 上报在途异常（车辆故障/货物损失/延误）
     *
     * @param dto 异常上报入参（三要素：类型+照片+备注）
     * @return itxinfei-logistics-netty 返回结果，data 为落库后的告警记录
     */
    /**
     * @param internalToken 内部令牌（R-netty-019）：与 netty 侧 itxinfei.logistics.alarm.internal-token 同键，
     *                      未配置时传空串即不带头；netty 配置了令牌后必须匹配才受理
     */
    @PostMapping("/alarm/report")
    Result report(@RequestBody DriverExceptionReportDTO dto,
                  @RequestHeader(value = "X-Internal-Token", required = false) String internalToken);
}
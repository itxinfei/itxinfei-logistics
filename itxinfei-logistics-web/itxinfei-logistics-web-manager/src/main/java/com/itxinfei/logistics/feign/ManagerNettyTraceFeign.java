package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.common.utils.Result;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * GPS 轨迹内部 Feign（C8《77》§5.2 硬约束 4：车辆最近心跳超时视为离线）
 *
 * <p>管理端配载预览需要判定候选车辆是否在线，复用 itxinfei-logistics-netty 既有公开端点 {@code /trace/latestAll}。
 * 契约与 {@code itxinfei-logistics-dispatch} 内的同名接口一致；两处都是消费方，后续应统一下沉到 service-api，
 * 当前先按各自服务边界声明，禁止改用其他口径的在线判定。</p>
 */
@FeignClient(name = "itxinfei-logistics-netty", path = "/trace")
public interface ManagerNettyTraceFeign {

    /**
     * 各业务体最新位置
     *
     * @param type 1=车辆，2=快递员
     */
    @GetMapping("/latestAll")
    Result latestAll(@RequestParam(value = "type", required = false) String type);
}

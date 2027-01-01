package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.common.utils.Result;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 车辆/快递员最新轨迹（itxinfei-logistics-netty）。
 *
 * <p>复用既有 {@code /trace/latestAll}（各车辆/快递员最新位置，含 reportTime），
 * 供调度侧判定「车辆是否在线」——GPS 心跳新鲜度口径见 {@code GpsOnlineFilter}。</p>
 *
 * <p>2026-12-26（Q-X43）：从 dispatch 上移至 common，供 work 侧人工确认闸口复用，
 * 避免「同一 GPS 在线口径在两模块各写一份」。包名保持 {@code com.itxinfei.logistics.feign}，
 * 以兼容 work 的 {@code @EnableFeignClients(basePackages = "com.itxinfei.logistics.feign")} 扫描。</p>
 *
 * @author itxinfei（心飞为你飞）
 */
@FeignClient(name = "itxinfei-logistics-netty", path = "/trace")
public interface NettyTraceFeign {

    @GetMapping("/latestAll")
    Result latestAll(@RequestParam(value = "type", required = false) String type);
}

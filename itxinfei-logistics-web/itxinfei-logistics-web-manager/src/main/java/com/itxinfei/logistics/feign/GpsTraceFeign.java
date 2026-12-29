package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.common.utils.Result;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 轨迹最新位置查询 Feign（《134》拍板 3：BFF 业务面降级端点复用 netty 设备面数据）。
 *
 * <p>与 netty 自身 {@code GET /trace/latestAll} 的区别：后者属设备协议面（DataScopeGuard 口径），
 * 本 Feign 仅供 BFF {@code GET /api/gps/latest-batch} 按 truckIds 过滤后供前端兜底轮询。</p>
 */
@FeignClient(value = "itxinfei-logistics-netty", path = "/trace")
public interface GpsTraceFeign {

    @GetMapping("/latestAll")
    Result latestAll(@RequestParam(value = "type", required = false) String type,
                     @RequestParam(value = "licensePlate", required = false) String licensePlate);
}

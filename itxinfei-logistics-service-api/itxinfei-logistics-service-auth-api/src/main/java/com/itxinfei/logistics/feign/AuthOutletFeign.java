package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.feign.dto.OutletNearbyDTO;
import com.itxinfei.logistics.feign.fallback.AuthOutletFeignFallback;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.math.BigDecimal;
import java.util.List;

/**
 * auth 自提点登录态 Feign（VLG-02 客户端「附近自提点」）。
 *
 * <p>读 auth {@code GET /outlet/nearby}（半径 km 缺省 5、最多 20 条、距离升序）；
 * 与 {@link UserFeign} 同属登录态契约，用户/租户头由公共 Feign 拦截器透传。
 * 返回类型是拆包后的 data（auth v1 字符串码 "00000" 由公共拆包转换器放行并剥壳）；降级返回 null。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@FeignClient(value = "itxinfei-logistics-auth", contextId = "authOutletFeign",
        path = "/outlet", fallback = AuthOutletFeignFallback.class)
public interface AuthOutletFeign {

    /**
     * 附近自提点（按经纬度 + 半径）。
     */
    @GetMapping("/nearby")
    List<OutletNearbyDTO> nearby(@RequestParam("latitude") BigDecimal latitude,
                                                @RequestParam("longitude") BigDecimal longitude,
                                                @RequestParam(value = "radiusKm", required = false) BigDecimal radiusKm);
}

package com.itxinfei.logistics.feign.fallback;

import com.itxinfei.logistics.feign.AuthOutletFeign;
import com.itxinfei.logistics.feign.dto.OutletNearbyDTO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;

/**
 * auth 自提点 Feign 熔断降级（VLG-02 客户端「附近自提点」）。
 *
 * <p>展示型查询：auth 不可用时返回空列表，客户端呈现空态与重试入口，不报 500。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@Slf4j
@Component
public class AuthOutletFeignFallback implements AuthOutletFeign {

    @Override
    public List<OutletNearbyDTO> nearby(BigDecimal latitude, BigDecimal longitude, BigDecimal radiusKm) {
        log.warn("[自提点降级] auth 不可用，附近自提点返回 null: latitude={}, longitude={}, radiusKm={}",
                latitude, longitude, radiusKm);
        return null;
    }
}

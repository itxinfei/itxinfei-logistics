package com.itxinfei.logistics.support.courier;

import com.itxinfei.logistics.config.CourierProviderProperties;
import com.itxinfei.logistics.support.courier.model.WaybillCreateRequest;
import com.itxinfei.logistics.support.courier.model.WaybillCreateResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 快递 100 渠道适配器（111《111》§SPEC-2.2 MVP 渠道）。
 *
 * <p><b>当前状态：接口与配置就位，取号调用未实现。</b>所以这里永远返回失败，
 * 并把缺什么说清楚——绝不允许返回"成功但单号为 null"，那样面单会印出一张没有号的白纸。</p>
 *
 * <p>为什么先这样收口：真实取号要快递 100 的 partnerId/secret/客户编码三件套，
 * 没有凭据无法联调，而契约先立住后续只需补 {@code createWaybill} 内部实现，
 * 上面的面和调用方不用动。</p>
 *
 * <p>配置项：{@code xinfei.courier.courier100.endpoint / partnerId / secret / customer}，
 * 三项（endpoint、partnerId、secret）齐全才认为"已配置"。</p>
 *
 * @author itxinfei
 * @since 2026-12-30
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class Courier100Adapter implements CourierProvider {

    public static final String CODE = "COURIER_100";

    private final CourierProviderProperties properties;

    @Override
    public String code() {
        return CODE;
    }

    @Override
    public WaybillCreateResult createWaybill(WaybillCreateRequest req) {
        CourierProviderProperties.Courier100 c = properties.getCourier100();
        if (!c.configured()) {
            log.warn("[快递渠道] {} 未配置凭据（endpoint/partnerId/secret），本次按失败返回，由调用方回落本地渲染", CODE);
            return WaybillCreateResult.fail(CODE, "快递100 渠道未配置凭据（endpoint/partnerId/secret）");
        }
        // 凭据齐全但取号未实现：显式失败，让调用方回落本地渲染，面单不至于丢
        log.warn("[快递渠道] {} 已配置凭据但取号调用尚未实现，本次按失败返回", CODE);
        return WaybillCreateResult.fail(CODE, "快递100 取号尚未实现（MVP 仅接口与配置就位）");
    }
}

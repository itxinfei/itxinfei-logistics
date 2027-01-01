package com.itxinfei.logistics.support.courier;

import com.itxinfei.logistics.support.courier.model.WaybillCreateRequest;
import com.itxinfei.logistics.support.courier.model.WaybillCreateResult;
import org.springframework.stereotype.Component;

/**
 * 本地渲染渠道（默认渠道）：不向任何第三方取号，面单由
 * {@code WaybillHtmlRenderer} + {@code WaybillPdfRenderer} 自己画。
 *
 * <p>这是 A-5 已上线的方式，作为 {@link CourierProvider} 的默认实现保住现有行为：
 * 渠道没配、渠道挂了、渠道没实现，全部回落到这里照样能出面单。</p>
 *
 * <p>面单号取运输单号，没有运输单号取订单号——与 A-5 之前的口径一致。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-30
 */
@Component
public class LocalRenderCourierProvider implements CourierProvider {

    public static final String CODE = "LOCAL_RENDER";

    @Override
    public String code() {
        return CODE;
    }

    @Override
    public WaybillCreateResult createWaybill(WaybillCreateRequest req) {
        String no = req == null ? null : req.getTransportOrderNo();
        if (no == null || no.isBlank()) {
            no = req == null ? null : req.getOrderNo();
        }
        if (no == null || no.isBlank()) {
            // 契约要求显式失败：不许"成功但没单号"，上层看到 success=false 才知道该重试/告警
            return WaybillCreateResult.fail(CODE, "订单号与运输单号均为空，无法生成本地面单号");
        }
        return WaybillCreateResult.local(no);
    }
}

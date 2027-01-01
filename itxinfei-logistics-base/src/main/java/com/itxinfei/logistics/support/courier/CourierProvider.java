package com.itxinfei.logistics.support.courier;

import com.itxinfei.logistics.support.courier.model.SmsResult;
import com.itxinfei.logistics.support.courier.model.TrackResult;
import com.itxinfei.logistics.support.courier.model.WaybillCreateRequest;
import com.itxinfei.logistics.support.courier.model.WaybillCreateResult;

/**
 * 多快递渠道适配器（111《111》§SPEC-2.1）。
 *
 * <p>统一契约只有三件事：取号出面单、查轨迹、发到件短信（可选）。
 * 业务侧一律经 {@link CourierProviderRegistry} 拿实例，不直接 new 某个渠道，
 * 这样"换渠道"只改配置 {@code xinfei.courier.*}，不动代码。</p>
 *
 * <p>实现约束：<b>失败必须显式返回 fail</b>，不许静默返回"成功但没单号"。
 * 面单是签收旁挂产物，取号失败由调用方回落本地渲染，召唤造号是禁止的。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-30
 */
public interface CourierProvider {

    /** 渠道 code，全大写下划线（LOCAL_RENDER / COURIER_100 / CAINIAO / JD） */
    String code();

    /** 创建电子面单（取号） */
    WaybillCreateResult createWaybill(WaybillCreateRequest req);

    /** 查轨迹；未接入的渠道返回 unsupported，不要当成"无轨迹" */
    default TrackResult queryTrack(String waybillNo) {
        return TrackResult.unsupported(code() + " 未接入轨迹查询");
    }

    /** 到件短信（可选能力）；默认跳过，不算失败 */
    default SmsResult sendArrivalSms(String phone, String content) {
        return SmsResult.skip(code() + " 不发送到件短信");
    }
}

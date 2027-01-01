package com.itxinfei.logistics.support.courier.courier100;

import java.util.Map;

/**
 * 快递 100 的 HTTP 传输层（只为可测性抽出来）。
 *
 * <p>真实实现 {@link RestCourier100Transport} 走 JDK HttpClient；单测注入假实现，
 * 断言签名、参数与响应解析，不发真实请求。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-30
 */
public interface Courier100Transport {

    /**
     * 以 {@code application/x-www-form-urlencoded} POST 表单。
     *
     * @param url       下单地址
     * @param form      表单字段（method / key / t / sign / param）
     * @param timeoutMs 超时毫秒
     * @return 响应原文
     */
    String post(String url, Map<String, String> form, int timeoutMs);
}

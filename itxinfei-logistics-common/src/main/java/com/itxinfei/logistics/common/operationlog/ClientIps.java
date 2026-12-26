package com.itxinfei.logistics.common.operationlog;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.util.StringUtils;

/**
 * 客户端真实 IP 提取：优先网关/代理注入的转发头，逐级取第一个非 unknown 地址。
 *
 * <p>2026-12-26 统一：原先只有 auth 有（4 头），五个业务模块各自复制了 3 头版本
 * （缺 {@code WL-Proxy-Client-IP}）。以本版为准，四头口径全仓一致。</p>
 */
public final class ClientIps {

    private static final String[] HEADERS = {
            "X-Real-IP", "X-Forwarded-For", "Proxy-Client-IP", "WL-Proxy-Client-IP"
    };

    private ClientIps() {
    }

    public static String resolve(HttpServletRequest request) {
        for (String header : HEADERS) {
            String value = request.getHeader(header);
            if (StringUtils.hasText(value) && !"unknown".equalsIgnoreCase(value)) {
                int comma = value.indexOf(',');
                return comma > 0 ? value.substring(0, comma).trim() : value.trim();
            }
        }
        return request.getRemoteAddr();
    }
}

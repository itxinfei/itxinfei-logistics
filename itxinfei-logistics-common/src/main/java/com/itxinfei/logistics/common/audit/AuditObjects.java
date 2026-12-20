package com.itxinfei.logistics.common.audit;

import org.springframework.util.StringUtils;

/**
 * 审计对象定位工具（FEAT-023）：从服务内请求 URI 推导「对象类型 / 业务对象ID」，
 * 供各服务写请求拦截器统一填写 sys_operation_log.object_type / object_id。
 *
 * <p>例：{@code /orders/123} → [orders, 123]；{@code /customers/45} → [customers, 45]；
 * {@code /task-orders/classify} → [task-orders, ""]；{@code /internal/log} → ["", ""]。</p>
 *
 * <p>只把「纯数字」尾段当 ID，避免把 status=enabled 这类动作词误当业务 ID；
 * 加密 ID（十六进制密文）暂不支持自动提取，由显式埋点填写。</p>
 */
public final class AuditObjects {

    /** 非资源型前缀：命中则不提取对象（内部端点、探针、文档） */
    private static final java.util.Set<String> NON_RESOURCE_PREFIX = java.util.Set.of(
            "internal", "actuator", "error", "swagger-ui", "v3", "webjars", "favicon.ico");

    private AuditObjects() {
    }

    /**
     * 解析 URI。
     *
     * @param uri 服务内 requestURI（网关已剥前缀）
     * @return 长度 2 的数组：[对象类型, 对象ID]；无法识别时为空串而非 null
     */
    public static String[] parse(String uri) {
        String type = "";
        String id = "";
        if (!StringUtils.hasText(uri)) {
            return new String[]{type, id};
        }
        String path = uri.trim();
        while (path.startsWith("/")) {
            path = path.substring(1);
        }
        while (path.endsWith("/")) {
            path = path.substring(0, path.length() - 1);
        }
        if (path.isEmpty()) {
            return new String[]{type, id};
        }
        String[] parts = path.split("/");
        String first = parts[0].toLowerCase();
        if (NON_RESOURCE_PREFIX.contains(first)) {
            return new String[]{type, id};
        }
        type = first;
        String last = parts[parts.length - 1];
        if (last.matches("\\d+")) {
            id = last;
        }
        return new String[]{type, id};
    }

    /** 便捷方法：仅取对象类型（无识别结果返回空串） */
    public static String typeOf(String uri) {
        return parse(uri)[0];
    }

    /** 便捷方法：仅取对象ID（无识别结果返回空串） */
    public static String idOf(String uri) {
        return parse(uri)[1];
    }

    /** 截断到指定长度，用于标题/内容等定长列 */
    public static String truncate(String text, int max) {
        if (text == null) {
            return "";
        }
        return text.length() <= max ? text : text.substring(0, max);
    }
}

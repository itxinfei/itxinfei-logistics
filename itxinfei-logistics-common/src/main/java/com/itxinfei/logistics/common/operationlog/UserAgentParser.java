package com.itxinfei.logistics.common.operationlog;

import org.springframework.util.StringUtils;

/**
 * User-Agent 解析：把 UA 头拆成 device / browser / os 三段落入审计字段。
 *
 * <p>2026-12-26 统一：原只有 auth 拦截器有该能力，五个业务模块的 device/browser/os 恒为空。
 * 判定规则与 auth 既有实现逐条一致（edge 优先于 chrome、safari 排除 chrome 等），避免口径漂移。</p>
 */
public final class UserAgentParser {

    private UserAgentParser() {
    }

    /**
     * 就地填充实体的 device / browser / os；UA 为空时保持原值不动。
     */
    public static void apply(SysOperationLog row, String ua) {
        if (!StringUtils.hasText(ua)) {
            return;
        }
        String lower = ua.toLowerCase();
        if (lower.contains("mobile") || lower.contains("android") || lower.contains("iphone")) {
            row.setDevice("Mobile");
        } else if (lower.contains("windows") || lower.contains("macintosh") || lower.contains("linux")) {
            row.setDevice("PC");
        }
        if (lower.contains("edg/")) {
            row.setBrowser("Edge");
        } else if (lower.contains("chrome/") && !lower.contains("edg/")) {
            row.setBrowser("Chrome");
        } else if (lower.contains("firefox/")) {
            row.setBrowser("Firefox");
        } else if (lower.contains("safari/") && !lower.contains("chrome")) {
            row.setBrowser("Safari");
        }
        if (lower.contains("windows")) {
            row.setOs("Windows");
        } else if (lower.contains("mac os")) {
            row.setOs("macOS");
        } else if (lower.contains("android")) {
            row.setOs("Android");
        } else if (lower.contains("iphone") || lower.contains("ipad")) {
            row.setOs("iOS");
        }
    }
}

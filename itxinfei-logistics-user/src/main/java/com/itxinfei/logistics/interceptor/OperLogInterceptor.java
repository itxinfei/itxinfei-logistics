package com.itxinfei.logistics.interceptor;

import com.itxinfei.logistics.common.config.dynamic.DynamicConfigService;
import com.itxinfei.logistics.common.config.dynamic.PrivacyConfigKeys;
import com.itxinfei.logistics.common.operationlog.AbstractOperLogInterceptor;
import com.itxinfei.logistics.common.operationlog.OperLogRecorder;

import java.util.function.Predicate;

/**
 * 写请求操作日志拦截器（user 域，FEAT-023 / SYS-06），并承担会员查询留痕。
 *
 * <p>2026-12-26：填充、脱敏、落库统一收口到 common {@link AbstractOperLogInterceptor}
 * + {@link OperLogRecorder}；本模块保留的差异只有「GET 查询留痕白名单」（R-user-006：
 * 会员 page/detail 返回明文证件号/手机号，必须能回答谁在什么时候查过谁）。</p>
 */
public class OperLogInterceptor extends AbstractOperLogInterceptor {

    /** 未配置时回落到代码默认值，避免配置缺失导致留痕静默消失 */
    private static final String QUERY_AUDIT_DEFAULT_PREFIXES =
            PrivacyConfigKeys.AUDIT_QUERY_PREFIXES_DEFAULT;

    private final DynamicConfigService config;

    public OperLogInterceptor(DynamicConfigService config, OperLogRecorder recorder) {
        super(recorder, "user");
        this.config = config;
    }

    @Override
    protected Predicate<String> queryAuditor() {
        return this::queryAudited;
    }

    /**
     * 判断 GET 是否命中查询留痕白名单：读 sys_config（逗号分隔前缀），空白配置视为未开启。
     */
    private boolean queryAudited(String uri) {
        String raw = config.get(PrivacyConfigKeys.AUDIT_QUERY_PREFIXES, QUERY_AUDIT_DEFAULT_PREFIXES);
        if (raw == null || raw.isBlank()) {
            return false;
        }
        for (String prefix : raw.split(",")) {
            String trimmed = prefix.trim();
            if (!trimmed.isEmpty() && uri.startsWith(trimmed)) {
                return true;
            }
        }
        return false;
    }
}

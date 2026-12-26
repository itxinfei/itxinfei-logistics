package com.itxinfei.logistics.interceptor;

import com.itxinfei.logistics.common.operationlog.AbstractOperLogInterceptor;
import com.itxinfei.logistics.common.operationlog.OperLogRecorder;

/**
 * 写请求操作日志拦截器（dispatch 域，FEAT-023 / SYS-06）。
 *
 * <p>2026-12-26：填充、脱敏、落库统一收口到 common {@link AbstractOperLogInterceptor}
 * + {@link OperLogRecorder}；本模块只声明 module 名，注册仍在 {@code ConfigurationSupport}。</p>
 */
public class OperLogInterceptor extends AbstractOperLogInterceptor {

    public OperLogInterceptor(OperLogRecorder recorder) {
        super(recorder, "dispatch");
    }
}

package com.itxinfei.logistics.common.advice;

import com.itxinfei.logistics.common.feign.FeignResultException;
import com.itxinfei.logistics.common.utils.Result;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 全局异常映射对 {@link FeignResultException} 的透传单测。
 *
 * <p>保证下游失败响应的 code/msg 原样暴露给前端（无 fallback 的 Feign 调用链路靠这里兜底），
 * 不会被降级成本地 500「系统繁忙」。</p>
 */
class GlobalExceptionHandlerFeignResultTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void shouldPassThroughDownstreamCodeAndMsg() {
        Result result = handler.handleFeignResult(
                new FeignResultException(500, "运输任务更新失败，请稍后重试"));

        assertThat(result.get("code")).isEqualTo(500);
        assertThat(result.get("msg")).isEqualTo("运输任务更新失败，请稍后重试");
    }

    @Test
    void nullCode_shouldFallbackTo500() {
        Result result = handler.handleFeignResult(
                new FeignResultException(null, "远程服务调用失败"));

        assertThat(result.get("code")).isEqualTo(500);
        assertThat(result.get("msg")).isEqualTo("远程服务调用失败");
    }
}

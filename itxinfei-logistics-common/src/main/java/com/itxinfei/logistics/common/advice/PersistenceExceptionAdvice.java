package com.itxinfei.logistics.common.advice;

import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.utils.Result;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 持久层异常映射（《12》§8.2 / D-03）。
 *
 * <p>严格模式下 {@code MissingTenantException} 从 MyBatis-Plus 租户插件里抛出，
 * 会被包成 {@code PersistenceException}/{@code MyBatisSystemException}；
 * 不剥壳就会落进兜底 500「系统繁忙」，前端看不出是缺租户被拒。</p>
 *
 * <p><b>为什么独立成类并加条件：</b>{@code itxinfei-logistics-common} 以 optional 方式引入
 * {@code mybatis-plus-core}，gateway/auth/web-manager 等无数据层的服务 classpath 里
 * 根本没有 {@code org.apache.ibatis}。若把 {@code @ExceptionHandler(PersistenceException.class)}
 * 写在公共 {@link GlobalExceptionHandler} 上，这些服务在 Bean 内省阶段就会抛
 * {@code NoClassDefFoundError: org/apache/ibatis/exceptions/PersistenceException}，整个上下文起不来。
 * 拆到本类并由 {@link ConditionalOnClass} 把关后，只有真正带 MyBatis 的服务才注册这条兜底。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-19
 */
@Slf4j
@Order(Ordered.LOWEST_PRECEDENCE)
@RestControllerAdvice
@ConditionalOnClass(name = "org.apache.ibatis.exceptions.PersistenceException")
public class PersistenceExceptionAdvice {

    /** 持久层异常：先剥壳再判类型，命中业务异常则透传 code/msg */
    @ExceptionHandler(org.apache.ibatis.exceptions.PersistenceException.class)
    public Result handlePersistence(org.apache.ibatis.exceptions.PersistenceException e) {
        Throwable cause = e;
        while (cause != null) {
            if (cause instanceof XfException xf) {
                log.warn("[业务异常] code={}, msg={}", xf.getCode(), xf.getMessage());
                return Result.error(xf.getCode(), xf.getMessage());
            }
            cause = cause.getCause();
        }
        log.error("[系统异常] 500: {}", e.getMessage(), e);
        return Result.error(HttpStatus.INTERNAL_SERVER_ERROR.value(), "系统繁忙，请稍后重试");
    }
}

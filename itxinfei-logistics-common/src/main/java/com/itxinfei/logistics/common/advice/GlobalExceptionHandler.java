package com.itxinfei.logistics.common.advice;

import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.utils.Result;
import cn.dev33.satoken.exception.NotPermissionException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import org.springframework.http.HttpStatus;

/**
 * 全局统一异常映射（《12》§8.2 / D-03）。
 *
 * <p>基包 {@code com.itxinfei.logistics} 的服务（四 BFF、dispatch、base、oms、work 等）
 * 经组件扫描自动生效，无需各服务自写 {@code GlobalExceptionHandler}。</p>
 *
 * <p>{@link Order#LOWEST_PRECEDENCE}：服务自有 advice（如 itxinfei-logistics-netty 的
 * Same-Token/NotLogin 收口、customer 的会员身份处理）优先命中，
 * 本类只兜底未特化处理的公共异常。</p>
 *
 * <p>HTTP 语义约定（《66》D-03 修复方向）：参数/校验类 400、方法不支持 405、
 * 媒体类型 415、未分类 500；{@link XfException} 属业务异常，HTTP 200 +
 * 业务 code，与既有 {@code Result.error(code, msg)} 前端约定一致。</p>
 */
@Slf4j
@Order(Ordered.LOWEST_PRECEDENCE)
@RestControllerAdvice
public class GlobalExceptionHandler {

    /** 已登录但接口权限不足（@SaCheckPermission）：403，避免落进兜底 Exception 变 500 */
    @ExceptionHandler(NotPermissionException.class)
    @ResponseStatus(HttpStatus.FORBIDDEN)
    public Result handleNotPermission(NotPermissionException e) {
        log.warn("[权限不足] 403: {}", e.getMessage());
        return Result.error(HttpStatus.FORBIDDEN.value(), "无权访问该功能");
    }

    /**
     * 持久层异常：先剥壳再判类型。
     *
     * <p>严格模式下 {@code MissingTenantException} 从 MyBatis-Plus 租户插件里抛出，
     * 会被包成 {@link PersistenceException}/{@code MyBatisSystemException}；
     * 不剥壳就会落进兜底 500「系统繁忙」，前端看不出是缺租户被拒。</p>
     */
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

    /** 业务异常：透传自带 code（默认 500），HTTP 200 走统一 Result 壳 */
    @ExceptionHandler(XfException.class)
    public Result handlePdException(XfException e) {
        log.warn("[业务异常] code={}, msg={}", e.getCode(), e.getMessage());
        return Result.error(e.getCode(), e.getMessage());
    }

    /**
     * 下游服务经 Feign 返回失败响应（{@code Result} 壳且 code != 0）：透传下游 code/msg。
     *
     * <p>与 {@link XfException} 同口径（HTTP 200 + 业务 code），让「下游校验失败」对用户可见，
     * 而不是被兜底成本地 500「系统繁忙」或直接静默成 null。</p>
     */
    @ExceptionHandler(com.itxinfei.logistics.common.feign.FeignResultException.class)
    public Result handleFeignResult(com.itxinfei.logistics.common.feign.FeignResultException e) {
        log.warn("[远程调用失败] code={}, msg={}", e.getCode(), e.getMessage());
        return Result.error(e.getCode() == null ? HttpStatus.INTERNAL_SERVER_ERROR.value() : e.getCode(),
                e.getMessage());
    }

    /** 参数校验失败（@Valid body / form binding）：400 + 首条字段错误 */
    @ExceptionHandler({MethodArgumentNotValidException.class, BindException.class})
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Result handleValidation(BindException e) {
        FieldError fieldError = e.getBindingResult().getFieldError();
        String msg = fieldError == null ? "参数校验失败" : fieldError.getDefaultMessage();
        log.warn("[参数校验] 400: {}", msg);
        return Result.error(HttpStatus.BAD_REQUEST.value(), msg);
    }

    /** 缺必填参数 / 参数类型错误 / 请求体不可读 / 类型转换失败：400 */
    @ExceptionHandler({MissingServletRequestParameterException.class,
            MethodArgumentTypeMismatchException.class,
            HttpMessageNotReadableException.class,
            IllegalArgumentException.class})
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Result handleBadRequest(Exception e) {
        log.warn("[参数错误] 400: {}", e.getMessage());
        return Result.error(HttpStatus.BAD_REQUEST.value(), "请求参数错误");
    }

    /** 请求方法不支持：405（X-02 修复方向，替代 Spring 默认 500） */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    @ResponseStatus(HttpStatus.METHOD_NOT_ALLOWED)
    public Result handleMethodNotSupported(HttpRequestMethodNotSupportedException e) {
        log.warn("[方法不支持] 405: {}", e.getMessage());
        return Result.error(HttpStatus.METHOD_NOT_ALLOWED.value(), "请求方法不支持");
    }

    /** 媒体类型不支持：415 */
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    @ResponseStatus(HttpStatus.UNSUPPORTED_MEDIA_TYPE)
    public Result handleMediaType(HttpMediaTypeNotSupportedException e) {
        log.warn("[媒体类型] 415: {}", e.getMessage());
        return Result.error(HttpStatus.UNSUPPORTED_MEDIA_TYPE.value(), "不支持的请求媒体类型");
    }

    /**
     * 路由/静态资源不存在：404。
     *
     * <p>Spring Boot 3.2+ 在无匹配 handler 且无静态资源时抛 {@link NoResourceFoundException}，
     * 若不加此分支会被兜底 {@link #handleException} 当成 500「系统繁忙」返回，
     * 前端无法区分「接口写错了」和「服务挂了」。</p>
     */
    @ExceptionHandler(NoResourceFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public Result handleNoResourceFound(NoResourceFoundException e) {
        log.warn("[路径不存在] 404: {}", e.getResourcePath());
        return Result.error(HttpStatus.NOT_FOUND.value(), "接口不存在");
    }

    /** 路径无对应处理器（需 throw-exception-if-no-handler-found=true，留作兼容） */
    @ExceptionHandler(NoHandlerFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public Result handleNoHandlerFound(NoHandlerFoundException e) {
        log.warn("[路径不存在] 404: {} {}", e.getHttpMethod(), e.getRequestURL());
        return Result.error(HttpStatus.NOT_FOUND.value(), "接口不存在");
    }

    /** 兜底：未分类异常统一 500，不外露堆栈与内部信息 */
    @ExceptionHandler(Exception.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public Result handleException(Exception e) {
        log.error("[系统异常] 500: {}", e.getMessage(), e);
        return Result.error(HttpStatus.INTERNAL_SERVER_ERROR.value(), "系统繁忙，请稍后重试");
    }
}

package com.itxinfei.logistics.auth.common;

import cn.dev33.satoken.exception.NotLoginException;
import cn.dev33.satoken.exception.NotPermissionException;
import cn.dev33.satoken.exception.NotRoleException;
import cn.dev33.satoken.exception.SameTokenInvalidException;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * 全局异常处理：业务异常、参数校验异常、未登录异常统一收口为 R，避免堆栈外露。
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(BizException.class)
    public R<Void> handleBizException(BizException e) {
        log.warn("业务异常: code={}, msg={}", e.getCode(), e.getMessage());
        return R.fail(e.getCode(), e.getMessage());
    }

    /** @RequestBody @Valid 校验失败 */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public R<Void> handleMethodArgumentNotValid(MethodArgumentNotValidException e) {
        FieldError fieldError = e.getBindingResult().getFieldError();
        String msg = fieldError != null ? fieldError.getDefaultMessage() : "参数校验失败";
        return R.fail(msg);
    }

    /** 表单对象绑定校验失败 */
    @ExceptionHandler(BindException.class)
    public R<Void> handleBindException(BindException e) {
        FieldError fieldError = e.getBindingResult().getFieldError();
        String msg = fieldError != null ? fieldError.getDefaultMessage() : "参数校验失败";
        return R.fail(msg);
    }

    /** 方法参数级约束校验失败（如 @NotBlank 标注在查询参数上） */
    @ExceptionHandler(ConstraintViolationException.class)
    public R<Void> handleConstraintViolation(ConstraintViolationException e) {
        return R.fail(e.getMessage());
    }

    /** Sa-Token 未登录（本服务受保护接口被匿名访问时） */
    @ExceptionHandler(NotLoginException.class)
    @ResponseStatus(HttpStatus.UNAUTHORIZED)
    public R<Void> handleNotLogin(NotLoginException e) {
        return R.fail(R.UNAUTHORIZED_CODE, "未登录或登录已过期，请重新登录");
    }

    /** Same-Token 无效：请求未经过网关，属于绕过网关直连子服务 */
    @ExceptionHandler(SameTokenInvalidException.class)
    @ResponseStatus(HttpStatus.UNAUTHORIZED)
    public R<Void> handleSameTokenInvalid(SameTokenInvalidException e) {
        return R.fail(R.UNAUTHORIZED_CODE, "非法来源请求，请通过网关访问");
    }

    /** 权限码不足：非 v1 包控制器（如 /org、/report）用 @SaCheckPermission，此前无 handler 会落到兜底 500 */
    @ExceptionHandler(NotPermissionException.class)
    @ResponseStatus(HttpStatus.FORBIDDEN)
    public R<Void> handleNoPermission(NotPermissionException e) {
        return R.fail(403, "权限不足");
    }

    /** 角色不足（@SaCheckRole） */
    @ExceptionHandler(NotRoleException.class)
    @ResponseStatus(HttpStatus.FORBIDDEN)
    public R<Void> handleNoRole(NotRoleException e) {
        return R.fail(403, "权限不足");
    }

    /** 路径/查询参数类型不匹配（如 {id} 传非数字）：应 400，不应 500 */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public R<Void> handleTypeMismatch(MethodArgumentTypeMismatchException e) {
        return R.fail(400, "参数格式错误：" + e.getName());
    }

    /** 请求方法不支持（如接口只接受 POST，却用 GET） */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    @ResponseStatus(HttpStatus.METHOD_NOT_ALLOWED)
    public R<Void> handleMethodNotSupported(HttpRequestMethodNotSupportedException e) {
        return R.fail(405, "请求方法不支持：" + e.getMethod());
    }

    /** 不支持的媒体类型（如 Content-Type 不对） */
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    @ResponseStatus(HttpStatus.UNSUPPORTED_MEDIA_TYPE)
    public R<Void> handleMediaTypeNotSupported(HttpMediaTypeNotSupportedException e) {
        return R.fail(415, "不支持的媒体类型：" + String.join(",",
                e.getSupportedMediaTypes().stream().map(Object::toString).toList()));
    }

    /** 缺少必需的请求参数 */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public R<Void> handleMissingParam(MissingServletRequestParameterException e) {
        return R.fail("缺少必需参数：" + e.getParameterName());
    }

    /** 请求体缺失或无法解析（如空 body / JSON 格式错） */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public R<Void> handleMessageNotReadable(HttpMessageNotReadableException e) {
        return R.fail("请求体缺失或格式错误");
    }

    /**
     * 资源不存在（Spring Boot 3.2+ 无 handler 且无静态资源时抛出，实际触发的就是这个）。
     * 必须在兜底 Exception 之前匹配，否则会被当成 500。
     */
    @ExceptionHandler(NoResourceFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public R<Void> handleNoResourceFound(NoResourceFoundException e) {
        return R.fail(404, "请求的资源不存在");
    }

    /** 路径无对应处理器（旧式，需 spring.mvc.throw-exception-if-no-handler-found=true，留作兼容） */
    @ExceptionHandler(NoHandlerFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public R<Void> handleNoHandlerFound(NoHandlerFoundException e) {
        return R.fail(404, "请求的资源不存在");
    }

    /**
     * Redis 不可用：明确回 503 + 可识别语义，不要混成 500「系统繁忙」。
     *
     * <p>《110》§3.3 场景 4 实测：Redis 挂时会话/凭证校验会直接抛连接异常，
     * 此前落到兜底 handler 变成 500，前端无法区分「自己的请求错了」和「依赖挂了」。
     * Same-Token 那一条另有本地快照兜底（{@code SameTokenFallbackGuard}），这里兜的是登录校验等其余路径。</p>
     */
    @ExceptionHandler(org.springframework.dao.DataAccessResourceFailureException.class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    public R<Void> handleRedisUnavailable(org.springframework.dao.DataAccessResourceFailureException e) {
        log.error("缓存不可用（降级失败路径）: {}", e.getMostSpecificCause().getMessage());
        return R.fail(HttpStatus.SERVICE_UNAVAILABLE.value(), "鉴权缓存不可用，请稍后重试");
    }

    /** 兜底：未预期异常不向前端暴露细节 */
    @ExceptionHandler(Exception.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public R<Void> handleException(Exception e) {
        log.error("系统异常", e);
        return R.fail(500, "系统繁忙，请稍后再试");
    }
}

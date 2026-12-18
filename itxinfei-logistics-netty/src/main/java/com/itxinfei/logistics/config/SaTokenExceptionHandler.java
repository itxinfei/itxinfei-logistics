package com.itxinfei.logistics.config;

import cn.dev33.satoken.exception.NotLoginException;
import cn.dev33.satoken.exception.NotPermissionException;
import cn.dev33.satoken.exception.SameTokenInvalidException;
import com.itxinfei.logistics.common.utils.Result;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * 全局异常处理（2026-10-11）。
 *
 * <p>itxinfei-logistics-netty 接入 Sa-Token 后，绕过网关直连 8192、或匿名访问受保护接口，
 * 若不处理会冒泡成 Tomcat 默认 500 白页。此处与 itxinfei-logistics-auth 同一姿势，
 * 把 Same-Token / 未登录异常收口为 HTTP 401 + 统一 {@link Result} JSON，
 * 其余未捕获异常返回 500 JSON 且不外露堆栈。</p>
 *
 * <p>服务特有 advice 显式最高优先级，压过 itxinfei-logistics-common 公共兜底
 * （{@code com.itxinfei.logistics.common.advice.GlobalExceptionHandler}）。</p>
 */
@Slf4j
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice
public class SaTokenExceptionHandler {

    /** 未登录或登录已过期（受保护 HTTP 端点被匿名访问） */
    @ExceptionHandler(NotLoginException.class)
    @ResponseStatus(HttpStatus.UNAUTHORIZED)
    public Result handleNotLogin(NotLoginException e) {
        return Result.error(HttpStatus.UNAUTHORIZED.value(), "未登录或登录已过期，请重新登录");
    }

    /** 已登录但接口权限不足（@SaCheckPermission）：403；本类优先级最高，若不先拦会落进下面兜底 Exception 变 500 */
    @ExceptionHandler(NotPermissionException.class)
    @ResponseStatus(HttpStatus.FORBIDDEN)
    public Result handleNotPermission(NotPermissionException e) {
        log.warn("[权限不足] 403: {}", e.getMessage());
        return Result.error(HttpStatus.FORBIDDEN.value(), "无权访问该功能");
    }

    /** Same-Token 无效：请求未经网关转发，属于绕过网关直连子服务 */
    @ExceptionHandler(SameTokenInvalidException.class)
    @ResponseStatus(HttpStatus.UNAUTHORIZED)
    public Result handleSameTokenInvalid(SameTokenInvalidException e) {
        return Result.error(HttpStatus.UNAUTHORIZED.value(), "非法来源请求，请通过网关访问");
    }

    /**
     * 路由/静态资源不存在：404。
     *
     * <p>本类优先级最高，兜底 {@code Exception} 会把 {@code NoResourceFoundException}
     * 当系统异常返回 500；必须在此先拦成 404，否则 common 的 404 分支不会被命中。</p>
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

}

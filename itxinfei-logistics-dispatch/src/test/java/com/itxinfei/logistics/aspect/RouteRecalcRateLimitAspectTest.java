/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：M3 路径重算频控切面短路行为测试
 */
package com.itxinfei.logistics.aspect;

import com.itxinfei.logistics.DTO.RecalcResult;
import com.itxinfei.logistics.annotation.RouteRecalcRateLimit;
import com.itxinfei.logistics.entity.RoutePlanEntity;
import com.itxinfei.logistics.enums.RouteRecalcStatus;
import com.itxinfei.logistics.metrics.RouteRecalcMetrics;
import com.itxinfei.logistics.service.RouteRecalcRateLimiter;
import org.aspectj.lang.ProceedingJoinPoint;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 锁住切面两件事：命中频控时短路返回 RATE_LIMITED 且不进入主流程；未识别到排线参数时放行。
 */
@DisplayName("路径重算频控切面")
public class RouteRecalcRateLimitAspectTest {

    private static final Long PLAN_ID = 100L;

    private RouteRecalcRateLimiter rateLimiter;
    private RouteRecalcRateLimitAspect aspect;
    private ProceedingJoinPoint joinPoint;
    private RouteRecalcRateLimit annotation;

    @BeforeEach
    void setUp() throws NoSuchMethodException {
        rateLimiter = mock(RouteRecalcRateLimiter.class);
        RouteRecalcMetrics metrics = mock(RouteRecalcMetrics.class);
        aspect = new RouteRecalcRateLimitAspect(rateLimiter, metrics);
        joinPoint = mock(ProceedingJoinPoint.class);
        Method method = Stub.class.getDeclaredMethod("recalculate", RoutePlanEntity.class, String.class);
        annotation = method.getAnnotation(RouteRecalcRateLimit.class);

        RoutePlanEntity plan = new RoutePlanEntity();
        plan.setId(PLAN_ID);
        when(joinPoint.getArgs()).thenReturn(new Object[]{plan, "DEVIATE_ROUTE"});
        when(joinPoint.getSignature()).thenReturn(mock(org.aspectj.lang.Signature.class));
    }

    @Test
    @DisplayName("命中频控：返回 RATE_LIMITED，主流程不执行")
    void rejected_shortsCircuitWithoutProceeding() throws Throwable {
        when(rateLimiter.tryAcquire(anyString(), any(), anyInt(), anyLong(), anyLong()))
                .thenReturn(new RouteRecalcRateLimiter.RouteRecalcLimitDecision(false, 3L, false));

        Object result = aspect.around(joinPoint, annotation);

        assertEquals(RouteRecalcStatus.RATE_LIMITED, ((RecalcResult) result).getStatus());
        assertEquals(PLAN_ID, ((RecalcResult) result).getPlanId());
        verify(joinPoint, never()).proceed();
    }

    @Test
    @DisplayName("未命中：透传主流程返回值")
    void allowed_passesThrough() throws Throwable {
        RecalcResult expected = RecalcResult.of(RouteRecalcStatus.PENDING, PLAN_ID, "已生成建议");
        when(rateLimiter.tryAcquire(anyString(), any(), anyInt(), anyLong(), anyLong()))
                .thenReturn(new RouteRecalcRateLimiter.RouteRecalcLimitDecision(true, 1L, false));
        when(joinPoint.proceed()).thenReturn(expected);

        Object result = aspect.around(joinPoint, annotation);

        assertEquals(expected, result);
        verify(joinPoint).proceed();
    }

    @Test
    @DisplayName("入参里没有排线实体：放行（切面不做定位）")
    void noPlanArgument_passesThrough() throws Throwable {
        when(joinPoint.getArgs()).thenReturn(new Object[]{"DEVIATE_ROUTE", "偏航"});
        RecalcResult expected = RecalcResult.of(RouteRecalcStatus.NO_PLAN, null, "无排线");
        when(joinPoint.proceed()).thenReturn(expected);

        Object result = aspect.around(joinPoint, annotation);

        assertEquals(expected, result);
        verify(rateLimiter, never()).tryAcquire(anyString(), any(), anyInt(), anyLong(), anyLong());
    }

    /** 仅用于反射取注解的哑类 */
    @SuppressWarnings("unused")
    static class Stub {
        @RouteRecalcRateLimit(limit = 2, windowMinutes = 10, downgradeMinutes = 30)
        public RecalcResult recalculate(RoutePlanEntity plan, String reason) {
            return null;
        }
    }
}

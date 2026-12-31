package com.itxinfei.logistics.auth.config;

import cn.dev33.satoken.context.SaHolder;
import cn.dev33.satoken.exception.SameTokenInvalidException;
import cn.dev33.satoken.same.SaSameUtil;
import cn.dev33.satoken.servlet.model.SaRequestForServlet;
import com.itxinfei.logistics.auth.common.BizException;
import com.itxinfei.logistics.common.interceptor.SameTokenRedisFallback;
import io.lettuce.core.RedisConnectionException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;

/**
 * Same-Token Redis 故障降级（《110》§3.3 场景 4）。
 *
 * <p>覆盖四条边界：无快照拒绝、有快照且凭证一致放行、凭证不一致拒绝、
 * 真·Token 不匹配（非 Redis 异常）不被兜底偷放行；外加熔断窗口内不再打 Redis。</p>
 */
@DisplayName("Same-Token 降级守卫")
class SameTokenFallbackGuardTest {

    private static final String TOKEN_VALUE = "same-token-value";

    private SameTokenFallbackGuard guard;
    private MockedStatic<SaSameUtil> sameUtil;
    private MockedStatic<SaHolder> holder;
    private SaRequestForServlet request;

    @BeforeEach
    void setUp() {
        // 降级状态在 common 的静态工具里，属于进程级共享，用例间必须清
        SameTokenRedisFallback.clearForTest();
        guard = new SameTokenFallbackGuard();
        request = mock(SaRequestForServlet.class);
        holder = mockStatic(SaHolder.class);
        holder.when(SaHolder::getRequest).thenReturn(request);
        sameUtil = mockStatic(SaSameUtil.class);
    }

    @AfterEach
    void tearDown() {
        sameUtil.close();
        holder.close();
        SameTokenRedisFallback.clearForTest();
    }

    /** 先成功走一次，让守卫记下快照 */
    private void warmUpSnapshot() {
        sameUtil.when(SaSameUtil::checkCurrentRequestToken).thenAnswer(inv -> null);
        sameUtil.when(SaSameUtil::getTokenNh).thenReturn(TOKEN_VALUE);
        guard.check();
    }

    @Test
    @DisplayName("Redis 不可用且没有快照：拒绝并给 503，不放行")
    void testNoSnapshotRejected() {
        sameUtil.when(SaSameUtil::checkCurrentRequestToken)
                .thenThrow(new RedisConnectionException("Unable to connect to redis"));
        sameUtil.when(SaSameUtil::getTokenNh).thenReturn(null);

        BizException e = assertThrows(BizException.class, () -> guard.check());
        assertEquals(503, e.getCode());
    }

    @Test
    @DisplayName("有快照且请求头一致：Redis 挂了也放行（内部链路真降级）")
    void testSnapshotAllowsMatchingRequest() {
        warmUpSnapshot();

        sameUtil.when(SaSameUtil::checkCurrentRequestToken)
                .thenThrow(new RedisConnectionException("Unable to connect to redis"));
        when(request.getHeader(SaSameUtil.SAME_TOKEN)).thenReturn(TOKEN_VALUE);

        assertDoesNotThrow(() -> guard.check());
    }

    @Test
    @DisplayName("有快照但请求头不一致：拒绝，不能变成放行口子")
    void testSnapshotRejectsWrongHeader() {
        warmUpSnapshot();

        sameUtil.when(SaSameUtil::checkCurrentRequestToken)
                .thenThrow(new RedisConnectionException("Unable to connect to redis"));
        when(request.getHeader(SaSameUtil.SAME_TOKEN)).thenReturn("wrong-token");

        BizException e = assertThrows(BizException.class, () -> guard.check());
        assertEquals(503, e.getCode());
    }

    @Test
    @DisplayName("真·Same-Token 不匹配（非 Redis 异常）原样上抛，不被降级偷放行")
    void testRealMismatchNotSwallowed() {
        warmUpSnapshot();
        when(request.getHeader(SaSameUtil.SAME_TOKEN)).thenReturn(TOKEN_VALUE);

        sameUtil.when(SaSameUtil::checkCurrentRequestToken)
                .thenThrow(new SameTokenInvalidException("无效Same-Token"));

        assertThrows(SameTokenInvalidException.class, () -> guard.check());
    }

    @Test
    @DisplayName("熔断窗口内不再访问 Redis：第二次起直接走快照")
    void testFastFailWindowSkipsRedis() {
        warmUpSnapshot();
        when(request.getHeader(SaSameUtil.SAME_TOKEN)).thenReturn(TOKEN_VALUE);

        sameUtil.when(SaSameUtil::checkCurrentRequestToken)
                .thenThrow(new RedisConnectionException("Unable to connect to redis"));

        // 第一次失败：触发熔断
        assertDoesNotThrow(() -> guard.check());
        // 后续若干次：不再调用 checkCurrentRequestToken
        assertDoesNotThrow(() -> guard.check());
        assertDoesNotThrow(() -> guard.check());

        sameUtil.verify(SaSameUtil::checkCurrentRequestToken, times(2));
    }

    @Test
    @DisplayName("正常路径：每次成功都刷新快照，不影响业务")
    void testSuccessPathRefreshesSnapshot() {
        sameUtil.when(SaSameUtil::checkCurrentRequestToken).thenAnswer(inv -> null);
        sameUtil.when(SaSameUtil::getTokenNh).thenReturn(TOKEN_VALUE);
        // 正常链路里 header 缺失也不该影响结果：放行判定只看 checkCurrentRequestToken
        when(request.getHeader(SaSameUtil.SAME_TOKEN)).thenReturn(null);

        assertDoesNotThrow(() -> guard.check());
        assertDoesNotThrow(() -> guard.check());
        sameUtil.verify(SaSameUtil::checkCurrentRequestToken, times(2));
    }
}

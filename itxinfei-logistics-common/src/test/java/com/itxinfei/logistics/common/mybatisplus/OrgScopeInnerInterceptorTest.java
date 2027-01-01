package com.itxinfei.logistics.common.mybatisplus;

import com.itxinfei.logistics.common.context.OrgScopeHolder;
import com.itxinfei.logistics.common.context.OrgScopeResolver;
import com.itxinfei.logistics.common.context.RequestContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * FEAT-022 组织行级隔离拦截器单测：验证「表名 → 机构列」改写与范围三态语义。
 */
class OrgScopeInnerInterceptorTest {

    private final OrgScopeInnerInterceptor interceptor =
            new OrgScopeInnerInterceptor(userId -> List.of(1L, 2L));

    @AfterEach
    void tearDown() {
        OrgScopeHolder.clear();
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    @DisplayName("单表查询追加机构条件：列为空的历史数据放行")
    void rewriteSingleTable() {
        String sql = "SELECT * FROM oms_order";
        String out = interceptor.rewrite(sql, List.of(1L, 2L));
        assertTrue(out.contains("WHERE"), out);
        assertTrue(out.contains("current_org_id IS NULL"), out);
        assertTrue(out.contains("current_org_id IN (1, 2)"), out);
    }

    @Test
    @DisplayName("带别名与已有 where：按别名限定列，条件追加在末尾")
    void rewriteWithAliasAndExistingWhere() {
        String sql = "SELECT o.id FROM oms_order o WHERE o.status = 1 ORDER BY o.id DESC";
        String out = interceptor.rewrite(sql, List.of(7L));
        assertTrue(out.contains("WHERE o.status = 1 AND "), out);
        assertTrue(out.contains("o.current_org_id IS NULL"), out);
        assertTrue(out.contains("ORDER BY o.id DESC"), out);
    }

    @Test
    @DisplayName("join 命中两张映射表：各自追加机构条件")
    void rewriteJoinTwoMappedTables() {
        String sql = "SELECT * FROM work_task_transport t JOIN work_driver_job d ON t.id = d.task_id";
        String out = interceptor.rewrite(sql, List.of(3L));
        assertTrue(out.contains("t.start_org_id IS NULL"), out);
        assertTrue(out.contains("d.start_org_id IS NULL"), out);
    }

    @Test
    @DisplayName("可见范围为空：过滤为恒假，查不到任何行")
    void rewriteEmptyScopeIsAlwaysFalse() {
        String out = interceptor.rewrite("SELECT * FROM work_load_plan", List.of());
        assertTrue(out.contains("1 = 0"), out);
    }

    @Test
    @DisplayName("未登记映射的表不改写")
    void rewriteUnmappedTableReturnsNull() {
        assertNull(interceptor.rewrite("SELECT * FROM sys_user", List.of(1L)));
    }

    @Test
    @DisplayName("主 from 是子查询时不改写（交给子查询内部处理）")
    void rewriteSubSelectFromReturnsNull() {
        assertNull(interceptor.rewrite("SELECT * FROM (SELECT * FROM oms_order) x", List.of(1L)));
    }

    @Test
    @DisplayName("判定：有登录用户走 resolver，结果进线程级缓存")
    void decideUsesResolverWithLoginUser() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("userid", "10");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        interceptor.ensureDecided();
        assertEquals(List.of(1L, 2L), OrgScopeHolder.effective());
    }

    @Test
    @DisplayName("判定：resolver 抛异常按不过滤处理（fail-open）")
    void decideSwallowsFailureAsNoFilter() {
        OrgScopeInnerInterceptor failing = new OrgScopeInnerInterceptor(userId -> {
            throw new IllegalStateException("auth down");
        });
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("userid", "10");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        failing.ensureDecided();
        assertNull(OrgScopeHolder.effective());
    }

    @Test
    @DisplayName("判定：无登录用户（系统态线程）不过滤")
    void decideWithoutLoginUserIsNoFilter() {
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
        interceptor.ensureDecided();
        assertNull(OrgScopeHolder.effective());
    }

    @Test
    @DisplayName("判定：resolver 返回空列表＝确实无可见数据，非放行")
    void decideWithEmptyScopeIsNotNoFilter() {
        OrgScopeInnerInterceptor emptyResolver = new OrgScopeInnerInterceptor((OrgScopeResolver) userId -> List.of());
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("userid", "10");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        emptyResolver.ensureDecided();
        assertEquals(List.of(), OrgScopeHolder.effective());
    }

    @Test
    @DisplayName("判定：resolver 返回 null（解析不可判定）按 fail-open 放行，不拼 1 = 0")
    void decideWithNullScopeIsNoFilter() {
        // 与 OrgScopeResolverConfig 一致：auth 不可达时 lambda 吞异常返回 null，而不是抛出
        OrgScopeInnerInterceptor nullResolver = new OrgScopeInnerInterceptor(userId -> null);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("userid", "10");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        nullResolver.ensureDecided();
        assertNull(OrgScopeHolder.effective());
    }

    @Test
    @DisplayName("strict 策略：resolver 抛异常直接拦住请求（不放行）")
    void strictModeRejectsOnResolveFailure() {
        OrgScopeInnerInterceptor strict = new OrgScopeInnerInterceptor(userId -> {
            throw new IllegalStateException("auth down");
        }, OrgScopeInnerInterceptor.DEFAULT_TABLE_COLUMNS, () -> true);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("userid", "10");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        assertThrows(IllegalStateException.class, strict::ensureDecided);
        assertNull(OrgScopeHolder.effective());
    }

    @Test
    @DisplayName("strict 策略：SQL 解析失败也拦住请求")
    void strictModeRejectsOnSqlParseFailure() {
        OrgScopeInnerInterceptor strict = new OrgScopeInnerInterceptor(userId -> List.of(1L),
                OrgScopeInnerInterceptor.DEFAULT_TABLE_COLUMNS, () -> true);
        assertThrows(IllegalStateException.class,
                () -> strict.rewrite("SELEKT * FROM oms_order", List.of(1L)));
    }
}

package com.itxinfei.logistics.auth.service.v1;

import cn.dev33.satoken.session.SaSession;
import cn.dev33.satoken.stp.StpUtil;
import com.itxinfei.logistics.auth.common.BizException;
import com.itxinfei.logistics.auth.common.v1.OnlineVO;
import com.itxinfei.logistics.auth.common.v1.PageResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

/**
 * 在线用户服务单测：Sa-Token 会话富化（token 掩码/登录时间/账号租户）、内存分页与关键字过滤
 * （只匹配账号/姓名/租户编码，不按 token 撞库）、按 userId 聚拢同账号多端、踢人三重校验。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("在线用户服务")
class OnlineServiceTest {

    private OnlineService service;

    @BeforeEach
    void setUp() {
        service = new OnlineService();
    }

    /** 造 Sa-Token 会话 key（末段即 tokenValue）与对应 SaSession */
    private SaSession session(long createTime, String account, String name, String tenantCode) {
        SaSession s = mock(SaSession.class);
        when(s.getCreateTime()).thenReturn(createTime);
        when(s.get("account")).thenReturn(account);
        when(s.get("name")).thenReturn(name);
        when(s.get("tenantCode")).thenReturn(tenantCode);
        return s;
    }

    @Test
    @DisplayName("page：富化会话字段、按 userId 排序、token 掩码、内存分页")
    void testPageEnrichesAndSlices() {
        SaSession s1 = session(1_700_000_000_000L, "alice", "张管理员", "xinfei");
        SaSession s2 = session(1_700_000_100_000L, "bob", "李调度", "xinfei");
        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class)) {
            stp.when(() -> StpUtil.searchTokenValue("", 0, -1, false))
                    .thenReturn(List.of(
                            "satoken:login:token:abcdefgh1234",   // alice
                            "satoken:login:token:zyxwvuts987"));  // bob
            stp.when(() -> StpUtil.getLoginIdByToken("abcdefgh1234")).thenReturn("5");
            stp.when(() -> StpUtil.getLoginIdByToken("zyxwvuts987")).thenReturn("2");
            stp.when(() -> StpUtil.getTokenSessionByToken("abcdefgh1234")).thenReturn(s1);
            stp.when(() -> StpUtil.getTokenSessionByToken("zyxwvuts987")).thenReturn(s2);

            PageResult<OnlineVO> result = service.page(1, 1, null);

            assertEquals(2L, result.getTotal());
            assertEquals(1, result.getList().size());
            OnlineVO first = result.getList().get(0);
            assertEquals("bob", first.getAccount());       // userId=2 排在前
            assertEquals("李调度", first.getName());
            assertEquals("xinfei", first.getTenantCode());
            assertEquals("zyxwvuts…", first.getTokenMask()); // 短 token 8 位内整体+省略号
            assertNotNull(first.getLoginTime());

            PageResult<OnlineVO> second = service.page(2, 1, null);
            assertEquals("alice", second.getList().get(0).getAccount());
            assertEquals("abcdefgh…", second.getList().get(0).getTokenMask()); // 长 token 前 8 位
        }
    }

    @Test
    @DisplayName("page：关键字只匹配账号/姓名/租户，不按 token 字面量撞库")
    void testKeywordNeverMatchesToken() {
        SaSession s = session(1_700_000_000_000L, "nobody", "无名", "xinfei");
        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class)) {
            stp.when(() -> StpUtil.searchTokenValue("", 0, -1, false))
                    .thenReturn(List.of("satoken:login:token:secret-value"));
            stp.when(() -> StpUtil.getLoginIdByToken("secret-value")).thenReturn("1");
            stp.when(() -> StpUtil.getTokenSessionByToken("secret-value")).thenReturn(s);

            PageResult<OnlineVO> hit = service.page(1, 10, "nobody");
            assertEquals(1L, hit.getTotal());
            PageResult<OnlineVO> miss = service.page(1, 10, "secret"); // token 含 secret 但元数据不含
            assertEquals(0L, miss.getTotal());
            PageResult<OnlineVO> tenantHit = service.page(1, 10, " xinfei ");
            assertEquals(1L, tenantHit.getTotal());
        }
    }

    @Test
    @DisplayName("page：已失效会话（loginId 为空）跳过")
    void testSkipsDeadSessions() {
        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class)) {
            stp.when(() -> StpUtil.searchTokenValue("", 0, -1, false))
                    .thenReturn(List.of("satoken:login:token:dead-token"));
            stp.when(() -> StpUtil.getLoginIdByToken("dead-token")).thenReturn(null);

            assertEquals(0L, service.page(1, 10, null).getTotal());
        }
    }

    // ---------- kickout ----------

    @Test
    @DisplayName("kickout：缺 token 拒绝")
    void testKickoutRequiresToken() {
        assertTrue(assertThrows(BizException.class, () -> service.kickout("  "))
                .getMessage().contains("缺少 token"));
    }

    @Test
    @DisplayName("kickout：不能强制下线当前登录会话")
    void testKickoutSelfRejected() {
        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class)) {
            stp.when(StpUtil::getTokenValue).thenReturn("me-token");
            assertTrue(assertThrows(BizException.class, () -> service.kickout("me-token"))
                    .getMessage().contains("不能强制下线当前登录会话"));
            stp.verify(() -> StpUtil.kickout("me-token"), org.mockito.Mockito.never());
        }
    }

    @Test
    @DisplayName("kickout：会话不存在拒绝；有效会话执行踢出")
    void testKickoutValidatesExistence() {
        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class)) {
            stp.when(() -> StpUtil.getLoginIdByToken("gone")).thenReturn(null);
            assertTrue(assertThrows(BizException.class, () -> service.kickout("gone"))
                    .getMessage().contains("会话不存在或已失效"));

            stp.when(() -> StpUtil.getLoginIdByToken("other")).thenReturn("7");
            service.kickout("other");
            stp.verify(() -> StpUtil.kickout("other"));
        }
    }
}

package com.itxinfei.logistics.auth.service.v1;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.itxinfei.logistics.auth.common.BizException;
import com.itxinfei.logistics.auth.common.v1.AppForm;
import com.itxinfei.logistics.auth.common.v1.AppVO;
import com.itxinfei.logistics.auth.common.v1.PageResult;
import com.itxinfei.logistics.auth.entity.SysApp;
import com.itxinfei.logistics.auth.mapper.SysAppMapper;
import com.itxinfei.logistics.common.config.dynamic.ConfigCrypto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 应用管理服务单测（三方平台配置）：分页、密钥加解密与回显脱敏口径、租户/状态归一。
 *
 * <p>锁死两条安全口径：① 列表/详情回显必须脱敏（enc: 密文先解密再掩码，历史明文直接掩码）；
 * ② 编辑时「留空或仍是回显掩码」不得覆盖库中密文——否则前端把掩码串当明文回传就会打码入库。</p>
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("应用管理服务")
class AppServiceTest {

    @Mock
    private SysAppMapper appMapper;
    @Mock
    private IPage<SysApp> page;

    private ConfigCrypto crypto;
    private AppService service;

    @BeforeEach
    void setUp() {
        crypto = new ConfigCrypto("unit-test-crypto-key");
        service = new AppService(appMapper, crypto);
    }

    // ---------- 样本 ----------

    private SysApp app(Long id, String code, String secret) {
        SysApp a = new SysApp();
        a.setId(id);
        a.setAppName("心飞物流");
        a.setAppCode(code);
        a.setPlatform("WECHAT_MP");
        a.setAppId("wx-appid");
        a.setAppSecret(secret);
        a.setMerchantId("M1001");
        a.setMerchantKey(secret == null ? null : "mk-" + secret);
        a.setStatus(1);
        a.setRemark("备注");
        a.setTenantId(0L);
        return a;
    }

    private AppForm form() {
        AppForm f = new AppForm();
        f.setAppName("  心飞物流  ");
        f.setAppCode("  app-01  ");
        f.setPlatform("  WECHAT_MP  ");
        f.setAppId("  wx-appid  ");
        f.setAppSecret("  real-secret  ");
        f.setMerchantKey("  real-mk  ");
        f.setStatus(1);
        f.setRemark("  备注  ");
        f.setTenantId("  5  ");
        return f;
    }

    // ---------- 分页 / 详情 ----------

    @Test
    @DisplayName("分页：透传分页参数并返回 list/total，敏感列脱敏")
    void testPage() {
        SysApp a = app(1L, "app-01", crypto.encrypt("s3cr3t"));
        doReturn(page).when(appMapper).selectPage(any(), any(LambdaQueryWrapper.class));
        when(page.getRecords()).thenReturn(List.of(a));
        when(page.getTotal()).thenReturn(1L);

        PageResult<AppVO> result = service.page(2L, 50L, "kw", 1, "WECHAT_MP");

        assertEquals(1L, result.getTotal());
        assertEquals(1, result.getList().size());
        AppVO v = result.getList().get(0);
        assertEquals("••••••••cr3t", v.getAppSecret(), "回显应为脱敏值（后4位 cr3t）");
        assertEquals("1", v.getId());

        ArgumentCaptor<com.baomidou.mybatisplus.extension.plugins.pagination.Page<SysApp>> captor =
                ArgumentCaptor.forClass(com.baomidou.mybatisplus.extension.plugins.pagination.Page.class);
        verify(appMapper).selectPage(captor.capture(), any(LambdaQueryWrapper.class));
        assertEquals(2L, captor.getValue().getCurrent());
        assertEquals(50L, captor.getValue().getSize());
    }

    @Test
    @DisplayName("详情表单：不存在报业务异常；存在则返回脱敏密钥")
    void testForm() {
        when(appMapper.selectById(9L)).thenReturn(null);
        BizException ex = assertThrows(BizException.class, () -> service.form(9L));
        assertTrue(ex.getMessage().contains("应用不存在"));

        SysApp a = app(1L, "app-01", crypto.encrypt("abcd1234"));
        a.setTenantId(null);
        when(appMapper.selectById(1L)).thenReturn(a);

        AppForm f = service.form(1L);
        assertEquals("1", f.getId());
        assertEquals("••••••••1234", f.getAppSecret());
        assertNull(f.getTenantId(), "tenantId=null 应保持 null");
    }

    @Test
    @DisplayName("详情表单：坏密文/空密钥回退为全掩，不整体 500")
    void testFormMaskFallback() {
        SysApp bad = app(1L, "app-01", "enc:坏密文不是合法Base64??");
        when(appMapper.selectById(1L)).thenReturn(bad);
        assertEquals("••••••••", service.form(1L).getAppSecret());

        SysApp blank = app(2L, "app-02", "");
        when(appMapper.selectById(2L)).thenReturn(blank);
        assertEquals("", service.form(2L).getAppSecret());
    }

    // ---------- 新增 ----------

    @Test
    @DisplayName("新增：必填缺失拒绝")
    void testCreateRejectsMissingRequired() {
        AppForm f = new AppForm();
        f.setAppName("名");
        f.setAppCode("code");
        // 缺 platform/appId
        assertTrue(assertThrows(BizException.class, () -> service.create(f)).getMessage()
                .contains("不能为空"));
    }

    @Test
    @DisplayName("新增：编码重复拒绝")
    void testCreateRejectsDuplicateCode() {
        when(appMapper.selectCount(any())).thenReturn(1L);
        BizException ex = assertThrows(BizException.class, () -> service.create(form()));
        assertTrue(ex.getMessage().contains("应用编码已存在"));
        verify(appMapper, never()).insert(any(SysApp.class));
    }

    @Test
    @DisplayName("新增：规范化字段、密钥加密落库、租户解析、状态缺省启用")
    void testCreateNormalizesAndEncrypts() {
        when(appMapper.selectCount(any())).thenReturn(0L);
        final long[] idAtInsert = {-1L};
        doAnswer(inv -> {
            SysApp a = inv.getArgument(0);
            idAtInsert[0] = a.getId() == null ? -2L : a.getId();
            a.setId(77L);
            return 1;
        }).when(appMapper).insert(any(SysApp.class));

        Long id = service.create(form());

        assertEquals(77L, id);
        assertEquals(-2L, idAtInsert[0], "insert 前应清空 ID");
        ArgumentCaptor<SysApp> captor = ArgumentCaptor.forClass(SysApp.class);
        verify(appMapper).insert(captor.capture());
        SysApp saved = captor.getValue();
        assertEquals("心飞物流", saved.getAppName());
        assertEquals("app-01", saved.getAppCode());
        assertEquals("WECHAT_MP", saved.getPlatform());
        assertEquals("wx-appid", saved.getAppId());
        assertTrue(saved.getAppSecret().startsWith("enc:"), "新明文应加密落库");
        assertEquals("real-secret", crypto.decrypt(saved.getAppSecret()));
        assertEquals("real-mk", crypto.decrypt(saved.getMerchantKey()));
        assertEquals(5L, saved.getTenantId(), "字符串租户应解析为 Long");
        assertEquals(1, saved.getStatus());
    }

    @Test
    @DisplayName("新增：租户非数字回落为 0")
    void testCreateInvalidTenantFallsBackToZero() {
        when(appMapper.selectCount(any())).thenReturn(0L);
        doAnswer(inv -> {
            ((SysApp) inv.getArgument(0)).setId(1L);
            return 1;
        }).when(appMapper).insert(any(SysApp.class));

        AppForm f = form();
        f.setTenantId("abc");
        service.create(f);

        ArgumentCaptor<SysApp> captor = ArgumentCaptor.forClass(SysApp.class);
        verify(appMapper).insert(captor.capture());
        assertEquals(0L, captor.getValue().getTenantId());
    }

    @Test
    @DisplayName("新增：状态缺省启用")
    void testCreateDefaultStatusEnabled() {
        when(appMapper.selectCount(any())).thenReturn(0L);
        doAnswer(inv -> {
            ((SysApp) inv.getArgument(0)).setId(1L);
            return 1;
        }).when(appMapper).insert(any(SysApp.class));

        AppForm f = form();
        f.setStatus(null);
        service.create(f);

        ArgumentCaptor<SysApp> captor = ArgumentCaptor.forClass(SysApp.class);
        verify(appMapper).insert(captor.capture());
        assertEquals(1, captor.getValue().getStatus());
    }

    // ---------- 修改 ----------

    @Test
    @DisplayName("修改：记录不存在拒绝")
    void testUpdateMissing() {
        when(appMapper.selectById(9L)).thenReturn(null);
        assertTrue(assertThrows(BizException.class, () -> service.update(9L, form())).getMessage()
                .contains("应用不存在"));
    }

    @Test
    @DisplayName("修改：改成已存在的其它编码时拒绝")
    void testUpdateRejectsDuplicateNewCode() {
        SysApp exist = app(1L, "app-01", "enc:old");
        when(appMapper.selectById(1L)).thenReturn(exist);
        when(appMapper.selectCount(any())).thenReturn(1L);

        AppForm f = form();
        f.setAppCode("app-02");
        assertTrue(assertThrows(BizException.class, () -> service.update(1L, f)).getMessage()
                .contains("应用编码已存在"));
        verify(appMapper, never()).updateById(any(SysApp.class));
    }

    @Test
    @DisplayName("修改：编码未变不查重；留空/掩码密钥不覆盖存量密文")
    void testUpdateKeepsSecretsWhenBlankOrMasked() {
        SysApp exist = app(1L, "app-01", crypto.encrypt("原密钥"));
        when(appMapper.selectById(1L)).thenReturn(exist);

        AppForm f = form();
        f.setAppCode("app-01");       // 编码未变
        f.setAppSecret("");           // 留空＝不改
        f.setMerchantKey("••••••••1234"); // 回显掩码＝不改

        service.update(1L, f);

        ArgumentCaptor<SysApp> captor = ArgumentCaptor.forClass(SysApp.class);
        verify(appMapper).updateById(captor.capture());
        assertEquals("原密钥", crypto.decrypt(captor.getValue().getAppSecret()));
        verify(appMapper, never()).selectCount(any());
    }

    @Test
    @DisplayName("修改：输入新明文才加密覆盖")
    void testUpdateEncryptsNewSecret() {
        SysApp exist = app(1L, "app-01", crypto.encrypt("原密钥"));
        when(appMapper.selectById(1L)).thenReturn(exist);

        AppForm f = form();
        f.setAppSecret("new-secret");

        service.update(1L, f);

        ArgumentCaptor<SysApp> captor = ArgumentCaptor.forClass(SysApp.class);
        verify(appMapper).updateById(captor.capture());
        assertEquals("new-secret", crypto.decrypt(captor.getValue().getAppSecret()));
    }

    @Test
    @DisplayName("修改：状态显式传入 0 应落 0")
    void testUpdateExplicitDisabled() {
        SysApp exist = app(1L, "app-01", null);
        when(appMapper.selectById(1L)).thenReturn(exist);

        AppForm f = form();
        f.setStatus(0);
        service.update(1L, f);

        ArgumentCaptor<SysApp> captor = ArgumentCaptor.forClass(SysApp.class);
        verify(appMapper).updateById(captor.capture());
        assertEquals(0, captor.getValue().getStatus());
    }

    // ---------- 删除 / 启停 ----------

    @Test
    @DisplayName("删除：按 id 集合调用 deleteByIds")
    void testDelete() {
        service.deleteByIds(List.of(1L, 2L));
        verify(appMapper).deleteByIds(List.of(1L, 2L));
    }

    @Test
    @DisplayName("启停：不存在拒绝；存在则改写状态并更新")
    void testUpdateStatus() {
        when(appMapper.selectById(9L)).thenReturn(null);
        assertTrue(assertThrows(BizException.class, () -> service.updateStatus(9L, 0)).getMessage()
                .contains("应用不存在"));

        SysApp exist = app(1L, "app-01", null);
        when(appMapper.selectById(1L)).thenReturn(exist);
        service.updateStatus(1L, 0);
        assertEquals(0, exist.getStatus());
        verify(appMapper).updateById(exist);
    }
}

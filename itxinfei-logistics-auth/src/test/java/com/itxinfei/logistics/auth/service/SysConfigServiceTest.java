package com.itxinfei.logistics.auth.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.itxinfei.logistics.auth.common.BizException;
import com.itxinfei.logistics.auth.entity.SysConfig;
import com.itxinfei.logistics.auth.mapper.SysConfigMapper;
import com.itxinfei.logistics.common.config.dynamic.ConfigCrypto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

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
 * 参数配置服务单测（CFG-01）：分页、唯一键校验、敏感值加解密口径、编辑留空不改值。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("参数配置服务")
class SysConfigServiceTest {

    @Mock
    private SysConfigMapper configMapper;
    @Mock
    private IPage<SysConfig> page;

    private SysConfigService service;

    @BeforeEach
    void setUp() {
        // 使用真实 AES-GCM 实现，保证「加密入库→按 key 取回可还原」闭环成立
        ConfigCrypto crypto = new ConfigCrypto("unit-test-crypto-key");
        service = new SysConfigService(configMapper, crypto);
    }

    private SysConfig config(Long id, String key, String value, Integer sensitive) {
        SysConfig c = new SysConfig();
        c.setId(id);
        c.setTenantId(0L);
        c.setConfigName("名称");
        c.setConfigKey(key);
        c.setValueType("string");
        c.setConfigValue(value);
        c.setIsSensitive(sensitive);
        c.setStatus(1);
        return c;
    }

    // ---------- 读取 ----------

    @Test
    @DisplayName("详情：不存在报业务异常")
    void testDetailMissing() {
        when(configMapper.selectById(9L)).thenReturn(null);
        BizException ex = assertThrows(BizException.class, () -> service.detail(9L));
        assertEquals("参数配置不存在", ex.getMessage());
    }

    @Test
    @DisplayName("分页：原样透传分页参数与查询条件")
    void testPagePassesThrough() {
        doReturn(page).when(configMapper).selectPage(any(Page.class), any(LambdaQueryWrapper.class));

        assertSameInstance(page, service.page(2L, 50L, "kw", 1));

        ArgumentCaptor<Page<SysConfig>> captor = ArgumentCaptor.forClass(Page.class);
        verify(configMapper).selectPage(captor.capture(), any(LambdaQueryWrapper.class));
        assertEquals(2L, captor.getValue().getCurrent());
        assertEquals(50L, captor.getValue().getSize());
    }

    @Test
    @DisplayName("按 key 取启用值：空白 key 直接返回 null，不查库")
    void testFindEnabledBlankKey() {
        assertNull(service.findEnabledValueByKey("  "));
        verify(configMapper, never()).selectOne(any());
    }

    @Test
    @DisplayName("按 key 取启用值：未找到或值为空返回 null")
    void testFindEnabledMissingOrEmpty() {
        when(configMapper.selectOne(any())).thenReturn(null);
        assertNull(service.findEnabledValueByKey("k"));

        when(configMapper.selectOne(any())).thenReturn(config(1L, "k", "", 0));
        assertNull(service.findEnabledValueByKey("k"));
    }

    @Test
    @DisplayName("按 key 取启用值：非敏感原样返回，敏感解密返回明文")
    void testFindEnabledValueDecryptsWhenSensitive() {
        when(configMapper.selectOne(any())).thenReturn(config(1L, "plain", "原文", 0));
        assertEquals("原文", service.findEnabledValueByKey("plain"));

        ConfigCrypto crypto = new ConfigCrypto("unit-test-crypto-key");
        when(configMapper.selectOne(any()))
                .thenReturn(config(2L, "secret", crypto.encrypt("机密值"), 1));
        assertEquals("机密值", service.findEnabledValueByKey("secret"));
    }

    // ---------- 新增 ----------

    @Test
    @DisplayName("新增：键名空白或含非法字符拒绝")
    void testCreateRejectsInvalidKey() {
        SysConfig blank = new SysConfig();
        blank.setConfigKey(" ");
        assertTrue(assertThrows(BizException.class, () -> service.create(blank)).getMessage()
                .contains("参数键名不能为空"));

        SysConfig bad = new SysConfig();
        bad.setConfigKey("bad key!");
        assertTrue(assertThrows(BizException.class, () -> service.create(bad)).getMessage()
                .contains("只能包含字母"));
    }

    @Test
    @DisplayName("新增：键名重复拒绝")
    void testCreateRejectsDuplicateKey() {
        when(configMapper.selectCount(any())).thenReturn(1L);
        SysConfig c = new SysConfig();
        c.setConfigKey("dup");

        BizException ex = assertThrows(BizException.class, () -> service.create(c));
        assertTrue(ex.getMessage().contains("参数键名已存在"));
        verify(configMapper, never()).insert(any(SysConfig.class));
    }

    @Test
    @DisplayName("新增：租户固定 0、类型默认 string、敏感值加密、状态归一")
    void testCreateNormalizesAndEncrypts() {
        when(configMapper.selectCount(any())).thenReturn(0L);
        java.util.concurrent.atomic.AtomicLong idAtInsert = new java.util.concurrent.atomic.AtomicLong(-1L);
        doAnswer(inv -> {
            SysConfig c = inv.getArgument(0);
            idAtInsert.set(c.getId() == null ? -2L : c.getId());
            c.setId(77L);
            return 1;
        }).when(configMapper).insert(any(SysConfig.class));

        SysConfig c = new SysConfig();
        c.setId(999L); // 应被强制清空
        c.setTenantId(5L); // 应被改写为 0
        c.setConfigKey("  new.key  ");
        c.setValueType("  ");
        c.setIsSensitive(1);
        c.setStatus(null); // 默认启用
        c.setConfigValue(" 机密 ");

        Long id = service.create(c);

        assertEquals(77L, id);
        assertEquals(-2L, idAtInsert.get(), "insert 调用时应已清空 ID（-2 表示当时为 null）");
        ArgumentCaptor<SysConfig> captor = ArgumentCaptor.forClass(SysConfig.class);
        verify(configMapper).insert(captor.capture());
        SysConfig saved = captor.getValue();
        assertEquals(0L, saved.getTenantId());
        assertEquals("new.key", saved.getConfigKey());
        assertEquals("string", saved.getValueType());
        assertEquals(1, saved.getStatus());
        assertEquals(1, saved.getIsSensitive());
        assertTrue(saved.getConfigValue().startsWith("enc:"), "敏感值应加密落库");
        assertNull(saved.getCreateBy(), "内部链路审计字段置空");
    }

    // ---------- 修改 ----------

    @Test
    @DisplayName("修改：缺 ID 或记录不存在拒绝")
    void testUpdateGuards() {
        SysConfig noId = new SysConfig();
        assertTrue(assertThrows(BizException.class, () -> service.update(noId)).getMessage()
                .contains("缺少参数配置ID"));

        SysConfig notFound = new SysConfig();
        notFound.setId(1L);
        notFound.setConfigKey("k");
        when(configMapper.selectById(1L)).thenReturn(null);
        assertTrue(assertThrows(BizException.class, () -> service.update(notFound)).getMessage()
                .contains("参数配置不存在"));
    }

    @Test
    @DisplayName("修改：改键名且新键重复时拒绝")
    void testUpdateRejectsDuplicateNewKey() {
        SysConfig existing = config(1L, "old.key", "v", 0);
        when(configMapper.selectById(1L)).thenReturn(existing);
        when(configMapper.selectCount(any())).thenReturn(1L);

        SysConfig form = new SysConfig();
        form.setId(1L);
        form.setConfigKey("new.key");
        assertTrue(assertThrows(BizException.class, () -> service.update(form)).getMessage()
                .contains("参数键名已存在"));
    }

    @Test
    @DisplayName("修改：configValue 留空不改存量值")
    void testUpdateBlankValueKeepsStored() {
        ConfigCrypto crypto = new ConfigCrypto("unit-test-crypto-key");
        SysConfig existing = config(1L, "k", crypto.encrypt("原机密"), 1);
        when(configMapper.selectById(1L)).thenReturn(existing);

        SysConfig form = new SysConfig();
        form.setId(1L);
        form.setConfigKey("k");
        form.setConfigName("新名称");
        form.setValueType("string");
        form.setStatus(1);
        form.setRemark("备注");
        // 不传 configValue / isSensitive

        service.update(form);

        ArgumentCaptor<SysConfig> captor = ArgumentCaptor.forClass(SysConfig.class);
        verify(configMapper).updateById(captor.capture());
        SysConfig saved = captor.getValue();
        assertEquals("新名称", saved.getConfigName());
        assertEquals("备注", saved.getRemark());
        assertEquals("原机密", crypto.decrypt(saved.getConfigValue()), "留空不得改写存量值");
    }

    @Test
    @DisplayName("修改：显式传值按新敏感性加密落库")
    void testUpdateExplicitValueEncrypts() {
        SysConfig existing = config(1L, "k", "old", 0);
        when(configMapper.selectById(1L)).thenReturn(existing);

        SysConfig form = new SysConfig();
        form.setId(1L);
        form.setConfigKey("k");
        form.setValueType("string");
        form.setStatus(1);
        form.setIsSensitive(1);
        form.setConfigValue("新机密");

        service.update(form);

        ArgumentCaptor<SysConfig> captor = ArgumentCaptor.forClass(SysConfig.class);
        verify(configMapper).updateById(captor.capture());
        assertTrue(captor.getValue().getConfigValue().startsWith("enc:"));
        assertEquals(1, captor.getValue().getIsSensitive());
    }

    @Test
    @DisplayName("修改：仅切换敏感性时先把存量密文还原再按新设置落库")
    void testUpdateSensitivitySwitchConvertsStored() {
        ConfigCrypto crypto = new ConfigCrypto("unit-test-crypto-key");
        SysConfig existing = config(1L, "k", crypto.encrypt("机密原文"), 1);
        when(configMapper.selectById(1L)).thenReturn(existing);

        SysConfig form = new SysConfig();
        form.setId(1L);
        form.setConfigKey("k");
        form.setValueType("string");
        form.setStatus(1);
        form.setIsSensitive(0); // 敏感 → 非敏感

        service.update(form);

        ArgumentCaptor<SysConfig> captor = ArgumentCaptor.forClass(SysConfig.class);
        verify(configMapper).updateById(captor.capture());
        SysConfig saved = captor.getValue();
        assertEquals("机密原文", saved.getConfigValue(), "转非敏感应解密为明文落库");
        assertEquals(0, saved.getIsSensitive());
    }

    @Test
    @DisplayName("修改：存量密文无法解密时拒绝切换敏感性，避免明文语义错乱")
    void testUpdateSensitivitySwitchFailsOnBadCipher() {
        SysConfig existing = config(1L, "k", "enc:坏密文不是合法Base64??", 1);
        when(configMapper.selectById(1L)).thenReturn(existing);

        SysConfig form = new SysConfig();
        form.setId(1L);
        form.setConfigKey("k");
        form.setValueType("string");
        form.setStatus(1);
        form.setIsSensitive(0);

        BizException ex = assertThrows(BizException.class, () -> service.update(form));
        assertTrue(ex.getMessage().contains("存量值解密失败"));
    }

    // ---------- 删除 ----------

    @Test
    @DisplayName("删除：记录不存在拒绝，存在则物理删除")
    void testRemove() {
        when(configMapper.selectById(3L)).thenReturn(null);
        assertTrue(assertThrows(BizException.class, () -> service.remove(3L)).getMessage()
                .contains("参数配置不存在"));

        when(configMapper.selectById(4L)).thenReturn(config(4L, "k", "v", 0));
        service.remove(4L);
        verify(configMapper).deleteById(4L);
    }

    private static <T> void assertSameInstance(T expected, T actual) {
        assertTrue(expected == actual, "应原样返回分页结果");
    }
}

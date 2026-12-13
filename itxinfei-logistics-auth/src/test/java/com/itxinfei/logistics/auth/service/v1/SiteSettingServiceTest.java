package com.itxinfei.logistics.auth.service.v1;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.itxinfei.logistics.auth.common.BizException;
import com.itxinfei.logistics.auth.entity.SysConfig;
import com.itxinfei.logistics.auth.mapper.SysConfigMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 站点设置服务单测（SITE-01）：白名单口径、值长度上限、空值不动原值、upsert 两分支、
 * 匿名读取只下发启用且非空非敏感项。锁死"白名单外键不得写入"与"平台租户 tenant_id=0"两条口径。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("站点设置服务")
class SiteSettingServiceTest {

    @Mock
    private SysConfigMapper configMapper;

    private SiteSettingService service;

    @BeforeAll
    static void initTableMeta() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, SysConfig.class);
    }

    @BeforeEach
    void setUp() {
        service = new SiteSettingService(configMapper);
    }

    // ---------- 样本 ----------

    private SysConfig config(Long id, String key, String value, Integer sensitive, Integer status) {
        SysConfig c = new SysConfig();
        c.setId(id);
        c.setTenantId(0L);
        c.setConfigKey(key);
        c.setConfigValue(value);
        c.setIsSensitive(sensitive);
        c.setStatus(status);
        return c;
    }

    private Map<String, String> values(String... kv) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put(kv[i], kv[i + 1]);
        }
        return m;
    }

    // ---------- 读取 ----------

    @Test
    @DisplayName("getSettings：返回已存在项，null 值归一为空串")
    void testGetSettings() {
        when(configMapper.selectList(any())).thenReturn(List.of(
                config(1L, "site.brand.name", "心飞物流", 0, 1),
                config(2L, "site.brand.slogan", null, 0, 1)));

        Map<String, String> settings = service.getSettings();

        assertEquals(2, settings.size());
        assertEquals("心飞物流", settings.get("site.brand.name"));
        assertEquals("", settings.get("site.brand.slogan"));
    }

    @Test
    @DisplayName("getPublicProfile：仅启用且非空非敏感项下发；敏感项与空白项剔除")
    void testPublicProfileFilters() {
        when(configMapper.selectList(any())).thenReturn(List.of(
                config(1L, "site.brand.name", "  心飞物流  ", 0, 1),
                config(2L, "feature.ai-enabled", "true", 0, 1),
                config(3L, "dashboard.panel.kpi", "1", 1, 1),     // 敏感 → 不下发
                config(4L, "site.brand.footer", "   ", 0, 1),     // 空白 → 不下发
                config(5L, "site.brand.themePrimary", "#FF0033", 0, 1)));

        Map<String, String> profile = service.getPublicProfile();

        assertEquals("心飞物流", profile.get("site.brand.name")); // trim 后下发
        assertEquals("true", profile.get("feature.ai-enabled"));
        assertEquals("#FF0033", profile.get("site.brand.themePrimary"));
        assertFalse(profile.containsKey("dashboard.panel.kpi"));
        assertFalse(profile.containsKey("site.brand.footer"));
    }

    // ---------- 保存校验 ----------

    @Test
    @DisplayName("saveSettings：空/null 一律拒绝；白名单外键静默跳过，整批无可存项则报错")
    void testSaveGuards() {
        assertTrue(assertThrows(BizException.class, () -> service.saveSettings(null))
                .getMessage().contains("没有需要保存的配置项"));
        assertTrue(assertThrows(BizException.class, () -> service.saveSettings(Map.of()))
                .getMessage().contains("没有需要保存的配置项"));

        BizException nonWhitelist = assertThrows(BizException.class,
                () -> service.saveSettings(values("other.business.key", "x")));
        assertTrue(nonWhitelist.getMessage().contains("没有需要保存的配置项"));
        verify(configMapper, never()).insert(any(SysConfig.class));
        verify(configMapper, never()).updateById(any(SysConfig.class));

        // 显式传 null 视为不修改该项，整批无有效值仍报错
        Map<String, String> nullVal = new LinkedHashMap<>();
        nullVal.put("site.brand.name", null);
        assertTrue(assertThrows(BizException.class, () -> service.saveSettings(nullVal))
                .getMessage().contains("没有需要保存的配置项"));
    }

    @Test
    @DisplayName("saveSettings：超 500 字符拒绝")
    void testSaveRejectsOverlength() {
        String longValue = "字".repeat(501);
        BizException ex = assertThrows(BizException.class,
                () -> service.saveSettings(values("site.brand.name", longValue)));
        assertTrue(ex.getMessage().contains("内容过长，最多 500 个字符"));
        verify(configMapper, never()).insert(any(SysConfig.class));
    }

    // ---------- upsert ----------

    @Test
    @DisplayName("saveSettings：新键插入，固定 tenant_id=0、名称取白名单、string/非敏感/启用")
    void testUpsertInsert() {
        when(configMapper.selectOne(any())).thenReturn(null);

        service.saveSettings(values("site.brand.name", "  心飞物流  "));

        ArgumentCaptor<SysConfig> captor = ArgumentCaptor.forClass(SysConfig.class);
        verify(configMapper).insert(captor.capture());
        SysConfig row = captor.getValue();
        assertEquals(0L, row.getTenantId());
        assertEquals("系统名称", row.getConfigName());
        assertEquals("site.brand.name", row.getConfigKey());
        assertEquals("心飞物流", row.getConfigValue()); // trim
        assertEquals("string", row.getValueType());
        assertEquals(0, row.getIsSensitive());
        assertEquals(1, row.getStatus());
        assertNotNull(row.getCreateTime());
        verify(configMapper, never()).updateById(any(SysConfig.class));
    }

    @Test
    @DisplayName("saveSettings：已有键更新值/状态/敏感位；名称为空时回填白名单名")
    void testUpsertUpdate() {
        SysConfig existing = config(9L, "site.brand.name", "旧名", 0, 1);
        existing.setConfigName("");
        when(configMapper.selectOne(any())).thenReturn(existing);

        service.saveSettings(values("site.brand.name", "新名"));

        ArgumentCaptor<SysConfig> captor = ArgumentCaptor.forClass(SysConfig.class);
        verify(configMapper).updateById(captor.capture());
        SysConfig row = captor.getValue();
        assertEquals("新名", row.getConfigValue());
        assertEquals(1, row.getStatus());
        assertEquals(0, row.getIsSensitive());
        assertEquals("系统名称", row.getConfigName()); // 回填
        assertNotNull(row.getUpdateTime());
        verify(configMapper, never()).insert(any(SysConfig.class));
    }

    @Test
    @DisplayName("saveSettings：混合批——白名单内外并存时只写白名单，保留原值语义")
    void testSaveMixedBatchSkipsNonWhitelist() {
        when(configMapper.selectOne(any())).thenReturn(null);
        Map<String, String> batch = new LinkedHashMap<>();
        batch.put("site.brand.name", "心飞物流");
        batch.put("other.key", "不该入库");

        service.saveSettings(batch);

        verify(configMapper).insert(any(SysConfig.class)); // 仅 1 次（另一键被跳过）
        verify(configMapper, never()).updateById(any(SysConfig.class));
    }

    // ---------- 静态白名单 ----------

    @Test
    @DisplayName("keyNames：固定 13 个 site.brand.* 键，含名称/主色/横版 Logo")
    void testKeyNames() {
        Map<String, String> names = SiteSettingService.keyNames();
        assertEquals(13, names.size());
        assertEquals("系统名称", names.get("site.brand.name"));
        assertEquals("品牌主色", names.get("site.brand.themePrimary"));
        assertEquals("横版 Logo", names.get("site.brand.logoFull"));
        assertTrue(names.keySet().stream().allMatch(k -> k.startsWith("site.brand.")));
    }
}

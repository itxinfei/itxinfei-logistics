package com.itxinfei.logistics.service.waybill.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.itxinfei.logistics.DTO.waybill.WaybillTemplateDto;
import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.entity.waybill.WaybillRecord;
import com.itxinfei.logistics.entity.waybill.WaybillTemplate;
import com.itxinfei.logistics.mapper.waybill.WaybillRecordMapper;
import com.itxinfei.logistics.mapper.waybill.WaybillTemplateMapper;
import com.itxinfei.logistics.support.waybill.WaybillHtmlRenderer;
import com.itxinfei.logistics.support.waybill.WaybillSampleModel;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 面单模板服务单测（WD-05 /《104》§4.3）：租户隔离、默认唯一、引用保护、语法门禁。
 *
 * <p>不依赖 Spring / 数据库：全部 mock，只验证编排与校验口径。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-28
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("面单模板服务：保存校验 / 默认唯一 / 删除保护")
class WaybillTemplateServiceImplTest {

    private static final Long TENANT_ID = 1L;
    private static final Long OTHER_TENANT_ID = 2L;
    private static final String HTML = "<style>@page{size:100mm 150mm;}</style><div>${orderNo}</div>";

    @Mock
    private WaybillTemplateMapper templateMapper;
    @Mock
    private WaybillRecordMapper recordMapper;
    @Mock
    private WaybillHtmlRenderer htmlRenderer;
    @Mock
    private WaybillSampleModel sampleModel;

    @InjectMocks
    private WaybillTemplateServiceImpl service;

    @Captor
    private ArgumentCaptor<WaybillTemplate> templateCaptor;

    /** LambdaWrapper 的列解析依赖 TableInfoHelper，纯 Mockito 单测需手动注册（与面单既有测试同法） */
    @BeforeAll
    static void initMybatisTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, WaybillTemplate.class);
        TableInfoHelper.initTableInfo(assistant, WaybillRecord.class);
    }

    @AfterEach
    void clearTenant() {
        TenantContextHolder.clear();
    }

    private void givenTenant(Long tenantId) {
        TenantContextHolder.setTenantId(tenantId);
    }

    private WaybillTemplateDto dto() {
        WaybillTemplateDto dto = new WaybillTemplateDto();
        dto.setName("标准热敏面单");
        dto.setPaperType(WaybillTemplate.PAPER_THERMAL_100X150);
        dto.setHtmlContent(HTML);
        return dto;
    }

    private WaybillTemplate persisted(Long id) {
        WaybillTemplate t = new WaybillTemplate();
        t.setId(id);
        t.setTenantId(TENANT_ID);
        t.setName("标准热敏面单");
        t.setPaperType(WaybillTemplate.PAPER_THERMAL_100X150);
        t.setHtmlContent(HTML);
        t.setIsDefault(0);
        return t;
    }

    @Test
    @DisplayName("新增：过语法门禁、写入上下文租户，不采信传入租户")
    void savesNewTemplateWithContextTenant() {
        givenTenant(TENANT_ID);
        when(templateMapper.selectCount(any())).thenReturn(0L);
        when(templateMapper.insert(templateCaptor.capture())).thenAnswer(inv -> {
            inv.getArgument(0, WaybillTemplate.class).setId(11L);
            return 1;
        });
        when(templateMapper.selectById(11L)).thenReturn(persisted(11L));

        WaybillTemplate saved = service.save(dto());

        assertEquals(11L, saved.getId());
        assertEquals(TENANT_ID, templateCaptor.getValue().getTenantId());
        assertEquals("标准热敏面单", templateCaptor.getValue().getName());
        verify(htmlRenderer).validate(HTML);
        verify(templateMapper, never()).update(any(), any());
    }

    @Test
    @DisplayName("保存前语法非法直接拒绝，不落库")
    void rejectsInvalidFreemarker() {
        givenTenant(TENANT_ID);
        doThrow(new IllegalArgumentException("面单模板语法错误: unexpected end"))
                .when(htmlRenderer).validate(HTML);

        assertThrows(IllegalArgumentException.class, () -> service.save(dto()));
        verify(templateMapper, never()).insert(any(WaybillTemplate.class));
    }

    @Test
    @DisplayName("同名模板拒绝保存")
    void rejectsDuplicateName() {
        givenTenant(TENANT_ID);
        when(templateMapper.selectCount(any())).thenReturn(1L);

        assertThrows(IllegalArgumentException.class, () -> service.save(dto()));
        verify(templateMapper, never()).insert(any(WaybillTemplate.class));
    }

    @Test
    @DisplayName("空名称 / 空内容 / 未知纸张类型均拒绝")
    void rejectsBlankFields() {
        givenTenant(TENANT_ID);
        WaybillTemplateDto noName = dto();
        noName.setName("  ");
        assertThrows(IllegalArgumentException.class, () -> service.save(noName));

        WaybillTemplateDto noHtml = dto();
        noHtml.setHtmlContent("");
        assertThrows(IllegalArgumentException.class, () -> service.save(noHtml));

        WaybillTemplateDto badPaper = dto();
        badPaper.setPaperType(9);
        assertThrows(IllegalArgumentException.class, () -> service.save(badPaper));

        verify(templateMapper, never()).insert(any(WaybillTemplate.class));
    }

    @Test
    @DisplayName("设为默认时清掉同租户其它模板的默认标记")
    void setDefaultClearsOthers() {
        givenTenant(TENANT_ID);
        WaybillTemplateDto dto = dto();
        dto.setIsDefault(1);
        when(templateMapper.selectCount(any())).thenReturn(0L);
        when(templateMapper.insert(templateCaptor.capture())).thenAnswer(inv -> {
            inv.getArgument(0, WaybillTemplate.class).setId(12L);
            return 1;
        });
        when(templateMapper.selectById(12L)).thenReturn(persisted(12L));

        service.save(dto);

        assertEquals(1, templateCaptor.getValue().getIsDefault());
        // 自身插入后再执行一次「其它模板 is_default=0」的更新
        verify(templateMapper).update(any(), any());
    }

    @Test
    @DisplayName("已被面单引用的模板不可删除")
    void rejectsDeleteWhenReferenced() {
        givenTenant(TENANT_ID);
        when(templateMapper.selectById(9L)).thenReturn(persisted(9L));
        when(recordMapper.selectCount(any())).thenReturn(3L);

        IllegalStateException ex = assertThrows(IllegalStateException.class, () -> service.remove(9L));
        assertTrue(ex.getMessage().contains("3"));
        verify(templateMapper, never()).deleteById(anyLong());
    }

    @Test
    @DisplayName("无引用时可删除")
    void deletesWhenNotReferenced() {
        givenTenant(TENANT_ID);
        when(templateMapper.selectById(9L)).thenReturn(persisted(9L));
        when(recordMapper.selectCount(any())).thenReturn(0L);

        service.remove(9L);

        verify(templateMapper).deleteById(9L);
    }

    @Test
    @DisplayName("跨租户读取模板视为越权")
    void deniesCrossTenantRead() {
        givenTenant(OTHER_TENANT_ID);
        when(templateMapper.selectById(9L)).thenReturn(persisted(9L));

        assertThrows(IllegalStateException.class, () -> service.getById(9L));
    }

    @Test
    @DisplayName("设默认：已是默认直接返回；否则清其它并置 1")
    void setDefaultIsIdempotent() {
        givenTenant(TENANT_ID);
        WaybillTemplate already = persisted(9L);
        already.setIsDefault(1);
        when(templateMapper.selectById(9L)).thenReturn(already);
        assertEquals(9L, service.setDefault(9L).getId());
        verify(templateMapper, never()).update(any(), any());

        WaybillTemplate notDefault = persisted(10L);
        when(templateMapper.selectById(10L)).thenReturn(notDefault);
        service.setDefault(10L);
        // 两次更新：先把同租户其它模板的 is_default 置 0，再把自身置 1
        verify(templateMapper, times(2)).update(any(), any());
    }

    @Test
    @DisplayName("预览带 sample 标记，且先过语法门禁")
    void previewReturnsSampleHtml() {
        when(sampleModel.build()).thenReturn(Map.of("orderNo", "DEMO"));
        when(htmlRenderer.render(anyString(), any())).thenReturn("<div>DEMO</div>");

        Map<String, Object> result = service.preview(HTML);

        assertEquals("<div>DEMO</div>", result.get("html"));
        assertEquals(Boolean.TRUE, result.get("sample"));
        verify(htmlRenderer).validate(HTML);
    }
}

package com.itxinfei.logistics.auth.service.v1;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.itxinfei.logistics.auth.common.BizException;
import com.itxinfei.logistics.auth.common.v1.OptionVO;
import com.itxinfei.logistics.auth.common.v1.PageResult;
import com.itxinfei.logistics.auth.common.v1.TenantPlanForm;
import com.itxinfei.logistics.auth.common.v1.TenantPlanVO;
import com.itxinfei.logistics.auth.entity.AuthTenant;
import com.itxinfei.logistics.auth.entity.SysTenantPlan;
import com.itxinfei.logistics.auth.entity.SysTenantPlanMenu;
import com.itxinfei.logistics.auth.mapper.AuthTenantMapper;
import com.itxinfei.logistics.auth.mapper.SysTenantPlanMapper;
import com.itxinfei.logistics.auth.mapper.SysTenantPlanMenuMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 租户套餐服务单测：分页/选项/回显、创建校验与编码唯一、更新部分字段保持语义、
 * 删除占用校验（被租户引用拒绝）、套餐-菜单批量替换与清空。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("租户套餐服务")
class TenantPlanServiceTest {

    @Mock
    private SysTenantPlanMapper planMapper;
    @Mock
    private SysTenantPlanMenuMapper planMenuMapper;
    @Mock
    private AuthTenantMapper tenantMapper;

    private TenantPlanService service;

    @BeforeAll
    static void initTableMeta() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, SysTenantPlan.class);
        TableInfoHelper.initTableInfo(assistant, SysTenantPlanMenu.class);
        TableInfoHelper.initTableInfo(assistant, AuthTenant.class);
    }

    @BeforeEach
    void setUp() {
        service = new TenantPlanService(planMapper, planMenuMapper, tenantMapper);
    }

    // ---------- 样本 ----------

    private SysTenantPlan plan(Long id, String code, String name, Integer status, Integer sort) {
        SysTenantPlan p = new SysTenantPlan();
        p.setId(id);
        p.setCode(code);
        p.setName(name);
        p.setStatus(status);
        p.setSort(sort);
        p.setRemark("备注");
        return p;
    }

    private TenantPlanForm form(String name, String code) {
        TenantPlanForm f = new TenantPlanForm();
        f.setName(name);
        f.setCode(code);
        return f;
    }

    // ---------- 查询 ----------

    @Test
    @DisplayName("page：视图映射字段与时间格式化")
    void testPageMapsVo() {
        SysTenantPlan p = plan(1L, "basic", "基础版", 1, 2);
        p.setCreateTime(LocalDateTime.of(2026, 12, 1, 10, 0, 0));
        p.setUpdateTime(null);
        IPage<SysTenantPlan> page = mock(IPage.class);
        when(page.getRecords()).thenReturn(List.of(p));
        when(page.getTotal()).thenReturn(1L);
        when(planMapper.selectPage(any(), any())).thenReturn(page);

        PageResult<TenantPlanVO> result = service.page(1, 10, null, null);

        assertEquals(1L, result.getTotal());
        TenantPlanVO vo = result.getList().get(0);
        assertEquals("basic", vo.getCode());
        assertEquals("基础版", vo.getName());
        assertEquals(2, vo.getSort());
        assertEquals("2026-12-01 10:00:00", vo.getCreateTime());
        assertNull(vo.getUpdateTime());
    }

    @Test
    @DisplayName("options：启用套餐 value=ID、label=名称")
    void testOptions() {
        when(planMapper.selectList(any())).thenReturn(List.of(
                plan(1L, "basic", "基础版", 1, 1),
                plan(2L, "pro", "专业版", 1, 2)));

        List<OptionVO> options = service.options();

        assertEquals(2, options.size());
        assertEquals("1", options.get(0).getValue());
        assertEquals("基础版", options.get(0).getLabel());
    }

    @Test
    @DisplayName("form：回显全字段")
    void testForm() {
        when(planMapper.selectById(3L)).thenReturn(plan(3L, "ent", "企业版", 1, 5));

        TenantPlanForm f = service.form(3L);

        assertEquals(3L, f.getId());
        assertEquals("ent", f.getCode());
        assertEquals("企业版", f.getName());
        assertEquals(5, f.getSort());
    }

    // ---------- 增删改 ----------

    @Test
    @DisplayName("create：名称/编码必填；编码唯一；状态与排序缺省 1")
    void testCreateGuardsAndDefaults() {
        assertTrue(assertThrows(BizException.class, () -> service.create(form("  ", "basic")))
                .getMessage().contains("套餐名称与编码不能为空"));
        assertTrue(assertThrows(BizException.class, () -> service.create(form("基础版", " ")))
                .getMessage().contains("套餐名称与编码不能为空"));

        when(planMapper.selectCount(any())).thenReturn(1L);
        BizException dup = assertThrows(BizException.class, () -> service.create(form("基础版", " basic ")));
        assertTrue(dup.getMessage().contains("套餐编码已存在：basic"));

        when(planMapper.selectCount(any())).thenReturn(0L);
        TenantPlanForm f = form(" 基础版 ", " basic ");
        f.setStatus(null);
        f.setSort(null);
        service.create(f);

        ArgumentCaptor<SysTenantPlan> captor = ArgumentCaptor.forClass(SysTenantPlan.class);
        verify(planMapper).insert(captor.capture());
        SysTenantPlan row = captor.getValue();
        assertEquals("基础版", row.getName());
        assertEquals("basic", row.getCode());
        assertEquals(1, row.getStatus());
        assertEquals(1, row.getSort());
    }

    @Test
    @DisplayName("update：不存在拒绝；改码查重；未传字段保持原值")
    void testUpdateSemantics() {
        when(planMapper.selectById(9L)).thenReturn(null);
        assertTrue(assertThrows(BizException.class, () -> service.update(9L, form("x", "y")))
                .getMessage().contains("租户套餐不存在"));

        SysTenantPlan exist = plan(1L, "basic", "基础版", 1, 1);
        when(planMapper.selectById(1L)).thenReturn(exist);
        when(planMapper.selectCount(any())).thenReturn(1L);
        assertTrue(assertThrows(BizException.class, () -> service.update(1L, form("基础版", " pro ")))
                .getMessage().contains("套餐编码已存在：pro"));

        TenantPlanForm f = new TenantPlanForm();
        f.setName(" 基础版改 ");   // 名称更新
        f.setCode("basic");       // 同码不触发查重
        f.setStatus(null);        // 保持
        f.setSort(null);          // 保持
        f.setRemark("新备注");
        service.update(1L, f);

        ArgumentCaptor<SysTenantPlan> captor = ArgumentCaptor.forClass(SysTenantPlan.class);
        verify(planMapper).updateById(captor.capture());
        SysTenantPlan row = captor.getValue();
        assertEquals("基础版改", row.getName());
        assertEquals(1, row.getStatus()); // 保持
        assertEquals(1, row.getSort());   // 保持
        assertEquals("新备注", row.getRemark());
        assertEquals("basic", row.getCode());
    }

    @Test
    @DisplayName("deleteByIds：仍被租户引用的套餐拒绝删除，且不触碰关联菜单")
    void testDeleteRejectsReferenced() {
        when(tenantMapper.selectCount(any())).thenReturn(2L);

        BizException ex = assertThrows(BizException.class, () -> service.deleteByIds(List.of(1L)));
        assertTrue(ex.getMessage().contains("套餐已被 2 个租户引用，无法删除"));
        verify(planMapper, never()).deleteByIds(anyList());
        verify(planMenuMapper, never()).delete(any());
    }

    @Test
    @DisplayName("deleteByIds：未被引用时先删套餐再清关联菜单")
    void testDeleteCleansRelations() {
        when(tenantMapper.selectCount(any())).thenReturn(0L);

        service.deleteByIds(List.of(1L, 2L));

        verify(planMapper).deleteByIds(List.of(1L, 2L));
        verify(planMenuMapper).delete(any());
    }

    // ---------- 套餐菜单 ----------

    @Test
    @DisplayName("getMenuIds：返回该套餐全部菜单 ID")
    void testGetMenuIds() {
        SysTenantPlanMenu m1 = new SysTenantPlanMenu();
        m1.setMenuId(11L);
        SysTenantPlanMenu m2 = new SysTenantPlanMenu();
        m2.setMenuId(22L);
        when(planMenuMapper.selectList(any())).thenReturn(List.of(m1, m2));

        assertEquals(List.of(11L, 22L), service.getMenuIds(1L));
    }

    @Test
    @DisplayName("updateMenus：先删后插；menuIds 为空只删不插；套餐不存在拒绝")
    void testUpdateMenus() {
        when(planMapper.selectById(9L)).thenReturn(null);
        assertTrue(assertThrows(BizException.class, () -> service.updateMenus(9L, List.of(1L)))
                .getMessage().contains("租户套餐不存在"));

        when(planMapper.selectById(1L)).thenReturn(plan(1L, "basic", "基础版", 1, 1));
        service.updateMenus(1L, List.of(10L, 20L));
        verify(planMenuMapper).delete(any());
        ArgumentCaptor<SysTenantPlanMenu> captor = ArgumentCaptor.forClass(SysTenantPlanMenu.class);
        verify(planMenuMapper, org.mockito.Mockito.times(2)).insert(captor.capture());
        assertEquals(10L, captor.getAllValues().get(0).getMenuId());
        assertEquals(20L, captor.getAllValues().get(1).getMenuId());
        assertTrue(captor.getAllValues().stream().allMatch(m -> m.getPlanId().equals(1L)));

        when(planMapper.selectById(1L)).thenReturn(plan(1L, "basic", "基础版", 1, 1));
        service.updateMenus(1L, null);
        verify(planMenuMapper, org.mockito.Mockito.times(2)).delete(any());
    }
}

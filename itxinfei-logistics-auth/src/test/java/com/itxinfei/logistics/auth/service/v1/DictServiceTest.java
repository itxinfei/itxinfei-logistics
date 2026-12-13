package com.itxinfei.logistics.auth.service.v1;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.itxinfei.logistics.auth.common.BizException;
import com.itxinfei.logistics.auth.common.v1.DictItemForm;
import com.itxinfei.logistics.auth.common.v1.DictItemOptionVO;
import com.itxinfei.logistics.auth.common.v1.DictItemVO;
import com.itxinfei.logistics.auth.common.v1.DictTypeForm;
import com.itxinfei.logistics.auth.common.v1.DictTypeVO;
import com.itxinfei.logistics.auth.common.v1.PageResult;
import com.itxinfei.logistics.auth.entity.DictItem;
import com.itxinfei.logistics.auth.entity.DictType;
import com.itxinfei.logistics.auth.mapper.DictItemMapper;
import com.itxinfei.logistics.auth.mapper.DictTypeMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 数据字典服务单测（《62》§4.3）：类型/项两级 CRUD、编码唯一、跨字典 id 归属校验、
 * 删除类型前须清空字典项、tagType 归一与 sort/status 缺省。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("数据字典服务")
class DictServiceTest {

    @Mock
    private DictTypeMapper dictTypeMapper;
    @Mock
    private DictItemMapper dictItemMapper;
    @Mock
    private IPage<DictType> typePage;
    @Mock
    private IPage<DictItem> itemPage;

    private DictService service;

    @BeforeAll
    static void initTableMeta() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, DictType.class);
        TableInfoHelper.initTableInfo(assistant, DictItem.class);
    }

    @BeforeEach
    void setUp() {
        service = new DictService(dictTypeMapper, dictItemMapper);
    }

    // ---------- 样本 ----------

    private DictType type(Long id, String code, String name) {
        DictType t = new DictType();
        t.setId(id);
        t.setCode(code);
        t.setName(name);
        t.setStatus(1);
        return t;
    }

    private DictItem item(Long id, Long typeId, String value, String label) {
        DictItem i = new DictItem();
        i.setId(id);
        i.setDictTypeId(typeId);
        i.setValue(value);
        i.setLabel(label);
        i.setStatus(1);
        i.setSortValue(id == null ? 1 : id.intValue());
        return i;
    }

    private DictTypeForm typeForm(String name, String code) {
        DictTypeForm f = new DictTypeForm();
        f.setName(name);
        f.setDictCode(code);
        return f;
    }

    private DictItemForm itemForm(String label, String value) {
        DictItemForm f = new DictItemForm();
        f.setLabel(label);
        f.setValue(value);
        return f;
    }

    // ---------- 类型分页 / 选项 / 表单 ----------

    @Test
    @DisplayName("typePage：分页透传并映射 VO")
    void testTypePage() {
        doReturn(typePage).when(dictTypeMapper).selectPage(any(), any());
        when(typePage.getRecords()).thenReturn(List.of(type(1L, "gender", "性别")));
        when(typePage.getTotal()).thenReturn(1L);

        PageResult<DictTypeVO> r = service.page(1L, 20L, "性", 1);
        assertEquals(1L, r.getTotal());
        assertEquals("gender", r.getList().get(0).getDictCode());
    }

    @Test
    @DisplayName("options：启用类型的 value=编码")
    void testOptions() {
        when(dictTypeMapper.selectList(any())).thenReturn(List.of(type(1L, "gender", "性别")));
        var list = service.options();
        assertEquals("gender", list.get(0).getValue());
        assertEquals("性别", list.get(0).getLabel());
    }

    @Test
    @DisplayName("typeFormData：不存在拒绝；存在映射")
    void testTypeFormData() {
        when(dictTypeMapper.selectById(9L)).thenReturn(null);
        assertTrue(assertThrows(BizException.class, () -> service.typeFormData(9L)).getMessage()
                .contains("字典不存在"));

        DictType t = type(1L, "gender", "性别");
        t.setRemark("备注");
        when(dictTypeMapper.selectById(1L)).thenReturn(t);
        DictTypeForm f = service.typeFormData(1L);
        assertEquals("gender", f.getDictCode());
        assertEquals("备注", f.getRemark());
    }

    // ---------- 类型增删改 ----------

    @Test
    @DisplayName("createType：名称/编码缺失、编码非法、重复分别拒绝")
    void testCreateTypeValidates() {
        assertTrue(assertThrows(BizException.class,
                () -> service.createType(typeForm(" ", "gender"))).getMessage().contains("名称不能为空"));
        assertTrue(assertThrows(BizException.class,
                () -> service.createType(typeForm("性别", " "))).getMessage().contains("编码不能为空"));
        assertTrue(assertThrows(BizException.class,
                () -> service.createType(typeForm("性别", "a b!"))).getMessage().contains("只能包含字母"));

        when(dictTypeMapper.selectCount(any())).thenReturn(1L);
        assertTrue(assertThrows(BizException.class,
                () -> service.createType(typeForm("性别", "gender"))).getMessage().contains("编码已存在"));
        verify(dictTypeMapper, never()).insert(any(DictType.class));
    }

    @Test
    @DisplayName("createType：规范化落库，状态缺省启用")
    void testCreateTypeNormalizes() {
        when(dictTypeMapper.selectCount(any())).thenReturn(0L);
        doAnswer(inv -> {
            ((DictType) inv.getArgument(0)).setId(5L);
            return 1;
        }).when(dictTypeMapper).insert(any(DictType.class));

        DictTypeForm f = typeForm("  性别  ", "  gender  ");
        f.setStatus(null);
        Long id = service.createType(f);

        assertEquals(5L, id);
        ArgumentCaptor<DictType> captor = ArgumentCaptor.forClass(DictType.class);
        verify(dictTypeMapper).insert(captor.capture());
        assertEquals("性别", captor.getValue().getName());
        assertEquals("gender", captor.getValue().getCode());
        assertEquals(1, captor.getValue().getStatus());
    }

    @Test
    @DisplayName("updateType：改编码需查重；未改不查；状态可选更新")
    void testUpdateType() {
        DictType exist = type(1L, "gender", "旧名");
        when(dictTypeMapper.selectById(1L)).thenReturn(exist);
        when(dictTypeMapper.selectCount(any())).thenReturn(1L);

        assertTrue(assertThrows(BizException.class,
                () -> service.updateType(1L, typeForm("性别", "sex"))).getMessage().contains("编码已存在"));

        DictTypeForm same = typeForm("新名", "gender");
        same.setStatus(0);
        same.setRemark("改说明");
        service.updateType(1L, same);
        assertEquals("新名", exist.getName());
        assertEquals(0, exist.getStatus());
        assertEquals("改说明", exist.getRemark());
        verify(dictTypeMapper, times(1)).selectCount(any());
    }

    @Test
    @DisplayName("deleteTypes：存在字典项时拒绝，避免孤立引用源")
    void testDeleteTypesGuardsItems() {
        DictType t = type(1L, "gender", "性别");
        when(dictTypeMapper.selectById(1L)).thenReturn(t);
        when(dictItemMapper.selectCount(any())).thenReturn(1L);
        assertTrue(assertThrows(BizException.class, () -> service.deleteTypes(List.of(1L))).getMessage()
                .contains("请先删除字典项"));
        verify(dictTypeMapper, never()).deleteById(any(DictType.class));

        when(dictItemMapper.selectCount(any())).thenReturn(0L);
        service.deleteTypes(List.of(1L));
        verify(dictTypeMapper).deleteById(1L);
    }

    // ---------- 字典项 ----------

    @Test
    @DisplayName("itemPage：按编码定位类型后分页，VO 带 dictCode")
    void testItemPage() {
        when(dictTypeMapper.selectOne(any())).thenReturn(type(1L, "gender", "性别"));
        doReturn(itemPage).when(dictItemMapper).selectPage(any(), any());
        when(itemPage.getRecords()).thenReturn(List.of(item(10L, 1L, "M", "男")));
        when(itemPage.getTotal()).thenReturn(1L);

        PageResult<DictItemVO> r = service.itemPage("gender", 1L, 20L, "男");
        assertEquals(1L, r.getTotal());
        assertEquals("gender", r.getList().get(0).getDictCode());
        assertEquals("M", r.getList().get(0).getValue());
    }

    @Test
    @DisplayName("itemOptions：字典编码缺失/不存在分别拒绝")
    void testItemOptionsGuards() {
        assertTrue(assertThrows(BizException.class, () -> service.itemOptions("  ")).getMessage()
                .contains("缺少字典编码"));
        when(dictTypeMapper.selectOne(any())).thenReturn(null);
        assertTrue(assertThrows(BizException.class, () -> service.itemOptions("nope")).getMessage()
                .contains("字典不存在"));
    }

    @Test
    @DisplayName("itemOptions：仅启用项映射为候选（含 tagType）")
    void testItemOptionsMapsTagType() {
        when(dictTypeMapper.selectOne(any())).thenReturn(type(1L, "gender", "性别"));
        DictItem i = item(10L, 1L, "M", "男");
        i.setTagType("primary");
        when(dictItemMapper.selectList(any())).thenReturn(List.of(i));
        List<DictItemOptionVO> list = service.itemOptions("gender");
        assertEquals(1, list.size());
        assertEquals("primary", list.get(0).getTagType());
    }

    @Test
    @DisplayName("itemFormData：跨字典 id 一律视为不存在")
    void testItemFormDataRejectsCrossDict() {
        when(dictTypeMapper.selectOne(any())).thenReturn(type(1L, "gender", "性别"));
        DictItem other = item(10L, 99L, "M", "男");
        when(dictItemMapper.selectById(10L)).thenReturn(other);
        assertTrue(assertThrows(BizException.class,
                () -> service.itemFormData("gender", 10L)).getMessage().contains("字典项不存在"));
    }

    @Test
    @DisplayName("createItem：标签/值缺失、值重复拒绝；tagType 归一、sort/status 缺省")
    void testCreateItem() {
        when(dictTypeMapper.selectOne(any())).thenReturn(type(1L, "gender", "性别"));
        assertTrue(assertThrows(BizException.class,
                () -> service.createItem("gender", itemForm(" ", "M"))).getMessage().contains("标签不能为空"));
        assertTrue(assertThrows(BizException.class,
                () -> service.createItem("gender", itemForm("男", " "))).getMessage().contains("值不能为空"));

        when(dictItemMapper.selectCount(any())).thenReturn(1L);
        assertTrue(assertThrows(BizException.class,
                () -> service.createItem("gender", itemForm("男", "M"))).getMessage().contains("值已存在"));
        verify(dictItemMapper, never()).insert(any(DictItem.class));

        when(dictItemMapper.selectCount(any())).thenReturn(0L);
        doAnswer(inv -> {
            ((DictItem) inv.getArgument(0)).setId(10L);
            return 1;
        }).when(dictItemMapper).insert(any(DictItem.class));
        DictItemForm f = itemForm("  男  ", "  M  ");
        f.setTagType("  ");
        f.setSort(null);
        f.setStatus(null);
        Long id = service.createItem("gender", f);

        assertEquals(10L, id);
        ArgumentCaptor<DictItem> captor = ArgumentCaptor.forClass(DictItem.class);
        verify(dictItemMapper).insert(captor.capture());
        DictItem saved = captor.getValue();
        assertEquals("男", saved.getLabel());
        assertEquals("M", saved.getValue());
        assertEquals("", saved.getTagType(), "空标签样式归一为空串");
        assertEquals(1, saved.getSortValue());
        assertEquals(1, saved.getStatus());
    }

    @Test
    @DisplayName("updateItem：改值需查重；label/value/sort/status 更新")
    void testUpdateItem() {
        when(dictTypeMapper.selectOne(any())).thenReturn(type(1L, "gender", "性别"));
        DictItem exist = item(10L, 1L, "M", "旧标签");
        when(dictItemMapper.selectById(10L)).thenReturn(exist);
        // 同方法先返回重复、后返回不重复，用序列避免重复 stub 被判 UnnecessaryStubbing
        when(dictItemMapper.selectCount(any())).thenReturn(1L, 0L);

        assertTrue(assertThrows(BizException.class,
                () -> service.updateItem("gender", 10L, itemForm("男", "F"))).getMessage().contains("值已存在"));

        DictItemForm f = itemForm("新标签", "M");
        f.setSort(5);
        f.setStatus(0);
        service.updateItem("gender", 10L, f);
        assertEquals("新标签", exist.getLabel());
        assertEquals(5, exist.getSortValue());
        assertEquals(0, exist.getStatus());
    }

    @Test
    @DisplayName("deleteItems：逐项校验归属后删除")
    void testDeleteItems() {
        when(dictTypeMapper.selectOne(any())).thenReturn(type(1L, "gender", "性别"));
        DictItem a = item(10L, 1L, "M", "男");
        DictItem b = item(11L, 1L, "F", "女");
        when(dictItemMapper.selectById(10L)).thenReturn(a);
        when(dictItemMapper.selectById(11L)).thenReturn(b);
        when(dictItemMapper.selectById(12L)).thenReturn(item(12L, 99L, "X", "他"));

        assertTrue(assertThrows(BizException.class,
                () -> service.deleteItems("gender", List.of(12L))).getMessage().contains("字典项不存在"));
        verify(dictItemMapper, never()).deleteById(12L);

        service.deleteItems("gender", List.of(10L, 11L));
        verify(dictItemMapper).deleteById(10L);
        verify(dictItemMapper).deleteById(11L);
    }
}

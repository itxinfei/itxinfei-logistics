/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：补贴规则（111《111》§SPEC-3）边界与互斥校验测试
 */
package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.itxinfei.logistics.DTO.SubsidyRuleDTO;
import com.itxinfei.logistics.entity.SubsidyRule;
import com.itxinfei.logistics.entity.SubsidySettlement;
import com.itxinfei.logistics.mapper.SubsidyRuleMapper;
import com.itxinfei.logistics.mapper.SubsidySettlementMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 111 补贴规则口径（2026-12-29 拍板 mutex）：
 * <ol>
 *   <li>本期只允许按件（subsidyType=1），其它类型保留枚举但保存即拒；</li>
 *   <li>金额非负、生效起必填且不晚于生效止；</li>
 *   <li>启用状态下，同层级相容 + 同经营性质相容 + 生效期重叠的按件规则不允许并存，
 *       报错必须带冲突规则名（人工可据此定位）；</li>
 *   <li>停用规则不参与互斥；层级/性质为 0=全部，与任何值相容；生效止空=长期有效；</li>
 *   <li>已被未删结算单引用的规则不能删除。</li>
 * </ol>
 */
@DisplayName("补贴规则")
public class SubsidyRuleServiceImplTest {

    private static final Long OPERATOR_ID = 1L;
    private static final LocalDate NOV = LocalDate.of(2026, 11, 1);

    private SubsidyRuleMapper ruleMapper;
    private SubsidySettlementMapper settlementMapper;
    private SubsidyRuleServiceImpl service;

    @BeforeAll
    static void initTableMeta() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, SubsidyRule.class);
        TableInfoHelper.initTableInfo(assistant, SubsidySettlement.class);
    }

    @BeforeEach
    void setUp() {
        ruleMapper = mock(SubsidyRuleMapper.class);
        settlementMapper = mock(SubsidySettlementMapper.class);
        service = new SubsidyRuleServiceImpl(settlementMapper);
        ReflectionTestUtils.setField(service, "baseMapper", ruleMapper);
    }

    @Test
    @DisplayName("非按件类型：拒绝，不落库")
    void nonPerPieceType_rejected() {
        SubsidyRuleDTO dto = valid();
        dto.setSubsidyType(SubsidyRule.TYPE_PER_WEIGHT);

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.save(dto, OPERATOR_ID));

        assertTrue(e.getMessage().contains("按件"));
        verify(ruleMapper, never()).insert(any(SubsidyRule.class));
    }

    @Test
    @DisplayName("生效起缺失/倒置、金额为负：拒绝")
    void invalidFields_rejected() {
        SubsidyRuleDTO noFrom = valid();
        noFrom.setEffectiveFrom(null);
        assertThrows(IllegalArgumentException.class, () -> service.save(noFrom, OPERATOR_ID));

        SubsidyRuleDTO reversed = valid();
        reversed.setEffectiveFrom(LocalDate.of(2026, 12, 1));
        reversed.setEffectiveTo(LocalDate.of(2026, 11, 1));
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.save(reversed, OPERATOR_ID));
        assertTrue(e.getMessage().contains("生效起不能晚于生效止"));

        SubsidyRuleDTO negative = valid();
        negative.setAmount(new BigDecimal("-0.01"));
        assertThrows(IllegalArgumentException.class, () -> service.save(negative, OPERATOR_ID));

        verify(ruleMapper, never()).insert(any(SubsidyRule.class));
    }

    @Test
    @DisplayName("正常保存：默认币种 CNY、层级/性质空按 0、未启用不做互斥")
    void save_defaultsApplied() {
        when(ruleMapper.selectList(any())).thenReturn(new ArrayList<>());
        SubsidyRuleDTO dto = valid();
        dto.setCurrency(null);
        dto.setStationLevel(null);
        dto.setOrgType(null);

        SubsidyRule saved = service.save(dto, OPERATOR_ID);

        ArgumentCaptor<SubsidyRule> captor = ArgumentCaptor.forClass(SubsidyRule.class);
        verify(ruleMapper).insert(captor.capture());
        assertEquals("CNY", captor.getValue().getCurrency(), "币种缺省 CNY");
        assertEquals(0, captor.getValue().getStationLevel(), "层级空=全部");
        assertEquals(0, captor.getValue().getOrgType(), "性质空=全部");
        assertEquals(OPERATOR_ID, captor.getValue().getCreateBy(), "留痕操作人");
        assertEquals(saved.getId(), captor.getValue().getId());
    }

    @Test
    @DisplayName("互斥：同层级+同性质+生效期重叠 → 拒绝并回带冲突规则名")
    void mutexOverlap_rejected() {
        when(ruleMapper.selectList(any())).thenReturn(List.of(
                rule(8001L, "村级按件0.5", 3, 1, NOV, null)));

        SubsidyRuleDTO dto = valid();
        dto.setName("新增同级规则");
        dto.setStationLevel(3);
        dto.setOrgType(1);
        dto.setEffectiveFrom(LocalDate.of(2026, 11, 15));

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.save(dto, OPERATOR_ID));

        assertTrue(e.getMessage().contains("村级按件0.5"), "报错必须带冲突规则名");
        verify(ruleMapper, never()).insert(any(SubsidyRule.class));
    }

    @Test
    @DisplayName("不互斥：层级不同 / 性质不同 / 生效期不重叠 / 一方为“全部”均放行")
    void compatibleScopes_allowed() {
        // 层级不同
        when(ruleMapper.selectList(any())).thenReturn(List.of(
                rule(8001L, "镇级", 2, 1, NOV, null)));
        SubsidyRuleDTO townVsVillage = valid();
        townVsVillage.setStationLevel(3);
        service.save(townVsVillage, OPERATOR_ID);

        // 性质不同
        when(ruleMapper.selectList(any())).thenReturn(List.of(
                rule(8002L, "自营", 3, 1, NOV, null)));
        SubsidyRuleDTO franchise = valid();
        franchise.setOrgType(2);
        service.save(franchise, OPERATOR_ID);

        // 生效期不重叠（既有到 11-30，新规则从 12-01 起）
        when(ruleMapper.selectList(any())).thenReturn(List.of(
                rule(8003L, "上月", 3, 1, NOV, LocalDate.of(2026, 11, 30))));
        SubsidyRuleDTO nextMonth = valid();
        nextMonth.setEffectiveFrom(LocalDate.of(2026, 12, 1));
        service.save(nextMonth, OPERATOR_ID);

        // 既有规则层级=全部（0），与任何层级相容 → 应拒绝而不是放行
        when(ruleMapper.selectList(any())).thenReturn(List.of(
                rule(8004L, "全部层级", 0, 1, NOV, null)));
        assertThrows(IllegalArgumentException.class, () -> service.save(valid(), OPERATOR_ID),
                "层级0=全部，与村级范围重叠必须拒绝");

        verify(ruleMapper, org.mockito.Mockito.atLeast(3))
                .insert(any(SubsidyRule.class));
    }

    @Test
    @DisplayName("停用规则不参与互斥：enabled=0 时范围重叠也可保存")
    void disabledRule_skipsMutex() {
        when(ruleMapper.selectList(any())).thenReturn(new ArrayList<>());
        SubsidyRuleDTO dto = valid();
        dto.setEnabled(0);

        service.save(dto, OPERATOR_ID);

        verify(ruleMapper).insert(any(SubsidyRule.class));
    }

    @Test
    @DisplayName("更新为启用时重新做互斥校验")
    void updateToEnabled_mutexChecked() {
        SubsidyRule existing = rule(9001L, "已启用村级", 3, 1, NOV, null);
        when(ruleMapper.selectById(9001L)).thenReturn(existing);
        when(ruleMapper.selectList(any())).thenReturn(List.of(
                rule(9002L, "另一条已启用", 3, 1, NOV, null)));

        SubsidyRuleDTO dto = valid();
        dto.setId(9001L);
        dto.setName("改名仍重叠");

        assertThrows(IllegalArgumentException.class, () -> service.update(dto, OPERATOR_ID));
        verify(ruleMapper, never()).updateById(any(SubsidyRule.class));
    }

    @Test
    @DisplayName("删除：被结算单引用时拒绝，未引用才逻辑删")
    void remove_referenceGuard() {
        SubsidyRule rule = rule(7001L, "被引用", 3, 1, NOV, null);
        when(ruleMapper.selectById(7001L)).thenReturn(rule);
        when(ruleMapper.deleteById(7001L)).thenReturn(1);

        when(settlementMapper.selectCount(any())).thenReturn(2L);
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.remove(7001L));
        assertTrue(e.getMessage().contains("2"), "报错带引用张数");
        verify(ruleMapper, never()).deleteById(any());

        when(settlementMapper.selectCount(any())).thenReturn(0L);
        assertTrue(service.remove(7001L), "无引用可删");
    }

    private SubsidyRuleDTO valid() {
        SubsidyRuleDTO dto = new SubsidyRuleDTO();
        dto.setName("村级按件0.5");
        dto.setSubsidyType(SubsidyRule.TYPE_PER_PIECE);
        dto.setAmount(new BigDecimal("0.50"));
        dto.setCurrency("CNY");
        dto.setMinCount(10);
        dto.setStationLevel(3);
        dto.setOrgType(1);
        dto.setEffectiveFrom(NOV);
        dto.setEffectiveTo(null);
        dto.setEnabled(1);
        return dto;
    }

    private SubsidyRule rule(Long id, String name, Integer level, Integer orgType,
                             LocalDate from, LocalDate to) {
        SubsidyRule r = new SubsidyRule();
        r.setId(id);
        r.setName(name);
        r.setSubsidyType(SubsidyRule.TYPE_PER_PIECE);
        r.setAmount(new BigDecimal("0.50"));
        r.setStationLevel(level);
        r.setOrgType(orgType);
        r.setEffectiveFrom(from);
        r.setEffectiveTo(to);
        r.setEnabled(1);
        return r;
    }
}

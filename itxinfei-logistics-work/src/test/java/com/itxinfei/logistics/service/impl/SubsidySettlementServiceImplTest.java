/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：补贴月结（111《111》§SPEC-3.2）计算口径与重算安全性测试
 */
package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.itxinfei.logistics.entity.SubsidyRule;
import com.itxinfei.logistics.entity.SubsidySettlement;
import com.itxinfei.logistics.entity.SubsidySettlementDetail;
import com.itxinfei.logistics.entity.SysOrgProjection;
import com.itxinfei.logistics.entity.TaskPickupDispatch;
import com.itxinfei.logistics.mapper.SubsidyRuleMapper;
import com.itxinfei.logistics.mapper.SubsidySettlementDetailMapper;
import com.itxinfei.logistics.mapper.SubsidySettlementMapper;
import com.itxinfei.logistics.mapper.SysOrgProjectionMapper;
import com.itxinfei.logistics.mapper.TaskPickupDispatchMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 111「111 补贴结算」守住的口径：
 * <ol>
 *   <li><b>按件金额</b>：金额 = 单件金额 × 当月妥投件数（派件+已完成+已签收+落账期）；</li>
 *   <li><b>命中顺序</b>：sys_org.subsidy_rule_id 指定规则优先于通用规则，备注留痕来源；</li>
 *   <li><b>门槛</b>：未达 min_count 不出单，计入 belowThresholdCount；</li>
 *   <li><b>幂等</b>：同网点同月已有待审单 → 复用原行（settleNo 不变）重建明细；</li>
 *   <li><b>已审不重算</b>：status=1 的单据一律保留并计数告警，批处理不得改写已确认结果；</li>
 *   <li><b>状态机</b>：出单即待审核（0）；审核只允许 0→1，影响 0 行返回 false。</li>
 * </ol>
 */
@DisplayName("补贴月结")
public class SubsidySettlementServiceImplTest {

    private static final Long ORG_ID = 1001L;
    private static final Long OPERATOR_ID = 1L;
    private static final String MONTH = "2026-11";
    private static final BigDecimal UNIT_05 = new BigDecimal("0.50");
    private static final BigDecimal UNIT_03 = new BigDecimal("0.30");

    private SubsidyRuleMapper ruleMapper;
    private SubsidySettlementDetailMapper detailMapper;
    private SysOrgProjectionMapper orgMapper;
    private TaskPickupDispatchMapper taskMapper;
    private SubsidySettlementMapper settlementMapper;
    private SubsidySettlementServiceImpl service;

    @BeforeAll
    static void initTableMeta() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, SubsidySettlement.class);
        TableInfoHelper.initTableInfo(assistant, SubsidySettlementDetail.class);
        TableInfoHelper.initTableInfo(assistant, SubsidyRule.class);
        TableInfoHelper.initTableInfo(assistant, SysOrgProjection.class);
        TableInfoHelper.initTableInfo(assistant, TaskPickupDispatch.class);
    }

    @BeforeEach
    void setUp() throws Exception {
        ruleMapper = mock(SubsidyRuleMapper.class);
        detailMapper = mock(SubsidySettlementDetailMapper.class);
        orgMapper = mock(SysOrgProjectionMapper.class);
        taskMapper = mock(TaskPickupDispatchMapper.class);
        settlementMapper = mock(SubsidySettlementMapper.class);

        // 序列表取号走 JdbcTemplate：最小 JDBC mock，让 BT 单号当天序号恒为 1
        DataSource dataSource = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        PreparedStatement statement = mock(PreparedStatement.class);
        ResultSet resultSet = mock(ResultSet.class);
        ResultSetMetaData metaData = mock(ResultSetMetaData.class);
        when(metaData.getColumnCount()).thenReturn(1);
        when(statement.getMetaData()).thenReturn(metaData);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.prepareStatement(anyString())).thenReturn(statement);
        when(statement.executeQuery()).thenReturn(resultSet);
        when(resultSet.getMetaData()).thenReturn(metaData);
        // RowMapperResultSetExtractor 是 while(rs.next()) 循环，next 必须只真一次，否则无限循环吃满堆
        when(resultSet.next()).thenReturn(true, false);
        when(resultSet.getLong(1)).thenReturn(1L);
        when(resultSet.getObject(1)).thenReturn(1L);
        when(resultSet.getInt(1)).thenReturn(1);

        service = new SubsidySettlementServiceImpl(ruleMapper, detailMapper, orgMapper,
                taskMapper, dataSource);
        ReflectionTestUtils.setField(service, "baseMapper", settlementMapper);

        when(orgMapper.selectList(any())).thenReturn(List.of(org(ORG_ID, 3, 1, null)));
        when(ruleMapper.selectList(any())).thenReturn(new ArrayList<>());
        when(settlementMapper.selectOne(any())).thenReturn(null);
        // 出单后 MP 会回填雪花ID；mock 无此行为，这里显式回填，保证明细能挂上结算单
        when(settlementMapper.insert(any(SubsidySettlement.class))).thenAnswer(invocation -> {
            ((SubsidySettlement) invocation.getArgument(0)).setId(9001L);
            return 1;
        });
    }

    @Test
    @DisplayName("无可用网点：直接返回，不查规则不落单")
    void noOrg_returnsEmptySummary() {
        when(orgMapper.selectList(any())).thenReturn(new ArrayList<>());

        Map<String, Object> result = service.calculate(MONTH, OPERATOR_ID);

        assertEquals(MONTH, result.get("month"));
        assertEquals(0, result.get("orgTotal"));
        verify(ruleMapper, never()).selectList(any());
        verify(settlementMapper, never()).insert(any(SubsidySettlement.class));
    }

    @Test
    @DisplayName("正常出单：金额=单价×件数，逐条落明细，单号 BT+yyyyMM+序号")
    void calculate_perPiece() {
        when(ruleMapper.selectList(any())).thenReturn(List.of(rule(8001L, "村级按件0.5",
                UNIT_05, 10, 3, 1, null, null)));
        when(taskMapper.selectList(any())).thenReturn(tasks(10));

        Map<String, Object> result = service.calculate(MONTH, OPERATOR_ID);

        assertEquals(1, result.get("settledCount"));
        assertEquals(new BigDecimal("5.00"), result.get("totalAmount"));
        assertEquals(0, result.get("noRuleCount"));

        ArgumentCaptor<SubsidySettlement> captor = ArgumentCaptor.forClass(SubsidySettlement.class);
        verify(settlementMapper).insert(captor.capture());
        SubsidySettlement saved = captor.getValue();
        assertEquals(ORG_ID, saved.getOrgId());
        assertEquals(8001L, saved.getRuleId());
        assertEquals(MONTH, saved.getStatMonth());
        assertEquals(10, saved.getPieceCount());
        assertEquals(UNIT_05, saved.getUnitAmount());
        assertEquals(new BigDecimal("5.00"), saved.getAmount());
        assertEquals(SubsidySettlement.STATUS_PENDING, saved.getStatus(), "出单即待审核");
        assertEquals("BT202611001", saved.getSettleNo(), "单号前缀+年月+月内序号");
        assertTrue(saved.getRemark().contains("通用规则"), "备注留痕命中来源");
        assertEquals(OPERATOR_ID, saved.getCreateBy(), "留痕操作人");

        ArgumentCaptor<SubsidySettlementDetail> detailCaptor =
                ArgumentCaptor.forClass(SubsidySettlementDetail.class);
        verify(detailMapper, times(10)).insert(detailCaptor.capture());
        List<SubsidySettlementDetail> details = detailCaptor.getAllValues();
        assertEquals(10, details.size(), "一单一妥投一条明细");
        assertEquals(saved.getId(), details.get(0).getSettlementId(), "明细挂本单");
        assertEquals(1L, details.get(0).getPickupDispatchTaskId());
    }

    @Test
    @DisplayName("未达门槛：不出单也不落明细，计入 belowThresholdCount")
    void belowThreshold_noBill() {
        when(ruleMapper.selectList(any())).thenReturn(List.of(rule(8002L, "门槛15",
                UNIT_05, 15, 3, 1, null, null)));
        when(taskMapper.selectList(any())).thenReturn(tasks(10));

        Map<String, Object> result = service.calculate(MONTH, OPERATOR_ID);

        assertEquals(0, result.get("settledCount"));
        assertEquals(1, result.get("belowThresholdCount"));
        verify(settlementMapper, never()).insert(any(SubsidySettlement.class));
        verify(detailMapper, never()).insert(any(SubsidySettlementDetail.class));
    }

    @Test
    @DisplayName("无匹配规则：计入 noRuleCount，不落单")
    void noMatchingRule_skipped() {
        when(ruleMapper.selectList(any())).thenReturn(List.of(
                rule(8003L, "镇级", UNIT_05, 10, 2, 1, null, null)));

        Map<String, Object> result = service.calculate(MONTH, OPERATOR_ID);

        assertEquals(1, result.get("noRuleCount"));
        assertEquals(0, result.get("settledCount"));
        verify(taskMapper, never()).selectList(any());
    }

    @Test
    @DisplayName("网点指定规则优先于通用规则：用指定单价并在备注标明")
    void designatedRule_wins() {
        when(ruleMapper.selectList(any())).thenReturn(List.of(
                rule(8004L, "通用0.5", UNIT_05, 10, 3, 1, null, null),
                rule(8005L, "指定0.3", UNIT_03, 10, 0, 0, null, null)));
        when(orgMapper.selectList(any()))
                .thenReturn(List.of(org(ORG_ID, 3, 1, 8005L)));
        when(taskMapper.selectList(any())).thenReturn(tasks(10));

        Map<String, Object> result = service.calculate(MONTH, OPERATOR_ID);

        assertEquals(1, result.get("settledCount"));
        ArgumentCaptor<SubsidySettlement> captor = ArgumentCaptor.forClass(SubsidySettlement.class);
        verify(settlementMapper).insert(captor.capture());
        assertEquals(8005L, captor.getValue().getRuleId(), "用指定规则");
        assertEquals(new BigDecimal("3.00"), captor.getValue().getAmount(), "金额按指定单价");
        assertTrue(captor.getValue().getRemark().startsWith("指定规则"), "备注标明指定来源");
    }

    @Test
    @DisplayName("重算：已有待审单复用原行与原单号，先清旧明细再重建")
    void recalc_pending_reusesRow() {
        when(ruleMapper.selectList(any())).thenReturn(List.of(rule(8006L, "村级",
                UNIT_05, 10, 3, 1, null, null)));
        when(taskMapper.selectList(any())).thenReturn(tasks(10));
        SubsidySettlement existing = new SubsidySettlement();
        existing.setId(9001L);
        existing.setSettleNo("BT202611007");
        existing.setStatus(SubsidySettlement.STATUS_PENDING);
        when(settlementMapper.selectOne(any())).thenReturn(existing);

        Map<String, Object> result = service.calculate(MONTH, OPERATOR_ID);

        assertEquals(1, result.get("settledCount"));
        verify(settlementMapper, never()).insert(any(SubsidySettlement.class));
        ArgumentCaptor<SubsidySettlement> captor = ArgumentCaptor.forClass(SubsidySettlement.class);
        verify(settlementMapper).updateById(captor.capture());
        assertEquals("BT202611007", captor.getValue().getSettleNo(), "重算不改单号");
        assertEquals(9001L, captor.getValue().getId(), "复用原行");
        verify(detailMapper).delete(any());
        verify(detailMapper, times(10)).insert(any(SubsidySettlementDetail.class));
    }

    @Test
    @DisplayName("已审核单据不重算：跳过并计数，不动单据与明细")
    void auditedSettlement_skipped() {
        when(ruleMapper.selectList(any())).thenReturn(List.of(rule(8007L, "村级",
                UNIT_05, 10, 3, 1, null, null)));
        when(taskMapper.selectList(any())).thenReturn(tasks(10));
        SubsidySettlement audited = new SubsidySettlement();
        audited.setId(9002L);
        audited.setSettleNo("BT202611009");
        audited.setStatus(SubsidySettlement.STATUS_AUDITED);
        when(settlementMapper.selectOne(any())).thenReturn(audited);

        Map<String, Object> result = service.calculate(MONTH, OPERATOR_ID);

        assertEquals(1, result.get("skippedAuditedCount"));
        assertEquals(0, result.get("settledCount"));
        verify(settlementMapper, never()).insert(any(SubsidySettlement.class));
        verify(settlementMapper, never()).updateById(any(SubsidySettlement.class));
        verify(detailMapper, never()).insert(any(SubsidySettlementDetail.class));
    }

    @Test
    @DisplayName("账期格式非法：拒绝，不查任何表")
    void invalidMonth_rejected() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.calculate("2026/11", OPERATOR_ID));
        assertTrue(e.getMessage().contains("yyyy-MM"));
        verify(orgMapper, never()).selectList(any());
    }

    @Test
    @DisplayName("审核：影响行数 1 才成功，0 行（非待审）返回 false")
    void approve_returnsAffectedRowTruth() {
        when(settlementMapper.selectById(9001L))
                .thenReturn(new SubsidySettlement());
        when(settlementMapper.update(isNull(),
                any(com.baomidou.mybatisplus.core.conditions.Wrapper.class))).thenReturn(1);
        assertTrue(service.approve(9001L, "账目无误", OPERATOR_ID));

        when(settlementMapper.update(isNull(),
                any(com.baomidou.mybatisplus.core.conditions.Wrapper.class))).thenReturn(0);
        assertFalse(service.approve(9002L, "重复审核", OPERATOR_ID));
    }

    private SysOrgProjection org(Long id, Integer level, Integer bizMode, Long subsidyRuleId) {
        SysOrgProjection o = new SysOrgProjection();
        o.setId(id);
        o.setName("村级站" + id);
        o.setLevel(level);
        o.setBizMode(bizMode);
        o.setStatus(1);
        o.setSubsidyRuleId(subsidyRuleId);
        return o;
    }

    private SubsidyRule rule(Long id, String name, BigDecimal amount, Integer minCount,
                            Integer level, Integer orgType, java.time.LocalDate from,
                            java.time.LocalDate to) {
        SubsidyRule r = new SubsidyRule();
        r.setId(id);
        r.setName(name);
        r.setSubsidyType(SubsidyRule.TYPE_PER_PIECE);
        r.setAmount(amount);
        r.setMinCount(minCount);
        r.setStationLevel(level);
        r.setOrgType(orgType);
        r.setEffectiveFrom(from == null ? java.time.LocalDate.of(2026, 11, 1) : from);
        r.setEffectiveTo(to);
        r.setEnabled(1);
        return r;
    }

    private List<TaskPickupDispatch> tasks(int count) {
        List<TaskPickupDispatch> list = new ArrayList<>(count);
        for (int i = 1; i <= count; i++) {
            TaskPickupDispatch t = new TaskPickupDispatch();
            t.setId((long) i);
            t.setOrderId(5000L + i);
            t.setActualEndTime(LocalDateTime.of(2026, 11, 10, 18, 0));
            list.add(t);
        }
        return list;
    }
}

/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：EMS 全量分拣批量化口径测试（R-oms-arch-003）
 */
package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.itxinfei.logistics.entity.EmsIntakeRecord;
import com.itxinfei.logistics.entity.EmsSortResult;
import com.itxinfei.logistics.entity.EmsSortRule;
import com.itxinfei.logistics.mapper.EmsHandoverRecordMapper;
import com.itxinfei.logistics.mapper.EmsIntakeRecordMapper;
import com.itxinfei.logistics.mapper.EmsSortResultMapper;
import com.itxinfei.logistics.mapper.EmsSortRuleMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * R-oms-arch-003 批量化改造守住的规则：
 * <ol>
 *   <li><b>装车序号连续</b>：同线路 load_no = 已有基数 + 本批内递增序号，跨线路各自从 1 起。</li>
 *   <li><b>幂等覆盖</b>：运单已有结果时走 updateById，不重复 insert。</li>
 *   <li><b>N+1 消除</b>：线路基数一次 GROUP BY、既有结果一次 IN 预查，不再逐单 selectCount/selectOne。</li>
 *   <li><b>回写合并</b>：整批一次 IN update，不再逐单回写。</li>
 * </ol>
 *
 * <p>纯 Mockito：mapper 全部 mock，{@code selectList/selectCount} 由 stub 提供数据；
 * MyBatis-Plus 的 LambdaQueryWrapper 构建需实体表信息，故 {@link BeforeAll} 里初始化。</p>
 */
@DisplayName("EMS 全量分拣批量化")
public class EmsSortAllTest {

    private EmsIntakeRecordMapper intakeMapper;
    private EmsSortRuleMapper ruleMapper;
    private EmsSortResultMapper resultMapper;
    private EmsServiceImpl service;

    @BeforeAll
    static void initTableMeta() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, EmsSortRule.class);
        TableInfoHelper.initTableInfo(assistant, EmsIntakeRecord.class);
        TableInfoHelper.initTableInfo(assistant, EmsSortResult.class);
    }

    @BeforeEach
    void setUp() {
        intakeMapper = mock(EmsIntakeRecordMapper.class);
        ruleMapper = mock(EmsSortRuleMapper.class);
        resultMapper = mock(EmsSortResultMapper.class);
        // 仅分拣链路用到前三个 mapper，其余依赖本测试不触发
        service = new EmsServiceImpl(intakeMapper, ruleMapper, resultMapper,
                mock(EmsHandoverRecordMapper.class), null, null, null, null, null);

        // 默认：启用规则「北京」「上海」各一条；无既有结果
        // 生产环境 mapper 返回可变 ArrayList，这里保持一致（sortAll 会对规则原地排序）
        when(ruleMapper.selectList(any())).thenReturn(new ArrayList<>(
                List.of(rule(1L, "北京", 10L, 1), rule(2L, "上海", 20L, 1))));
        when(resultMapper.countGroupByLine()).thenReturn(List.of());
        when(resultMapper.selectList(any())).thenReturn(List.of());
    }

    private EmsSortRule rule(Long id, String prefix, Long lineId, Integer priority) {
        EmsSortRule r = new EmsSortRule();
        r.setId(id);
        r.setDestinationPrefix(prefix);
        r.setLineId(lineId);
        r.setPriority(priority);
        return r;
    }

    private EmsIntakeRecord intake(Long id, String waybillNo, String dest) {
        EmsIntakeRecord e = new EmsIntakeRecord();
        e.setId(id);
        e.setWaybillNo(waybillNo);
        e.setOrderId(id * 100);
        e.setDestinationText(dest);
        return e;
    }

    @Test
    @DisplayName("装车序号：同线路=基数+批次内递增，跨线路各自从 1 起")
    public void testLoadNoContinuousAcrossLines() {
        // 线路 10 已有 5 条装车记录；线路 20 无历史
        when(resultMapper.countGroupByLine()).thenReturn(List.of(Map.of("line_id", 10L, "total", 5)));
        when(intakeMapper.selectList(any())).thenReturn(List.of(
                intake(1L, "W1", "北京市"),
                intake(2L, "W2", "上海市"),
                intake(3L, "W3", "北京朝阳区")));

        int sorted = service.sortAll();

        assertEquals(3, sorted);
        ArgumentCaptor<EmsSortResult> captor = ArgumentCaptor.forClass(EmsSortResult.class);
        verify(resultMapper, times(3)).insert(captor.capture());
        List<EmsSortResult> inserted = captor.getAllValues();
        assertEquals(6, inserted.get(0).getLoadNo());   // 北京 W1：基数 5 + 1
        assertEquals(1, inserted.get(1).getLoadNo());   // 上海 W2：基数 0 + 1
        assertEquals(7, inserted.get(2).getLoadNo());   // 北京 W3：基数 5 + 2
        assertEquals(10L, inserted.get(0).getLineId());
        assertEquals(20L, inserted.get(1).getLineId());

        // 回写合并：整批一次 IN update
        verify(intakeMapper, times(1)).update(any(), any());
        // N+1 消除：不得再逐单 selectCount
        verify(resultMapper, never()).selectCount(any());
    }

    @Test
    @DisplayName("幂等：运单已有结果走更新，不重复插入")
    public void testExistingWaybillUpdatedNotInserted() {
        EmsSortResult existing = new EmsSortResult();
        existing.setId(100L);
        existing.setWaybillNo("W1");
        existing.setLineId(10L);
        when(resultMapper.selectList(any())).thenReturn(List.of(existing));
        when(intakeMapper.selectList(any())).thenReturn(List.of(intake(1L, "W1", "北京市")));

        int sorted = service.sortAll();

        assertEquals(1, sorted);
        verify(resultMapper, never()).insert(any(EmsSortResult.class));
        verify(resultMapper, times(1)).updateById(any(EmsSortResult.class));
        ArgumentCaptor<EmsSortResult> captor = ArgumentCaptor.forClass(EmsSortResult.class);
        verify(resultMapper).updateById(captor.capture());
        assertEquals(100L, captor.getValue().getId());
        assertEquals(1, captor.getValue().getLoadNo());
    }

    @Test
    @DisplayName("未命中规则：保持待分拣，不写结果不回写")
    public void testUnmatchedSkipped() {
        when(intakeMapper.selectList(any())).thenReturn(List.of(intake(9L, "W9", "广州市")));

        int sorted = service.sortAll();

        assertEquals(0, sorted);
        verify(resultMapper, never()).insert(any(EmsSortResult.class));
        verify(resultMapper, never()).updateById(any(EmsSortResult.class));
        verify(intakeMapper, never()).update(any(), any());
    }

    @Test
    @DisplayName("无启用规则 / 无待分拣：早退，不查基数")
    public void testEarlyReturnSkipsCountQuery() {
        when(ruleMapper.selectList(any())).thenReturn(List.of());
        assertEquals(0, service.sortAll());
        verify(resultMapper, never()).countGroupByLine();

        when(ruleMapper.selectList(any())).thenReturn(new ArrayList<>(List.of(rule(1L, "北京", 10L, 1))));
        when(intakeMapper.selectList(any())).thenReturn(List.of());
        assertEquals(0, service.sortAll());
        verify(resultMapper, never()).countGroupByLine();
    }
}

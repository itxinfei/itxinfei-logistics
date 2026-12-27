package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.entity.CostExpense;
import com.itxinfei.logistics.feign.CostFeign;
import com.itxinfei.logistics.mapper.CostExpenseMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * C23 加油/ETC 成本票据采集、审核与归集单测（《133》AC-6）。
 *
 * <p>纯 Mockito，不启容器、不连库：覆盖 bill_no 幂等与 AUTO 确定性键、导入部分成功/重复统计、
 * 审核 CAS、有趟次经 CostFeign 回写（GAS→FUEL、ETC→TOLL）、无趟次待归集、回写失败中止、
 * 驳回原因必填且不回写、补关联趟次的状态门槛。</p>
 */
public class CostExpenseServiceImplTest {

    private static final long ID = 960001L;
    private static final long NEW_ID = 960010L;
    private static final long TASK_ID = 9301L;
    private static final long TRUCK_ID = 9401L;
    private static final long DRIVER_ID = 9211L;
    private static final long TASK_COST_ID = 960020L;
    private static final long OPERATOR = 1000L;

    private CostExpenseMapper mapper;
    private CostFeign costFeign;
    private CostExpenseServiceImpl service;

    @BeforeAll
    static void initTableMeta() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, CostExpense.class);
    }

    @BeforeEach
    void setUp() {
        mapper = mock(CostExpenseMapper.class);
        costFeign = mock(CostFeign.class);
        service = spy(new CostExpenseServiceImpl());
        ReflectionTestUtils.setField(service, "baseMapper", mapper);
        ReflectionTestUtils.setField(service, "costFeign", costFeign);

        // 规避 MP IService 入口：默认查无既有单号、批量查重为空
        doReturn(null).when(service).getOne(any());
        doReturn(List.of()).when(service).list(any(com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper.class));

        when(mapper.insert(any(CostExpense.class))).thenAnswer(inv -> {
            inv.getArgument(0, CostExpense.class).setId(NEW_ID);
            return 1;
        });
        when(mapper.update(any(), any(LambdaUpdateWrapper.class))).thenReturn(1);
        when(costFeign.save(any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(Result.ok().put("data", Map.of("id", TASK_COST_ID)));
    }

    private Map<String, Object> validBody() {
        Map<String, Object> body = new HashMap<>();
        body.put("billNo", "GAS-001");
        body.put("plateNo", "川A12345");
        body.put("driverName", "李建国");
        body.put("costType", "GAS");
        body.put("amount", "300.50");
        body.put("expenseTime", "2026-12-27 10:00:00");
        body.put("taskTransportId", String.valueOf(TASK_ID));
        return body;
    }

    private Map<String, Object> row(String billNo, String type, String amount, String time) {
        Map<String, Object> row = new HashMap<>();
        if (billNo != null) {
            row.put("billNo", billNo);
        }
        row.put("plateNo", "川A12345");
        row.put("driverName", "李建国");
        row.put("costType", type);
        row.put("amount", amount);
        row.put("expenseTime", time);
        return row;
    }

    private CostExpense pendingEntity() {
        CostExpense e = new CostExpense();
        e.setId(ID);
        e.setBillNo("GAS-20261227-001");
        e.setPlateNo("川A12345");
        e.setTruckId(TRUCK_ID);
        e.setDriverId(DRIVER_ID);
        e.setDriverName("李建国");
        e.setTaskTransportId(TASK_ID);
        e.setCostType(CostExpense.TYPE_GAS);
        e.setAmount(new BigDecimal("300.50"));
        e.setExpenseTime(LocalDateTime.of(2026, 12, 27, 10, 0, 0));
        e.setStatus(CostExpense.STATUS_PENDING);
        e.setCollectStatus(CostExpense.COLLECT_PENDING);
        return e;
    }

    @Test
    @DisplayName("手工登记成功：待审核/待归集/MANUAL 来源，金额与字段落库")
    void submitSuccess() {
        CostExpense saved = service.submit(validBody(), OPERATOR);

        assertEquals(NEW_ID, saved.getId());
        assertEquals("GAS-001", saved.getBillNo());
        assertEquals(CostExpense.STATUS_PENDING, saved.getStatus());
        assertEquals(CostExpense.COLLECT_PENDING, saved.getCollectStatus());
        assertEquals(CostExpense.SOURCE_MANUAL, saved.getSource());
        assertEquals(0, new BigDecimal("300.50").compareTo(saved.getAmount()));
        assertEquals(TASK_ID, saved.getTaskTransportId());
        verify(mapper, times(1)).insert(any(CostExpense.class));
    }

    @Test
    @DisplayName("单号幂等：已存在直接返回既有记录，不重复 insert")
    void submitDuplicateIdempotent() {
        CostExpense existing = pendingEntity();
        doReturn(existing).when(service).getOne(any());

        CostExpense result = service.submit(validBody(), OPERATOR);

        assertSame(existing, result);
        verify(mapper, never()).insert(any(CostExpense.class));
    }

    @Test
    @DisplayName("无单号按自然键生成确定性 AUTO- 键，相同票据两次生成一致")
    void submitAutoBillNoDeterministic() {
        Map<String, Object> first = validBody();
        first.remove("billNo");
        CostExpense s1 = service.submit(first, OPERATOR);
        String no1 = s1.getBillNo();
        assertTrue(no1.startsWith("AUTO-"), "应生成 AUTO- 前缀单号，实际=" + no1);
        assertEquals(25, no1.length(), "AUTO- 加 20 位哈希");

        Map<String, Object> second = new HashMap<>(first);
        CostExpense s2 = service.submit(second, OPERATOR);
        assertEquals(no1, s2.getBillNo(), "相同自然键必须生成同一单号以幂等");
    }

    @Test
    @DisplayName("非法票据类型拒绝登记")
    void submitRejectInvalidType() {
        Map<String, Object> body = validBody();
        body.put("costType", "XXX");
        XfException ex = assertThrows(XfException.class, () -> service.submit(body, OPERATOR));
        assertEquals(400, ex.getCode());
        verify(mapper, never()).insert(any(CostExpense.class));
    }

    @Test
    @DisplayName("金额必须大于 0")
    void submitRejectNonPositiveAmount() {
        Map<String, Object> body = validBody();
        body.put("amount", "0");
        assertThrows(XfException.class, () -> service.submit(body, OPERATOR));
        verify(mapper, never()).insert(any(CostExpense.class));
    }

    @Test
    @DisplayName("费用时间必填")
    void submitRejectMissingTime() {
        Map<String, Object> body = validBody();
        body.remove("expenseTime");
        assertThrows(XfException.class, () -> service.submit(body, OPERATOR));
        verify(mapper, never()).insert(any(CostExpense.class));
    }

    @Test
    @DisplayName("导入部分成功：坏行计入 failRows 且行号为 Excel 行号，不影响其他行")
    @SuppressWarnings("unchecked")
    void importRowsPartialSuccess() {
        Map<String, Object> r1 = row("GAS-IMP-1", "GAS", "100.00", "2026-12-27 09:00:00");
        Map<String, Object> bad = row("GAS-BAD", "XXX", "100.00", "2026-12-27 09:00:00");
        Map<String, Object> r3 = row(null, "ETC", "200.00", "2026-12-27 11:00:00");

        Map<String, Object> result = service.importRows(List.of(r1, bad, r3), OPERATOR);

        assertEquals(3, result.get("total"));
        assertEquals(2, result.get("successCount"));
        assertEquals(0, result.get("duplicateCount"));
        assertEquals(1, result.get("failCount"));
        List<Map<String, Object>> failRows = (List<Map<String, Object>>) result.get("failRows");
        assertEquals(3, failRows.get(0).get("row"), "坏行位于数据第 2 行，对应 Excel 第 3 行");
        verify(mapper, times(2)).insert(any(CostExpense.class));
    }

    @Test
    @DisplayName("导入重复单号计入 duplicateCount 并跳过落库")
    void importRowsDuplicateCounted() {
        CostExpense dup = new CostExpense();
        dup.setBillNo("DUP-1");
        doReturn(List.of(dup)).when(service).list(any(com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper.class));

        Map<String, Object> d = row("DUP-1", "GAS", "100.00", "2026-12-27 09:00:00");
        Map<String, Object> n = row("NEW-1", "ETC", "200.00", "2026-12-27 10:00:00");
        Map<String, Object> result = service.importRows(List.of(d, n), OPERATOR);

        assertEquals(1, result.get("duplicateCount"));
        assertEquals(1, result.get("successCount"));
        assertEquals(0, result.get("failCount"));
        verify(mapper, times(1)).insert(any(CostExpense.class));
    }

    @Test
    @DisplayName("有趟次审核通过：CAS 后回写趟成本，GAS 映射 FUEL，置已归集")
    void approveWithTaskWritebackGasToFuel() {
        doReturn(pendingEntity()).when(service).getById(ID);

        CostExpense out = service.approve(ID, OPERATOR, "ok");

        assertEquals(CostExpense.STATUS_APPROVED, out.getStatus());
        assertEquals(CostExpense.COLLECT_DONE, out.getCollectStatus());
        assertEquals(TASK_COST_ID, out.getTaskCostId());
        verify(costFeign).save(eq(TASK_ID), eq(TRUCK_ID), eq(DRIVER_ID), eq("FUEL"),
                any(BigDecimal.class), anyString(), anyString(), anyString());
        verify(mapper, times(2)).update(any(), any(LambdaUpdateWrapper.class));
    }

    @Test
    @DisplayName("无趟次审核通过：不调 CostFeign，置待归集，仅一次 CAS 更新")
    void approveWithoutTaskPendingCollect() {
        CostExpense e = pendingEntity();
        e.setTaskTransportId(null);
        e.setTruckId(null);
        e.setDriverId(null);
        doReturn(e).when(service).getById(ID);

        CostExpense out = service.approve(ID, OPERATOR, null);

        assertEquals(CostExpense.COLLECT_PENDING, out.getCollectStatus());
        assertNull(out.getTaskCostId());
        verify(costFeign, never()).save(any(), any(), any(), any(), any(), any(), any(), any());
        verify(mapper, times(1)).update(any(), any(LambdaUpdateWrapper.class));
    }

    @Test
    @DisplayName("重复审核：CAS 条件更新为 0 时抛 400 且不回写")
    void approveCasZeroRejected() {
        doReturn(pendingEntity()).when(service).getById(ID);
        when(mapper.update(any(), any(LambdaUpdateWrapper.class))).thenReturn(0);

        XfException ex = assertThrows(XfException.class, () -> service.approve(ID, OPERATOR, null));
        assertEquals(400, ex.getCode());
        verify(costFeign, never()).save(any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("回写趟成本失败：抛 502 且不执行归集完成更新（交由事务回滚）")
    void approveFeignFailureAborts() {
        doReturn(pendingEntity()).when(service).getById(ID);
        when(costFeign.save(any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(Result.error(500, "work down"));

        XfException ex = assertThrows(XfException.class, () -> service.approve(ID, OPERATOR, null));
        assertEquals(502, ex.getCode());
        verify(mapper, times(1)).update(any(), any(LambdaUpdateWrapper.class));
    }

    @Test
    @DisplayName("驳回原因必填，空白原因拒绝且不更新")
    void rejectReasonRequired() {
        XfException ex = assertThrows(XfException.class,
                () -> service.reject(ID, OPERATOR, "   "));
        assertEquals(400, ex.getCode());
        verify(mapper, never()).update(any(), any(LambdaUpdateWrapper.class));
    }

    @Test
    @DisplayName("驳回成功：状态 REJECTED/无需归集，且不回写趟成本")
    void rejectSuccessNoWriteback() {
        doReturn(pendingEntity()).when(service).getById(ID);

        int rows = service.reject(ID, OPERATOR, "金额不符");

        assertEquals(1, rows);
        verify(costFeign, never()).save(any(), any(), any(), any(), any(), any(), any(), any());
        verify(mapper, times(1)).update(any(), any(LambdaUpdateWrapper.class));
    }

    @Test
    @DisplayName("补关联趟次成功：ETC 映射 TOLL 并归集")
    void linkTaskSuccessEtcToToll() {
        CostExpense e = pendingEntity();
        e.setStatus(CostExpense.STATUS_APPROVED);
        e.setCollectStatus(CostExpense.COLLECT_PENDING);
        e.setTaskCostId(null);
        e.setCostType(CostExpense.TYPE_ETC);
        doReturn(e).when(service).getById(ID);

        CostExpense out = service.linkTask(ID, TASK_ID, TRUCK_ID, DRIVER_ID, OPERATOR);

        assertEquals(CostExpense.COLLECT_DONE, out.getCollectStatus());
        assertEquals(TASK_ID, out.getTaskTransportId());
        verify(costFeign).save(eq(TASK_ID), eq(TRUCK_ID), eq(DRIVER_ID), eq("TOLL"),
                any(BigDecimal.class), anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("仅已通过票据可补关联：待审核态拒绝")
    void linkTaskRejectWhenPending() {
        doReturn(pendingEntity()).when(service).getById(ID);

        XfException ex = assertThrows(XfException.class,
                () -> service.linkTask(ID, TASK_ID, null, null, OPERATOR));
        assertEquals(400, ex.getCode());
        verify(costFeign, never()).save(any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("已归集票据不可重复补关联")
    void linkTaskRejectWhenCollected() {
        CostExpense done = pendingEntity();
        done.setStatus(CostExpense.STATUS_APPROVED);
        done.setCollectStatus(CostExpense.COLLECT_DONE);
        done.setTaskCostId(TASK_COST_ID);
        doReturn(done).when(service).getById(ID);

        assertThrows(XfException.class,
                () -> service.linkTask(ID, TASK_ID, null, null, OPERATOR));
        verify(costFeign, never()).save(any(), any(), any(), any(), any(), any(), any(), any());
    }
}

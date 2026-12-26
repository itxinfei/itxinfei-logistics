package com.itxinfei.logistics.auth.service.v1;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.itxinfei.logistics.auth.common.v1.LogQuery;
import com.itxinfei.logistics.auth.common.v1.LogVO;
import com.itxinfei.logistics.auth.common.v1.PageResult;
import com.itxinfei.logistics.auth.common.v1.VisitOverviewDetail;
import com.itxinfei.logistics.auth.common.v1.VisitTrendDetail;
import com.itxinfei.logistics.common.operationlog.SysOperationLog;
import com.itxinfei.logistics.auth.mapper.SysOperationLogMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.sql.Date;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 操作日志服务单测：落库前脱敏（含幂等二次脱敏）、分页/导出、访问趋势按天补 0、
 * 概览增长率的边界（昨日为 0 / 今日为 0）与 null 容错。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("操作日志服务")
class LogServiceTest {

    @Mock
    private SysOperationLogMapper logMapper;

    private LogService service;

    @BeforeAll
    static void initTableMeta() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, SysOperationLog.class);
    }

    @BeforeEach
    void setUp() {
        service = new LogService(logMapper);
    }

    // ---------- 样本 ----------

    private SysOperationLog logRow(String content, String uri, String errorMsg) {
        SysOperationLog l = new SysOperationLog();
        l.setId(1L);
        l.setModule("系统管理");
        l.setActionType("UPDATE");
        l.setTitle("修改站点设置");
        l.setContent(content);
        l.setOperatorId(7L);
        l.setOperatorName("admin");
        l.setRequestUri(uri);
        l.setRequestMethod("PUT");
        l.setIp("192.168.20.1");
        l.setStatus(1);
        l.setExecutionTime(12);
        l.setErrorMsg(errorMsg);
        return l;
    }

    // ---------- record ----------

    @Test
    @DisplayName("record：缺省类型补 OPER；落库前对内容/URI/错误信息统一脱敏")
    void testRecordMasksBeforeInsert() {
        SysOperationLog row = logRow("password=123456", "/online/abcdefgh1234", "fail at 13800001234");
        row.setLogType(null);

        service.record(row);

        ArgumentCaptor<SysOperationLog> captor = ArgumentCaptor.forClass(SysOperationLog.class);
        verify(logMapper).insert(captor.capture());
        SysOperationLog saved = captor.getValue();
        assertEquals(SysOperationLog.TYPE_OPER, saved.getLogType());
        assertNotNull(saved.getCreateTime()); // 显式补时间
        assertTrue(saved.getContent().contains("password=***"));
        assertTrue(!saved.getContent().contains("123456"));
        assertTrue(saved.getRequestUri().startsWith("/online/") && saved.getRequestUri().endsWith("***"));
        assertTrue(!saved.getErrorMsg().contains("13800001234"));
        assertTrue(saved.getErrorMsg().contains("****"));
    }

    // ---------- page / export ----------

    @Test
    @DisplayName("page：字段映射 + 时间格式化 + 读路径再次兜底脱敏")
    void testPageMapsAndRemasks() {
        IPage<SysOperationLog> page = mock(IPage.class);
        when(page.getRecords()).thenReturn(List.of(
                logRow("token=abcdef123456", "/x", null),
                logRow("plain", "/y", null)));
        when(page.getTotal()).thenReturn(2L);
        when(logMapper.selectPage(any(), any())).thenReturn(page);

        PageResult<LogVO> result = service.page(1, 10, LogQuery.empty());

        assertEquals(2L, result.getTotal());
        LogVO first = result.getList().get(0);
        assertEquals("系统管理", first.getModule());
        assertEquals("UPDATE", first.getActionType());
        assertNull(first.getErrorMsg());
        assertTrue(first.getContent().contains("token=***"));
        assertTrue(!first.getContent().contains("abcdef123456"));
        assertEquals("plain", result.getList().get(1).getContent());
    }

    @Test
    @DisplayName("listForExport：透传筛选后的结果集")
    void testListForExport() {
        List<SysOperationLog> rows = List.of(logRow("a", "/a", null), logRow("b", "/b", null));
        when(logMapper.selectList(any())).thenReturn(rows);

        assertEquals(2, service.listForExport(LogQuery.empty()).size());
        assertEquals(50_000, LogService.EXPORT_MAX_ROWS);
    }

    @Test
    @DisplayName("page：对象类型/业务ID/模块/动作筛选条件进入查询包装器（FEAT-023）")
    void testPageAppliesObjectFilters() {
        IPage<SysOperationLog> page = mock(IPage.class);
        when(page.getRecords()).thenReturn(List.of(logRow("a", "/orders/123", null)));
        when(page.getTotal()).thenReturn(1L);
        ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<SysOperationLog>> captor =
                ArgumentCaptor.forClass(com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper.class);
        when(logMapper.selectPage(any(), captor.capture())).thenReturn(page);

        LogQuery query = new LogQuery(null, null, null, null, "orders", "修改", "orders", "123");
        service.page(1, 10, query);

        String sql = captor.getValue().getSqlSegment();
        assertTrue(sql.contains("object_type"), "应按对象类型过滤: " + sql);
        assertTrue(sql.contains("object_id"), "应按业务对象ID过滤: " + sql);
        assertTrue(sql.contains("module"), "应按模块过滤: " + sql);
        assertTrue(sql.contains("action_type"), "应按动作类型过滤: " + sql);
    }

    // ---------- trend ----------

    @Test
    @DisplayName("trend：日期区间内缺失天补 0；day 支持 java.sql.Date 与字符串两种形态；day=null 行跳过")
    void testTrendFillsMissingDays() {
        Map<String, Object> withSqlDate = new HashMap<>();
        withSqlDate.put("day", Date.valueOf("2026-12-10"));
        withSqlDate.put("pv", 5);
        withSqlDate.put("uv", 3);
        Map<String, Object> withStringDay = new HashMap<>();
        withStringDay.put("day", "2026-12-09");
        withStringDay.put("pv", 2L);
        withStringDay.put("uv", 1L);
        Map<String, Object> nullDay = new HashMap<>();
        nullDay.put("day", null);
        nullDay.put("pv", 99);
        when(logMapper.groupByDay(anyString(), anyString()))
                .thenReturn(List.of(withSqlDate, withStringDay, nullDay));

        VisitTrendDetail t = service.trend("2026-12-08", "2026-12-10");

        assertEquals(List.of("2026-12-08", "2026-12-09", "2026-12-10"), t.getDates());
        assertEquals(List.of(0L, 2L, 5L), t.getPvList());
        assertEquals(List.of(0L, 1L, 3L), t.getUvList());
    }

    @Test
    @DisplayName("trend：非法/空日期回落默认近 7 天，全 0 补齐")
    void testTrendDefaultRangeOnBadInput() {
        when(logMapper.groupByDay(anyString(), anyString())).thenReturn(List.of());

        VisitTrendDetail t = service.trend("bad", "  ");

        assertEquals(7, t.getDates().size());
        assertTrue(t.getPvList().stream().allMatch(v -> v == 0L));
        assertTrue(t.getUvList().stream().allMatch(v -> v == 0L));
        // 最后一天是今天
        assertEquals(LocalDateTime.now().toLocalDate().toString(), t.getDates().get(6));
    }

    // ---------- overview ----------

    @Test
    @DisplayName("overview：今日较昨日翻倍=100%；null 计数按 0；昨日为 0 时今日>0 记 100%")
    void testOverviewGrowthEdges() {
        when(logMapper.countByDay(anyString())).thenReturn(10L, 5L);
        when(logMapper.distinctOperatorByDay(anyString())).thenReturn(null, null);
        when(logMapper.totalCount()).thenReturn(null);
        when(logMapper.totalDistinctOperator()).thenReturn(null);

        VisitOverviewDetail o = service.overview();

        assertEquals(10L, o.getTodayPvCount());
        assertEquals(0L, o.getTodayUvCount()); // null → 0
        assertEquals(0L, o.getTotalPvCount());
        assertEquals(0L, o.getTotalUvCount());
        assertEquals(100.0d, o.getPvGrowthRate()); // (10-5)*100/5=100
        assertEquals(0.0d, o.getUvGrowthRate());   // 0/0 → 0
    }

    @Test
    @DisplayName("overview：昨日 PV=0、今日>0 → 100%；小数增长率保留两位")
    void testOverviewZeroYesterdayAndRounding() {
        when(logMapper.countByDay(anyString())).thenReturn(100L, 0L);
        when(logMapper.distinctOperatorByDay(anyString())).thenReturn(3L, 2L); // (3-2)/2=50%
        when(logMapper.totalCount()).thenReturn(1000L);
        when(logMapper.totalDistinctOperator()).thenReturn(100L);

        VisitOverviewDetail o = service.overview();

        assertEquals(100.0d, o.getPvGrowthRate());
        assertEquals(50.0d, o.getUvGrowthRate());
        assertEquals(1000L, o.getTotalPvCount());
        assertEquals(100L, o.getTotalUvCount());
    }
}

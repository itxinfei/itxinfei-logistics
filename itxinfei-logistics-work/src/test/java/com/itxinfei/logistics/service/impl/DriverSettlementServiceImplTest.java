/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：司机趟次结算（FIN-006）生成口径与状态机测试
 */
package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.itxinfei.logistics.entity.DriverJob;
import com.itxinfei.logistics.entity.DriverSettlement;
import com.itxinfei.logistics.entity.DriverSettlementDetail;
import com.itxinfei.logistics.mapper.DriverJobMapper;
import com.itxinfei.logistics.mapper.DriverSettlementDetailMapper;
import com.itxinfei.logistics.mapper.DriverSettlementMapper;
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
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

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
 * FIN-006「司机结算」债务补齐（2026-12-19，此前只有端点没有用例）。
 *
 * <p>守住的规则：</p>
 * <ol>
 *   <li><b>入参防护</b>：司机/账期缺失、账期倒置、底薪补贴扣款为负、应发为负一律 IllegalArgumentException；</li>
 *   <li><b>账期不重叠</b>：同司机账期重叠的结算单存在时拒绝，报错里带既有单号（人工可据此找单）；</li>
 *   <li><b>趟次口径</b>：只归集 status=4 且未被任何结算单引用的作业单，趟次费=费率×趟数；</li>
 *   <li><b>金额口径</b>：应发=底薪+趟次费+补贴−扣款，逐趟明细金额=单车费率；</li>
 *   <li><b>状态机</b>：生成=待审核；audit 只能把「待审核」改「已审核」，pay 只能把「已审核」改「已发放」，
 *       影响行数为 0 即返回 false，不静默成功。</li>
 * </ol>
 */
@DisplayName("司机趟次结算")
public class DriverSettlementServiceImplTest {

    private static final Long DRIVER_ID = 66001L;
    private static final Long OPERATOR_ID = 1L;
    private static final LocalDate START = LocalDate.of(2026, 12, 1);
    private static final LocalDate END = LocalDate.of(2026, 12, 15);
    private static final BigDecimal TRIP_FEE = new BigDecimal("10.00");

    private DriverSettlementMapper settlementMapper;
    private DriverJobMapper jobMapper;
    private DriverSettlementDetailMapper detailMapper;
    private DriverSettlementServiceImpl service;

    @BeforeAll
    static void initTableMeta() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, DriverSettlement.class);
        TableInfoHelper.initTableInfo(assistant, DriverSettlementDetail.class);
        TableInfoHelper.initTableInfo(assistant, DriverJob.class);
    }

    @BeforeEach
    void setUp() throws Exception {
        settlementMapper = mock(DriverSettlementMapper.class);
        jobMapper = mock(DriverJobMapper.class);
        detailMapper = mock(DriverSettlementDetailMapper.class);

        // 序列表取号走 JdbcTemplate：这里用最小 JDBC mock，让 SETTLE_NO 当天序号恒为 1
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

        service = new DriverSettlementServiceImpl(jobMapper, detailMapper, dataSource);
        ReflectionTestUtils.setField(service, "baseMapper", settlementMapper);
        ReflectionTestUtils.setField(service, "tripFeePerTrip", TRIP_FEE);
    }

    @Test
    @DisplayName("参数缺失或账期倒置：直接拒绝，不查任何表")
    void invalidPeriod_rejected() {
        assertThrows(IllegalArgumentException.class,
                () -> service.generate(null, START, END, null, null, null, null, OPERATOR_ID));
        assertThrows(IllegalArgumentException.class,
                () -> service.generate(DRIVER_ID, START, null, null, null, null, null, OPERATOR_ID));
        assertThrows(IllegalArgumentException.class,
                () -> service.generate(DRIVER_ID, END, START, null, null, null, null, OPERATOR_ID));

        verify(settlementMapper, never()).insert(any(DriverSettlement.class));
        verify(jobMapper, never()).selectList(any());
    }

    @Test
    @DisplayName("负数金额：底薪/补贴/扣款任一为负直接拒绝")
    void negativeAmount_rejected() {
        assertThrows(IllegalArgumentException.class, () -> service.generate(DRIVER_ID, START, END,
                new BigDecimal("-1"), null, null, null, OPERATOR_ID));
        assertThrows(IllegalArgumentException.class, () -> service.generate(DRIVER_ID, START, END,
                null, new BigDecimal("-0.01"), null, null, OPERATOR_ID));
        assertThrows(IllegalArgumentException.class, () -> service.generate(DRIVER_ID, START, END,
                null, null, new BigDecimal("-5"), null, OPERATOR_ID));
    }

    @Test
    @DisplayName("账期重叠：拒绝并报出既有结算单号")
    void overlappingPeriod_rejected() {
        DriverSettlement existing = new DriverSettlement();
        existing.setSettleNo("DJS20261201001");
        when(settlementMapper.selectOne(any())).thenReturn(existing);

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.generate(DRIVER_ID, START, END, null, null, null, null, OPERATOR_ID));

        assertTrue(e.getMessage().contains("DJS20261201001"), "报错必须带既有单号");
        verify(jobMapper, never()).selectList(any());
    }

    @Test
    @DisplayName("账期内无可结算趟次：拒绝，不落结算单")
    void noCollectableJobs_rejected() {
        when(settlementMapper.selectOne(any())).thenReturn(null);
        when(jobMapper.selectList(any())).thenReturn(new ArrayList<>());

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.generate(DRIVER_ID, START, END, null, null, null, null, OPERATOR_ID));

        assertTrue(e.getMessage().contains("无可结算趟次"));
        verify(settlementMapper, never()).insert(any(DriverSettlement.class));
    }

    @Test
    @DisplayName("正常生成：应发=底薪+趟次费×趟数+补贴−扣款，逐趟落明细")
    void generate_computesTotalAndDetails() {
        when(settlementMapper.selectOne(any())).thenReturn(null);
        when(jobMapper.selectList(any())).thenReturn(jobs(3));
        when(detailMapper.selectList(any())).thenReturn(new ArrayList<>());
        when(settlementMapper.insert(any(DriverSettlement.class))).thenAnswer(invocation -> {
            DriverSettlement s = invocation.getArgument(0);
            s.setId(555001L);
            return 1;
        });

        DriverSettlement result = service.generate(DRIVER_ID, START, END,
                new BigDecimal("100.00"), new BigDecimal("20.00"), new BigDecimal("5.00"), "首期", OPERATOR_ID);

        // 100 + 10×3 + 20 − 5 = 145
        assertEquals(new BigDecimal("145.00"), result.getTotalAmount(), "应发金额");
        assertEquals(3, result.getTripCount(), "趟次");
        assertEquals(new BigDecimal("30.00"), result.getTripFee(), "趟次费合计");
        assertEquals(DriverSettlement.STATUS_PENDING, result.getStatus(), "生成即待审核");
        assertEquals("DJS" + LocalDate.now().format(java.time.format.DateTimeFormatter.BASIC_ISO_DATE) + "001",
                result.getSettleNo(), "单号=前缀+当日序号");
        assertEquals(OPERATOR_ID, result.getCreateBy(), "留痕操作人");

        ArgumentCaptor<DriverSettlementDetail> captor = ArgumentCaptor.forClass(DriverSettlementDetail.class);
        verify(detailMapper, times(3)).insert(captor.capture());
        List<DriverSettlementDetail> details = captor.getAllValues();
        assertEquals(3, details.size(), "一趟一条明细");
        details.forEach(d -> {
            assertEquals(555001L, d.getSettlementId(), "明细挂结算单");
            assertEquals(TRIP_FEE, d.getAmount(), "明细金额=单车费率");
        });
    }

    @Test
    @DisplayName("应发为负：拒绝，不落结算单也不落明细")
    void negativeTotal_rejected() {
        when(settlementMapper.selectOne(any())).thenReturn(null);
        when(jobMapper.selectList(any())).thenReturn(jobs(1));
        when(detailMapper.selectList(any())).thenReturn(new ArrayList<>());

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.generate(DRIVER_ID, START, END, null, null, new BigDecimal("50.00"), null, OPERATOR_ID));

        assertTrue(e.getMessage().contains("不能为负"));
        verify(settlementMapper, never()).insert(any(DriverSettlement.class));
        verify(detailMapper, never()).insert(any(DriverSettlementDetail.class));
    }

    @Test
    @DisplayName("审核：影响行数 1 才算成功，0 行（状态不对）返回 false")
    void audit_returnsAffectedRowTruth() {
        when(settlementMapper.update(isNull(), any(com.baomidou.mybatisplus.core.conditions.Wrapper.class))).thenReturn(1);
        assertTrue(service.audit(1L, "账目无误", OPERATOR_ID), "改到一行即成功");

        when(settlementMapper.update(isNull(), any(com.baomidou.mybatisplus.core.conditions.Wrapper.class))).thenReturn(0);
        assertFalse(service.audit(2L, "重复审核", OPERATOR_ID), "没改到行必须返回 false");
    }

    @Test
    @DisplayName("发放：只从已审核迁移，影响 0 行返回 false")
    void pay_returnsAffectedRowTruth() {
        when(settlementMapper.update(isNull(), any(com.baomidou.mybatisplus.core.conditions.Wrapper.class))).thenReturn(1);
        assertTrue(service.pay(1L, OPERATOR_ID));

        when(settlementMapper.update(isNull(), any(com.baomidou.mybatisplus.core.conditions.Wrapper.class))).thenReturn(0);
        assertFalse(service.pay(2L, OPERATOR_ID));
    }

    private List<DriverJob> jobs(int count) {
        List<DriverJob> list = new ArrayList<>(count);
        for (int i = 1; i <= count; i++) {
            DriverJob job = new DriverJob();
            job.setId((long) i);
            job.setDriverId(DRIVER_ID);
            job.setTaskTransportId(900L + i);
            job.setStatus(4);
            list.add(job);
        }
        return list;
    }
}

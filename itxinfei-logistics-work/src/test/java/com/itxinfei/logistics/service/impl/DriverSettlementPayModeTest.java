/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：POD-05 司机结算计酬模式（固定/按里程/按提成）单测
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
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * POD-05：验证三种计酬模式下的逐趟金额、基数快照与参数门禁。
 * 里程/提成基数通过按 SQL 分派的 JDBC mock 注入，不依赖真实数据库。
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@DisplayName("司机结算计酬模式（POD-05）")
class DriverSettlementPayModeTest {

    private static final Long DRIVER_ID = 77001L;
    private static final Long TASK_ID = 88001L;
    private static final Long JOB_ID = 99001L;
    private static final LocalDate START = LocalDate.of(2027, 1, 1);
    private static final LocalDate END = LocalDate.of(2027, 1, 10);

    private DriverSettlementMapper settlementMapper;
    private DriverJobMapper jobMapper;
    private DriverSettlementDetailMapper detailMapper;
    private DriverSettlementServiceImpl service;
    private BigDecimal basisValue;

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
        basisValue = new BigDecimal("120.50");

        DataSource dataSource = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.prepareStatement(anyString())).thenAnswer(inv -> {
            String sql = inv.getArgument(0);
            PreparedStatement statement = mock(PreparedStatement.class);
            ResultSet resultSet = mock(ResultSet.class);
            ResultSetMetaData metaData = mock(ResultSetMetaData.class);
            when(metaData.getColumnCount()).thenReturn(1);
            when(statement.getMetaData()).thenReturn(metaData);
            when(statement.executeQuery()).thenReturn(resultSet);
            when(resultSet.getMetaData()).thenReturn(metaData);
            if (sql.contains("AS basis_value")) {
                when(resultSet.next()).thenReturn(true, false);
                when(resultSet.getLong("task_id")).thenReturn(TASK_ID);
                when(resultSet.getBigDecimal("basis_value")).thenAnswer(x -> basisValue);
            } else {
                when(resultSet.next()).thenReturn(true, false);
                when(resultSet.getLong(1)).thenReturn(1L);
                when(resultSet.getObject(1)).thenReturn(1L);
                when(resultSet.getInt(1)).thenReturn(1);
            }
            return statement;
        });

        DriverJob job = new DriverJob();
        job.setId(JOB_ID);
        job.setDriverId(DRIVER_ID);
        job.setTaskTransportId(TASK_ID);
        job.setStatus(4);
        job.setActualArrivalTime(LocalDateTime.of(2027, 1, 5, 12, 0));
        when(jobMapper.selectList(any())).thenReturn(List.of(job));

        service = new DriverSettlementServiceImpl(jobMapper, detailMapper, dataSource);
        ReflectionTestUtils.setField(service, "baseMapper", settlementMapper);
        ReflectionTestUtils.setField(service, "tripFeePerTrip", new BigDecimal("15.00"));
    }

    private DriverSettlementDetail generateAndCaptureDetail(int payMode, BigDecimal rateValue) {
        DriverSettlement result = service.generate(DRIVER_ID, START, END,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                payMode, rateValue, "", 1L);
        ArgumentCaptor<DriverSettlementDetail> captor = ArgumentCaptor.forClass(DriverSettlementDetail.class);
        verify(detailMapper, times(1)).insert(captor.capture());
        assertEquals(payMode, result.getPayMode());
        assertEquals(rateValue, result.getRateValue());
        assertEquals(result.getTripFee(), result.getTotalAmount());
        return captor.getValue();
    }

    @Test
    @DisplayName("按里程：金额=线路km×元/km，明细留基数与模式单价快照")
    void mileageMode() {
        DriverSettlementDetail detail = generateAndCaptureDetail(
                DriverSettlement.PAY_MODE_MILEAGE, new BigDecimal("2.50"));
        assertEquals(0, new BigDecimal("301.25").compareTo(detail.getAmount()));
        assertEquals(0, new BigDecimal("120.50").compareTo(detail.getBasisValue()));
        assertEquals(DriverSettlement.PAY_MODE_MILEAGE, detail.getPayMode());
        assertEquals(0, new BigDecimal("2.5000").compareTo(detail.getRateValue()));
    }

    @Test
    @DisplayName("按提成：金额=订单运费×提成比例，四舍五入到分")
    void commissionMode() {
        basisValue = new BigDecimal("333.33");
        DriverSettlementDetail detail = generateAndCaptureDetail(
                DriverSettlement.PAY_MODE_COMMISSION, new BigDecimal("0.15"));
        assertEquals(0, new BigDecimal("50.00").compareTo(detail.getAmount()));
        assertEquals(0, new BigDecimal("333.33").compareTo(detail.getBasisValue()));
        assertEquals(DriverSettlement.PAY_MODE_COMMISSION, detail.getPayMode());
    }

    @Test
    @DisplayName("基数缺失：里程/提成模式按 0 计酬并在明细注明原因")
    void missingBasisZeroAmount() {
        basisValue = null;
        DriverSettlementDetail detail = generateAndCaptureDetail(
                DriverSettlement.PAY_MODE_MILEAGE, new BigDecimal("2.50"));
        assertEquals(0, BigDecimal.ZERO.compareTo(detail.getAmount()));
        assertEquals(0, BigDecimal.ZERO.compareTo(detail.getBasisValue()));
        assertEquals("线路里程未登记或为0，本趟计酬0", detail.getRemark());
    }

    @Test
    @DisplayName("固定模式：未传单价回落 yml 配置，基数为 1 趟")
    void fixedModeFallbackToConfig() {
        DriverSettlement result = service.generate(DRIVER_ID, START, END,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                DriverSettlement.PAY_MODE_FIXED, null, "", 1L);
        assertEquals(0, new BigDecimal("15.0000").compareTo(result.getRateValue()));
        assertEquals(0, new BigDecimal("15.00").compareTo(result.getTripFee()));
        ArgumentCaptor<DriverSettlementDetail> captor = ArgumentCaptor.forClass(DriverSettlementDetail.class);
        verify(detailMapper).insert(captor.capture());
        assertEquals(0, BigDecimal.ONE.compareTo(captor.getValue().getBasisValue()));
    }

    @Test
    @DisplayName("参数门禁：未知模式、里程/提成缺单价、提成超 100%、负单价一律拒绝")
    void invalidPayModeOrRateRejected() {
        assertThrows(IllegalArgumentException.class, () -> service.generate(DRIVER_ID, START, END,
                null, null, null, 9, BigDecimal.ONE, "", 1L));
        assertThrows(IllegalArgumentException.class, () -> service.generate(DRIVER_ID, START, END,
                null, null, null, DriverSettlement.PAY_MODE_MILEAGE, null, "", 1L));
        assertThrows(IllegalArgumentException.class, () -> service.generate(DRIVER_ID, START, END,
                null, null, null, DriverSettlement.PAY_MODE_COMMISSION, new BigDecimal("1.2"), "", 1L));
        assertThrows(IllegalArgumentException.class, () -> service.generate(DRIVER_ID, START, END,
                null, null, null, DriverSettlement.PAY_MODE_FIXED, new BigDecimal("-1"), "", 1L));
    }
}

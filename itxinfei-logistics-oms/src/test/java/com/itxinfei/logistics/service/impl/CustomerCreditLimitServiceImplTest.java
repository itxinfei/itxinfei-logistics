package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.config.dynamic.DynamicConfigService;
import com.itxinfei.logistics.entity.CustomerCreditLimit;
import com.itxinfei.logistics.mapper.CustomerCreditLimitMapper;
import com.itxinfei.logistics.service.ICustomerCreditLimitService.CustomerCreditLimitSummary;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 客户授信额度服务单测。
 *
 * <p>重点守三条口径：未配置额度的月结客户按 N2 默认「5 万 / 30 天」执行（configured=false）；
 * 已用额度只统计未核销未作废账单；超额判定含等号边界（用满不算超）。</p>
 */
@DisplayName("客户授信额度服务")
public class CustomerCreditLimitServiceImplTest {

    private CustomerCreditLimitMapper mapper;
    private DynamicConfigService dynamicConfigService;
    private CustomerCreditLimitServiceImpl service;

    @BeforeEach
    public void setUp() {
        mapper = mock(CustomerCreditLimitMapper.class);
        dynamicConfigService = mock(DynamicConfigService.class);
        when(dynamicConfigService.get(anyString())).thenReturn(null);
        when(dynamicConfigService.getInt(anyString(), anyInt())).thenAnswer(inv -> inv.getArgument(1));
        service = new CustomerCreditLimitServiceImpl();
        ReflectionTestUtils.setField(service, "baseMapper", mapper);
        ReflectionTestUtils.setField(service, "dynamicConfigService", dynamicConfigService);
    }

    private CustomerCreditLimit limit(String clientId, String amount) {
        CustomerCreditLimit entity = new CustomerCreditLimit();
        entity.setClientId(clientId);
        entity.setCreditAmount(new BigDecimal(amount));
        return entity;
    }

    private Map<String, Object> usedRow(String clientId, String amount) {
        Map<String, Object> row = new HashMap<>();
        row.put("clientId", clientId);
        row.put("usedAmount", new BigDecimal(amount));
        return row;
    }

    @Test
    @DisplayName("未配置额度：回落 N2 默认 5 万，不算不限额，超过默认额度仍拦截")
    public void summarizeUnconfiguredClientFallsBackToDefault() {
        when(mapper.sumUsedGroupByClients(any())).thenReturn(List.of());
        when(mapper.selectList(any())).thenReturn(List.of());

        CustomerCreditLimitSummary summary = service.summarize("c1");

        assertEquals("c1", summary.clientId());
        assertFalse(summary.configured());
        assertEquals(0, new BigDecimal("50000").compareTo(summary.creditAmount()));
        assertEquals(BigDecimal.ZERO, summary.usedAmount());
        assertFalse(summary.exceeds(new BigDecimal("50000")));
        assertTrue(summary.exceeds(new BigDecimal("50000.01")));
    }

    @Test
    @DisplayName("未配置额度时默认值取自 credit.default-amount 配置键")
    public void summarizeUsesConfiguredDefaultAmount() {
        when(dynamicConfigService.get("credit.default-amount")).thenReturn("8000");
        when(mapper.sumUsedGroupByClients(any())).thenReturn(List.of());
        when(mapper.selectList(any())).thenReturn(List.of());

        CustomerCreditLimitSummary summary = service.summarize("c1");

        assertEquals(0, new BigDecimal("8000").compareTo(summary.creditAmount()));
        assertFalse(summary.configured());
        assertTrue(summary.exceeds(new BigDecimal("8001")));
    }

    @Test
    @DisplayName("已配置额度优先于默认值，不回退 5 万")
    public void configuredLimitTakesPrecedenceOverDefault() {
        when(dynamicConfigService.get("credit.default-amount")).thenReturn("8000");
        when(mapper.sumUsedGroupByClients(any())).thenReturn(List.of());
        when(mapper.selectList(any())).thenReturn(List.of(limit("c1", "3000")));

        CustomerCreditLimitSummary summary = service.summarize("c1");

        assertTrue(summary.configured());
        assertEquals(0, new BigDecimal("3000").compareTo(summary.creditAmount()));
    }

    @Test
    @DisplayName("已配置额度：已用额度取未核销账单合计")
    public void summarizeConfiguredClientSumsUsedAmount() {
        when(mapper.sumUsedGroupByClients(any())).thenReturn(List.of(usedRow("c1", "100.50")));
        when(mapper.selectList(any())).thenReturn(List.of(limit("c1", "5000")));

        CustomerCreditLimitSummary summary = service.summarize("c1");

        assertTrue(summary.configured());
        assertEquals(0, new BigDecimal("5000").compareTo(summary.creditAmount()));
        assertEquals(0, new BigDecimal("100.50").compareTo(summary.usedAmount()));
    }

    @Test
    @DisplayName("批量汇总：无账单的客户补 0，脏数据多行不放大占用")
    public void summarizeBatchFillsZeroForClientsWithoutBills() {
        when(mapper.sumUsedGroupByClients(any()))
                .thenReturn(List.of(usedRow("c1", "10"), usedRow("c2", "20")));
        CustomerCreditLimit duplicated = limit("c1", "5000");
        when(mapper.selectList(any())).thenReturn(List.of(duplicated, duplicated));

        Map<String, CustomerCreditLimitSummary> result = service.summarize(List.of("c1", "c2", "c3"));

        assertEquals(3, result.size());
        assertEquals(0, new BigDecimal("10").compareTo(result.get("c1").usedAmount()));
        assertEquals(0, new BigDecimal("20").compareTo(result.get("c2").usedAmount()));
        assertEquals(BigDecimal.ZERO, result.get("c3").usedAmount());
        // 未配置额度的客户回落 N2 默认 5 万，且标记为非显式配置
        assertFalse(result.get("c3").configured());
        assertEquals(0, new BigDecimal("50000").compareTo(result.get("c3").creditAmount()));
        // 同客户重复行只保留第一条，避免额度被读成多份
        assertEquals(0, new BigDecimal("5000").compareTo(result.get("c1").creditAmount()));
    }

    @Test
    @DisplayName("超额边界：已用+本单=额度不算超，超过才算超")
    public void exceedsBoundaryIsInclusive() {
        CustomerCreditLimitSummary summary =
                new CustomerCreditLimitSummary("c1", new BigDecimal("5000"), new BigDecimal("4900"), true);

        assertFalse(summary.exceeds(new BigDecimal("100")));
        assertTrue(summary.exceeds(new BigDecimal("100.01")));
        assertFalse(summary.exceeds(null));
    }

    @Test
    @DisplayName("新增：同客户重复配置报错，不写库")
    public void saveDuplicateClientRejected() {
        when(mapper.selectOne(any())).thenReturn(limit("c1", "5000"));

        assertThrows(XfException.class, () -> service.save(limit("c1", "6000"), 1L));

        verify(mapper, never()).insert(any(CustomerCreditLimit.class));
    }

    @Test
    @DisplayName("新增：参数非法（空客户 / 负额度 / 账期<=0）直接拒绝")
    public void saveInvalidInputRejected() {
        assertThrows(XfException.class, () -> service.save(limit(null, "100"), 1L));
        assertThrows(XfException.class, () -> service.save(limit("c1", "-1"), 1L));
        CustomerCreditLimit badTerm = limit("c1", "100");
        badTerm.setTermDays(0);
        assertThrows(XfException.class, () -> service.save(badTerm, 1L));

        verify(mapper, never()).insert(any(CustomerCreditLimit.class));
    }

    @Test
    @DisplayName("新增成功：写操作人并补默认账期/状态")
    public void saveSuccessFillsDefaultsAndOperator() {
        when(mapper.selectOne(any())).thenReturn(null);
        when(mapper.insert(any(CustomerCreditLimit.class))).thenReturn(1);

        assertTrue(service.save(limit("c1", "5000"), 7L));

        ArgumentCaptor<CustomerCreditLimit> captor = ArgumentCaptor.forClass(CustomerCreditLimit.class);
        verify(mapper).insert(captor.capture());
        CustomerCreditLimit saved = captor.getValue();
        assertEquals(Long.valueOf(7L), saved.getCreateBy());
        assertEquals(Long.valueOf(7L), saved.getUpdateBy());
        assertEquals(Integer.valueOf(CustomerCreditLimit.STATUS_ENABLED), saved.getStatus());
        assertEquals(Integer.valueOf(30), saved.getTermDays());
        assertNotNull(saved.getCreateTime());
    }

    @Test
    @DisplayName("新增未填账期：取 credit.default-term-days 配置键")
    public void saveUsesConfiguredDefaultTermDays() {
        when(dynamicConfigService.getInt("credit.default-term-days", 30)).thenReturn(45);
        when(mapper.selectOne(any())).thenReturn(null);
        when(mapper.insert(any(CustomerCreditLimit.class))).thenReturn(1);

        assertTrue(service.save(limit("c1", "5000"), 7L));

        ArgumentCaptor<CustomerCreditLimit> captor = ArgumentCaptor.forClass(CustomerCreditLimit.class);
        verify(mapper).insert(captor.capture());
        assertEquals(Integer.valueOf(45), captor.getValue().getTermDays());
    }

    @Test
    @DisplayName("修改：改客户前校验目标客户是否已有配置")
    public void updateRejectsWhenTargetClientAlreadyConfigured() {
        CustomerCreditLimit exist = limit("c1", "5000");
        exist.setId(11L);
        when(mapper.selectById(11L)).thenReturn(exist);
        when(mapper.selectOne(any())).thenReturn(limit("c2", "8000"));

        CustomerCreditLimit upd = new CustomerCreditLimit();
        upd.setId(11L);
        upd.setClientId("c2");
        upd.setCreditAmount(new BigDecimal("9000"));

        assertThrows(XfException.class, () -> service.update(upd, 1L));
        verify(mapper, never()).updateById(any(CustomerCreditLimit.class));
    }

    @Test
    @DisplayName("状态变更：仅允许 1正常/0冻结")
    public void changeStatusRejectsIllegalValue() {
        assertThrows(XfException.class, () -> service.changeStatus(1L, 2, 1L));
        assertThrows(XfException.class, () -> service.changeStatus(null, 1, 1L));

        verify(mapper, never()).updateById(any(CustomerCreditLimit.class));
    }

    @Test
    @DisplayName("删除：缺 id 报错，不触发删除")
    public void removeRequiresId() {
        assertThrows(XfException.class, () -> service.remove(null, 1L));

        verify(mapper, never()).deleteById(anyLong());
    }

    @Test
    @DisplayName("按客户查询：空 clientId 返回 null，不查库")
    public void getByClientIdSkipsBlank() {
        assertNull(service.getByClientId("  "));

        verify(mapper, never()).selectOne(any());
    }

    @Test
    @DisplayName("分页：透传 page/pageSize/clientId，倒序稳定")
    public void pagePassesThrough() {
        when(mapper.selectPage(any(), any())).thenReturn(new Page<CustomerCreditLimit>());

        service.page(2, 20, "c1");

        ArgumentCaptor<Page<CustomerCreditLimit>> pageCaptor = ArgumentCaptor.forClass(Page.class);
        verify(mapper).selectPage(pageCaptor.capture(), any(LambdaQueryWrapper.class));
        assertEquals(2L, pageCaptor.getValue().getCurrent());
        assertEquals(20L, pageCaptor.getValue().getSize());
    }

    @Test
    @DisplayName("已用金额列非 BigDecimal 时按字符串转换，避免 ClassCastException")
    public void summarizeHandlesNonDecimalUsedValue() {
        Map<String, Object> row = new HashMap<>();
        row.put("clientId", "c1");
        row.put("usedAmount", "12.34");
        when(mapper.sumUsedGroupByClients(any())).thenReturn(List.of(row));
        when(mapper.selectList(any())).thenReturn(List.of());

        assertEquals(0, new BigDecimal("12.34").compareTo(service.summarize("c1").usedAmount()));
    }
}

package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.itxinfei.logistics.DTO.ExceptionClaimCompensateDTO;
import com.itxinfei.logistics.DTO.ExceptionClaimConfirmDTO;
import com.itxinfei.logistics.DTO.ExceptionClaimQueryDTO;
import com.itxinfei.logistics.DTO.ExceptionClaimRegisterDTO;
import com.itxinfei.logistics.entity.OmsExceptionClaim;
import com.itxinfei.logistics.entity.Order;
import com.itxinfei.logistics.enums.exception.CompensateType;
import com.itxinfei.logistics.enums.exception.ExceptionClaimStatus;
import com.itxinfei.logistics.enums.exception.ExceptionClaimType;
import com.itxinfei.logistics.mapper.OmsExceptionClaimMapper;
import com.itxinfei.logistics.service.IOrderService;
import com.itxinfei.logistics.state.StateTransitionValidator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * EXC-01 异常理赔服务单测（卡 B）。
 *
 * <p>纯 Mockito，不启容器：mapper / orderService 走 mock，状态机用真实对象
 * （{@link StateTransitionValidator} 无外部依赖），重点验证三段式状态闸门与字段口径。</p>
 */
public class ExceptionClaimServiceImplTest {

    private OmsExceptionClaimMapper mapper;
    private IOrderService orderService;
    private ExceptionClaimServiceImpl service;

    @BeforeEach
    public void setUp() {
        mapper = mock(OmsExceptionClaimMapper.class);
        orderService = mock(IOrderService.class);
        service = new ExceptionClaimServiceImpl();
        ReflectionTestUtils.setField(service, "baseMapper", mapper);
        ReflectionTestUtils.setField(service, "orderService", orderService);
        ReflectionTestUtils.setField(service, "stateTransitionValidator", new StateTransitionValidator());
        ReflectionTestUtils.setField(service, "deadlineDays", 30);
    }

    // ==================== helpers ====================

    private ExceptionClaimRegisterDTO registerDto(Long orderId) {
        ExceptionClaimRegisterDTO dto = new ExceptionClaimRegisterDTO();
        dto.setOrderId(orderId);
        dto.setExceptionType("GOODS_DAMAGED");
        dto.setRemark("外包装破损");
        return dto;
    }

    private OmsExceptionClaim claim(Integer status) {
        OmsExceptionClaim entity = new OmsExceptionClaim();
        entity.setId(9001L);
        entity.setOrderId(1001L);
        entity.setStatus(status);
        entity.setDeadline(LocalDateTime.now().plusDays(1));
        return entity;
    }

    /** 登记走 insert；定责/赔付走条件更新（baseMapper.update），这里统一返回 1 行 */
    private void mockUpdateOk() {
        when(mapper.update(any(OmsExceptionClaim.class), any(LambdaUpdateWrapper.class))).thenReturn(1);
    }

    // ==================== 登记 ====================

    @Test
    @DisplayName("登记成功：状态=登记、类型归一化为枚举名、deadline=now+30天")
    public void testRegisterSuccess() {
        Order order = new Order();
        order.setId(1001L);
        when(orderService.getById(1001L)).thenReturn(order);
        when(mapper.insert(any(OmsExceptionClaim.class))).thenAnswer(inv -> {
            OmsExceptionClaim e = inv.getArgument(0);
            e.setId(9001L);
            return 1;
        });

        OmsExceptionClaim saved = service.register(registerDto(1001L), 77L);

        ArgumentCaptor<OmsExceptionClaim> captor = ArgumentCaptor.forClass(OmsExceptionClaim.class);
        verify(mapper).insert(captor.capture());
        OmsExceptionClaim inserted = captor.getValue();
        assertEquals(ExceptionClaimStatus.REGISTERED.getCode(), inserted.getStatus());
        assertEquals("GOODS_DAMAGED", inserted.getExceptionType());
        assertNotNull(inserted.getDeadline());
        assertTrue(inserted.getDeadline().isAfter(LocalDateTime.now().plusDays(29)),
                "deadline 应约为登记时间+30天");
        assertEquals(77L, inserted.getRegisterBy());
        assertNotNull(inserted.getRegisterTime());
    }

    @Test
    @DisplayName("登记：订单不存在 / 类型为空 / 类型非法 一律拒绝")
    public void testRegisterGuards() {
        assertThrows(IllegalArgumentException.class,
                () -> service.register(registerDto(null), 1L));

        when(orderService.getById(1001L)).thenReturn(null);
        assertThrows(IllegalArgumentException.class, () -> service.register(registerDto(1001L), 1L));

        Order order = new Order();
        order.setId(1001L);
        when(orderService.getById(1001L)).thenReturn(order);
        ExceptionClaimRegisterDTO blankType = registerDto(1001L);
        blankType.setExceptionType(" ");
        assertThrows(IllegalArgumentException.class, () -> service.register(blankType, 1L));

        ExceptionClaimRegisterDTO badType = registerDto(1001L);
        badType.setExceptionType("NOT_A_TYPE");
        assertThrows(IllegalArgumentException.class, () -> service.register(badType, 1L));
    }

    // ==================== 定责 ====================

    @Test
    @DisplayName("定责成功：登记→已定责，责任方/理由归一化并留痕")
    public void testConfirmResponsibilitySuccess() {
        when(mapper.selectById(9001L)).thenReturn(claim(ExceptionClaimStatus.REGISTERED.getCode()));
        mockUpdateOk();

        ExceptionClaimConfirmDTO dto = new ExceptionClaimConfirmDTO();
        dto.setResponsibleParty("driver");
        dto.setResponsibilityReason("cargo_loss");

        OmsExceptionClaim result = service.confirmResponsibility(9001L, dto, 88L);

        ArgumentCaptor<OmsExceptionClaim> captor = ArgumentCaptor.forClass(OmsExceptionClaim.class);
        verify(mapper).update(captor.capture(), any(LambdaUpdateWrapper.class));
        OmsExceptionClaim updated = captor.getValue();
        assertEquals(ExceptionClaimStatus.RESPONSIBILITY_CONFIRMED.getCode(), updated.getStatus());
        assertEquals("DRIVER", updated.getResponsibleParty());
        assertEquals("CARGO_LOSS", updated.getResponsibilityReason());
        assertEquals(88L, updated.getConfirmBy());
        assertNotNull(updated.getConfirmTime());
        assertEquals(9001L, result.getId());
    }

    @Test
    @DisplayName("DoD：已取消单不可定责（400 语义）")
    public void testConfirmRejectedWhenCancelled() {
        when(mapper.selectById(9001L)).thenReturn(claim(ExceptionClaimStatus.CANCELLED.getCode()));

        ExceptionClaimConfirmDTO dto = new ExceptionClaimConfirmDTO();
        dto.setResponsibleParty("DRIVER");
        dto.setResponsibilityReason("DELAY");

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.confirmResponsibility(9001L, dto, 88L));
        assertTrue(ex.getMessage().contains("不允许流转"));
        verify(mapper, never()).update(any(OmsExceptionClaim.class), any(LambdaUpdateWrapper.class));
    }

    @Test
    @DisplayName("定责理由禁自由文本：非白名单值拒绝")
    public void testConfirmRejectsFreeTextReason() {
        when(mapper.selectById(9001L)).thenReturn(claim(ExceptionClaimStatus.REGISTERED.getCode()));

        ExceptionClaimConfirmDTO dto = new ExceptionClaimConfirmDTO();
        dto.setResponsibleParty("DRIVER");
        dto.setResponsibilityReason("客户太挑剔");

        assertThrows(IllegalArgumentException.class,
                () -> service.confirmResponsibility(9001L, dto, 88L));
    }

    // ==================== 赔付 ====================

    @Test
    @DisplayName("赔付成功：已定责→已赔付，写入金额与方式")
    public void testCompensateSuccess() {
        when(mapper.selectById(9001L)).thenReturn(claim(ExceptionClaimStatus.RESPONSIBILITY_CONFIRMED.getCode()));
        mockUpdateOk();

        ExceptionClaimCompensateDTO dto = new ExceptionClaimCompensateDTO();
        dto.setCompensateAmount(new BigDecimal("128.50"));
        dto.setCompensateType("FREIGHT_DEDUCTION");

        service.compensate(9001L, dto, 99L);

        ArgumentCaptor<OmsExceptionClaim> captor = ArgumentCaptor.forClass(OmsExceptionClaim.class);
        verify(mapper).update(captor.capture(), any(LambdaUpdateWrapper.class));
        OmsExceptionClaim updated = captor.getValue();
        assertEquals(ExceptionClaimStatus.COMPENSATED.getCode(), updated.getStatus());
        assertEquals(new BigDecimal("128.50"), updated.getCompensateAmount());
        assertEquals("FREIGHT_DEDUCTION", updated.getCompensateType());
        assertEquals(99L, updated.getCompensateBy());
        assertNotNull(updated.getCompensateTime());
    }

    @Test
    @DisplayName("跳变拦截：登记态直接赔付被状态机拒绝")
    public void testCompensateRejectsJumpFromRegistered() {
        when(mapper.selectById(9001L)).thenReturn(claim(ExceptionClaimStatus.REGISTERED.getCode()));

        ExceptionClaimCompensateDTO dto = new ExceptionClaimCompensateDTO();
        dto.setCompensateAmount(new BigDecimal("10"));
        dto.setCompensateType("OFFLINE_TRANSFER");

        assertThrows(IllegalArgumentException.class, () -> service.compensate(9001L, dto, 99L));
        verify(mapper, never()).update(any(OmsExceptionClaim.class), any(LambdaUpdateWrapper.class));
    }

    @Test
    @DisplayName("赔付金额必须大于0且不超上限，方式须合法")
    public void testCompensateGuards() {
        when(mapper.selectById(9001L)).thenReturn(claim(ExceptionClaimStatus.RESPONSIBILITY_CONFIRMED.getCode()));

        ExceptionClaimCompensateDTO zero = new ExceptionClaimCompensateDTO();
        zero.setCompensateAmount(BigDecimal.ZERO);
        zero.setCompensateType("FREIGHT_DEDUCTION");
        assertThrows(IllegalArgumentException.class, () -> service.compensate(9001L, zero, 99L));

        ExceptionClaimCompensateDTO badType = new ExceptionClaimCompensateDTO();
        badType.setCompensateAmount(new BigDecimal("10"));
        badType.setCompensateType("PAYPAL");
        assertThrows(IllegalArgumentException.class, () -> service.compensate(9001L, badType, 99L));
    }

    // ==================== 分页与展示 ====================

    @Test
    @DisplayName("分页：填充状态/责任方/赔付方式中文名与超期标")
    public void testPageFillsDisplayFieldsAndOverdueFlag() {
        OmsExceptionClaim open = claim(ExceptionClaimStatus.REGISTERED.getCode());
        open.setDeadline(LocalDateTime.now().minusDays(1));
        open.setResponsibleParty("COURIER");
        open.setResponsibilityReason("ADDRESS_ERROR");
        open.setCompensateType("OFFLINE_TRANSFER");
        open.setExceptionType("ADDRESS_ERROR");

        Page<OmsExceptionClaim> page = new Page<>(1, 10);
        page.setRecords(java.util.List.of(open));
        page.setTotal(1);
        when(mapper.selectPage(any(Page.class), any())).thenReturn(page);

        ExceptionClaimQueryDTO query = new ExceptionClaimQueryDTO();
        IPage<OmsExceptionClaim> result = service.page(query, 1, 10);

        assertEquals(1, result.getRecords().size());
        OmsExceptionClaim row = result.getRecords().get(0);
        assertEquals("登记", row.getStatusName());
        assertEquals("快递员", row.getResponsiblePartyName());
        assertEquals("地址错误/无法联系", row.getResponsibilityReasonName());
        assertTrue(row.getOverdue(), "未结且 deadline 已过应为超期");
    }

    @Test
    @DisplayName("已赔付单永不标记超期")
    public void testTerminalStatusNotOverdue() {
        OmsExceptionClaim done = claim(ExceptionClaimStatus.COMPENSATED.getCode());
        done.setDeadline(LocalDateTime.now().minusDays(10));

        Page<OmsExceptionClaim> page = new Page<>(1, 10);
        page.setRecords(java.util.List.of(done));
        when(mapper.selectPage(any(Page.class), any())).thenReturn(page);

        IPage<OmsExceptionClaim> result = service.page(new ExceptionClaimQueryDTO(), 1, 10);
        assertFalse(result.getRecords().get(0).getOverdue());
        assertEquals("已赔付", result.getRecords().get(0).getStatusName());
    }

    // ==================== 导出 ====================

    @Test
    @DisplayName("导出：走 selectList 非分页，中文表头与金额/超期口径正确")
    @SuppressWarnings("unchecked")
    public void testExportRows() {
        OmsExceptionClaim e = claim(ExceptionClaimStatus.RESPONSIBILITY_CONFIRMED.getCode());
        e.setTranOrderId(2002L);
        e.setResponsibleParty("DRIVER");
        e.setResponsibilityReason("DELAY");
        e.setCompensateAmount(new BigDecimal("88.00"));
        e.setCompensateType("FREIGHT_DEDUCTION");
        e.setRegisterBy(77L);
        when(mapper.selectList(any())).thenReturn(List.of(e));

        List<Map<String, Object>> rows = service.exportRows(new ExceptionClaimQueryDTO());

        assertEquals(1, rows.size());
        Map<String, Object> row = rows.get(0);
        assertEquals("9001", row.get("理赔ID"));
        assertEquals("2002", row.get("运单ID"));
        assertEquals("已定责", row.get("状态"));
        assertEquals("司机", row.get("责任方"));
        assertEquals("延误", row.get("定责理由"));
        assertEquals("88.00", row.get("赔付金额"));
        assertEquals("运费减免", row.get("赔付方式"));
        assertEquals("否", row.get("是否超期"));
        assertEquals("77", row.get("登记人"));
        // 导出不分页：不得触碰 selectPage
        verify(mapper, never()).selectPage(any(Page.class), any());
    }
}

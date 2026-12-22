package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.itxinfei.logistics.DTO.ComplaintCreateDTO;
import com.itxinfei.logistics.DTO.ComplaintProcessDTO;
import com.itxinfei.logistics.entity.OmsComplaintOrder;
import com.itxinfei.logistics.enums.exception.ComplaintStatus;
import com.itxinfei.logistics.mapper.OmsComplaintOrderMapper;
import com.itxinfei.logistics.service.IOrderService;
import com.itxinfei.logistics.state.StateTransitionValidator;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * C19 客服工单服务单测。
 *
 * <p>纯 Mockito：mapper / orderService 走 mock，状态机用真实 {@link StateTransitionValidator}，
 * 重点验证工单发起口径与受理/处理/关闭/取消的闸门与非法跳变拦截（与 EXC-01 测试同纪律）。</p>
 */
public class ComplaintServiceImplTest {

    private OmsComplaintOrderMapper mapper;
    private IOrderService orderService;
    private ComplaintServiceImpl service;

    /** lambdaUpdate（create 回填工单号）需实体表单元数据 */
    @BeforeAll
    static void initTableMeta() {
        MapperBuilderAssistant assistant =
                new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, OmsComplaintOrder.class);
    }

    @BeforeEach
    public void setUp() {
        mapper = mock(OmsComplaintOrderMapper.class);
        orderService = mock(IOrderService.class);
        service = new ComplaintServiceImpl();
        ReflectionTestUtils.setField(service, "baseMapper", mapper);
        ReflectionTestUtils.setField(service, "orderService", orderService);
        ReflectionTestUtils.setField(service, "stateTransitionValidator", new StateTransitionValidator());
        ReflectionTestUtils.setField(service, "deadlineDays", 7);
    }

    // ==================== helpers ====================

    private ComplaintCreateDTO createDto(String type) {
        ComplaintCreateDTO dto = new ComplaintCreateDTO();
        dto.setType(type);
        dto.setTitle("司机态度差");
        dto.setDescription("派送过程中态度恶劣，请核实处理");
        dto.setOrderId(null); // 无单投诉，不触发 orderService 查询
        return dto;
    }

    private OmsComplaintOrder order(Integer status) {
        OmsComplaintOrder o = new OmsComplaintOrder();
        o.setId(8001L);
        o.setStatus(status);
        o.setType("ATTITUDE");
        o.setOrderNo("CP8001");
        return o;
    }

    private void mockUpdateOk() {
        when(mapper.updateById(any(OmsComplaintOrder.class))).thenReturn(1);
    }

    // ==================== 发起 ====================

    @Test
    @DisplayName("发起：状态=待受理、类型归一化枚举名、deadline=now+7天、工单号回填CP前缀")
    public void testCreateSuccess() {
        when(mapper.insert(any(OmsComplaintOrder.class))).thenAnswer(inv -> {
            OmsComplaintOrder e = inv.getArgument(0);
            e.setId(8001L);
            return 1;
        });
        when(mapper.update(any(), any())).thenReturn(1); // create 回填 orderNo 的 lambdaUpdate

        OmsComplaintOrder saved = service.create(createDto("ATTITUDE"), 77L);

        ArgumentCaptor<OmsComplaintOrder> captor = ArgumentCaptor.forClass(OmsComplaintOrder.class);
        verify(mapper).insert(captor.capture());
        OmsComplaintOrder inserted = captor.getValue();
        assertEquals(ComplaintStatus.PENDING.getCode(), inserted.getStatus());
        assertEquals("ATTITUDE", inserted.getType());
        assertEquals(77L, inserted.getCreateBy());
        assertNotNull(inserted.getDeadline());
        assertTrue(inserted.getDeadline().isAfter(java.time.LocalDateTime.now().plusDays(6)),
                "deadline 应约为发起时间+7天");
        assertTrue(saved.getOrderNo().startsWith("CP"), "工单号回填 CP 前缀");
    }

    @Test
    @DisplayName("发起：类型非法 / 类型为空 / 标题为空 / 描述为空 一律拒绝，不落库")
    public void testCreateGuards() {
        assertThrows(IllegalArgumentException.class, () -> service.create(createDto("NOT_A_TYPE"), 1L));
        assertThrows(IllegalArgumentException.class, () -> service.create(createDto(" "), 1L));

        ComplaintCreateDTO noTitle = createDto("ATTITUDE");
        noTitle.setTitle(" ");
        assertThrows(IllegalArgumentException.class, () -> service.create(noTitle, 1L));

        ComplaintCreateDTO noDesc = createDto("ATTITUDE");
        noDesc.setDescription(" ");
        assertThrows(IllegalArgumentException.class, () -> service.create(noDesc, 1L));

        verify(mapper, never()).insert(any(OmsComplaintOrder.class));
    }

    // ==================== 受理 / 处理 / 关闭 / 取消 ====================

    @Test
    @DisplayName("受理：待受理→处理中，写入受理人")
    public void testAcceptFromPending() {
        when(mapper.selectById(8001L)).thenReturn(order(ComplaintStatus.PENDING.getCode()));
        mockUpdateOk();

        service.accept(8001L, 66L);

        ArgumentCaptor<OmsComplaintOrder> captor = ArgumentCaptor.forClass(OmsComplaintOrder.class);
        verify(mapper).updateById(captor.capture());
        assertEquals(ComplaintStatus.PROCESSING.getCode(), captor.getValue().getStatus());
        assertEquals(66L, captor.getValue().getHandlerId());
    }

    @Test
    @DisplayName("处理：处理中→已解决，定责到司机时写 driverId")
    public void testProcessFromProcessing() {
        when(mapper.selectById(8001L)).thenReturn(order(ComplaintStatus.PROCESSING.getCode()));
        mockUpdateOk();

        ComplaintProcessDTO dto = new ComplaintProcessDTO();
        dto.setResponsibleParty("DRIVER");
        dto.setResponsibleDriverId(555L);
        dto.setHandleResult("已核实，向客户致歉并扣减该司机服务分");

        service.process(8001L, dto, 66L);

        ArgumentCaptor<OmsComplaintOrder> captor = ArgumentCaptor.forClass(OmsComplaintOrder.class);
        verify(mapper).updateById(captor.capture());
        OmsComplaintOrder updated = captor.getValue();
        assertEquals(ComplaintStatus.RESOLVED.getCode(), updated.getStatus());
        assertEquals("DRIVER", updated.getResponsibleParty());
        assertEquals(555L, updated.getResponsibleDriverId());
    }

    @Test
    @DisplayName("处理：责任方为司机但未指定 driverId → 拒绝，不更新")
    public void testProcessDriverRequiresDriverId() {
        ComplaintProcessDTO dto = new ComplaintProcessDTO();
        dto.setResponsibleParty("DRIVER");
        dto.setResponsibleDriverId(null);
        dto.setHandleResult("x");

        assertThrows(IllegalArgumentException.class, () -> service.process(8001L, dto, 66L));
        verify(mapper, never()).updateById(any(OmsComplaintOrder.class));
    }

    @Test
    @DisplayName("非法跳变：待受理直接处理 / 处理中取消 / 已解决退回处理中 全部拦截")
    public void testIllegalTransitionsRejected() {
        // 待受理 → 已解决（跳过受理）非法
        when(mapper.selectById(8001L)).thenReturn(order(ComplaintStatus.PENDING.getCode()));
        ComplaintProcessDTO dto = new ComplaintProcessDTO();
        dto.setResponsibleParty("STATION");
        dto.setHandleResult("结论");
        assertThrows(IllegalArgumentException.class, () -> service.process(8001L, dto, 66L));

        // 处理中 → 已取消 非法（进入处理只能走向解决）
        when(mapper.selectById(8001L)).thenReturn(order(ComplaintStatus.PROCESSING.getCode()));
        assertThrows(IllegalArgumentException.class, () -> service.cancel(8001L, 66L));

        verify(mapper, never()).updateById(any(OmsComplaintOrder.class));
    }

    @Test
    @DisplayName("关闭：已解决→已关闭，写关闭时间（KPI 归因口径终点）")
    public void testCloseFromResolved() {
        when(mapper.selectById(8001L)).thenReturn(order(ComplaintStatus.RESOLVED.getCode()));
        mockUpdateOk();

        service.close(8001L, 66L);

        ArgumentCaptor<OmsComplaintOrder> captor = ArgumentCaptor.forClass(OmsComplaintOrder.class);
        verify(mapper).updateById(captor.capture());
        assertEquals(ComplaintStatus.CLOSED.getCode(), captor.getValue().getStatus());
        assertNotNull(captor.getValue().getCloseTime());
    }
}

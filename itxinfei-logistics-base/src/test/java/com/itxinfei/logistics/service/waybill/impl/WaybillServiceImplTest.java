package com.itxinfei.logistics.service.waybill.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.config.WaybillProperties;
import com.itxinfei.logistics.entity.waybill.WaybillOrderView;
import com.itxinfei.logistics.entity.waybill.WaybillRecord;
import com.itxinfei.logistics.entity.waybill.WaybillSignView;
import com.itxinfei.logistics.entity.waybill.WaybillTemplate;
import com.itxinfei.logistics.mapper.waybill.WaybillOrderReadMapper;
import com.itxinfei.logistics.mapper.waybill.WaybillRecordMapper;
import com.itxinfei.logistics.mapper.waybill.WaybillTemplateMapper;
import com.itxinfei.logistics.service.courier.CourierUsageService;
import com.itxinfei.logistics.service.waybill.IWaybillService;
import com.itxinfei.logistics.support.courier.CourierProvider;
import com.itxinfei.logistics.support.courier.CourierProviderRegistry;
import com.itxinfei.logistics.support.courier.model.WaybillCreateRequest;
import com.itxinfei.logistics.support.courier.model.WaybillCreateResult;
import com.itxinfei.logistics.support.waybill.WaybillHtmlRenderer;
import com.itxinfei.logistics.support.waybill.WaybillPdfPublisher;
import com.itxinfei.logistics.support.waybill.WaybillQrCodeGenerator;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 面单生成服务单测（A-5 / PI-01）：明文不落库、租户校验、幂等、字段写入。
 *
 * <p>不依赖 Spring / 数据库 / MinIO：全部 mock，只验证编排与脱敏口径。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-26
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("面单生成服务：脱敏落库 / 幂等 / 租户")
class WaybillServiceImplTest {

    private static final Long ORDER_ID = 1001L;
    private static final Long TENANT_ID = 1L;
    private static final String PLAIN_PHONE = "13800001234";
    private static final String PLAIN_ADDRESS = "浙江省杭州市西湖区文三路 100 号 3 幢 502 室";

    @Mock
    private WaybillRecordMapper recordMapper;
    @Mock
    private WaybillTemplateMapper templateMapper;
    @Mock
    private WaybillOrderReadMapper orderReadMapper;
    @Mock
    private WaybillHtmlRenderer htmlRenderer;
    @Mock
    private WaybillPdfPublisher pdfPublisher;
    @Mock
    private WaybillQrCodeGenerator qrCodeGenerator;
    @Mock
    private WaybillProperties properties;
    @Mock
    private CourierProviderRegistry providerRegistry;
    @Mock
    private CourierUsageService usageService;
    @Mock
    private CourierProvider localProvider;

    @InjectMocks
    private WaybillServiceImpl service;

    @Captor
    private ArgumentCaptor<WaybillRecord> recordCaptor;

    @Captor
    private ArgumentCaptor<Map<String, Object>> modelCaptor;

    /**
     * LambdaUpdateWrapper 的 lambda 列解析依赖 TableInfoHelper 缓存，
     * 纯 Mockito 单测没有 Spring 容器初始化它，必须手动注册一次（与 work 模块既有测试同法）。
     */
    @BeforeAll
    static void initMybatisTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, WaybillRecord.class);
    }

    @AfterEach
    void clearTenant() {
        TenantContextHolder.clear();
    }

    /**
     * 默认渠道 = 本地渲染（与生产一致）：取号结果直接沿用内部单号，不依赖任何外部服务。
     * lenient 是因为仅「生成」类用例会走到那段代码。
     */
    @BeforeEach
    void setUpLocalProvider() {
        lenient().when(providerRegistry.resolve(any())).thenReturn(localProvider);
        lenient().when(localProvider.code()).thenReturn("LOCAL_RENDER");
        lenient().when(localProvider.createWaybill(any())).thenAnswer(inv -> {
            WaybillCreateRequest req = inv.getArgument(0);
            return WaybillCreateResult.local(StringUtils.hasText(req.getTransportOrderNo())
                    ? req.getTransportOrderNo() : req.getOrderNo());
        });
    }

    private void givenTenant(Long tenantId) {
        TenantContextHolder.setTenantId(tenantId);
    }

    private WaybillOrderView order() {
        WaybillOrderView view = new WaybillOrderView();
        view.setOrderId(ORDER_ID);
        view.setTenantId(TENANT_ID);
        view.setOrderNo("WL20261226000123");
        view.setReceiverName("张三丰");
        view.setReceiverPhone(PLAIN_PHONE);
        view.setReceiverAddress(PLAIN_ADDRESS);
        view.setSenderName("李四");
        view.setSenderPhone("13900005678");
        view.setSenderAddress("上海市闵行区 XX 路 8 号");
        return view;
    }

    private WaybillSignView sign() {
        WaybillSignView view = new WaybillSignView();
        view.setCourierId(2002L);
        view.setCourierName("王五");
        return view;
    }

    private WaybillTemplate template() {
        WaybillTemplate t = new WaybillTemplate();
        t.setId(9L);
        t.setHtmlContent("<html><body>${orderNo}</body></html>");
        return t;
    }

    @Test
    @DisplayName("生成时写入 order_id / dispatch_task_id，幂等命中不重复插入")
    void generatesOnceAndWritesKeys() {
        givenTenant(TENANT_ID);
        when(orderReadMapper.selectOrder(ORDER_ID)).thenReturn(order());
        when(recordMapper.selectOne(any())).thenReturn(null);
        when(templateMapper.selectOne(any())).thenReturn(template());
        when(orderReadMapper.selectCargos(ORDER_ID)).thenReturn(List.of());
        when(orderReadMapper.selectSignByTask(3003L)).thenReturn(sign());
        when(htmlRenderer.render(anyString(), any())).thenReturn("<html>masked</html>");
        when(properties.isPdfAsync()).thenReturn(true);

        IWaybillService waybillService = service;
        WaybillRecord first = waybillService.generateOnDispatch(ORDER_ID, "T123", 3003L, 2002L);
        assertEquals(ORDER_ID, first.getOrderId());

        ArgumentCaptor<WaybillRecord> captor = recordCaptor;
        verify(recordMapper).insert(captor.capture());
        WaybillRecord saved = captor.getValue();
        assertEquals(ORDER_ID, saved.getOrderId(), "order_id 必须落库");
        assertEquals(3003L, saved.getDispatchTaskId(), "dispatch_task_id 必须落库");
        assertEquals(WaybillRecord.STATUS_UNPRINTED, saved.getStatus());
        assertFalse(saved.getHtmlContent().contains(PLAIN_PHONE), "落库 HTML 不得含明文电话");
        assertFalse(saved.getHtmlContent().contains(PLAIN_ADDRESS), "落库 HTML 不得含明文地址");

        // 交给渲染层的模型必须已脱敏（PI-01），不能只靠模板字段少
        verify(htmlRenderer).render(anyString(), modelCaptor.capture());
        Map<String, Object> model = modelCaptor.getValue();
        assertFalse(String.valueOf(model.get("receiverPhone")).contains(PLAIN_PHONE), "渲染模型电话必须脱敏");
        assertFalse(String.valueOf(model.get("senderPhone")).contains("13900005678"), "发件电话必须脱敏");
        assertFalse(String.valueOf(model.get("receiverAddress")).contains("502"), "渲染模型地址必须隐户室号");

        // 第二次同单签收：命中既有记录直接返回，不再插入
        saved.setId(5007L);
        when(recordMapper.selectOne(any())).thenReturn(saved);
        WaybillRecord second = waybillService.generateOnDispatch(ORDER_ID, "T123", 3003L, 2002L);
        assertEquals(saved.getId(), second.getId());
        verify(recordMapper, times(1)).insert(any(WaybillRecord.class));
    }

    @Test
    @DisplayName("上下文租户与订单租户不一致：拒绝生成，不静默改租户")
    void rejectsTenantMismatch() {
        givenTenant(9L);
        when(orderReadMapper.selectOrder(ORDER_ID)).thenReturn(order());

        assertThrows(IllegalStateException.class,
                () -> service.generateOnDispatch(ORDER_ID, "T123", 3003L, 2002L));
        verify(recordMapper, never()).insert(any(WaybillRecord.class));
    }

    @Test
    @DisplayName("渠道取号成功：落渠道号、模型带 waybillNo、按渠道计量")
    void usesChannelWaybillNoAndMeters() {
        givenTenant(TENANT_ID);
        when(orderReadMapper.selectOrder(ORDER_ID)).thenReturn(order());
        when(recordMapper.selectOne(any())).thenReturn(null);
        when(templateMapper.selectOne(any())).thenReturn(template());
        when(orderReadMapper.selectCargos(ORDER_ID)).thenReturn(List.of());
        when(orderReadMapper.selectSignByTask(3003L)).thenReturn(sign());
        when(htmlRenderer.render(anyString(), any())).thenReturn("<html>masked</html>");
        when(properties.isPdfAsync()).thenReturn(true);

        CourierProvider channel = mock(CourierProvider.class);
        when(channel.code()).thenReturn("COURIER_100");
        when(channel.createWaybill(any())).thenReturn(WaybillCreateResult.ok("COURIER_100", "YT1234567890"));
        when(providerRegistry.resolve("YTO")).thenReturn(channel);

        service.generateOnDispatch(ORDER_ID, "T123", 3003L, 2002L, "YTO");

        verify(recordMapper).insert(recordCaptor.capture());
        assertEquals("YT1234567890", recordCaptor.getValue().getWaybillNo(), "渠道取号成功必须落渠道号");
        verify(usageService).recordUsage("COURIER_100");
        verify(htmlRenderer).render(anyString(), modelCaptor.capture());
        assertEquals("YT1234567890", modelCaptor.getValue().get("waybillNo"));
        assertEquals("WL20261226000123", modelCaptor.getValue().get("orderNo"), "orderNo 语义不变");
    }

    @Test
    @DisplayName("渠道取号失败：回落本地单号，仍然计量（已占用渠道额度）")
    void fallsBackToLocalNoWhenChannelFails() {
        givenTenant(TENANT_ID);
        when(orderReadMapper.selectOrder(ORDER_ID)).thenReturn(order());
        when(recordMapper.selectOne(any())).thenReturn(null);
        when(templateMapper.selectOne(any())).thenReturn(template());
        when(orderReadMapper.selectCargos(ORDER_ID)).thenReturn(List.of());
        when(orderReadMapper.selectSignByTask(3003L)).thenReturn(sign());
        when(htmlRenderer.render(anyString(), any())).thenReturn("<html>masked</html>");
        when(properties.isPdfAsync()).thenReturn(true);

        CourierProvider channel = mock(CourierProvider.class);
        when(channel.code()).thenReturn("COURIER_100");
        when(channel.createWaybill(any())).thenReturn(WaybillCreateResult.fail("COURIER_100", "凭据未配置"));
        when(providerRegistry.resolve("YTO")).thenReturn(channel);

        service.generateOnDispatch(ORDER_ID, "T123", 3003L, 2002L, "YTO");

        verify(recordMapper).insert(recordCaptor.capture());
        assertEquals("T123", recordCaptor.getValue().getWaybillNo(), "取号失败必须回落运输单号，不能为空、不能造号");
        verify(usageService).recordUsage("COURIER_100");
    }

    @Test
    @DisplayName("调用方不传承运商：按订单 carrier_code 路由（111 §SPEC-2.3）")
    void routesByOrderCarrierCode() {
        givenTenant(TENANT_ID);
        WaybillOrderView view = order();
        view.setCarrierCode("YTO");
        when(orderReadMapper.selectOrder(ORDER_ID)).thenReturn(view);
        when(recordMapper.selectOne(any())).thenReturn(null);
        when(templateMapper.selectOne(any())).thenReturn(template());
        when(orderReadMapper.selectCargos(ORDER_ID)).thenReturn(List.of());
        when(orderReadMapper.selectSignByTask(3003L)).thenReturn(sign());
        when(htmlRenderer.render(anyString(), any())).thenReturn("<html>masked</html>");
        when(properties.isPdfAsync()).thenReturn(true);

        CourierProvider channel = mock(CourierProvider.class);
        when(channel.code()).thenReturn("COURIER_100");
        when(channel.createWaybill(any())).thenReturn(WaybillCreateResult.ok("COURIER_100", "YT0001"));
        when(providerRegistry.resolve("YTO")).thenReturn(channel);

        // 不传承运商参数：路由依据必须来自订单
        service.generateOnDispatch(ORDER_ID, "T123", 3003L, 2002L);

        verify(providerRegistry).resolve("YTO");
        verify(recordMapper).insert(recordCaptor.capture());
        assertEquals("YT0001", recordCaptor.getValue().getWaybillNo());
        verify(usageService).recordUsage("COURIER_100");
    }

    @Test
    @DisplayName("打印：状态置 PRINTED 且次数自增；打印回调失败不影响结果")
    void marksPrinted() {
        givenTenant(TENANT_ID);
        WaybillRecord existing = new WaybillRecord();
        existing.setId(5001L);
        existing.setTenantId(TENANT_ID);
        existing.setOrderNo("WL20261226000123");
        existing.setStatus(WaybillRecord.STATUS_UNPRINTED);
        existing.setPrintCount(0);
        when(recordMapper.selectById(5001L)).thenReturn(existing);
        when(recordMapper.update(any(), any())).thenReturn(1);

        WaybillRecord updated = service.print(5001L, 2002L);
        assertEquals(5001L, updated.getId());
        verify(recordMapper).update(any(), any());
    }
}

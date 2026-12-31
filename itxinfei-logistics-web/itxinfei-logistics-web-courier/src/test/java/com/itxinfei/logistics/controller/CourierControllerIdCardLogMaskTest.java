package com.itxinfei.logistics.controller;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.AppenderBase;
import com.itxinfei.logistics.DTO.MemberDTO;
import com.itxinfei.logistics.DTO.OrderDTO;
import com.itxinfei.logistics.DTO.TaskPickupDispatchDTO;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.AreaFeign;
import com.itxinfei.logistics.feign.CargoFeign;
import com.itxinfei.logistics.feign.CourierDispatchEventFeign;
import com.itxinfei.logistics.feign.ExceptionReportFeign;
import com.itxinfei.logistics.feign.MemberFeign;
import com.itxinfei.logistics.feign.OrderFeign;
import com.itxinfei.logistics.feign.OrgFeign;
import com.itxinfei.logistics.feign.PickupDispatchTaskFeign;
import com.itxinfei.logistics.feign.ReceiptFeign;
import com.itxinfei.logistics.feign.ReceiptSuspenseFeign;
import com.itxinfei.logistics.feign.SignFeign;
import com.itxinfei.logistics.feign.TransportOrderFeign;
import com.itxinfei.logistics.feign.TransportTaskFeign;
import com.itxinfei.logistics.feign.common.GoodsTypeFeign;
import com.itxinfei.logistics.feign.courier.AppCourierFeign;
import com.itxinfei.logistics.mq.EventPublishGateway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import tools.jackson.databind.ObjectMapper;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * PI-04 实名收寄的日志脱敏断言测试（《118》中国市场合规基线清单 P0 唯一遗留项）。
 *
 * <p>法规口径：运单只能有姓名/地址/电话，身份证号不得出现在任何日志里。代码侧
 * `doVerifyIdCard` 自 {@code 65eb09ea} 起已改为只打订单号 + 号码位数，本类就是那条
 * 断言：**无论成功、写入失败、核验不通过还是重复写入被拒，日志事件里都不得出现 15/18 位证件号原文**。
 * 只用正则找「连续 15~18 位数字（可带 X 结尾）」，避免把订单号/时间戳误判成证件号。</p>
 */
public class CourierControllerIdCardLogMaskTest {

    private static final String COURIER_ID = "9001";
    private static final long ORDER_ID = 888L;
    private static final long TASK_ID = 501L;
    private static final String MEMBER_ID = "520";
    /** GB 11643 示例合法号（校验位为 X），用于走通「核验通过」分支 */
    private static final String VALID_ID_CARD = "11010519491231002X";
    /** 位数合法但校验位错误的号码，用于走通「核验 FAIL」分支 */
    private static final String BAD_CHECKSUM_ID_CARD = "110105194912310021";

    private AppCourierFeign appCourierFeign;
    private MemberFeign memberFeign;
    private OrgFeign orgFeign;
    private TransportTaskFeign transportTaskFeign;
    private TransportOrderFeign transportOrderFeign;
    private GoodsTypeFeign goodsTypeFeign;
    private PickupDispatchTaskFeign pickupDispatchTaskFeign;
    private OrderFeign orderFeign;
    private CargoFeign cargoFeign;
    private AreaFeign areaFeign;
    private CourierController controller;
    private CollectingAppender appender;
    private Logger controllerLogger;

    /** 把 CourierController 的日志事件收进内存，供断言「有没有把证件号写进日志」 */
    private static class CollectingAppender extends AppenderBase<ILoggingEvent> {
        private final List<String> messages = new ArrayList<>();

        @Override
        protected void append(ILoggingEvent event) {
            String formatted = event.getFormattedMessage();
            if (formatted != null) {
                messages.add(formatted);
            }
        }
    }

    @BeforeEach
    public void setUp() throws Exception {
        appCourierFeign = mock(AppCourierFeign.class);
        memberFeign = mock(MemberFeign.class);
        orgFeign = mock(OrgFeign.class);
        transportTaskFeign = mock(TransportTaskFeign.class);
        transportOrderFeign = mock(TransportOrderFeign.class);
        goodsTypeFeign = mock(GoodsTypeFeign.class);
        pickupDispatchTaskFeign = mock(PickupDispatchTaskFeign.class);
        orderFeign = mock(OrderFeign.class);
        cargoFeign = mock(CargoFeign.class);
        areaFeign = mock(AreaFeign.class);

        controller = new CourierController(appCourierFeign, memberFeign, orgFeign, transportTaskFeign,
                transportOrderFeign, goodsTypeFeign, pickupDispatchTaskFeign, orderFeign, cargoFeign, areaFeign,
                mock(CourierDispatchEventFeign.class), mock(EventPublishGateway.class),
                mock(ExceptionReportFeign.class), mock(ObjectMapper.class),
                mock(com.itxinfei.logistics.util.CourierTaskAccess.class),
                mock(SignFeign.class), mock(ReceiptFeign.class), mock(ReceiptSuspenseFeign.class));
        Field field = CourierController.class.getDeclaredField("dynamicConfigService");
        field.setAccessible(true);
        field.set(controller, mock(com.itxinfei.logistics.common.config.dynamic.DynamicConfigService.class));

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("userid", COURIER_ID);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        appender = new CollectingAppender();
        appender.start();
        controllerLogger = (Logger) LoggerFactory.getLogger(CourierController.class);
        controllerLogger.addAppender(appender);
    }

    @AfterEach
    public void tearDown() {
        controllerLogger.detachAppender(appender);
        appender.stop();
        RequestContextHolder.resetRequestAttributes();
    }

    private TaskPickupDispatchDTO ownedTask() {
        TaskPickupDispatchDTO task = new TaskPickupDispatchDTO();
        task.setId(TASK_ID);
        task.setOrderId(ORDER_ID);
        task.setCourierId(Long.valueOf(COURIER_ID));
        return task;
    }

    /** 归属校验通过 + 订单归属某个会员的前置桩 */
    private void stubOwnershipAndOrder() {
        when(pickupDispatchTaskFeign.findAll(any(TaskPickupDispatchDTO.class)))
                .thenReturn(List.of(ownedTask()));
        OrderDTO order = new OrderDTO();
        order.setId(String.valueOf(ORDER_ID));
        order.setMemberId(MEMBER_ID);
        when(orderFeign.findById(String.valueOf(ORDER_ID))).thenReturn(order);
    }

    /** 断言所有已捕获日志里都没有 15~18 位证件号原文 */
    private void assertNoIdCardInLogs(String idCard) {
        String bare = idCard.replaceAll("[^0-9Xx]", "");
        assertFalse(appender.messages.isEmpty(), "用例应至少产生一条日志，否则断言无意义");
        for (String message : appender.messages) {
            assertFalse(message.contains(idCard), "日志出现证件号原文: " + message);
            assertFalse(message.contains(bare), "日志出现证件号原文: " + message);
            assertFalse(message.matches(".*\\d{15,17}[0-9Xx].*"), "日志出现疑似证件号长数字串: " + message);
        }
    }

    @Test
    @DisplayName("核验通过：日志只记订单号+位数，不出现证件号原文")
    public void verifyIdCard_success_logsMasked() {
        stubOwnershipAndOrder();
        MemberDTO memberWithoutIdCard = new MemberDTO();
        memberWithoutIdCard.setId(MEMBER_ID);
        when(memberFeign.detail(MEMBER_ID)).thenReturn(memberWithoutIdCard);
        when(memberFeign.update(anyString(), any(MemberDTO.class))).thenReturn(Result.ok());

        Result result = controller.verifyIdCard(String.valueOf(ORDER_ID), VALID_ID_CARD);

        assertEquals(0, result.get("code"), "核验通过应返回 code=0");
        assertTrue(appender.messages.stream().anyMatch(m -> m.contains("号码位数")),
                "应保留「号码位数」脱敏打点，便于排查又不可还原");
        assertNoIdCardInLogs(VALID_ID_CARD);
    }

    @Test
    @DisplayName("校验位不通过：仍只记脱敏信息，不出现证件号原文")
    public void verifyIdCard_badChecksum_logsMasked() {
        stubOwnershipAndOrder();
        MemberDTO memberWithoutIdCard = new MemberDTO();
        memberWithoutIdCard.setId(MEMBER_ID);
        when(memberFeign.detail(MEMBER_ID)).thenReturn(memberWithoutIdCard);
        when(memberFeign.update(anyString(), any(MemberDTO.class))).thenReturn(Result.ok());

        Result result = controller.verifyIdCard(String.valueOf(ORDER_ID), BAD_CHECKSUM_ID_CARD);

        assertEquals(400, result.get("code"), "校验位错误应拒绝");
        assertNoIdCardInLogs(BAD_CHECKSUM_ID_CARD);
    }

    @Test
    @DisplayName("重复写入被拒：日志只带 memberId，不出现证件号原文")
    public void verifyIdCard_alreadyWritten_logsMasked() {
        stubOwnershipAndOrder();
        MemberDTO existing = new MemberDTO();
        existing.setId(MEMBER_ID);
        existing.setIdCardNo(VALID_ID_CARD);
        when(memberFeign.detail(MEMBER_ID)).thenReturn(existing);

        Result result = controller.verifyIdCard(String.valueOf(ORDER_ID), VALID_ID_CARD);

        assertEquals(400, result.get("code"));
        verify(memberFeign, never()).update(anyString(), any(MemberDTO.class));
        assertNoIdCardInLogs(VALID_ID_CARD);
    }

    @Test
    @DisplayName("格式非法：不进入归属校验与写库，日志不出现原文")
    public void verifyIdCard_invalidFormat_logsMasked() {
        Result result = controller.verifyIdCard(String.valueOf(ORDER_ID), "12345678901234A");

        assertEquals(400, result.get("code"));
        verify(pickupDispatchTaskFeign, never()).findAll(any(TaskPickupDispatchDTO.class));
        verify(memberFeign, never()).update(anyString(), any(MemberDTO.class));
        assertNoIdCardInLogs("12345678901234A");
    }
}

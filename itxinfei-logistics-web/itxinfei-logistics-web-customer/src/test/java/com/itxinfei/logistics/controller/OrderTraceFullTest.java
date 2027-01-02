/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：客户全链路轨迹 full 接口聚合抽测（《112》§SPEC-3.2 v1 / M7 §SPEC-3.7 联动）
 */
package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.DTO.OrderDTO;
import com.itxinfei.logistics.DTO.OrderStatusHistoryDTO;
import com.itxinfei.logistics.DTO.OrgDTO;
import com.itxinfei.logistics.DTO.TaskTransportDTO;
import com.itxinfei.logistics.DTO.TransportOrderDTO;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.component.MemberIdentityResolver;
import com.itxinfei.logistics.component.OrderAccess;
import com.itxinfei.logistics.component.OrderAccessException;
import com.itxinfei.logistics.feign.OrderFeign;
import com.itxinfei.logistics.feign.OrgFeign;
import com.itxinfei.logistics.feign.TraceFeign;
import com.itxinfei.logistics.feign.TransportOrderFeign;
import com.itxinfei.logistics.feign.TransportTaskFeign;
import com.itxinfei.logistics.feign.kpi.OpsKpiDayFeign;
import com.itxinfei.logistics.track.TrackFullVO;
import com.itxinfei.logistics.track.TrackNodeType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * {@code OrderTraceController.traceFull} 抽测：合并排序口径、停留点门槛与降级、越权早退。
 *
 * <p>用真实 {@link OrderAccess} + mock 下游 Feign（同 {@code OrderTraceAccessTest} 姿势），
 * 不 mock 归属组件，保证「越权必须早退」这条不变量仍被真链路验证。</p>
 */
@ExtendWith(MockitoExtension.class)
class OrderTraceFullTest {

    private static final String ORDER_ID = "100";
    private static final String MEMBER_ID = "9001";

    @Mock
    private MemberIdentityResolver memberIdentityResolver;
    @Mock
    private OrderFeign orderFeign;
    @Mock
    private TransportOrderFeign transportOrderFeign;
    @Mock
    private TransportTaskFeign transportTaskFeign;
    @Mock
    private TraceFeign traceFeign;
    @Mock
    private OpsKpiDayFeign opsKpiDayFeign;
    @Mock
    private OrgFeign orgFeign;

    private OrderTraceController controller() {
        OrderAccess orderAccess = new OrderAccess(memberIdentityResolver, orderFeign);
        return new OrderTraceController(orderFeign, transportOrderFeign, transportTaskFeign,
                traceFeign, orderAccess, opsKpiDayFeign, orgFeign);
    }

    /** 本人订单基础数据：已下单 + 运输中，运单 500、任务 7 */
    private OrderDTO ownedOrder() {
        OrderDTO order = new OrderDTO();
        order.setId(ORDER_ID);
        order.setMemberId(MEMBER_ID);
        order.setOrderNo("DEMO-ORD-1");
        order.setStatus(6);
        order.setCreateTime(LocalDateTime.of(2027, 1, 2, 8, 0, 0));
        return order;
    }

    private void stubSource() {
        TransportOrderDTO transportOrder = new TransportOrderDTO();
        transportOrder.setId(500L);
        given(transportOrderFeign.findByOrderId(100L)).willReturn(transportOrder);

        TaskTransportDTO task = new TaskTransportDTO();
        task.setId(7L);
        given(transportTaskFeign.findAllByOrderIdOrTaskId(500L, null))
                .willReturn(List.of(task));
    }

    private Map<String, Object> stay(Integer durationSeconds, String stayType, String startTime) {
        Map<String, Object> stay = new LinkedHashMap<>();
        stay.put("startTime", startTime);
        stay.put("centerLng", 116.1D);
        stay.put("centerLat", 39.9D);
        stay.put("durationSeconds", durationSeconds);
        stay.put("stayType", stayType);
        return stay;
    }

    private Map<String, Object> gpsPoint(String reportTime, double lng, double lat) {
        Map<String, Object> point = new LinkedHashMap<>();
        point.put("reportTime", reportTime);
        point.put("lng", lng);
        point.put("lat", lat);
        return point;
    }

    private static List<Map<String, Object>> listOf(Map<String, Object>... items) {
        return new ArrayList<>(List.of(items));
    }

    @Test
    void full_mergesGpsAndStayByTime_withChineseStayLabel() {
        given(memberIdentityResolver.requireCurrentMemberId()).willReturn(MEMBER_ID);
        given(orderFeign.findById(ORDER_ID)).willReturn(ownedOrder());
        stubSource();

        given(traceFeign.staysByOrder("DEMO-ORD-1", null, null)).willReturn(
                Result.ok().put("data", listOf(stay(3600, "LOADING", "2027-01-02 10:30:00"))));
        given(traceFeign.byTasks(List.of("7"))).willReturn(Result.ok().put("data", listOf(
                gpsPoint("2027-01-02T09:00:00", 116.0D, 39.8D),
                gpsPoint("2027-01-02T11:00:00", 116.2D, 39.95D))));

        Object data = controller().traceFull(ORDER_ID).get("data");
        assertThat(data).isInstanceOf(TrackFullVO.class);
        TrackFullVO vo = (TrackFullVO) data;

        assertThat(vo.orderStatusLabel()).isEqualTo("运输中");
        assertThat(vo.nodes()).isNotEmpty();
        // 时间升序：下单(08:00) < GPS(09:00) < 停留(10:30) < GPS(11:00)
        List<LocalDateTime> times = vo.nodes().stream().map(n -> n.time()).toList();
        assertThat(times).isSortedAccordingTo(LocalDateTime::compareTo);
        assertThat(vo.currentNodeIndex()).isEqualTo(vo.nodes().size() - 1);

        assertThat(vo.nodes()).anySatisfy(node -> {
            assertThat(node.type()).isEqualTo(TrackNodeType.STAY.name());
            assertThat(node.label()).isEqualTo("停留·装货 1小时");
            assertThat(node.hasCoordinate()).isTrue();
        });
        assertThat(vo.nodes().stream().filter(n -> n.type().equals(TrackNodeType.GPS_POINT.name())))
                .hasSize(2);
        // 坐标口径 WGS84 原样透传，不在服务端做偏移
        assertThat(vo.nodes()).anySatisfy(node ->
                assertThat(node.lng()).isEqualTo(116.0D));
    }

    @Test
    void full_includesLastOutletArrivedNode_withLevelLabel() {
        given(memberIdentityResolver.requireCurrentMemberId()).willReturn(MEMBER_ID);
        OrderDTO order = ownedOrder();
        order.setCurrentAgencyId("9");
        given(orderFeign.findById(ORDER_ID)).willReturn(order);

        // 两次进入「网点入库(4)」，只取最后一次的时间
        OrderStatusHistoryDTO first = new OrderStatusHistoryDTO();
        first.setOrderId(Long.valueOf(ORDER_ID));
        first.setToStatus(4);
        first.setChangeTime(LocalDateTime.parse("2027-01-02T09:10:00"));
        OrderStatusHistoryDTO last = new OrderStatusHistoryDTO();
        last.setOrderId(Long.valueOf(ORDER_ID));
        last.setToStatus(4);
        last.setChangeTime(LocalDateTime.parse("2027-01-02T12:40:00"));
        given(orderFeign.statusHistories(ORDER_ID)).willReturn(List.of(first, last));

        OrgDTO org = new OrgDTO();
        org.setId(9L);
        org.setName("镇网点");
        org.setLevel(2);
        org.setLongitude("116.40");
        org.setLatitude("39.90");
        given(orgFeign.list(null, List.of(9L), null, null, null)).willReturn(List.of(org));

        Object data = controller().traceFull(ORDER_ID).get("data");

        assertThat(data).isInstanceOf(TrackFullVO.class);
        TrackFullVO vo = (TrackFullVO) data;
        assertThat(vo.nodes()).anySatisfy(node -> {
            assertThat(node.type()).isEqualTo(TrackNodeType.OUTLET_ARRIVED.name());
            assertThat(node.label()).isEqualTo("已到镇网点");
            assertThat(node.subLabel()).isEqualTo("镇网点");
            assertThat(node.time()).isEqualTo(LocalDateTime.parse("2027-01-02T12:40:00"));
            assertThat(node.hasCoordinate()).isTrue();
        });
    }

    @Test
    void full_shortStayBelowThreshold_notIncluded() {
        given(memberIdentityResolver.requireCurrentMemberId()).willReturn(MEMBER_ID);
        given(orderFeign.findById(ORDER_ID)).willReturn(ownedOrder());
        stubSource();

        // 10 分钟 < 30 分钟门槛（《93》§SPEC-3.7 规则1），不入链
        given(traceFeign.staysByOrder("DEMO-ORD-1", null, null)).willReturn(
                Result.ok().put("data", listOf(stay(600, "SHORT_REST", "2027-01-02 09:00:00"))));
        given(traceFeign.byTasks(List.of("7"))).willReturn(Result.ok().put("data", List.of()));

        TrackFullVO vo = (TrackFullVO) controller().traceFull(ORDER_ID).get("data");

        assertThat(vo.nodes().stream()
                .noneMatch(n -> n.type().equals(TrackNodeType.STAY.name()))).isTrue();
        assertThat(vo.nodes()).hasSize(1);   // 只剩「已下单」业务节点
    }

    @Test
    void full_stayQueryFailure_degradesToMilestonesAndGps() {
        given(memberIdentityResolver.requireCurrentMemberId()).willReturn(MEMBER_ID);
        given(orderFeign.findById(ORDER_ID)).willReturn(ownedOrder());
        stubSource();

        given(traceFeign.staysByOrder("DEMO-ORD-1", null, null))
                .willThrow(new RuntimeException("netty down"));
        given(traceFeign.byTasks(List.of("7"))).willReturn(Result.ok().put("data", listOf(
                gpsPoint("2027-01-02T09:00:00", 116.0D, 39.8D))));

        // 停留点不可用不能让整条链路挂掉（「有订单就能看」口径）
        TrackFullVO vo = (TrackFullVO) controller().traceFull(ORDER_ID).get("data");

        assertThat(vo.nodes()).hasSize(2);
        assertThat(vo.nodes().stream().anyMatch(n -> n.type().equals(TrackNodeType.GPS_POINT.name()))).isTrue();
    }

    @Test
    void full_otherMemberOrder_throws403_andSkipsDownstream() {
        given(memberIdentityResolver.requireCurrentMemberId()).willReturn(MEMBER_ID);
        OrderDTO other = new OrderDTO();
        other.setId(ORDER_ID);
        other.setMemberId("8002");
        given(orderFeign.findById(ORDER_ID)).willReturn(other);

        assertThatThrownBy(() -> controller().traceFull(ORDER_ID))
                .isInstanceOf(OrderAccessException.class)
                .satisfies(e -> assertThat(((OrderAccessException) e).getCode()).isEqualTo(403));

        // 越权必须早退：不得查运单/任务/轨迹，避免泄露他人数据存在性
        verifyNoInteractions(transportOrderFeign, transportTaskFeign, traceFeign);
    }

    @Test
    void full_orderWithoutWaybill_returnsBusinessNodesOnly() {
        given(memberIdentityResolver.requireCurrentMemberId()).willReturn(MEMBER_ID);
        given(orderFeign.findById(ORDER_ID)).willReturn(ownedOrder());
        // 下单后、调度前无运单属正常：停留点按订单号查（不依赖运单）仍会发起，GPS 因无任务不查
        given(transportOrderFeign.findByOrderId(100L)).willReturn(null);
        given(traceFeign.staysByOrder("DEMO-ORD-1", null, null))
                .willReturn(Result.ok().put("data", List.of()));

        TrackFullVO vo = (TrackFullVO) controller().traceFull(ORDER_ID).get("data");

        then(traceFeign).should().staysByOrder("DEMO-ORD-1", null, null);
        then(traceFeign).shouldHaveNoMoreInteractions();
        assertThat(vo.currentNodeIndex()).isZero();
        assertThat(vo.nodes()).allMatch(n -> n.type().equals(TrackNodeType.ORDER_CREATED.name()));
    }
}

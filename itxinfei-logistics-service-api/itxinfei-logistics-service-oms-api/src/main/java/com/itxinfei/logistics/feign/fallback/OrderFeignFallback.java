package com.itxinfei.logistics.feign.fallback;

import com.itxinfei.logistics.DTO.OrderCancelDTO;
import com.itxinfei.logistics.DTO.OrderDTO;
import com.itxinfei.logistics.DTO.OrderImportRequestDTO;
import com.itxinfei.logistics.DTO.OrderImportResultDTO;
import com.itxinfei.logistics.DTO.OrderImportSubmitResultDTO;
import com.itxinfei.logistics.DTO.OrderLocationDto;
import com.itxinfei.logistics.DTO.OrderSearchDTO;
import com.itxinfei.logistics.DTO.OrderStatusHistoryDTO;
import com.itxinfei.logistics.DTO.PickupReminderDTO;
import com.itxinfei.logistics.DTO.dashboard.OrderOverviewDTO;
import com.itxinfei.logistics.DTO.dashboard.OrderTrendDTO;
import com.itxinfei.logistics.DTO.dashboard.PendingOrderDTO;
import com.itxinfei.logistics.common.utils.PageResponse;
import com.itxinfei.logistics.common.utils.Result;
// R2④：list 返回类型已改为 OrderDTO，不再依赖 entity 包
import com.itxinfei.logistics.feign.OrderFeign;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * 订单Feign接口熔断降级
 */
@Slf4j
@Component
public class OrderFeignFallback implements OrderFeign {

    @Override
    public OrderDTO save(OrderDTO orderDTO) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: save({}), 返回null", orderDTO);
        return null;
    }

    @Override
    public OrderDTO updateById(String id, OrderDTO orderDTO) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: updateById({}), 返回null", id);
        return null;
    }

    @Override
    public Result pay(String id) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: pay({}), 返回error", id);
        return Result.error(500, "支付服务不可用");
    }

    @Override
    public Result reprice(String id, OrderDTO orderDTO, String reasonEnum) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: reprice({}), 返回error", id);
        return Result.error(500, "改价服务不可用");
    }

    @Override
    public Result cancel(String id, OrderCancelDTO cancelDTO) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: cancel({}), 返回error", id);
        return Result.error(500, "取消订单服务不可用");
    }

    @Override
    public Result markPickupArrive(String id, Map<String, String> body) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: markPickupArrive({}), 返回error", id);
        return Result.error(500, "入自提点服务不可用");
    }

    @Override
    public Result verifyPickupArrive(String id, Map<String, String> body) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: verifyPickupArrive({}), 返回error", id);
        return Result.error(500, "自取核销服务不可用");
    }

    @Override
    public Result signForDelivery(String id, Map<String, Object> body) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: signForDelivery({}), 返回error", id);
        return Result.error(500, "妥投状态写入服务不可用");
    }

    @Override
    public Result applyPartialReduction(String id, Map<String, Object> body) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: applyPartialReduction({}), 返回error", id);
        return Result.error(500, "部分签收核减服务不可用");
    }

    @Override
    public Result getCargoQuantity(String id) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: getCargoQuantity({}), 返回error", id);
        return Result.error(500, "货物总件数查询服务不可用");
    }

    @Override
    public PageResponse<OrderDTO> findByPage(OrderDTO orderDTO) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: findByPage({}), 返回空分页", orderDTO);
        PageResponse<OrderDTO> result = new PageResponse<>();
        result.setCounts(0L);
        result.setPagesize(orderDTO != null ? orderDTO.getPageSize() : 10);
        result.setPages(0L);
        result.setPage(orderDTO != null ? orderDTO.getPage() : 1);
        result.setItems(Collections.emptyList());
        return result;
    }

    @Override
    public OrderDTO findById(String id) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: findById({}), 返回null", id);
        return null;
    }

    @Override
    public PageResponse<OrderDTO> pageLikeForCustomer(OrderSearchDTO orderSearchDTO) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: pageLikeForCustomer({}), 返回空分页", orderSearchDTO);
        PageResponse<OrderDTO> result = new PageResponse<>();
        result.setCounts(0L);
        result.setPagesize(orderSearchDTO != null ? orderSearchDTO.getPageSize() : 10);
        result.setPages(0L);
        result.setPage(orderSearchDTO != null ? orderSearchDTO.getPage() : 1);
        result.setItems(Collections.emptyList());
        return result;
    }

    @Override
    public List<OrderDTO> findByIds(List<String> ids) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: findByIds({}), 返回空列表", ids);
        return Collections.emptyList();
    }

    @Override
    public List<OrderDTO> list(OrderSearchDTO orderSearchDTO) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: list({}), 返回空列表", orderSearchDTO);
        return Collections.emptyList();
    }

    @Override
    public Map getOrderMsg(OrderDTO orderAddDto) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: getOrderMsg({}), 返回空Map", orderAddDto);
        return Collections.emptyMap();
    }

    @Override
    public OrderLocationDto saveOrUpdateLoccation(OrderLocationDto orderLocationDto) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: saveOrUpdateLoccation({}), 返回null", orderLocationDto);
        return null;
    }

    @Override
    public OrderLocationDto selectByOrderId(String orderId) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: selectByOrderId({}), 返回null", orderId);
        return null;
    }

    @Override
    public int deleteOrderLocation(OrderLocationDto orderLocationDto) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: deleteOrderLocation({}), 返回0", orderLocationDto);
        return 0;
    }

    @Override
    public OrderOverviewDTO dashboardOverview() {
        log.warn("远程调用 itxinfei-logistics-oms 失败: dashboardOverview(), 返回全0总览");
        OrderOverviewDTO dto = new OrderOverviewDTO();
        dto.setTodayCount(0L);
        dto.setPendingCount(0L);
        dto.setInTransitCount(0L);
        dto.setCompletedCount(0L);
        return dto;
    }

    @Override
    public List<OrderTrendDTO> dashboardTrend(Integer days) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: dashboardTrend({}), 返回空列表", days);
        return Collections.emptyList();
    }

    @Override
    public List<PendingOrderDTO> dashboardPending(Integer limit) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: dashboardPending({}), 返回空列表", limit);
        return Collections.emptyList();
    }

    @Override
    public List<OrderImportResultDTO> importPreview(OrderImportRequestDTO request) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: importPreview(), 返回空列表");
        return Collections.emptyList();
    }

    @Override
    public OrderImportSubmitResultDTO importSubmit(OrderImportRequestDTO request) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: importSubmit(), 返回空结果");
        return new OrderImportSubmitResultDTO();
    }

    @Override
    public List<PickupReminderDTO> remindScan(Integer overdueDays, Integer limit) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: remindScan({}, {}), 返回空列表", overdueDays, limit);
        return Collections.emptyList();
    }

    @Override
    public List<OrderStatusHistoryDTO> statusHistories(String orderIds) {
        // 末端节点只是增强项：取不到历史就退回「无末端节点」，不能拖垮整条轨迹
        log.warn("远程调用 itxinfei-logistics-oms 失败: statusHistories({}), 返回空列表", orderIds);
        return Collections.emptyList();
    }
}

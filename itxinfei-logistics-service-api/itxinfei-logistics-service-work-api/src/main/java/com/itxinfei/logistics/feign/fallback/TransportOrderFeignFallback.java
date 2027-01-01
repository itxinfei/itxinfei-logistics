package com.itxinfei.logistics.feign.fallback;

import com.itxinfei.logistics.DTO.TransportOrderDTO;
import com.itxinfei.logistics.DTO.TransportOrderSearchDTO;
import com.itxinfei.logistics.DTO.TransportSplitMergeLogDTO;
import com.itxinfei.logistics.DTO.WaybillMergeDTO;
import com.itxinfei.logistics.DTO.WaybillSplitDTO;
import com.itxinfei.logistics.common.utils.PageResponse;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.TransportOrderFeign;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.List;

/**
 * 运单Feign接口熔断降级
 */
@Slf4j
@Component
public class TransportOrderFeignFallback implements TransportOrderFeign {

    @Override
    public TransportOrderDTO save(TransportOrderDTO dto) {
        log.warn("远程调用 itxinfei-logistics-work 失败: save({}), 返回null", dto);
        return null;
    }

    @Override
    public TransportOrderDTO updateById(Long id, TransportOrderDTO dto) {
        log.warn("远程调用 itxinfei-logistics-work 失败: updateById({}), 返回null", id);
        return null;
    }

    @Override
    public PageResponse<TransportOrderDTO> findByPage(Integer page, Integer pageSize, Long orderId, Integer status, Integer schedulingStatus) {
        log.warn("远程调用 itxinfei-logistics-work 失败: findByPage(page={}, pageSize={}, orderId={}, status={}, schedulingStatus={}), 返回空分页", page, pageSize, orderId, status, schedulingStatus);
        PageResponse<TransportOrderDTO> result = new PageResponse<>();
        result.setCounts(0L);
        result.setPagesize(pageSize);
        result.setPages(0L);
        result.setPage(page);
        result.setItems(Collections.emptyList());
        return result;
    }

    @Override
    public TransportOrderDTO findById(Long id) {
        log.warn("远程调用 itxinfei-logistics-work 失败: findById({}), 返回null", id);
        return null;
    }

    @Override
    public TransportOrderDTO findByOrderId(Long orderId) {
        log.warn("远程调用 itxinfei-logistics-work 失败: findByOrderId({}), 返回null", orderId);
        return null;
    }

    @Override
    public List<TransportOrderDTO> findByOrderIds(List<Long> ids) {
        log.warn("远程调用 itxinfei-logistics-work 失败: findByOrderIds({}), 返回空列表", ids);
        return Collections.emptyList();
    }

    @Override
    public List<TransportOrderDTO> list(TransportOrderSearchDTO transportOrderSearchDTO) {
        log.warn("远程调用 itxinfei-logistics-work 失败: list({}), 返回空列表", transportOrderSearchDTO);
        return Collections.emptyList();
    }

    @Override
    public List<TransportOrderDTO> listByIds(List<Long> ids) {
        log.warn("远程调用 itxinfei-logistics-work 失败: listByIds({}), 返回空列表", ids);
        return Collections.emptyList();
    }

    @Override
    public Result mergeWaybills(WaybillMergeDTO mergeDTO) {
        log.warn("远程调用 itxinfei-logistics-work 失败: mergeWaybills({})", mergeDTO);
        return Result.error("服务降级，合单失败");
    }

    @Override
    public Result splitWaybills(Long mainId) {
        log.warn("远程调用 itxinfei-logistics-work 失败: splitWaybills({})", mainId);
        return Result.error("服务降级，拆单失败");
    }

    @Override
    public Result splitOrder(Long id, WaybillSplitDTO splitDTO) {
        log.warn("远程调用 itxinfei-logistics-work 失败: splitOrder({}, {})", id, splitDTO);
        return Result.error("服务降级，拆件失败");
    }

    @Override
    public PageResponse<TransportSplitMergeLogDTO> pageSplitMergeLog(Integer page, Integer pageSize) {
        log.warn("远程调用 itxinfei-logistics-work 失败: pageSplitMergeLog(page={}, pageSize={})，返回空分页", page, pageSize);
        PageResponse<TransportSplitMergeLogDTO> result = new PageResponse<>();
        result.setCounts(0L);
        result.setPagesize(pageSize);
        result.setPages(0L);
        result.setPage(page);
        result.setItems(Collections.emptyList());
        return result;
    }
}

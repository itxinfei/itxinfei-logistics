package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.fallback.CarrierPayableFeignFallback;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 承运商应付 Feign（《79》卡 D ①）
 *
 * <p>调用方：work 在运输任务交付后触发归集；web-manager 薄转发管理端对账页请求。
 * 金额口径与幂等均由 oms 侧负责。</p>
 */
@FeignClient(value = "itxinfei-logistics-oms", fallback = CarrierPayableFeignFallback.class, path = "/carrier-payable")
@Hidden
public interface CarrierPayableFeign {

    /**
     * 生成应付（幂等：同运输任务只落一行）。
     *
     * @param tranOrderId 干线运输任务 id
     * @param carrierId   承运商 id
     * @param truckId     承运车辆 id，可空
     */
    @PostMapping("/generate")
    Result generate(@RequestParam("tranOrderId") Long tranOrderId,
                    @RequestParam("carrierId") Long carrierId,
                    @RequestParam(value = "truckId", required = false) Long truckId);

    /** 应付分页 */
    @GetMapping("/page")
    Result page(@RequestParam(value = "page", required = false) Integer page,
                @RequestParam(value = "pageSize", required = false) Integer pageSize,
                @RequestParam(value = "payableNo", required = false) String payableNo,
                @RequestParam(value = "carrierId", required = false) Long carrierId,
                @RequestParam(value = "status", required = false) Integer status);

    /** 确认应付（0→1） */
    @PostMapping("/{id}/confirm")
    Result confirm(@PathVariable("id") Long id,
                   @RequestParam(value = "remark", required = false) String remark);

    /** 核销应付（1→2） */
    @PostMapping("/{id}/write-off")
    Result writeOff(@PathVariable("id") Long id);

    /** 承运商月结对账单（按承运商+自然月 yyyy-MM 实时汇总） */
    @GetMapping("/monthly-summary")
    Result monthlySummary(@RequestParam("carrierId") Long carrierId,
                          @RequestParam(value = "month", required = false) String month);

    /**
     * 按月取应付明细（卡 F 承运商绩效取数用）。
     *
     * @param month 月份 yyyy-MM，空则取当前月
     */
    @GetMapping("/month-detail")
    Result monthDetail(@RequestParam(value = "month", required = false) String month);

    /** 承运商月结对账单导出（白名单列 + 导出留痕） */
    @GetMapping("/monthly-export")
    Result monthlyExport(@RequestParam("carrierId") Long carrierId,
                         @RequestParam(value = "month", required = false) String month);
}

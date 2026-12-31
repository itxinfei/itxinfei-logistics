package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.fallback.CarrierPayableBillFeignFallback;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 承运商对账单 Feign（FEAT-015）
 *
 * <p>调用方：web-manager 薄转发管理端对账页请求；金额归集与幂等由 oms 侧负责。</p>
 */
@FeignClient(value = "itxinfei-logistics-oms", fallback = CarrierPayableBillFeignFallback.class, path = "/carrier-payable-bill")
@Hidden
public interface CarrierPayableBillFeign {

    /** 生成对账单（按承运商+账期归集已确认应付，幂等） */
    @PostMapping("/generate")
    Result generate(@RequestParam("carrierId") Long carrierId,
                    @RequestParam(value = "month", required = false) String month);

    /** 按账期批量出账（自动化月结：服务端扫描全部承运商，逐个复用 generate） */
    @PostMapping("/generate-by-period")
    Result generateByPeriod(@RequestParam("periodStart") String periodStart,
                            @RequestParam("periodEnd") String periodEnd);

    /** 对账单分页 */
    @GetMapping("/page")
    Result page(@RequestParam(value = "page", required = false) Integer page,
                @RequestParam(value = "pageSize", required = false) Integer pageSize,
                @RequestParam(value = "billNo", required = false) String billNo,
                @RequestParam(value = "carrierId", required = false) Long carrierId,
                @RequestParam(value = "status", required = false) Integer status);

    /** 对账单详情（含归集应付行与差异行） */
    @GetMapping("/{id}/detail")
    Result detail(@PathVariable("id") Long id);

    /** 确认对账单（0→1） */
    @PostMapping("/{id}/confirm")
    Result confirm(@PathVariable("id") Long id,
                   @RequestParam(value = "remark", required = false) String remark);

    /** 追加差异行并重算总额（仅待确认态） */
    @PostMapping("/{id}/diff")
    Result addDiff(@PathVariable("id") Long id,
                   @RequestParam(value = "payableId", required = false) Long payableId,
                   @RequestParam("amount") String amount,
                   @RequestParam(value = "reason", required = false) String reason,
                   @RequestParam(value = "remark", required = false) String remark);

    /** 删除差异行并重算总额（仅待确认态） */
    @PostMapping("/diff/remove")
    Result removeDiff(@RequestParam("diffId") Long diffId);

    /**
     * 月结锁定（《139》D-71② A 钱路闭环）：已确认对账单置为「已关账」，
     * 差异行增删与付款申请一律拒绝。与 BFF 权限码 finance:payable-bill:lock 对应。
     */
    @PostMapping("/{id}/lock")
    Result lock(@PathVariable("id") Long id);

    /** 反锁（解除月结锁定，原因必填，落操作人/时间留痕） */
    @PostMapping("/{id}/unlock")
    Result unlock(@PathVariable("id") Long id,
                  @RequestParam(value = "reason", required = false) String reason);
}

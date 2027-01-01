/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/logistics
 * 描述：EMS 快递对账 Feign 契约（对接 itxinfei-logistics-oms /ems/reconcile）
 */
package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.fallback.EmsReconcileFeignFallback;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.Map;

/**
 * EMS 快递对账 Feign（EMS-04），对接 itxinfei-logistics-oms /ems/reconcile。
 *
 * <p>导入入参用 Map 直通：账单行结构与 oms 内部 DTO 同构，聚合层不复制一套 DTO，
 * 避免 service-api 与 oms 服务双份字段定义各自漂移。</p>
 */
@FeignClient(value = "itxinfei-logistics-oms", fallback = EmsReconcileFeignFallback.class, path = "/ems/reconcile")
@Hidden
public interface EmsReconcileFeign {

    /** 导入账单并完成一次匹配 */
    @PostMapping("/import")
    Result importBill(@RequestBody Map<String, Object> dto,
                      @RequestParam(value = "operator", required = false) Long operator);

    /** 对账单分页 */
    @GetMapping("/bill/page")
    Result billPage(@RequestParam(value = "page", defaultValue = "1") Integer page,
                    @RequestParam(value = "pageSize", defaultValue = "10") Integer pageSize,
                    @RequestParam(value = "providerCode", required = false) String providerCode,
                    @RequestParam(value = "billMonth", required = false) String billMonth,
                    @RequestParam(value = "status", required = false) Integer status);

    /** 对账单详情 */
    @GetMapping("/bill/{billId}")
    Result billDetail(@PathVariable("billId") Long billId);

    /** 重新匹配 */
    @PostMapping("/bill/{billId}/reconcile")
    Result reReconcile(@PathVariable("billId") Long billId,
                       @RequestParam(value = "operator", required = false) Long operator);

    /** 处理单条差异 */
    @PostMapping("/item/{itemId}/handle")
    Result handleItem(@PathVariable("itemId") Long itemId,
                      @RequestParam("handleStatus") Integer handleStatus,
                      @RequestParam(value = "remark", required = false) String remark,
                      @RequestParam(value = "operator", required = false) Long operator);

    /** 确认对账单 */
    @PostMapping("/bill/{billId}/confirm")
    Result confirm(@PathVariable("billId") Long billId,
                   @RequestParam(value = "operator", required = false) Long operator);

    /** 结算对账单 */
    @PostMapping("/bill/{billId}/settle")
    Result settle(@PathVariable("billId") Long billId,
                  @RequestParam(value = "operator", required = false) Long operator);

    /** 作废对账单 */
    @PostMapping("/bill/{billId}/void")
    Result voidBill(@PathVariable("billId") Long billId,
                    @RequestParam("reason") String reason,
                    @RequestParam(value = "operator", required = false) Long operator);
}

package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.fallback.FreightBillFeignFallback;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 运费账单（对账）内部 Feign（P0-6b），对接 itxinfei-logistics-oms /freight-bill。
 *
 * <p>账期参数走 String（避免 LocalDate 跨 Feign 序列化歧义），由 itxinfei-logistics-oms 侧 Spring 绑定为 LocalDate。</p>
 */
@FeignClient(value = "itxinfei-logistics-oms", fallback = FreightBillFeignFallback.class, path = "/freight-bill")
@Hidden
public interface FreightBillFeign {

    @PostMapping("/generate")
    Result generate(@RequestParam("customerId") String customerId,
                    @RequestParam("periodStart") String periodStart,
                    @RequestParam("periodEnd") String periodEnd,
                    @RequestParam(value = "counterparty", required = false) String counterparty);

    /** 按账期批量出账（自动化月结：服务端扫描全部客户，逐个复用 generate） */
    @PostMapping("/generate-by-period")
    Result generateByPeriod(@RequestParam("periodStart") String periodStart,
                            @RequestParam("periodEnd") String periodEnd);

    @GetMapping("/page")
    Result page(@RequestParam(value = "page", required = false) Integer page,
                @RequestParam(value = "pageSize", required = false) Integer pageSize,
                @RequestParam(value = "billNo", required = false) String billNo,
                @RequestParam(value = "customerId", required = false) String customerId,
                @RequestParam(value = "status", required = false) Integer status,
                @RequestParam(value = "billType", required = false) String billType,
                @RequestParam(value = "counterparty", required = false) String counterparty);

    @GetMapping("/{id}")
    Result reconcile(@PathVariable("id") Long id);

    @PostMapping("/{id}/confirm")
    Result confirm(@PathVariable("id") Long id);

    @PostMapping("/{id}/write-off")
    Result writeOff(@PathVariable("id") Long id);

    /** 作废（→3已作废，原因必填，其下结算单被释放回待对账） */
    @PostMapping("/{id}/void")
    Result voidBill(@PathVariable("id") Long id,
                    @RequestParam("reason") String reason);

    /** 转争议（→4争议中，原因必填） */
    @PostMapping("/{id}/dispute")
    Result dispute(@PathVariable("id") Long id,
                   @RequestParam("reason") String reason);

    /** 解除争议（4→1） */
    @PostMapping("/{id}/resolve-dispute")
    Result resolveDispute(@PathVariable("id") Long id);

    /** 账期毛利口径对账（应收−应付−赔付；应付/赔付为账期全租户口径） */
    @GetMapping("/{id}/diff")
    Result diff(@PathVariable("id") Long id);

    /** 标记差异原因（枚举白名单） */
    @PostMapping("/{id}/diff-reason")
    Result markDiffReason(@PathVariable("id") Long id,
                          @RequestParam("reason") String reason,
                          @RequestParam(value = "note", required = false) String note);

    /**
     * RPT-04 账期回款：按客户统计应收账龄四桶 + 回款率（《79》卡 E ②）。
     *
     * @param endDate 统计基准日 yyyy-MM-dd，可空（空取今天）
     */
    @GetMapping("/receivable-aging")
    Result receivableAging(@RequestParam(value = "endDate", required = false) String endDate);

    /**
     * RPT-05 坏账账龄：超 90 天未核销的坏账风险（《79》卡 E ③）。
     *
     * @param endDate 统计基准日 yyyy-MM-dd，可空（空取今天）
     */
    @GetMapping("/bad-debt")
    Result badDebt(@RequestParam(value = "endDate", required = false) String endDate);

    /**
     * 月结锁定（《139》D-71② A 钱路闭环）：已确认账单置为「已关账」，写动作全冻。
     * reason 参数不存在；与 BFF 权限码 finance:freight-bill:lock 对应。
     */
    @PostMapping("/{id}/lock")
    Result lock(@PathVariable("id") Long id);

    /** 反锁（解除月结锁定，原因必填，落操作人/时间留痕） */
    @PostMapping("/{id}/unlock")
    Result unlock(@PathVariable("id") Long id,
                  @RequestParam(value = "reason", required = false) String reason);
}

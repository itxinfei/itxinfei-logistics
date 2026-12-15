package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.DTO.ExceptionClaimCompensateDTO;
import com.itxinfei.logistics.DTO.ExceptionClaimConfirmDTO;
import com.itxinfei.logistics.DTO.ExceptionClaimRegisterDTO;
import com.itxinfei.logistics.feign.fallback.ExceptionClaimFeignFallback;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 异常理赔（EXC-01）内部 Feign，对接 itxinfei-logistics-oms /exception-claim。
 */
@FeignClient(value = "itxinfei-logistics-oms", fallback = ExceptionClaimFeignFallback.class, path = "/exception-claim")
@Hidden
public interface ExceptionClaimFeign {

    @PostMapping("")
    Result register(@RequestBody ExceptionClaimRegisterDTO dto);

    @GetMapping("/page")
    Result page(@RequestParam(value = "page", required = false) Integer page,
                @RequestParam(value = "pageSize", required = false) Integer pageSize,
                @RequestParam(value = "orderId", required = false) Long orderId,
                @RequestParam(value = "status", required = false) Integer status,
                @RequestParam(value = "responsibleParty", required = false) String responsibleParty,
                @RequestParam(value = "exceptionType", required = false) String exceptionType,
                @RequestParam(value = "overdue", required = false) Boolean overdue);

    @GetMapping("/export")
    Result export(@RequestParam(value = "orderId", required = false) Long orderId,
                  @RequestParam(value = "status", required = false) Integer status,
                  @RequestParam(value = "responsibleParty", required = false) String responsibleParty,
                  @RequestParam(value = "exceptionType", required = false) String exceptionType,
                  @RequestParam(value = "overdue", required = false) Boolean overdue);

    /**
     * 按登记月份取已定责理赔明细（卡 F 司机/承运商绩效归因）。
     *
     * <p>只含 status ∈ {已定责, 已赔付}，未定责的不可能归因到具体责任方。</p>
     *
     * @param month      统计月份 yyyy-MM
     * @param partyNames 责任方枚举名过滤（DRIVER / CARRIER 等），可空
     */
    @GetMapping("/month-detail")
    Result monthDetail(@RequestParam("month") String month,
                       @RequestParam(value = "partyNames", required = false) java.util.List<String> partyNames);

    @PutMapping("/{id}/responsibility")
    Result confirmResponsibility(@PathVariable("id") Long id,
                                 @RequestBody ExceptionClaimConfirmDTO dto);

    @PutMapping("/{id}/compensate")
    Result compensate(@PathVariable("id") Long id,
                      @RequestBody ExceptionClaimCompensateDTO dto);

    @PutMapping("/{id}/cancel")
    Result cancel(@PathVariable("id") Long id);
}

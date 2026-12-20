package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.DTO.HandoverConfirmDTO;
import com.itxinfei.logistics.DTO.ReceiptQueryDTO;
import com.itxinfei.logistics.DTO.ReceiptUploadDTO;
import com.itxinfei.logistics.DTO.StationCheckinDTO;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.fallback.StationFeignFallback;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 场站作业内部 Feign（FEAT-027/028），对接 itxinfei-logistics-work /station。
 *
 * <p>管理端 BFF（web-manager）薄转发用；一律透传 WORK 的 {@link Result}，不做失败兜底。</p>
 */
@FeignClient(value = "itxinfei-logistics-work", fallback = StationFeignFallback.class, path = "/station")
@Hidden
public interface StationFeign {

    @PostMapping("/checkin")
    Result checkin(@RequestBody StationCheckinDTO dto);

    @GetMapping("/checkin/{planId}")
    Result findCheckin(@PathVariable("planId") Long planId);

    @PostMapping("/handover-order")
    Result createHandover(@RequestParam("planId") Long planId);

    @PostMapping("/handover-order/confirm")
    Result confirmHandover(@RequestBody HandoverConfirmDTO dto);

    @GetMapping("/handover-order/{planId}")
    Result findHandover(@PathVariable("planId") Long planId);

    @GetMapping("/handover-order/confirmed")
    Result handoverConfirmed(@RequestParam("planId") Long planId);

    @PostMapping("/receipt/upload")
    Result uploadReceipt(@RequestBody ReceiptUploadDTO dto);

    @PostMapping("/receipt/{id}/archive")
    Result archiveReceipt(@PathVariable("id") Long id,
                          @RequestParam(value = "operatorId", required = false) Long operatorId);

    @PostMapping("/receipt/{id}/verify")
    Result verifyReceipt(@PathVariable("id") Long id,
                         @RequestParam(value = "operatorId", required = false) Long operatorId);

    @PostMapping("/receipt/page")
    Result pageReceipt(@RequestBody(required = false) ReceiptQueryDTO query,
                       @RequestParam(value = "page", required = false) Integer page,
                       @RequestParam(value = "pageSize", required = false) Integer pageSize);

    @GetMapping("/receipt/task/{taskTransportId}")
    Result listReceiptByTask(@PathVariable("taskTransportId") Long taskTransportId);
}

package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.DTO.ReceiptUploadDTO;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.fallback.ReceiptFeignFallback;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 场站回单内部 Feign（FEAT-028），对接 itxinfei-logistics-work /station/receipt。
 *
 * <p>web-courier 签收链在发布交付事件前调用，判定该运输任务回单是否齐备（state&gt;=已传）。
 * fail-open：调用失败由调用方视为齐备并告警，不阻塞妥投。</p>
 */
@FeignClient(value = "itxinfei-logistics-work", fallback = ReceiptFeignFallback.class, path = "/station/receipt")
@Hidden
public interface ReceiptFeign {

    /** 运输任务回单是否齐备；data=true/false */
    @GetMapping("/status")
    Result status(@RequestParam("taskId") Long taskId);

    /**
     * 回单上传/补传。
     *
     * <p>除管理端补传（source=3）外，也供移动端写入凭证：快递员 POD 照片 source=1、
     * 司机交付凭证 source=2。同一运输任务重复上传覆盖最新一条。</p>
     */
    @PostMapping("/upload")
    Result upload(@RequestBody ReceiptUploadDTO dto);
}

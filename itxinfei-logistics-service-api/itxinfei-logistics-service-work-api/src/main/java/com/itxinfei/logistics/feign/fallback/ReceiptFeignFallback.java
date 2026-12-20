package com.itxinfei.logistics.feign.fallback;

import com.itxinfei.logistics.DTO.ReceiptUploadDTO;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.ReceiptFeign;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 场站回单 Feign 熔断降级（FEAT-028）
 *
 * <p>返回失败而非 false：调用方按 fail-open 视为齐备并告警，绝不因降级误阻断妥投。</p>
 */
@Slf4j
@Component
public class ReceiptFeignFallback implements ReceiptFeign {

    @Override
    public Result status(Long taskId) {
        log.warn("远程调用 itxinfei-logistics-work 失败: receiptStatus(taskId={})", taskId);
        return Result.error("服务降级，回单状态查询失败");
    }

    @Override
    public Result upload(ReceiptUploadDTO dto) {
        log.warn("远程调用 itxinfei-logistics-work 失败: receiptUpload(taskId={})",
                dto == null ? null : dto.getTaskTransportId());
        return Result.error("服务降级，回单上传失败");
    }
}

package com.itxinfei.logistics.task.waybill;

import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.config.WaybillProperties;
import com.itxinfei.logistics.entity.waybill.WaybillRecord;
import com.itxinfei.logistics.mapper.waybill.WaybillRecordMapper;
import com.itxinfei.logistics.support.waybill.WaybillPdfPublisher;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 面单 PDF 补偿任务（A-5 验收第 4 条：异步 + 重试 + 兜底，MinIO 故障恢复后自动补齐）。
 *
 * <p>扫描 {@code pdf_url} 为空的记录补生成；逐条按记录自身 tenant_id 重建租户上下文。
 * 本任务只在进程内跑，多实例部署时各自扫全表会有重复劳动/竞争——靠 MinIO putObject 幂等
 * （同 objectKey 覆盖）兜住正确性，最坏是重复渲染。</p>
 */
@Slf4j
@Component
public class WaybillPdfCompensateTask {

    private final WaybillRecordMapper recordMapper;
    private final WaybillPdfPublisher publisher;
    private final WaybillProperties properties;

    public WaybillPdfCompensateTask(WaybillRecordMapper recordMapper,
                                    WaybillPdfPublisher publisher,
                                    WaybillProperties properties) {
        this.recordMapper = recordMapper;
        this.publisher = publisher;
        this.properties = properties;
    }

    @Scheduled(fixedDelayString = "${xinfei.waybill.compensate-interval-ms:300000}")
    public void compensateMissingPdf() {
        LocalDateTime since = LocalDateTime.now().minusHours(Math.max(1, properties.getCompensateLookbackHours()));
        List<WaybillRecord> pending = recordMapper.selectPendingPdf(since, Math.max(1, properties.getCompensateBatchSize()));
        if (pending.isEmpty()) {
            return;
        }
        log.info("[面单] 补偿任务发现 {} 条缺 PDF 记录，开始补生成", pending.size());
        int ok = 0;
        for (WaybillRecord record : pending) {
            TenantContextHolder.setTenantId(record.getTenantId());
            try {
                if (publisher.renderAndUpload(record.getId())) {
                    ok++;
                }
            } catch (Exception e) {
                log.error("[面单] 补偿生成失败: recordId={}, tenantId={}, reason={}",
                        record.getId(), record.getTenantId(), e.getMessage());
            } finally {
                TenantContextHolder.clear();
            }
        }
        log.info("[面单] 补偿任务完成: 成功 {}/{}", ok, pending.size());
    }
}

package com.itxinfei.logistics.support.waybill;

import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.config.WaybillConfig;
import com.itxinfei.logistics.config.WaybillProperties;
import com.itxinfei.logistics.entity.waybill.WaybillRecord;
import com.itxinfei.logistics.mapper.waybill.WaybillRecordMapper;
import io.minio.GetObjectArgs;
import io.minio.PutObjectArgs;
import io.minio.MinioClient;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

/**
 * 面单 PDF 生成与上传（A-5 /《104》§4.4：异步队列，不阻塞签收）。
 *
 * <p>实现口径：渲染放 {@code @Async} 线程池（{@code xinfei.waybill.pdf-async=true}），
 * 失败按 {@code renderRetry} 重试；仍失败则留 {@code pdf_url} 为空，由
 * {@code WaybillPdfCompensateTask} 定时补生成——MinIO 挂了不影响签收成功（验收第 4 条）。</p>
 *
 * <p><b>租户</b>：异步线程没有请求上下文，必须显式携带 tenantId 并在任务内设置/清理
 * {@link TenantContextHolder}，否则租户插件拼 tenant_id=0 查不到记录。</p>
 */
@Slf4j
@Component
public class WaybillPdfPublisher {

    private static final DateTimeFormatter YYYYMM = DateTimeFormatter.ofPattern("yyyyMM");

    private final WaybillRecordMapper recordMapper;
    private final WaybillPdfRenderer pdfRenderer;
    private final WaybillProperties properties;
    private final MinioClient minioClient;

    public WaybillPdfPublisher(WaybillRecordMapper recordMapper,
                               WaybillPdfRenderer pdfRenderer,
                               WaybillProperties properties,
                               MinioClient minioClient) {
        this.recordMapper = recordMapper;
        this.pdfRenderer = pdfRenderer;
        this.properties = properties;
        this.minioClient = minioClient;
    }

    /**
     * 异步入队（fire-and-forget）。调用方无需等待；异常只在异步线程内消化。
     *
     * @param recordId 面单记录ID
     * @param tenantId 记录所属租户（异步线程内重建租户上下文用）
     */
    @Async(WaybillConfig.PDF_EXECUTOR)
    public void publishAsync(Long recordId, Long tenantId) {
        if (recordId == null) {
            return;
        }
        TenantContextHolder.setTenantId(tenantId);
        try {
            boolean ok = renderAndUploadWithRetry(recordId, "async");
            if (!ok) {
                log.error("[面单] 异步生成 PDF 最终失败，留待补偿任务处理: recordId={}, tenantId={}", recordId, tenantId);
            }
        } catch (Exception e) {
            log.error("[面单] 异步生成 PDF 异常，留待补偿任务处理: recordId={}, tenantId={}", recordId, tenantId, e);
        } finally {
            TenantContextHolder.clear();
        }
    }

    /**
     * 同步生成（打印链路兜底 / 联调开关关闭时）。
     *
     * @return 是否成功
     */
    public boolean renderAndUpload(Long recordId) {
        return renderAndUploadWithRetry(recordId, "sync");
    }

    private boolean renderAndUploadWithRetry(Long recordId, String scene) {
        int max = Math.max(1, properties.getRenderRetry());
        for (int attempt = 1; attempt <= max; attempt++) {
            try {
                renderAndUploadOnce(recordId);
                return true;
            } catch (Exception e) {
                log.warn("[面单] PDF 生成失败({}, 第{}/{}次): recordId={}, reason={}",
                        scene, attempt, max, recordId, e.getMessage());
                if (attempt < max) {
                    try {
                        Thread.sleep(200L * attempt);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        return false;
                    }
                }
            }
        }
        return false;
    }

    /**
     * 一次渲染 + 上传 + 回写 pdf_url。
     */
    private void renderAndUploadOnce(Long recordId) throws Exception {
        WaybillRecord record = recordMapper.selectById(recordId);
        if (record == null) {
            log.warn("[面单] 记录不存在，跳过 PDF 生成: recordId={}", recordId);
            return;
        }
        if (record.getHtmlContent() == null || record.getHtmlContent().isEmpty()) {
            log.warn("[面单] HTML 为空，无法出 PDF（数据异常，需人工核查）: recordId={}", recordId);
            return;
        }
        byte[] pdf = pdfRenderer.render(record.getHtmlContent());
        String objectKey = buildObjectKey(record);
        WaybillProperties.Minio m = properties.getMinio();
        try (ByteArrayInputStream in = new ByteArrayInputStream(pdf)) {
            minioClient.putObject(PutObjectArgs.builder()
                    .bucket(m.getBucket())
                    .object(objectKey)
                    .stream(in, pdf.length, -1)
                    .contentType("application/pdf")
                    .build());
        }
        String url = buildPublicUrl(objectKey);
        WaybillRecord update = new WaybillRecord();
        update.setId(recordId);
        update.setPdfUrl(url);
        recordMapper.updateById(update);
        log.info("[面单] PDF 已生成并上传: recordId={}, orderNo={}, key={}, size={}",
                recordId, record.getOrderNo(), objectKey, pdf.length);
    }

    /**
     * 读取 PDF 字节：pdf_url 为空时先补生成（打印链路不能因历史失败而卡住）。
     */
    public byte[] loadPdf(Long recordId) {
        WaybillRecord record = recordMapper.selectById(recordId);
        if (record == null) {
            throw new IllegalArgumentException("面单记录不存在");
        }
        String url = record.getPdfUrl();
        if (url == null || url.isEmpty()) {
            log.info("[面单] pdf_url 为空，下载前补生成: recordId={}", recordId);
            renderAndUpload(recordId);
            record = recordMapper.selectById(recordId);
            url = record.getPdfUrl();
        }
        if (url == null || url.isEmpty()) {
            throw new IllegalStateException("面单 PDF 生成失败，暂无可下载文件");
        }
        String objectKey = parseObjectKey(url);
        try {
            return minioClient.getObject(GetObjectArgs.builder()
                    .bucket(properties.getMinio().getBucket())
                    .object(objectKey)
                    .build()).readAllBytes();
        } catch (Exception e) {
            log.error("[面单] PDF 下载失败: recordId={}, key={}, reason={}", recordId, objectKey, e.getMessage());
            throw new IllegalStateException("面单 PDF 下载失败: " + e.getMessage(), e);
        }
    }

    /** 对象 key：waybill/{yyyyMM}/{orderNo}-{recordId}.pdf（同单重打覆盖风险由 recordId 兜住唯一性） */
    private String buildObjectKey(WaybillRecord record) {
        String month = LocalDate.now().format(YYYYMM);
        String orderNo = record.getOrderNo() == null ? "unknown" : record.getOrderNo().replaceAll("[^A-Za-z0-9_-]", "_");
        return "waybill/" + month + "/" + orderNo + "-" + record.getId() + ".pdf";
    }

    private String buildPublicUrl(String objectKey) {
        String base = properties.getMinio().getPublicBaseUrl();
        if (base == null || base.isBlank()) {
            return objectKey;
        }
        return base.endsWith("/") ? base + objectKey : base + "/" + objectKey;
    }

    /** 从完整 URL 反解 objectKey（兼容 public-base-url 与网关 /view/ 形态） */
    private String parseObjectKey(String fullUrl) {
        String base = properties.getMinio().getPublicBaseUrl();
        if (base != null && !base.isBlank() && fullUrl.startsWith(base + "/")) {
            return fullUrl.substring(base.length() + 1);
        }
        for (String prefix : new String[]{"/view/", "/attachment/view/"}) {
            int idx = fullUrl.indexOf(prefix);
            if (idx >= 0) {
                return fullUrl.substring(idx + prefix.length());
            }
        }
        return fullUrl;
    }
}

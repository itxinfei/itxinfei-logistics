package com.itxinfei.logistics.file.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.itxinfei.logistics.file.entity.Attachment;
import com.itxinfei.logistics.file.mapper.AttachmentMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.InputStream;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 附件业务服务。
 *
 * <p>组合 {@link MinioAttachmentService}（对象存储）与 {@link AttachmentMapper}（元数据表），
 * 对外提供完整的「上传 → 记录 → 查看 → 删除」闭环。</p>
 */
@Service
public class AttachmentService {

    private static final Logger log = LoggerFactory.getLogger(AttachmentService.class);

    private final MinioAttachmentService minioService;
    private final AttachmentMapper attachmentMapper;

    @Autowired
    private PlatformTransactionManager transactionManager;

    public AttachmentService(MinioAttachmentService minioService, AttachmentMapper attachmentMapper) {
        this.minioService = minioService;
        this.attachmentMapper = attachmentMapper;
    }

    /** 短事务模板：只包 DB 写，远程（MinIO）调用一律在事务外，避免慢调用长时间占用连接 */
    private TransactionTemplate txTemplate() {
        return new TransactionTemplate(transactionManager);
    }

    /**
     * 上传附件（MinIO 上传在事务外，DB 元数据用短事务写入）。
     *
     * <p>原实现把 MinIO putObject 包在 {@code @Transactional} 里：对象存储一次抖动/慢响应
     * 就会长时间占着数据库连接（Druid max-active 有限），高并发上传时可能拖垮整个文件服务。
     * 现改为「先传对象、再开短事务写库」；写库失败则补偿删除刚上传的对象，避免孤儿对象。</p>
     *
     * @param originalName  原始文件名
     * @param is            输入流（调用方负责关闭）
     * @param sizeBytes     文件大小（字节）
     * @param contentType   MIME 类型
     * @param bizType       业务类型，例如 pod
     * @param bizId         业务关联 ID（订单号/作业号等）
     * @param uploadBy      上传人 ID（可空）
     * @return 上传成功后的公网访问 URL
     */
    public String upload(String originalName, InputStream is, long sizeBytes, String contentType,
                         String bizType, String bizId, Long uploadBy) {
        // 生成 objectKey：bizType/yyyyMM/uuid.ext（与原本地磁盘路径一致，便于迁移）
        String ext = extractExtension(originalName);
        String month = LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMM"));
        String uuid = java.util.UUID.randomUUID().toString().replace("-", "");
        String objectKey = bizType + "/" + month + "/" + uuid + (ext != null ? "." + ext : "");
        String uploadUrl = minioService.buildPublicUrl(objectKey);

        // 远程调用放在事务外：MinIO 失败直接抛出，此时还没有任何 DB 记录
        minioService.upload(objectKey, is, sizeBytes, contentType);

        Attachment att = new Attachment();
        att.setObjectKey(objectKey);
        att.setBucket(resolveBucket(uploadUrl));
        att.setOriginalName(originalName);
        att.setContentType(contentType);
        att.setSizeBytes(sizeBytes);
        att.setBizType(bizType);
        att.setBizId(bizId);
        att.setUploadUrl(uploadUrl);
        att.setUploadBy(uploadBy);
        att.setUploadTime(LocalDateTime.now());
        try {
            txTemplate().executeWithoutResult(status -> attachmentMapper.insert(att));
        } catch (RuntimeException e) {
            // 写库失败：补偿删除已上传对象，避免留下没有元数据引用的孤儿对象（补偿本身失败只告警）
            compensateDelete(objectKey);
            throw e;
        }

        log.info("[Attachment] 上传完成: id={}, objectKey={}, bizType={}, bizId={}", att.getId(), objectKey, bizType, bizId);
        return att.getUploadUrl();
    }

    /** 从公网 URL 解析 bucket（publicBaseUrl 形如 http://host:port/bucket）；解析不出时回落默认桶名 */
    private String resolveBucket(String publicUrl) {
        if (publicUrl == null) {
            return "xinfei-attachments";
        }
        String[] parts = publicUrl.split("/");
        return parts.length > 3 ? parts[3] : "xinfei-attachments";
    }

    /** 补偿删除对象：失败只告警，不掩盖原始异常 */
    private void compensateDelete(String objectKey) {
        try {
            minioService.delete(objectKey);
            log.warn("[Attachment] 写库失败已补偿删除对象: objectKey={}", objectKey);
        } catch (RuntimeException ex) {
            log.error("[Attachment] 写库失败且补偿删除未成功，对象可能成为孤儿，请人工清理: objectKey={}", objectKey, ex);
        }
    }

    /**
     * 根据主键查询附件。
     */
    public Attachment getById(Long id) {
        return attachmentMapper.selectById(id);
    }

    /**
     * 获取附件对象流（供 Controller 流式返回）。
     *
     * @param id 附件主键
     * @return 对象输入流；调用方负责关闭
     * @throws IllegalArgumentException 记录不存在
     */
    public InputStream getObjectById(Long id) {
        Attachment att = getById(id);
        if (att == null) {
            throw new IllegalArgumentException("附件记录不存在: id=" + id);
        }
        return minioService.getObject(att.getObjectKey());
    }

    /**
     * 删除附件（先短事务删 DB 记录，再 best-effort 删 MinIO 对象）。
     *
     * <p>原实现把 MinIO removeObject 包在 {@code @Transactional} 里，MinIO 抖动会同时卡住
     * 数据库连接并让本次删除失败。现顺序调整为「先删库、后删对象」：元数据是访问对象的唯一入口，
     * 先删库可保证用户侧立即不可见；对象删除失败只产生可清理的孤儿对象（仅占存储），
     * 不会再让用户看到「记录还在但下载必然失败」的坏链。</p>
     *
     * @param id 附件主键
     * @throws IllegalArgumentException 记录不存在
     */
    public void delete(Long id) {
        Attachment att = getById(id);
        if (att == null) {
            throw new IllegalArgumentException("附件记录不存在: id=" + id);
        }
        txTemplate().executeWithoutResult(status -> attachmentMapper.deleteById(id));
        try {
            minioService.delete(att.getObjectKey());
        } catch (RuntimeException e) {
            // 记录已删，对象残留仅占存储；告警留痕，需人工到对象存储按 objectKey 清理
            log.error("[Attachment] 记录已删除但对象删除失败，可能残留孤儿对象，请人工清理: id={}, objectKey={}", id, att.getObjectKey(), e);
        }
        log.info("[Attachment] 删除完成: id={}, objectKey={}", id, att.getObjectKey());
    }

    /**
     * 根据 uploadUrl 反查 attachment 记录。
     *
     * <p>表上唯一键是 {@code uk_bucket_object(bucket, object_key)}：同桶内 object_key 唯一，
     * 但跨桶允许同名 key。本方法只按 object_key 等值查（URL 里不含 bucket），故不能用
     * {@code selectOne}——真出现跨桶同名 key 会抛 TooManyResultsException 让按 URL 删除接口 500。
     * 改为列表取首条并对多条情况告警（R-file-002，2026-12-25 dev 库 SHOW CREATE TABLE 实证）。</p>
     *
     * @param uploadUrl 业务侧存的完整访问 URL
     * @return attachment 记录；找不到返回 null
     */
    public Attachment getByUploadUrl(String uploadUrl) {
        String objectKey = minioService.parseObjectKey(uploadUrl);
        if (objectKey == null) {
            log.warn("[Attachment] 无法从 URL 解析 objectKey: {}", uploadUrl);
            return null;
        }
        LambdaQueryWrapper<Attachment> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Attachment::getObjectKey, objectKey);
        List<Attachment> list = attachmentMapper.selectList(wrapper);
        if (list.isEmpty()) {
            return null;
        }
        if (list.size() > 1) {
            log.warn("[Attachment] uploadUrl 反查命中多条（跨桶同名 key），取首条: objectKey={}, size={}",
                    objectKey, list.size());
        }
        return list.get(0);
    }

    /**
     * 从文件名提取扩展名（小写，不含点）。
     */
    private static String extractExtension(String filename) {
        if (filename == null) {
            return null;
        }
        int dot = filename.lastIndexOf('.');
        if (dot < 0 || dot == filename.length() - 1) {
            return null;
        }
        String ext = filename.substring(dot + 1).toLowerCase();
        return ext.matches("[a-z0-9]{1,8}") ? ext : null;
    }
}

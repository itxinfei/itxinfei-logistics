package com.itxinfei.logistics.file.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.itxinfei.logistics.file.entity.Attachment;
import com.itxinfei.logistics.file.mapper.AttachmentMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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

    public AttachmentService(MinioAttachmentService minioService, AttachmentMapper attachmentMapper) {
        this.minioService = minioService;
        this.attachmentMapper = attachmentMapper;
    }

    /**
     * 上传附件（MinIO + 元数据表原子操作）。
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
    @Transactional(rollbackFor = Exception.class)
    public String upload(String originalName, InputStream is, long sizeBytes, String contentType,
                         String bizType, String bizId, Long uploadBy) {
        // 生成 objectKey：bizType/yyyyMM/uuid.ext（与原本地磁盘路径一致，便于迁移）
        String ext = extractExtension(originalName);
        String month = LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMM"));
        String uuid = java.util.UUID.randomUUID().toString().replace("-", "");
        String objectKey = bizType + "/" + month + "/" + uuid + (ext != null ? "." + ext : "");

        // 上传 MinIO
        minioService.upload(objectKey, is, sizeBytes, contentType);

        // 写 attachment 记录
        Attachment att = new Attachment();
        att.setObjectKey(objectKey);
        att.setBucket(minioService.buildPublicUrl(objectKey).contains("/")
                ? minioService.buildPublicUrl(objectKey).split("/")[3]  // 从 publicBaseUrl 解析 bucket
                : "xinfei-attachments");
        att.setOriginalName(originalName);
        att.setContentType(contentType);
        att.setSizeBytes(sizeBytes);
        att.setBizType(bizType);
        att.setBizId(bizId);
        att.setUploadUrl(minioService.buildPublicUrl(objectKey));
        att.setUploadBy(uploadBy);
        att.setUploadTime(LocalDateTime.now());
        attachmentMapper.insert(att);

        log.info("[Attachment] 上传完成: id={}, objectKey={}, bizType={}, bizId={}", att.getId(), objectKey, bizType, bizId);
        return att.getUploadUrl();
    }

    /**
     * 根据主键查询附件。
     */
    public Attachment getById(Long id) {
        return attachmentMapper.selectById(id);
    }

    /**
     * 根据业务维度查询附件列表。
     *
     * @param bizType 业务类型（必填）
     * @param bizId   业务关联 ID（可空，空则返回该 bizType 全部）
     */
    public List<Attachment> listByBiz(String bizType, String bizId) {
        LambdaQueryWrapper<Attachment> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Attachment::getBizType, bizType);
        if (bizId != null && !bizId.isBlank()) {
            wrapper.eq(Attachment::getBizId, bizId);
        }
        wrapper.orderByDesc(Attachment::getUploadTime);
        return attachmentMapper.selectList(wrapper);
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
     * 删除附件（MinIO 对象 + attachment 表记录原子操作）。
     *
     * @param id 附件主键
     * @throws IllegalArgumentException 记录不存在
     */
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        Attachment att = getById(id);
        if (att == null) {
            throw new IllegalArgumentException("附件记录不存在: id=" + id);
        }
        // 先删 MinIO 对象，再删 DB 记录（MinIO 删失败则事务回滚，DB 不删）
        minioService.delete(att.getObjectKey());
        attachmentMapper.deleteById(id);
        log.info("[Attachment] 删除完成: id={}, objectKey={}", id, att.getObjectKey());
    }

    /**
     * 根据 uploadUrl 反查 attachment 记录。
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
        return attachmentMapper.selectOne(wrapper);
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

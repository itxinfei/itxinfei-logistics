package com.itxinfei.logistics.file.service;

import io.minio.GetObjectArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.RemoveObjectArgs;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.InputStream;

/**
 * MinIO / rustfs 对象存储服务。
 *
 * <p>封装 {@link MinioClient} 的常用操作：上传、下载、删除、拼接访问 URL。
 * 所有方法异常统一包装为 {@link RuntimeException}，由上层 Controller 转义为统一响应。</p>
 */
@Service
public class MinioAttachmentService {

    private static final Logger log = LoggerFactory.getLogger(MinioAttachmentService.class);

    private final MinioClient minioClient;
    private final String bucket;
    private final String publicBaseUrl;

    public MinioAttachmentService(MinioClient minioClient,
                                  com.itxinfei.logistics.config.MinioConfig minioConfig) {
        this.minioClient = minioClient;
        this.bucket = minioConfig.getBucket();
        this.publicBaseUrl = minioConfig.getPublicBaseUrl();
    }

    /**
     * 上传文件到 MinIO。
     *
     * @param objectKey   对象 key，例如 pod/202612/uuid.jpg（由调用方保证唯一性）
     * @param is          文件输入流（调用方负责关闭）
     * @param size        文件大小（字节），-1 表示未知（使用 chunked transfer）
     * @param contentType MIME 类型，例如 image/jpeg；null 则走 application/octet-stream
     */
    public void upload(String objectKey, InputStream is, long size, String contentType) {
        try {
            minioClient.putObject(PutObjectArgs.builder()
                    .bucket(bucket)
                    .object(objectKey)
                    .stream(is, size, -1)
                    .contentType(contentType == null ? "application/octet-stream" : contentType)
                    .build());
            log.info("[MinIO] 上传成功: bucket={}, key={}, size={}, type={}", bucket, objectKey, size, contentType);
        } catch (Exception e) {
            log.error("[MinIO] 上传失败: bucket={}, key={}, reason={}", bucket, objectKey, e.getMessage());
            throw new RuntimeException("MinIO 上传失败: " + e.getMessage(), e);
        }
    }

    /**
     * 获取对象输入流（供 Controller 直接流回客户端）。
     *
     * @param objectKey 对象 key
     * @return 对象输入流；调用方负责关闭
     */
    public InputStream getObject(String objectKey) {
        try {
            InputStream is = minioClient.getObject(GetObjectArgs.builder()
                    .bucket(bucket)
                    .object(objectKey)
                    .build());
            log.debug("[MinIO] 获取对象流: bucket={}, key={}", bucket, objectKey);
            return is;
        } catch (Exception e) {
            log.error("[MinIO] 获取对象失败: bucket={}, key={}, reason={}", bucket, objectKey, e.getMessage());
            throw new RuntimeException("MinIO 获取对象失败: " + e.getMessage(), e);
        }
    }

    /**
     * 删除 MinIO 对象。
     */
    public void delete(String objectKey) {
        try {
            minioClient.removeObject(RemoveObjectArgs.builder()
                    .bucket(bucket)
                    .object(objectKey)
                    .build());
            log.info("[MinIO] 删除成功: bucket={}, key={}", bucket, objectKey);
        } catch (Exception e) {
            log.error("[MinIO] 删除失败: bucket={}, key={}, reason={}", bucket, objectKey, e.getMessage());
            throw new RuntimeException("MinIO 删除失败: " + e.getMessage(), e);
        }
    }

    /**
     * 拼接公网访问 URL（无签名；用于业务侧存储的 uploadUrl 字段）。
     *
     * @param objectKey 对象 key
     * @return 完整的公网访问 URL
     */
    public String buildPublicUrl(String objectKey) {
        String base = publicBaseUrl.endsWith("/")
                ? publicBaseUrl.substring(0, publicBaseUrl.length() - 1)
                : publicBaseUrl;
        return base + "/" + objectKey;
    }

    /**
     * 从完整 URL 解析出 objectKey。
     *
     * @param fullUrl 完整 URL，例如 http://192.168.20.88:9000/xinfei-attachments/pod/202612/uuid.jpg
     * @return objectKey，例如 pod/202612/uuid.jpg；解析失败返回 null
     */
    public String parseObjectKey(String fullUrl) {
        if (fullUrl == null || fullUrl.isBlank()) {
            return null;
        }
        String base = publicBaseUrl.endsWith("/")
                ? publicBaseUrl.substring(0, publicBaseUrl.length() - 1)
                : publicBaseUrl;
        if (fullUrl.startsWith(base + "/")) {
            return fullUrl.substring(base.length() + 1);
        }
        // 兼容网关转发 URL（业务侧可能存的是 /api/file/view/...）
        for (String prefix : new String[]{"/view/", "/attachment/view/"}) {
            int idx = fullUrl.indexOf(prefix);
            if (idx >= 0) {
                String rest = fullUrl.substring(idx + prefix.length());
                int query = rest.indexOf('?');
                if (query >= 0) {
                    rest = rest.substring(0, query);
                }
                return rest;
            }
        }
        return null;
    }
}

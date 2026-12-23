package com.itxinfei.logistics.file.service;

import io.minio.GetObjectArgs;
import io.minio.GetPresignedObjectUrlArgs;
import io.minio.ListObjectsArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.RemoveObjectArgs;
import io.minio.Result;
import io.minio.messages.Item;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * MinIO / rustfs 对象存储服务。
 *
 * <p>封装 {@link MinioClient} 的常用操作：上传、生成预签名 URL、下载、删除、列举。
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
     * 生成预签名下载 URL（临时授权访问）。
     *
     * @param objectKey     对象 key
     * @param expireMinutes 过期时间（分钟）
     * @return 带签名的下载 URL
     */
    public String getPresignedUrl(String objectKey, int expireMinutes) {
        try {
            String url = minioClient.getPresignedObjectUrl(GetPresignedObjectUrlArgs.builder()
                    .bucket(bucket)
                    .object(objectKey)
                    .expiry(expireMinutes * 60)
                    .build());
            log.debug("[MinIO] 生成预签名 URL: bucket={}, key={}, expireMin={}", bucket, objectKey, expireMinutes);
            return url;
        } catch (Exception e) {
            log.error("[MinIO] 生成预签名 URL 失败: bucket={}, key={}, reason={}", bucket, objectKey, e.getMessage());
            throw new RuntimeException("MinIO 生成预签名 URL 失败: " + e.getMessage(), e);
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

    /** 单次列举条数上限：listByPrefix 只用于删记录后残留对象的人工核对，需防大前缀下无界拉取撑爆内存 */
    private static final int MAX_LIST_KEYS = 1000;

    /**
     * 列出指定前缀下的对象 key（递归），最多 {@value #MAX_LIST_KEYS} 条，超出截断并告警。
     *
     * @param prefix 前缀，例如 pod/202612/
     * @return 对象 key 列表
     */
    public List<String> listByPrefix(String prefix) {
        List<String> keys = new ArrayList<>();
        try {
            var iter = minioClient.listObjects(ListObjectsArgs.builder()
                    .bucket(bucket)
                    .prefix(prefix)
                    .recursive(true)
                    .build());
            for (Result<Item> result : iter) {
                if (keys.size() >= MAX_LIST_KEYS) {
                    log.warn("[MinIO] 列举已达上限{}，结果截断: bucket={}, prefix={}", MAX_LIST_KEYS, bucket, prefix);
                    break;
                }
                Item item = result.get();
                keys.add(item.objectName());
            }
            log.debug("[MinIO] 列举: bucket={}, prefix={}, count={}", bucket, prefix, keys.size());
        } catch (Exception e) {
            log.error("[MinIO] 列举失败: bucket={}, prefix={}, reason={}", bucket, prefix, e.getMessage());
            throw new RuntimeException("MinIO 列举失败: " + e.getMessage(), e);
        }
        return keys;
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

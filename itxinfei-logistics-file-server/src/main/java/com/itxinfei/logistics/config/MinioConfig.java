package com.itxinfei.logistics.config;

import io.minio.BucketExistsArgs;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import io.minio.errors.MinioException;
import lombok.Data;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.io.IOException;
import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;
import java.util.concurrent.TimeUnit;

/**
 * MinIO / rustfs（S3 兼容）配置类。
 *
 * <p>读取 application.yml 中 {@code minio.*} 节，声明 {@link MinioClient} Bean；
 * 启动时尝试自动创建 bucket（不存在则建、已存在则跳过），异常只告警不阻断启动——
 * 凭据错误或 MinIO 宕机时，让服务先起来（本地磁盘 fallback 仍可用），待运维排查。</p>
 */
@Configuration
@ConfigurationProperties(prefix = "minio")
@Data
public class MinioConfig {

    private static final Logger log = LoggerFactory.getLogger(MinioConfig.class);

    /** MinIO / rustfs 端点，例如 http://192.168.20.88:9000 */
    private String endpoint;
    /** 访问密钥（rustfs 默认 minioadmin） */
    private String accessKey;
    /** 秘密密钥（rustfs 默认 minioadmin） */
    private String secretKey;
    /** 附件 bucket 名称，例如 xinfei-attachments */
    private String bucket;
    /** 公网访问前缀（用于拼接 URL 或生成预授权 URL 基准） */
    private String publicBaseUrl;

    /**
     * 构造 MinioClient Bean。
     */
    @Bean
    public MinioClient minioClient() {
        log.info("[MinIO] 初始化 MinioClient: endpoint={}, bucket={}", endpoint, bucket);
        // R-file-003：默认凭据（minioadmin/minioadmin）只应出现在本地开发；
        // 生产沿用默认凭据等于把附件桶暴露给任何能访问 9000 端口的人。不阻断启动（沿用既有 fallback 口径），但必须高声告警。
        if ("minioadmin".equals(accessKey) && "minioadmin".equals(secretKey)) {
            log.warn("[MinIO] 检测到仍在使用的默认凭据 accessKey/secretKey=minioadmin，生产环境请务必通过 MINIO_ACCESS_KEY/MINIO_SECRET_KEY 覆盖");
        }
        // 显式超时：SDK 不暴露 timeout 方法，只能注入 OkHttpClient；
        // 对象存储抖动/半死连接会拖住 Web 线程（上传/下载/列表都走它），统一收敛上限
        okhttp3.OkHttpClient httpClient = new okhttp3.OkHttpClient.Builder()
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .callTimeout(60, TimeUnit.SECONDS)
                .build();
        MinioClient client = MinioClient.builder()
                .endpoint(endpoint)
                .credentials(accessKey, secretKey)
                .httpClient(httpClient)
                .build();
        // 启动时自动创建 bucket（不存在则建）
        try {
            boolean exists = client.bucketExists(BucketExistsArgs.builder().bucket(bucket).build());
            if (!exists) {
                client.makeBucket(MakeBucketArgs.builder().bucket(bucket).build());
                log.info("[MinIO] bucket 不存在，已自动创建: {}", bucket);
            } else {
                log.info("[MinIO] bucket 已存在: {}", bucket);
            }
        } catch (MinioException | IOException | InvalidKeyException | NoSuchAlgorithmException e) {
            // bucket 自检失败只打 warn，不阻断启动；后续上传/删除操作会再报错
            log.warn("[MinIO] bucket 自检/自动创建失败，服务继续启动（本地磁盘 fallback 仍可用）: endpoint={}, bucket={}, reason={}",
                    endpoint, bucket, e.getMessage());
        }
        return client;
    }
}

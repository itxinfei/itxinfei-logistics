package com.itxinfei.logistics.config;

import io.minio.BucketExistsArgs;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.Executor;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * 电子面单装配（A-5）：配置属性 + MinIO 客户端 + 异步渲染线程池 + 定时补偿开关。
 */
@Slf4j
@Configuration
@EnableConfigurationProperties({WaybillProperties.class, CourierProviderProperties.class})
@EnableAsync
@EnableScheduling
public class WaybillConfig {

    /** 面单 PDF 异步渲染线程池：有界队列 + 丢弃即报错（不静默丢任务），由调用方走补偿 */
    public static final String PDF_EXECUTOR = "waybillPdfExecutor";

    @Bean(PDF_EXECUTOR)
    public Executor waybillPdfExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(100);
        executor.setThreadNamePrefix("waybill-pdf-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
        executor.initialize();
        return executor;
    }

    @Bean
    public MinioClient waybillMinioClient(WaybillProperties properties) {
        WaybillProperties.Minio m = properties.getMinio();
        // 与 itxinfei-logistics-file-server 的 MinioConfig 同口径：显式超时，防对象存储抖动拖住线程
        okhttp3.OkHttpClient httpClient = new okhttp3.OkHttpClient.Builder()
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .callTimeout(60, TimeUnit.SECONDS)
                .build();
        MinioClient client = MinioClient.builder()
                .endpoint(m.getEndpoint())
                .credentials(m.getAccessKey(), m.getSecretKey())
                .httpClient(httpClient)
                .build();
        ensureBucket(client, m.getBucket());
        return client;
    }

    /**
     * 启动时确保 bucket 存在；失败只告警不阻断启动（面单生成走异步 + 补偿，不受启动期影响）。
     */
    private void ensureBucket(MinioClient client, String bucket) {
        try {
            if (!client.bucketExists(BucketExistsArgs.builder().bucket(bucket).build())) {
                client.makeBucket(MakeBucketArgs.builder().bucket(bucket).build());
                log.info("[面单-MinIO] bucket 不存在已自动创建: {}", bucket);
            }
        } catch (Exception e) {
            log.warn("[面单-MinIO] bucket 自检/自动创建失败（不阻断启动）: bucket={}, reason={}", bucket, e.getMessage());
        }
    }
}

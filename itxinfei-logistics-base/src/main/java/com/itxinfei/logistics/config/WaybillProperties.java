package com.itxinfei.logistics.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 电子面单配置（A-5 /《104》）。
 *
 * <p>前缀 {@code xinfei.waybill}；MinIO 参数与 itxinfei-logistics-file-server 的
 * {@code xinfei.minio.*} 默认值保持同源（同一套对象存储服务），仅前缀独立，避免相互覆盖。</p>
 */
@Data
@ConfigurationProperties(prefix = "xinfei.waybill")
public class WaybillProperties {

    /** 中文字体文件路径（PDF 渲染必需，缺中文字体则中文变方块）。缺省时按常见安装位置自动探测 */
    private String fontPath;

    /** 字体族名（模板 CSS 的 font-family 引用） */
    private String fontFamily = "Noto Sans SC";

    /** PDF 生成是否异步：true=线程池异步（不阻塞签收/打印主流程）；false=同步（联调用） */
    private boolean pdfAsync = true;

    /** 单条记录渲染失败重试次数（超出后由补偿任务兜底） */
    private int renderRetry = 3;

    /** 补偿任务扫描间隔（毫秒）：捞 pdf_url 为空的记录补生成 */
    private long compensateIntervalMs = 300000L;

    /** 补偿任务最多回捞时长（小时），避免无限回溯历史数据 */
    private int compensateLookbackHours = 24;

    /** 单次补偿处理条数上限 */
    private int compensateBatchSize = 50;

    private Minio minio = new Minio();

    @Data
    public static class Minio {
        /** 对象存储 endpoint（与 file-server 同服务） */
        private String endpoint = "http://192.168.20.88:9000";
        private String bucket = "xinfei-attachments";
        /** 访问密钥（默认与 file-server 同源：rustfs 开发凭据，生产由 MINIO_ACCESS_KEY 覆盖） */
        private String accessKey = "minioadmin";
        private String secretKey = "minioadmin";
        /** 访问 URL 前缀（拼 objectKey 得到面单 URL） */
        private String publicBaseUrl = "http://192.168.20.88:9000/xinfei-attachments";
    }
}

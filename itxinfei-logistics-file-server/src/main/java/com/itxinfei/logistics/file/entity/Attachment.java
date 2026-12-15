package com.itxinfei.logistics.file.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 附件元数据（MinIO / rustfs 对象存储）。
 *
 * <p>每一条记录对应 MinIO bucket 中的一个 object；object_key 即 S3 key，
 * 由 Upload 返回的 view URL（业务侧存的那个）反查得到。</p>
 */
@Data
@TableName("attachment")
public class Attachment implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 主键（雪花算法） */
    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /** MinIO object key，例如 pod/202612/uuid.jpg */
    private String objectKey;

    /** bucket 名称（冗余，便于迁移/排查） */
    private String bucket;

    /** 原始文件名（用户上传时的名字） */
    private String originalName;

    /** MIME 类型，例如 image/jpeg */
    private String contentType;

    /** 文件大小（字节） */
    private Long sizeBytes;

    /** 业务类型，例如 pod / exception / invoice */
    private String bizType;

    /** 业务关联 ID（订单号/作业号等，字符串，兼容多类型主键） */
    private String bizId;

    /** 公网访问 URL（完整路径，业务侧存这个值） */
    private String uploadUrl;

    /** 上传人 ID（Sa-Token 当前登录用户；匿名场景留 null） */
    private Long uploadBy;

    /** 上传时间 */
    private LocalDateTime uploadTime;

    /** 逻辑删除（0=未删，1=已删） */
    @TableLogic
    private Integer deleted;
}

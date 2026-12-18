/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：订单导入错误记录实体
 */
package com.itxinfei.logistics.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 批量导入失败行（FEAT-002）。
 *
 * <p>一行可能有多条错误（多个字段同时不合法），因此逐字段一条记录，
 * 由 {@link OrderImportJob#getId()} 关联批次。</p>
 */
@Data
@TableName("oms_order_import_error")
public class OrderImportError implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    private Long tenantId;

    /** 批次id（oms_order_import_job.id） */
    private Long jobId;

    /** Excel 数据行号（不含表头，从 1 起） */
    private Integer rowNo;

    /** 该行外部单号（便于回查） */
    private String externalNo;

    /** 出错字段名（模板列名） */
    private String field;

    /** 失败原因（中文，可直接展示） */
    private String reason;

    private LocalDateTime createTime;
}

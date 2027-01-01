package com.itxinfei.logistics.DTO;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 运单拆合留痕（ORD-05，《82》§PRD-4.2：GET /api/manager/waybill-split-merge/log）。
 */
@Data
public class TransportSplitMergeLogDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 留痕主键
     */
    private Long id;

    /**
     * 操作类型：1 合单 / 2 拆单（含拆件）
     */
    private Integer opType;

    /**
     * 主运单ID（合单组主单 / 拆件父运单）
     */
    private Long mainOrderId;

    /**
     * 涉及运单ID（合单=子单；拆单/拆件=成员/子运单）
     */
    private Long memberOrderId;

    /**
     * 操作前父运单ID（拆单留痕）
     */
    private Long oldParentId;

    /**
     * 备注（原因 / D-50 校验口径）
     */
    private String remark;

    /**
     * 操作人
     */
    private String operatorName;

    /**
     * 操作时间
     */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime createTime;
}

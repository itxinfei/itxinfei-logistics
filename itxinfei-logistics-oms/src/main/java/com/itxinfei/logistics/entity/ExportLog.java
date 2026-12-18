package com.itxinfei.logistics.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 导出留痕（《79》卡 D ④）
 *
 * <p>只记"谁、何时、按什么条件、导了哪几列、多少行"，不存导出行数据——
 * 明细随时可从源表重出，留痕的目的是事后追溯（谁把承运商成本导走了）。</p>
 */
@Data
@TableName("oms_export_log")
public class ExportLog implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 业务类型：承运商月结对账单 */
    public static final String BIZ_CARRIER_PAYABLE_MONTHLY = "CARRIER_PAYABLE_MONTHLY";

    /** 业务类型：客户运费对账单（FEAT-014） */
    public static final String BIZ_FREIGHT_BILL_STATEMENT = "FREIGHT_BILL_STATEMENT";

    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    private Long tenantId;

    /** 导出流水号（EX+雪花） */
    private String exportNo;

    /** 导出业务类型 */
    private String bizType;

    /** 导出条件快照（承运商/月份等原样记录） */
    private String queryParams;

    /** 本次导出的列白名单快照 */
    private String columnWhitelist;

    /** 导出行数 */
    private Integer rowCount;

    /** 操作人id */
    private Long operatorId;

    private LocalDateTime createTime;
}

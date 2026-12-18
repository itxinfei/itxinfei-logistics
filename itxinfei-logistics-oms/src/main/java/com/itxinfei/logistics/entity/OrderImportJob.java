/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：订单导入任务实体
 */
package com.itxinfei.logistics.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 批量导入批次（FEAT-002）。
 *
 * <p>只记「谁、何时、导了哪个文件、成功/重复/失败各多少行」；失败明细见 {@link OrderImportError}。</p>
 */
@Data
@TableName("oms_order_import_job")
public class OrderImportJob implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 批次号前缀：IMP + 雪花 */
    public static final String JOB_NO_PREFIX = "IMP";

    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    private Long tenantId;

    /** 批次号（IMP+雪花，便于与导入文件对号） */
    private String jobNo;

    /** 导入文件名 */
    private String filename;

    /** 操作人id（sys_user.id） */
    private Long operatorId;

    /** 数据行总数 */
    private Integer totalRows;

    /** 本次新建成功行数 */
    private Integer successRows;

    /** 幂等命中行数（外部单号已存在，不计失败） */
    private Integer duplicateRows;

    /** 失败行数 */
    private Integer failRows;

    private LocalDateTime createTime;
}

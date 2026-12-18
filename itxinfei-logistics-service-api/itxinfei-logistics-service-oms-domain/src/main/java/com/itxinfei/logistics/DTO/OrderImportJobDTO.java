/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：订单导入任务 DTO
 */
package com.itxinfei.logistics.DTO;

import lombok.Data;

import java.io.Serializable;

/**
 * 批量导入批次汇总（FEAT-002）。
 *
 * <p>落 oms_order_import_job；失败行明细落 oms_order_import_error。
 * 验收口径：导入 50 行，49 成功 1 失败 → totalRows=50 / successRows=49 / failRows=1。</p>
 */
@Data
public class OrderImportJobDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 批次id（oms_order_import_job.id）
     */
    private String jobId;

    /**
     * 批次号（IMP+雪花）
     */
    private String jobNo;

    /**
     * 导入文件名
     */
    private String filename;

    /**
     * 数据行总数
     */
    private Integer totalRows;

    /**
     * 本次新建成功行数
     */
    private Integer successRows;

    /**
     * 幂等命中行数（外部单号已存在，未重复建单，不计失败）
     */
    private Integer duplicateRows;

    /**
     * 失败行数
     */
    private Integer failRows;
}

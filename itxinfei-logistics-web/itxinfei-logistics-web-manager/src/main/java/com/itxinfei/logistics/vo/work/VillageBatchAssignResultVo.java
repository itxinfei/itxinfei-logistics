package com.itxinfei.logistics.vo.work;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * 按村批量指派结果（VLG-04）
 *
 * @author itxinfei（心飞为你飞）
 */
@Data
@Schema(description = "按村批量指派结果")
public class VillageBatchAssignResultVo implements Serializable {

    private static final long serialVersionUID = 1L;

    @Schema(description = "成功生成派件任务数")
    private int successCount;

    @Schema(description = "失败明细（订单 id: 原因）")
    private List<String> failures = new ArrayList<>();

    public VillageBatchAssignResultVo() {
    }

    public VillageBatchAssignResultVo(int successCount, List<String> failures) {
        this.successCount = successCount;
        this.failures = failures;
    }
}

package com.itxinfei.logistics.DTO;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;

/**
 * 配载改派结果（《85》批 16 · CAP-02 车辆司机状态联动）
 *
 * <p>work 侧单一改派入口的返回体：不改调用方（dispatch 编排层）如何解释，
 * 只如实告知本方案的处理结果。outcome 取值见 {@link #REASSIGNED} 等常量。</p>
 *
 * @author itxinfei（心飞为你飞）
 */
@Data
@Schema(description = "配载改派结果")
public class ReassignResultDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 已改绑：任务/方案/作业单均已换到新对象 */
    public static final String REASSIGNED = "REASSIGNED";

    /** 转人工：不自动改绑（在途 / 已扫码装车），仅置 reassign_pending，由调度异常单接管 */
    public static final String NEED_MANUAL = "NEED_MANUAL";

    /** 跳过-状态不可改：方案已封签/已卸车/已取消/已发车（货已离手，换车等于拆已装货） */
    public static final String SKIPPED_NOT_REASSIGNABLE = "SKIPPED_NOT_REASSIGNABLE";

    /** 跳过-无运输任务：方案尚未绑定运输任务，无需改派 */
    public static final String SKIPPED_NO_TASK = "SKIPPED_NO_TASK";

    /** 跳过-无变化：目标车辆与当前一致，视为重复请求幂等返回 */
    public static final String SKIPPED_NO_CHANGE = "SKIPPED_NO_CHANGE";

    @Schema(description = "处理结果")
    private String outcome;

    @Schema(description = "原因码/简述")
    private String reasonCode;

    @Schema(description = "配载方案ID")
    private Long planId;

    @Schema(description = "运输任务ID（无则空）")
    private Long taskId;

    @Schema(description = "原车辆ID")
    private Long oldTruckId;

    @Schema(description = "新车辆ID")
    private Long newTruckId;

    @Schema(description = "原司机ID")
    private Long oldDriverId;

    @Schema(description = "新司机ID")
    private Long newDriverId;

    @Schema(description = "新建的司机作业单ID（未新建则空）")
    private Long newJobId;

    @Schema(description = "可读说明")
    private String message;

    public static ReassignResultDTO of(String outcome, String reasonCode, Long planId, String message) {
        ReassignResultDTO r = new ReassignResultDTO();
        r.setOutcome(outcome);
        r.setReasonCode(reasonCode);
        r.setPlanId(planId);
        r.setMessage(message);
        return r;
    }
}

package com.itxinfei.logistics.DTO;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;

/**
 * 调度人工干预重跑入参（《79》卡 H-1）
 *
 * <p>一次干预 = 一条留痕（oms_decision_log, businessType=DISPATCH_INTERVENE） + 一次该机构整链重跑。
 * 重跑本身幂等（卡 G-3：配载方案/运输任务按 jobId 复用，异常单按订单收敛），
 * 因此重复点击不会重复建单，只会多一条留痕。</p>
 */
@Data
@Schema(description = "调度人工干预重跑入参")
public class DispatchInterveneForm implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 重跑范围：整链重跑（缺省） */
    public static final String SCOPE_ALL = "ALL";
    /** 重跑范围：仅当该机构存在待处理异常调度单时才重跑 */
    public static final String SCOPE_EXCEPTION = "EXCEPTION";

    @Schema(description = "机构ID（调度以机构为任务粒度，必填）")
    private Long orgId;

    /**
     * 重跑范围：ALL=整链重跑；EXCEPTION=仅清理待处理异常单时重跑。
     * 留空按 ALL 处理。
     */
    @Schema(description = "重跑范围 ALL/EXCEPTION，缺省 ALL")
    private String scope;

    /**
     * 干预理由枚举（白名单，见 DispatchInterveneReason）。
     * 必填：合规留痕不允许「无理由重跑」。
     */
    @Schema(description = "干预理由枚举（白名单）")
    private String reasonEnum;

    /** 补充备注（自由文本，仅作说明，不替代 reasonEnum） */
    @Schema(description = "补充备注")
    private String note;
}

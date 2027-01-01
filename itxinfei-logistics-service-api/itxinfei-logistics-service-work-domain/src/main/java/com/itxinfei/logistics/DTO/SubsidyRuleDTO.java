package com.itxinfei.logistics.DTO;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 补贴规则保存/更新入参 —— 111 村级按件补贴结算（《111》§SPEC-3.3）
 *
 * <p>id 为空=新增，非空=更新。校验规则在 work 的 {@code SubsidyRuleServiceImpl} 边界完成：
 * 名称必填、本期仅允许按件、金额非负、生效起必填且不晚于生效止。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-29
 */
@Data
public class SubsidyRuleDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    @Schema(description = "规则ID；空=新增")
    private Long id;

    @Schema(description = "规则名", requiredMode = Schema.RequiredMode.REQUIRED)
    private String name;

    @Schema(description = "补贴类型 1按件 2按重 3按里程 4包干；本期只启用 1",
            requiredMode = Schema.RequiredMode.REQUIRED)
    private Integer subsidyType;

    @Schema(description = "单件金额（元/件）", requiredMode = Schema.RequiredMode.REQUIRED)
    private BigDecimal amount;

    @Schema(description = "币种，缺省 CNY")
    private String currency;

    @Schema(description = "月度最低妥投件数门槛，低于不出结算单；空=不限")
    private Integer minCount;

    @Schema(description = "适用层级 0全部 1县 2镇 3村；空按 0")
    private Integer stationLevel;

    @Schema(description = "适用经营性质 0全部 1自营 2加盟 3合作自提点 4自提柜 5快递代收点；空按 0")
    private Integer orgType;

    @Schema(description = "生效起（含）", requiredMode = Schema.RequiredMode.REQUIRED)
    private LocalDate effectiveFrom;

    @Schema(description = "生效止（含）；空=长期有效")
    private LocalDate effectiveTo;

    @Schema(description = "是否启用 0否 1是；空按 0")
    private Integer enabled;

    @Schema(description = "备注")
    private String remark;
}

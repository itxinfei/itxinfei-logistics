package com.itxinfei.logistics.DTO;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;

/**
 * 客服工单发起入参（C19）。
 *
 * <p>来源可为客户端/快递员/后台代录；订单可空（无单也可投诉平台/客服服务）；
 * 类型合法性、描述长度由服务层校验。</p>
 */
@Data
@Schema(description = "客服工单发起入参")
public class ComplaintCreateDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    @Schema(description = "关联运单 oms_order.id（可空=无单投诉）")
    private Long orderId;

    /** ComplaintType 名：ATTITUDE/DELAY/INFO_MISMATCH/OVERCHARGE/LOSS/DAMAGE/OTHER */
    @Schema(description = "工单类型枚举名")
    private String type;

    @Schema(description = "标题（≤128字）")
    private String title;

    @Schema(description = "诉求描述（≤1000字）")
    private String description;

    @Schema(description = "优先级 1紧急 2普通 3低，默认2")
    private Integer priority;

    @Schema(description = "来源 1客户端 2快递员 3后台代录，默认1")
    private Integer source;

    @Schema(description = "附件URL（JSON 文本，一期可空）")
    private String attachments;

    @Schema(description = "SLA 场景 VILLAGE_OUTLET/TRUNK_LINE/CROSS_BORDER/VALUE_ADDED/DEFAULT（可空，按类型推断）")
    private String complaintScene;
}

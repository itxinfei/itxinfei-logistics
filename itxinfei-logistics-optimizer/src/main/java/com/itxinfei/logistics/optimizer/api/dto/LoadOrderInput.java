package com.itxinfei.logistics.optimizer.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.util.Set;

/**
 * 配载订单最小输入。禁止出现客户姓名、手机号、详细门牌地址等 PII。
 *
 * <p>P2-⑤ 货物混装约束相关字段（全部可选）：
 * <ul>
 *   <li>{@code categoryCode}：单票订单的货物类别（GENERAL/REFRIGERATED/HAZARDOUS/FRESH/FRAGILE）；
 *       调优时可直接传；null 或 GENERAL 视为通用货、所有车都能装</li>
 *   <li>{@code goodsTypeIds}：订单涉及的货物类型 ID 集合；调用方也可以只传这一个字段、让 optimizer 侧
 *       反查 categoryCode（若实现了 Feign 集成）</li>
 * </ul>
 */
public record LoadOrderInput(
        @NotBlank String orderId,
        String transportOrderId,
        String lineId,
        String destinationAgencyId,
        @NotNull @Positive Integer pieceCount,
        @NotNull @Positive Double weightKg,
        @NotNull @Positive Double volumeM3,
        Integer priority,
        Boolean stackable,
        /** 预计到达时间（分钟，null 表示未知，排序时归入最后）。 */
        Integer estimatedArrivalMinutes,
        /**
         * P2-⑤ 货物类别：GENERAL/REFRIGERATED/HAZARDOUS/FRESH/FRAGILE；null 或 GENERAL 视为通用货。
         * 调用方（如 dispatch）应在调用 optimizer 前通过 GoodsTypeFeign 反查并填充。
         */
        String categoryCode,
        /**
         * P2-⑤ 本订单涉及的所有货物类型 ID 集合；与 categoryCode 二选一（都传时以 categoryCode 为准，
         * 且 categoryCode 应为 goodsTypeIds 对应类别中最严格者）。
         */
        Set<String> goodsTypeIds
) {
}

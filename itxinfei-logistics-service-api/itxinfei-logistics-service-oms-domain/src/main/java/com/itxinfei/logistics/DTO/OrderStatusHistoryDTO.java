package com.itxinfei.logistics.DTO;

import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 订单状态流转历史 DTO（《112》§SPEC-3.2 末端节点数据源，跨服务只读投影）。
 *
 * <p>oms 侧实体是 {@code OrderStatusHistory}（含 tenant_id/deleted 等表字段），不直接出域；
 * 这里只暴露聚合器需要的字段：订单ID、变更前后状态、变更时间、操作人与来源。
 * 由 oms {@code /order/internal/status-history} 内部端点返回，供 BFF 生成 OUTLETS_WAREHOUSE
 * （映射为 OUTLET_ARRIVED）轨迹节点。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-02
 */
@Data
@Schema(description = "订单状态流转历史")
public class OrderStatusHistoryDTO {

    @Schema(description = "订单ID")
    private Long orderId;

    @Schema(description = "变更前状态（可空）")
    private Integer fromStatus;

    @Schema(description = "变更后状态")
    private Integer toStatus;

    @Schema(description = "状态变更时间")
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime changeTime;

    @Schema(description = "操作人ID（系统态可空）")
    private Long operatorId;

    @Schema(description = "触发来源，缺省 UPDATE_BY_ID")
    private String source;
}

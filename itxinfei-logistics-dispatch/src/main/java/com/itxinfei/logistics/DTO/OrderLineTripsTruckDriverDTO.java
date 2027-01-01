package com.itxinfei.logistics.DTO;

import com.itxinfei.logistics.common.loadplan.model.LoadCargoItem;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 线路配载分配结果（调度内部模型，C8《77》§8.8）
 *
 * <p>一条线路的待配载货量可按容量拆分为多个分配项，每个分配项对应一辆车/一个运输任务；
 * 供 {@code BusinessOperationServiceImpl} 调用 WORK confirm 落库。</p>
 *
 * @author itxinfei（心飞为你飞）
 */
@Data
public class OrderLineTripsTruckDriverDTO {

    private TripsTruckDriverDTO tripsTruckDriverDTO;

    private String transportLineId;

    private List<OrderClassifyGroupDTO> orders;

    /**
     * 调度分类ID（取本线首个分组，可空）
     */
    private Long classifyId;

    /**
     * 起始机构ID
     */
    private Long startOrgId;

    /**
     * 目的机构ID
     */
    private Long endOrgId;

    /**
     * 车型ID
     */
    private Long truckTypeId;

    /**
     * 车辆准载重量快照 kg
     */
    private BigDecimal allowableLoad;

    /**
     * 车辆准载体积快照 m³
     */
    private BigDecimal allowableVolume;

    /**
     * 车厢长 m
     */
    private BigDecimal measureLong;

    /**
     * 车厢宽 m
     */
    private BigDecimal measureWidth;

    /**
     * 车厢高 m
     */
    private BigDecimal measureHigh;

    /**
     * 计划发车时间
     */
    private LocalDateTime departureTime;

    /**
     * 本车已分配货量项（引擎输出，按装车顺序）
     */
    private List<LoadCargoItem> cargoItems;

    /** FEAT-007：承运商 ID（外协车才有，null=自有车队），随确认链传到 work 落 carrier_id */
    private Long carrierId;

    public OrderLineTripsTruckDriverDTO(TripsTruckDriverDTO tripsTruckDriverDTO, String transportLineId, List<OrderClassifyGroupDTO> orders) {
        this.tripsTruckDriverDTO = tripsTruckDriverDTO;
        this.transportLineId = transportLineId;
        this.orders = orders;
    }
}

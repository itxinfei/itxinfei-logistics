package com.itxinfei.logistics.DTO;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 村级三级网点库存汇总节点（K1，《107》§SPEC-4.1，大屏用）。
 *
 * <p>树形：按 sys_org.parent_id 组树，节点值取该机构<b>自身</b>登记的 capacity/current_stock
 * （父节点不做子孙累加——各层级机构都各自登记容量，累加会重复计数）；是否爆仓按
 * 「使用率 ≥ alert_threshold」判定，与只读接口 {@code /outlet/capacity} 同口径。</p>
 *
 * <p>跨服务契约对象：auth 内部端点 {@code /internal/outlet/summary} 出参，
 * 经 aggregation 的 OutletAggregator 暴露给管理端/大屏。</p>
 */
@Data
public class OutletSummaryVO {

    private Long id;

    private String name;

    /** sys_org.level：1县 2镇 3村（《07》口径） */
    private Integer level;

    /** sys_org.org_type：1分公司 2一级转运中心 3二级转运中心 4网点 5自提点 */
    private Integer orgType;

    /** 区行政区划ID（dict_area.id） */
    private Long countyId;

    /** 登记容量；null/0 表示未启用容量管理 */
    private Integer capacity;

    /** 当前库存 */
    private Integer currentStock;

    /** 使用率 = 当前库存 / 容量 × 100 向下取整；容量为空或0时为0 */
    private Integer usagePercent;

    /** 是否达到爆仓阈值（usagePercent >= alert_threshold） */
    private Boolean alerted;

    private List<OutletSummaryVO> children = new ArrayList<>();
}

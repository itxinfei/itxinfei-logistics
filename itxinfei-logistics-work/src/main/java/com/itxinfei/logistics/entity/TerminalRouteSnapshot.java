package com.itxinfei.logistics.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 末端路线快照（《109》§4.3 DDL，《110》§2.5 离线包数据源）。
 *
 * <p>写入方＝work：dispatch 末端 TSP 求解并回写 {@code route_seq} 后，经
 * {@code POST /terminal-route-snapshot/internal/upsert} 把当日完整路线落这里；
 * 读取方＝auth {@code GET /api/staff/outlet/route-snapshot/{date}}（网点弱网预下载）。</p>
 *
 * <p>{@code tenant_id} 不映射，由多租户插件自动注入与过滤（与同包其它实体一致）。
 * 唯一键 {@code (date, station_id, courier_id)}；station_id 为 NULL 时 MySQL 唯一索引
 * 不去重，故写入走「先按条件查、再 update/insert」，不用 ON DUPLICATE KEY。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
@Data
@TableName("terminal_route_snapshot")
public class TerminalRouteSnapshot implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 主键（表为 AUTO_INCREMENT） */
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 快照日期（业务日） */
    private LocalDate date;

    /** 起点镇网点ID */
    private Long stationId;

    /** 执行快递员ID */
    private Long courierId;

    /** 完整路线 JSON：[{seq, orderId, lat, lng}] */
    private String routeJson;

    /** 总里程（米） */
    private Integer totalMeters;

    /** 算法：1=贪心 2=贪心+2opt 3=分治 4=OR-Tools */
    private Integer algorithm;

    /** 快照生成时间 */
    private LocalDateTime generatedAt;

    /** 0=系统自动生成 1=人工微调过 */
    private Integer adjusted;

    /** 创建人（work 未配 MetaObjectHandler，由写入口手动赋值） */
    private Long createBy;

    /** 创建时间（同上，手动赋值） */
    private LocalDateTime createTime;

    /** 更新人 */
    private Long updateBy;

    /** 更新时间 */
    private LocalDateTime updateTime;

    /** 逻辑删除：0=正常 1=删除（未接 MP 逻辑删除插件，查询显式过滤） */
    private Integer deleted;
}

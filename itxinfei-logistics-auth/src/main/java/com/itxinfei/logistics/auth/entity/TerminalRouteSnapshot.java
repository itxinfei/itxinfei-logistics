package com.itxinfei.logistics.auth.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 末端路线快照（《109》§4.3 DDL，《110》§2.5 离线包数据源）。
 *
 * <p>用途：网点弱网时提前一天预下载「当日路线」，经
 * {@code GET /api/staff/outlet/route-snapshot/{date}} 读取；一天 1 份，
 * 唯一键 {@code (date, station_id, courier_id)}。</p>
 *
 * <p>本批只读：{@code route_json} / {@code total_meters} / {@code algorithm} 由《109》末端 TSP
 * 生成时写入，auth 侧不写（无生成入口），仅按日期查询。租户字段由 MyBatis-Plus
 * 租户插件自动过滤。逻辑删除列 {@code deleted} 未接 MP 逻辑删除插件，查询需显式过滤 0。</p>
 *
 * <p>建表脚本：{@code sql/20261221_terminal_route_snapshot.sql}。</p>
 */
@Data
@TableName("terminal_route_snapshot")
public class TerminalRouteSnapshot implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 主键 */
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 租户ID（MP 租户插件自动过滤） */
    private Long tenantId;

    /** 快照日期（业务日） */
    private LocalDate date;

    /** 起点镇网点ID */
    private Long stationId;

    /** 执行快递员ID */
    private Long courierId;

    /**
     * 完整路线 JSON：[{orderId, lat, lng, seq}]（口径见《109》§4.3）。
     * MySQL JSON 列以字符串接收，由 Service 反序列化为 {@code TerminalRouteVO.Point}。
     */
    private String routeJson;

    /** 总里程（米） */
    private Integer totalMeters;

    /** 算法：1=贪心 2=贪心+2opt 3=分治 */
    private Integer algorithm;

    /** 快照生成时间 */
    private LocalDateTime generatedAt;

    /** 0=系统自动生成 1=人工微调过 */
    private Integer adjusted;

    /** 创建人 */
    @TableField(fill = FieldFill.INSERT)
    private Long createBy;

    /** 创建时间 */
    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    /** 更新人 */
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Long updateBy;

    /** 更新时间 */
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;

    /** 逻辑删除：0=正常 1=删除（未接 MP 逻辑删除插件，查询显式过滤） */
    private Integer deleted;
}

package com.itxinfei.logistics.entity.kpi;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 运营度量日快照行（批 0 · 0.1 埋点，《修复计划_20261229》批 0）。
 *
 * <p>一行 = 一个租户一个自然日一条指标。定位是<b>度量专用读模型</b>：
 * 落库由 base 的 {@code OpsKpiDayAggregateTask} 跨域只读聚合 oms/work 同库表后覆盖式写入，
 * 读取由 web-manager 月报接口经 base-api Feign 直读。本表不进任何业务写路径
 * （下单/调度/结算不依赖它），因此不提供 Mapper，读写统一走 JdbcTemplate
 * （绕开 TenantLineInnerInterceptor / OrgScopeInnerInterceptor，避免度量 SQL 被注入业务租户条件）。</p>
 *
 * <p>口径真源：《55-功能需求详细规格》附录 B.1 / B.1.1（D-71 定案）。
 * {@code metricValue} 为 NULL 表示该日该指标无有效数据，页面必须显示「未采集」，禁止以 0 冒充。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-30
 */
@Data
@TableName("base_ops_kpi_day")
public class OpsKpiDay implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 主键（雪花） */
    @TableId
    private Long id;

    /** 租户ID */
    private Long tenantId;

    /** 统计日期（自然日） */
    private LocalDate statDate;

    /** 指标编码，取值见 {@link com.itxinfei.logistics.service.kpi.OpsKpiMetrics} */
    private String metricCode;

    /** 指标值；无有效数据为 null（页面显「未采集」） */
    private BigDecimal metricValue;

    /** 样本数（分母或趟次数，用于比率类指标复核） */
    private Integer sampleCount;

    /** 单位（笔/分钟/% 等） */
    private String unit;

    /** 口径备注或已知数据缺陷标注 */
    private String scopeNote;

    /** 本轮计算时间 */
    private LocalDateTime computeTime;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}

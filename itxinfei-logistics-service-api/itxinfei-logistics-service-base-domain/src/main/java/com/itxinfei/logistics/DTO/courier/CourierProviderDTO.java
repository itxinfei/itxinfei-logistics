package com.itxinfei.logistics.DTO.courier;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;

/**
 * 多快递渠道配置（111《111》§SPEC-2.2，管理端维护口径）。
 *
 * <p>放 base-domain：base 的实现与管理端 BFF（经 Feign）共用同一份结构。
 * 只回传可维护字段，密钥本体不落库也不外泄，只看 {@code credentialRef} 的键名。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-30
 */
@Data
public class CourierProviderDTO {

    private Long id;

    /** 渠道 code：LOCAL_RENDER / COURIER_100 / CAINIAO / JD */
    @Size(max = 32, message = "渠道 code 长度不能超过 32")
    private String code;

    @Size(max = 64, message = "渠道名称长度不能超过 64")
    private String name;

    /** 适配器实现类全限定名（诊断用，管理端只读展示） */
    private String adapterClass;

    private String apiEndpoint;

    /** 凭据引用键名，如 xinfei.courier.courier100 */
    private String credentialRef;

    /** 1 启用 / 0 停用（用满配额会被扫描任务自动置 0） */
    @Min(value = 0, message = "启用状态只能是 0 或 1")
    @Max(value = 1, message = "启用状态只能是 0 或 1")
    private Integer enabled;

    /** 渠道优先级，越小越先选（调度用） */
    private Integer priority;

    /** 每月调用限额，0 = 不限 */
    @Min(value = 0, message = "月限额不能为负数")
    private Integer monthlyQuota;

    /** 本月已用次数（只读，由计量服务累加） */
    private Integer usedQuota;

    /** 配额预警百分比，如 80 表示用到 80% 就告警 */
    private BigDecimal alertThreshold;

    /** 适配器实现是否已在当前实例注册（BFF 侧诊断标记，非表字段） */
    private Boolean implemented;
}

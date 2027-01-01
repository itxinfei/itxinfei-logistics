package com.itxinfei.logistics.entity.courier;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 多快递渠道配置（111《111》§SPEC-2.2）。
 *
 * <p>只做"渠道台账 + 配额计量"：渠道实现类仍由 Spring 按 code 注入，本表 {@code adapter_class}
 * 仅用于诊断展示；密钥本体不落库，只留 {@code credential_ref} 指向配置键名。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-30
 */
@Data
@TableName("courier_provider")
public class CourierProviderConfig {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    private Long tenantId;

    /** 渠道 code：LOCAL_RENDER / COURIER_100 / CAINIAO / JD */
    private String code;

    private String name;

    /** 适配器实现类全限定名（诊断用） */
    private String adapterClass;

    private String apiEndpoint;

    /** 凭据引用键名，如 xinfei.courier.courier100 */
    private String credentialRef;

    /** 渠道额外配置 JSON 原文 */
    private String configJson;

    /** 1 启用 / 0 停用（配额超限会被扫描任务自动置 0） */
    private Integer enabled;

    private Integer priority;

    /** 每月调用限额，0=不限 */
    private Integer monthlyQuota;

    private Integer usedQuota;

    /** 配额预警百分比（如 80 表示用到 80% 就告警） */
    private BigDecimal alertThreshold;

    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    @TableLogic
    private Integer deleted;
}

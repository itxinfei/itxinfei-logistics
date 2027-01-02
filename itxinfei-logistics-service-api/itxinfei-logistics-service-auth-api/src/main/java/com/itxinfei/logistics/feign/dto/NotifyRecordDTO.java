package com.itxinfei.logistics.feign.dto;

import lombok.Data;

import java.io.Serializable;

/**
 * 站内信记录 Feign 侧投影（对齐 auth SysNotifyRecord 字段名）。
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@Data
public class NotifyRecordDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long id;
    /** 1 订单节点 / 2 调度指令 / 3 系统 */
    private Integer type;
    private String businessType;
    private Long businessId;
    private String node;
    private String title;
    private String content;
    private String channel;
    /** 0 未读 / 1 已读 */
    private Integer readFlag;
    private String createTime;
}

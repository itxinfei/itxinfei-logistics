package com.itxinfei.logistics.feign.dto;

import lombok.Data;

import java.io.Serializable;

/**
 * 公告条目 Feign 侧投影（对齐 auth NoticeItemVO 字段名）。
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@Data
public class NoticeItemDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    private String id;
    private String title;
    private String content;
    /** 公告类型 */
    private Integer type;
    /** 公告级别 */
    private String level;
    /** 0 未读 / 1 已读（按当前用户 sys_notice_read） */
    private Integer isRead;
    private String publisherName;
    private String publishTime;
    private String createTime;
}

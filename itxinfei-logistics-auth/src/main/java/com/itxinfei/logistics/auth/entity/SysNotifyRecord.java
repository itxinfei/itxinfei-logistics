package com.itxinfei.logistics.auth.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 用户站内信（业务节点通知）——《79》卡 C / MSG-01。
 *
 * <p>与 {@link SysNotice}（运营公告，人找消息）分工不同：本表是系统按业务事件投给**某个人**的收件记录，
 * 带 {@code businessType + businessId + node} 可回跳业务详情，靠唯一键 uk_biz_node 保证"同单同节点只投一次"。</p>
 */
@Data
@TableName("sys_notify_record")
public class SysNotifyRecord {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 租户ID（多租户插件自动处理） */
    private Long tenantId;

    /** 接收人类型 1=用户(sys_user) 2=会员(member_info)；两套账号 id 空间不同，必须靠本字段区分 */
    private Integer receiverType;

    /** 接收人 id：receiverType=1 为 sys_user.id，=2 为 member_info.id */
    private Long userId;

    /** 消息类别 1订单节点 2调度指令 3系统 */
    private Integer type;

    /** 业务类型 ORDER/TRANSPORT_TASK/DISPATCH_CMD/SYSTEM */
    private String businessType;

    /** 业务主键（订单id/任务id；系统消息填 0） */
    private Long businessId;

    /** 节点标识 PICKED/DELIVERED/EXCEPTION/ASSIGNED 等；空串表示无节点（不参与幂等区分） */
    private String node;

    private String title;

    private String content;

    /** 触达渠道，本期仅 IN_SITE（短信/订阅消息属外部通道，已挂起） */
    private String channel;

    /** 0未读 1已读 */
    private Integer readFlag;

    private LocalDateTime readTime;

    /** 1=需要回执（调度指令），0=不需要 */
    private Integer ackRequired;

    /** 0未回执 1已确认 */
    private Integer ackedFlag;

    private LocalDateTime ackTime;

    @TableField(fill = FieldFill.INSERT)
    private Long createBy;
    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Long updateBy;
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;

    @TableLogic
    private Integer deleted;
}

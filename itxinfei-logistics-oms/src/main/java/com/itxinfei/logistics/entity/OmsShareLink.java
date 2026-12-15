package com.itxinfei.logistics.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 运单只读分享链接（《79》卡 H-5 / FR-109 CST-02 ShareLink）
 *
 * <p>业务口径：客户或客服可为一张运单生成一个<b>不可猜测</b>的 token 链接，
 * 收件人/收货人无需登录即可查看运单的脱敏只读视图（不收寄件人电话、不含运费金额、
 * 不含内部机构与用户 ID）。链接有有效期、可撤销、可限制查看次数。</p>
 *
 * <p>为什么单独落表而不是把 token 塞进订单：一张单可能同时给多人分享（客户、收货人、客服），
 * 各自的有效期/撤销/次数要独立管理；也无权改订单主表。</p>
 */
@Data
@TableName("oms_share_link")
@Schema
public class OmsShareLink implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * 租户ID（多租户插件自动注入/过滤，代码无需手写）
     */
    private Long tenantId;

    /**
     * 订单ID（oms_order.id）
     */
    private Long orderId;

    /**
     * 订单号快照：订单被清理后分享页仍能显示单号，不依赖 join
     */
    private String orderNo;

    /**
     * 分享令牌：32 位无横线 UUID，唯一索引 uk_token
     */
    private String token;

    /**
     * 过期时间（创建时 = now + 配置的有效期小时数）
     */
    private LocalDateTime expireTime;

    /**
     * 最大查看次数，NULL = 不限次数（只受有效期约束）
     */
    private Integer maxViews;

    /**
     * 已查看次数（每次成功打开只读视图 +1）
     */
    private Integer viewCount;

    /**
     * 状态：1 有效 / 0 已撤销（撤销后立刻不可访问，无需等过期）
     */
    private Integer status;

    /**
     * 创建人（后台用户或客户会员 ID，仅内部留痕，不出现在分享视图里）
     */
    private Long createBy;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;

    @TableLogic
    private Integer deleted;
}

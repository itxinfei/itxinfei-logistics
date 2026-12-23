package com.itxinfei.logistics.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.itxinfei.logistics.common.mybatis.IdCardTypeHandler;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 会员
 *
 * <p><b>autoResultMap = true 是必需的</b>：MyBatis-Plus 的 {@code @TableField(typeHandler = ...)} 只在
 * insert/update 的 {@code #{\}} 参数绑定上生效；查询结果映射必须由自动生成的 resultMap 携带 typeHandler
 * 才会解密。缺了这个属性，写入是密文、读出来也是密文。</p>
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName(value = "member_info", autoResultMap = true)
public class Member implements Serializable {

    /**
     * 主键（雪花）
     */
    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * 手机号（登录名）
     */
    private String phone;

    /**
     * 昵称
     */
    private String nickname;

    /**
     * 头像
     */
    private String avatar;

    /**
     * 身份证号（敏感个人信息 L3）。
     *
     * <p>存储加密（P0-3）：由 {@link IdCardTypeHandler} 在写入时 AES-256-GCM 加密（前缀 {@code idenc:}）、
     * 读取时自动解密，业务代码拿到的始终是明文，无需手工加解密。历史明文读取兼容，由一次性迁移收敛。</p>
     */
    @TableField(value = "id_card_no", typeHandler = IdCardTypeHandler.class)
    private String idCardNo;

    /**
     * 身份证验证状态：0未验证 1通过 2未通过
     */
    private Integer idCardVerify;

    /**
     * 状态：1正常 0禁用
     */
    private Integer status;

    private Long createBy;
    private LocalDateTime createTime;
    private Long updateBy;
    private LocalDateTime updateTime;

    /**
     * 逻辑删除：0未删 1已删
     */
    @TableLogic
    private Integer deleted;

    // 注意：不声明 tenantId 字段。租户列由 TenantLineInnerInterceptor 在 insert 时自动补入
    // （从网关 tenantId 请求头 / TenantContextHolder 解析）；若实体声明 tenantId 且为 null，
    // 插件会因列已存在而跳过填充，导致 NOT NULL 写入失败。
}

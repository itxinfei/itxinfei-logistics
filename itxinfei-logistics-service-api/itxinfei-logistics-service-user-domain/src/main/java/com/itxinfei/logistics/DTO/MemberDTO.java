package com.itxinfei.logistics.DTO;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;
import lombok.Data;
import java.io.Serializable;

/**
 * 会员 DTO（跨服务传输模型，R2④ 替代直接暴露 Member 实体）。
 *
 * <p>R-user-005：补约束注解，避免管理端 {@code @Valid} 空转（原先无任何约束，
 * 超长的姓名/证件号/头像可直接写库）。只做长度护栏、不做格式强校验：
 * 详情接口在合规开关打开后会返回打码串（手机号 {@code 138****1234}、
 * 证件号 {@code ........1234}），前端原样回传时必须能过校验，
 * 由 MemberController#stripMaskedFields 识别后跳过更新。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2020-3-30
 */
@Data
@Schema(description = "会员")
public class MemberDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    private String id;
    /**
     * 身份证号
     */
    @Size(max = 30, message = "身份证号长度不能超过30")
    private String idCardNo;
    /**
     * 身份证号是否认证 1认证
     */
    private Integer idCardNoVerify;
    /**
     * 手机号
     */
    @Size(max = 20, message = "手机号长度不能超过20")
    private String phone;
    /**
     * 头像
     */
    @Size(max = 500, message = "头像地址长度不能超过500")
    private String avatar;
    /**
     * 姓名（实体字段为 nickname）
     */
    @Size(max = 32, message = "姓名长度不能超过32")
    private String name;
    /**
     * 状态：1 正常 0 禁用（禁用会员不可下单，见 USR-01）
     */
    private Integer status;
}

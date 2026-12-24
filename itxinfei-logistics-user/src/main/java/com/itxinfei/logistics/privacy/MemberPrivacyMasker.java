package com.itxinfei.logistics.privacy;

import com.itxinfei.logistics.DTO.MemberDTO;
import com.itxinfei.logistics.common.config.dynamic.DynamicConfigService;
import com.itxinfei.logistics.common.config.dynamic.PrivacyConfigKeys;
import com.itxinfei.logistics.common.utils.SensitiveMasker;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 会员敏感字段输出脱敏器（R-user-002 配套，2026-12-24）。
 *
 * <p>口径：管理端默认<b>不脱敏</b>（客服要照号外呼、调度要看资料作业；行业通行做法是对外侧做去标识化、
 * 内部管理端靠最小授权 + 操作留痕，见台账 128 §5.6）。三个开关全部存 {@code sys_config}，
 * 后台可改、约 30 秒生效；一旦合规检查/客户要求收紧，直接把对应键改成 true 即可，不必发版。</p>
 *
 * <p>只作用于管理端 HTTP 输出层（{@code /member/page|detail}）；服务间内部端点
 * （{@code /member/internal/**}）不经此器，业务拿到的仍是明文——内部调用需要完整证件号做实名认证。</p>
 */
@Component
@RequiredArgsConstructor
public class MemberPrivacyMasker {

    private final DynamicConfigService config;

    /** 单条脱敏；入参为 null 时直接返回 null（详情不存在场景）。 */
    public MemberDTO mask(MemberDTO dto) {
        if (dto == null) {
            return null;
        }
        if (config.getBoolean(PrivacyConfigKeys.MEMBER_IDCARD_MASK, false)) {
            dto.setIdCardNo(SensitiveMasker.maskCertNo(dto.getIdCardNo()));
        }
        if (config.getBoolean(PrivacyConfigKeys.MEMBER_PHONE_MASK, false)) {
            dto.setPhone(SensitiveMasker.maskPhone(dto.getPhone()));
        }
        if (config.getBoolean(PrivacyConfigKeys.MEMBER_NAME_MASK, false)) {
            dto.setName(SensitiveMasker.maskName(dto.getName()));
        }
        return dto;
    }

    /** 批量脱敏（分页），逐条复用单条口径。 */
    public List<MemberDTO> maskList(List<MemberDTO> list) {
        if (list == null) {
            return null;
        }
        list.forEach(this::mask);
        return list;
    }
}

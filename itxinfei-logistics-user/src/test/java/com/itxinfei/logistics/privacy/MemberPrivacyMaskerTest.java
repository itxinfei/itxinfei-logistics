package com.itxinfei.logistics.privacy;

import com.itxinfei.logistics.DTO.MemberDTO;
import com.itxinfei.logistics.common.config.dynamic.DynamicConfigService;
import com.itxinfei.logistics.common.config.dynamic.PrivacyConfigKeys;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 会员输出脱敏开关单测（R-user-002 配套）：验证「后台可改」的默认口径与三种掩码生效条件。
 */
class MemberPrivacyMaskerTest {

    private final DynamicConfigService config = mock(DynamicConfigService.class);
    private final MemberPrivacyMasker masker = new MemberPrivacyMasker(config);

    private MemberDTO dto() {
        MemberDTO dto = new MemberDTO();
        dto.setId("8D3E8E0CF883C4E99329AF8A29300AB6");
        dto.setName("张三丰");
        dto.setPhone("13800001234");
        dto.setIdCardNo("110101199003071234");
        return dto;
    }

    @Test
    @DisplayName("默认（未配置/ false）＝不脱敏，保持明文口径")
    void defaultIsPlaintext() {
        when(config.getBoolean(PrivacyConfigKeys.MEMBER_IDCARD_MASK, false)).thenReturn(false);
        when(config.getBoolean(PrivacyConfigKeys.MEMBER_PHONE_MASK, false)).thenReturn(false);
        when(config.getBoolean(PrivacyConfigKeys.MEMBER_NAME_MASK, false)).thenReturn(false);

        MemberDTO out = masker.mask(dto());
        assertEquals("110101199003071234", out.getIdCardNo());
        assertEquals("13800001234", out.getPhone());
        assertEquals("张三丰", out.getName());
    }

    @Test
    @DisplayName("开关打开：证件号/手机号/姓名按各自规则打码")
    void masksWhenEnabled() {
        when(config.getBoolean(PrivacyConfigKeys.MEMBER_IDCARD_MASK, false)).thenReturn(true);
        when(config.getBoolean(PrivacyConfigKeys.MEMBER_PHONE_MASK, false)).thenReturn(true);
        when(config.getBoolean(PrivacyConfigKeys.MEMBER_NAME_MASK, false)).thenReturn(true);

        MemberDTO out = masker.mask(dto());
        assertEquals("••••••••1234", out.getIdCardNo());
        assertEquals("138****1234", out.getPhone());
        // 姓名掩码：保留姓氏 + 最多两颗星
        assertEquals("张**", out.getName());
    }

    @Test
    @DisplayName("批量与判空：列表逐条处理，null 安全")
    void maskListHandlesNulls() {
        when(config.getBoolean(PrivacyConfigKeys.MEMBER_PHONE_MASK, false)).thenReturn(true);
        when(config.getBoolean(PrivacyConfigKeys.MEMBER_IDCARD_MASK, false)).thenReturn(false);
        when(config.getBoolean(PrivacyConfigKeys.MEMBER_NAME_MASK, false)).thenReturn(false);

        List<MemberDTO> out = masker.maskList(List.of(dto()));
        assertEquals("138****1234", out.get(0).getPhone());
        assertNull(masker.mask(null));
        assertNull(masker.maskList(null));
    }
}

/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：会员身份解析测试（FEAT-001 越权隔离抽测）
 */
package com.itxinfei.logistics.component;

import com.itxinfei.logistics.DTO.MemberAutoCreateDTO;
import com.itxinfei.logistics.DTO.MemberDTO;
import com.itxinfei.logistics.DTO.UserDTO;
import com.itxinfei.logistics.feign.MemberFeign;
import com.itxinfei.logistics.feign.UserClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * {@link MemberIdentityResolver} 身份链单测（FEAT-001 货主门户越权抽测的身份底座）。
 *
 * <p>口径来自组件注释与实现：网关注入 {@code userid} 头 → 查认证账号 → 取手机号 →
 * 会员 get-or-create；请求级缓存。此处把六种失败/成功口径逐一钉住，
 * 避免后续改动把「未登录放行」「无手机号建档」等口子打开。</p>
 */
@ExtendWith(MockitoExtension.class)
class MemberIdentityResolverTest {

    private static final String HEADER_USER_ID = "userid";

    @Mock
    private UserClient userClient;

    @Mock
    private MemberFeign memberFeign;

    private MemberIdentityResolver resolver;
    private MockHttpServletRequest request;

    @BeforeEach
    void setUp() {
        resolver = new MemberIdentityResolver(userClient, memberFeign);
        request = new MockHttpServletRequest();
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void requireCurrentMember_noUserHeader_throws401() {
        assertThatThrownBy(() -> resolver.requireCurrentMemberId())
                .isInstanceOf(MemberIdentityException.class)
                .satisfies(e -> assertThat(((MemberIdentityException) e).getCode()).isEqualTo(401));
    }

    @Test
    void requireCurrentMember_nonNumericUserId_throws401() {
        request.addHeader(HEADER_USER_ID, "not-a-number");
        assertThatThrownBy(() -> resolver.requireCurrentMemberId())
                .isInstanceOf(MemberIdentityException.class)
                .satisfies(e -> assertThat(((MemberIdentityException) e).getCode()).isEqualTo(401));
    }

    @Test
    void requireCurrentMember_authAccountMissing_throws401() {
        request.addHeader(HEADER_USER_ID, "1");
        given(userClient.findById(1L)).willReturn(null);

        assertThatThrownBy(() -> resolver.requireCurrentMemberId())
                .isInstanceOf(MemberIdentityException.class)
                .satisfies(e -> assertThat(((MemberIdentityException) e).getCode()).isEqualTo(401));
    }

    @Test
    void requireCurrentMember_withoutMobile_throws400() {
        request.addHeader(HEADER_USER_ID, "1");
        given(userClient.findById(1L)).willReturn(account("13800000000", false));

        assertThatThrownBy(() -> resolver.requireCurrentMemberId())
                .isInstanceOf(MemberIdentityException.class)
                .satisfies(e -> assertThat(((MemberIdentityException) e).getCode()).isEqualTo(400));
    }

    @Test
    void requireCurrentMember_memberResolveFailed_throws500() {
        request.addHeader(HEADER_USER_ID, "1");
        given(userClient.findById(1L)).willReturn(account("13800000000", true));
        given(memberFeign.getOrCreate(any(MemberAutoCreateDTO.class))).willReturn(null);

        assertThatThrownBy(() -> resolver.requireCurrentMemberId())
                .isInstanceOf(MemberIdentityException.class)
                .satisfies(e -> assertThat(((MemberIdentityException) e).getCode()).isEqualTo(500));
    }

    @Test
    void requireCurrentMember_happyPath_returnsMemberId() {
        request.addHeader(HEADER_USER_ID, "1");
        given(userClient.findById(1L)).willReturn(account("13800000000", true));
        MemberDTO member = new MemberDTO();
        member.setId("9001");
        member.setStatus(1);
        given(memberFeign.getOrCreate(any(MemberAutoCreateDTO.class))).willReturn(member);

        assertThat(resolver.requireCurrentMemberId()).isEqualTo("9001");
    }

    /**
     * 同一请求内重复解析只应查一次下游（请求级缓存），否则每多一个越权校验点就多两次远程调用。
     */
    @Test
    void requireCurrentMember_calledTwiceInSameRequest_resolvesOnce() {
        request.addHeader(HEADER_USER_ID, "1");
        given(userClient.findById(1L)).willReturn(account("13800000000", true));
        MemberDTO member = new MemberDTO();
        member.setId("9001");
        member.setStatus(1);
        given(memberFeign.getOrCreate(any(MemberAutoCreateDTO.class))).willReturn(member);

        assertThat(resolver.requireCurrentMemberId()).isEqualTo("9001");
        assertThat(resolver.requireActiveMember().getId()).isEqualTo("9001");

        verify(userClient, times(1)).findById(1L);
        verify(memberFeign, times(1)).getOrCreate(any(MemberAutoCreateDTO.class));
    }

    @Test
    void requireActiveMember_disabledMember_throws403() {
        request.addHeader(HEADER_USER_ID, "1");
        given(userClient.findById(1L)).willReturn(account("13800000000", true));
        MemberDTO member = new MemberDTO();
        member.setId("9001");
        member.setStatus(0);
        given(memberFeign.getOrCreate(any(MemberAutoCreateDTO.class))).willReturn(member);

        assertThatThrownBy(() -> resolver.requireActiveMember())
                .isInstanceOf(MemberIdentityException.class)
                .satisfies(e -> assertThat(((MemberIdentityException) e).getCode()).isEqualTo(403));
    }

    /** mobile 允许未绑手机号，auth 账号 mobile 为空用 withMobile=false 表达 */
    private UserDTO account(String mobile, boolean withMobile) {
        UserDTO user = new UserDTO();
        user.setId(1L);
        user.setName("心飞");
        user.setMobile(withMobile ? mobile : "");
        return user;
    }
}

package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.DTO.MemberDTO;
import com.itxinfei.logistics.common.utils.PageResponse;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.MemberFeign;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 管理端会员 BFF 单测（CMP-01③ / R6-4 / member:reveal）。
 *
 * <p>锁死本轮修复的两条口径：① 列表/详情手机号明文展示（内部后台业务需要）、证件号仍展示脱敏；
 * ② 明文端点 {@code /{id}/plaintext} 必须原样返回明文（否则 reveal 权限形同虚设）；
 * ③ 编辑保存时若前端回传的是打码串，必须用库中现值回填，避免把打码串写回库。</p>
 *
 * <p>纯 Mockito，不启 Spring 上下文、不触达 user 服务。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-12
 */
@ExtendWith(MockitoExtension.class)
class MemberControllerTest {

    private static final String ID = "1509";
    private static final String MOBILE = "13700000009";
    private static final String MOBILE_MASKED = "137****0009";
    private static final String ID_CARD = "110101199003070914";
    private static final String ID_CARD_MASKED = "••••••••0914";

    @Mock
    private MemberFeign memberFeign;

    @InjectMocks
    private ManagerMemberController controller;

    private static MemberDTO member(String phone, String idCardNo) {
        MemberDTO dto = new MemberDTO();
        dto.setId(ID);
        dto.setPhone(phone);
        dto.setIdCardNo(idCardNo);
        dto.setName("韩雪宁");
        dto.setStatus(1);
        return dto;
    }

    // ---------- 分页 / 详情：手机号明文，证件号脱敏 ----------

    @Test
    void page_手机号明文_证件号脱敏() {
        List<MemberDTO> items = new ArrayList<>();
        items.add(member(MOBILE, ID_CARD));
        PageResponse<MemberDTO> resp = PageResponse.<MemberDTO>builder()
                .counts(1L).page(1).pagesize(10).pages(1L).items(items)
                .build();
        when(memberFeign.page(1, 10, null, null)).thenReturn(resp);

        PageResponse<MemberDTO> result = controller.page(1, 10, null, null);

        assertEquals(MOBILE, result.getItems().get(0).getPhone());
        assertEquals(ID_CARD_MASKED, result.getItems().get(0).getIdCardNo());
        // 姓名等非敏感字段不应被改动
        assertEquals("韩雪宁", result.getItems().get(0).getName());
    }

    @Test
    void page_响应为null_返回null不抛异常() {
        when(memberFeign.page(1, 10, null, null)).thenReturn(null);
        assertNull(controller.page(1, 10, null, null));
    }

    @Test
    void page_items为null_原样返回不抛异常() {
        PageResponse<MemberDTO> resp = PageResponse.<MemberDTO>builder()
                .counts(0L).page(1).pagesize(10).pages(0L).items(null)
                .build();
        when(memberFeign.page(1, 10, null, null)).thenReturn(resp);
        assertSame(resp, controller.page(1, 10, null, null));
    }

    @Test
    void detail_手机号明文_证件号脱敏() {
        when(memberFeign.detail(ID)).thenReturn(member(MOBILE, ID_CARD));

        MemberDTO result = controller.detail(ID);

        assertEquals(MOBILE, result.getPhone());
        assertEquals(ID_CARD_MASKED, result.getIdCardNo());
    }

    @Test
    void detail_响应为null_返回null不抛异常() {
        when(memberFeign.detail(ID)).thenReturn(null);
        assertNull(controller.detail(ID));
    }

    // ---------- 明文端点：不得脱敏 ----------

    @Test
    void plaintext_明文端点_原样返回不做脱敏() {
        when(memberFeign.detail(ID)).thenReturn(member(MOBILE, ID_CARD));

        MemberDTO result = controller.plaintext(ID);

        assertEquals(MOBILE, result.getPhone());
        assertEquals(ID_CARD, result.getIdCardNo());
    }

    // ---------- 修改：打码串回填，防写坏库 ----------

    @Test
    void update_证件与手机均为打码_全部用库中现值回填() {
        MemberDTO db = member(MOBILE, ID_CARD);
        when(memberFeign.detail(ID)).thenReturn(db);
        Result ok = Result.ok();
        when(memberFeign.update(eq(ID), any(MemberDTO.class))).thenReturn(ok);

        MemberDTO incoming = member(MOBILE_MASKED, ID_CARD_MASKED);
        Result result = controller.update(ID, incoming);

        assertSame(ok, result);
        assertEquals(MOBILE, incoming.getPhone());
        assertEquals(ID_CARD, incoming.getIdCardNo());
    }

    @Test
    void update_仅手机为打码_只回填手机_证件保持提交值() {
        when(memberFeign.detail(ID)).thenReturn(member(MOBILE, ID_CARD));

        MemberDTO incoming = member(MOBILE_MASKED, "110101199003079999");
        String submittedIdCard = incoming.getIdCardNo();
        controller.update(ID, incoming);

        assertEquals(MOBILE, incoming.getPhone());
        assertEquals(submittedIdCard, incoming.getIdCardNo());
    }

    @Test
    void update_明文提交_不查库直接透传() {
        when(memberFeign.update(eq(ID), any(MemberDTO.class))).thenReturn(Result.ok());
        MemberDTO incoming = member(MOBILE, ID_CARD);

        controller.update(ID, incoming);

        verify(memberFeign, never()).detail(any());
        ArgumentCaptor<MemberDTO> captor = ArgumentCaptor.forClass(MemberDTO.class);
        verify(memberFeign).update(eq(ID), captor.capture());
        assertEquals(MOBILE, captor.getValue().getPhone());
        assertEquals(ID_CARD, captor.getValue().getIdCardNo());
    }

    @Test
    void update_打码提交但库中查无此会员_保持入参透传() {
        when(memberFeign.detail(ID)).thenReturn(null);
        when(memberFeign.update(eq(ID), any(MemberDTO.class))).thenReturn(Result.ok());

        MemberDTO incoming = member(MOBILE_MASKED, ID_CARD_MASKED);
        controller.update(ID, incoming);

        // 查不到库中现值时不臆造值：保持原入参交给下游处理
        assertEquals(MOBILE_MASKED, incoming.getPhone());
        assertEquals(ID_CARD_MASKED, incoming.getIdCardNo());
    }

    // ---------- 其余动作：纯透传 ----------

    @Test
    void save_透传并返回下游结果() {
        Result ok = Result.ok();
        when(memberFeign.save(any(MemberDTO.class))).thenReturn(ok);
        MemberDTO entity = member(MOBILE, ID_CARD);

        assertSame(ok, controller.save(entity));
    }

    @Test
    void del_disable_enable_透传并返回下游结果() {
        Result del = Result.ok();
        Result disable = Result.ok();
        Result enable = Result.ok();
        when(memberFeign.del(ID)).thenReturn(del);
        when(memberFeign.disable(ID)).thenReturn(disable);
        when(memberFeign.enable(ID)).thenReturn(enable);

        assertSame(del, controller.del(ID));
        assertSame(disable, controller.disable(ID));
        assertSame(enable, controller.enable(ID));
    }
}

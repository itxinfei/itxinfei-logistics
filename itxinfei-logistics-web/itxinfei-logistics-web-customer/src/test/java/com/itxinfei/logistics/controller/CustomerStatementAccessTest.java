/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：客户对账单归属抽测（FEAT-001 / FEAT-014）
 */
package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.component.BillAccess;
import com.itxinfei.logistics.component.BillAccessException;
import com.itxinfei.logistics.component.MemberIdentityResolver;
import com.itxinfei.logistics.feign.StatementFeign;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * {@code CustomerStatementController} 归属抽测（货主门户「账单与对账」入口）。
 *
 * <p>与 {@code BillAccessTest} 的分工：那边钉「归属组件的判定口径」，这边钉
 * 「四个按 id 接口都必须先过归属校验、列表必须带当前会员 id」，防止将来
 * 有人加新接口时绕过收口直接打 oms。</p>
 */
@ExtendWith(MockitoExtension.class)
class CustomerStatementAccessTest {

    private static final Long BILL_ID = 8888L;
    private static final String SELF = "9001";

    @Mock
    private MemberIdentityResolver memberIdentityResolver;

    @Mock
    private StatementFeign statementFeign;

    private CustomerStatementController controller() {
        BillAccess billAccess = new BillAccess(memberIdentityResolver, statementFeign);
        return new CustomerStatementController(memberIdentityResolver, billAccess, statementFeign);
    }

    private void givenSelf() {
        given(memberIdentityResolver.requireCurrentMemberId()).willReturn(SELF);
    }

    /** oms reconcile 视图：bill.customerId 决定归属 */
    private Result detail(String customerId) {
        Map<String, Object> bill = new HashMap<>();
        bill.put("id", BILL_ID);
        bill.put("customerId", customerId);
        Map<String, Object> vo = new HashMap<>();
        vo.put("bill", bill);
        return Result.ok().put("data", vo);
    }

    @Test
    void confirm_otherMemberBill_throws403_andSkipsAction() {
        givenSelf();
        given(statementFeign.detail(BILL_ID)).willReturn(detail("8002"));

        assertThatThrownBy(() -> controller().confirm(BILL_ID))
                .isInstanceOf(BillAccessException.class)
                .satisfies(e -> assertThat(((BillAccessException) e).getCode()).isEqualTo(403));

        verify(statementFeign, never()).confirm(anyLong());
    }

    @Test
    void objection_otherMemberBill_throws403_andSkipsAction() {
        givenSelf();
        given(statementFeign.detail(BILL_ID)).willReturn(detail("8002"));

        assertThatThrownBy(() -> controller().objection(BILL_ID, "金额不对"))
                .isInstanceOf(BillAccessException.class)
                .satisfies(e -> assertThat(((BillAccessException) e).getCode()).isEqualTo(403));

        verify(statementFeign, never()).objection(anyLong(), any());
    }

    @Test
    void export_otherMemberBill_throws403_andSkipsAction() {
        givenSelf();
        given(statementFeign.detail(BILL_ID)).willReturn(detail("8002"));

        assertThatThrownBy(() -> controller().export(BILL_ID))
                .isInstanceOf(BillAccessException.class)
                .satisfies(e -> assertThat(((BillAccessException) e).getCode()).isEqualTo(403));

        verify(statementFeign, never()).export(anyLong());
    }

    @Test
    void detail_otherMemberBill_throws403() {
        givenSelf();
        given(statementFeign.detail(BILL_ID)).willReturn(detail("8002"));

        assertThatThrownBy(() -> controller().detail(BILL_ID))
                .isInstanceOf(BillAccessException.class)
                .satisfies(e -> assertThat(((BillAccessException) e).getCode()).isEqualTo(403));
    }

    @Test
    void confirm_ownBill_callsDownstream() {
        givenSelf();
        given(statementFeign.detail(BILL_ID)).willReturn(detail(SELF));
        given(statementFeign.confirm(BILL_ID)).willReturn(Result.ok());

        assertThat(controller().confirm(BILL_ID)).isNotNull();
        verify(statementFeign).confirm(BILL_ID);
    }

    /**
     * 列表不走归属组件：customerId 只能取当前登录会员，前端传不了别人的 id。
     */
    @Test
    void page_alwaysUsesCurrentMemberAsCustomerId() {
        givenSelf();
        given(statementFeign.page(any(), any(), eq(SELF), any(), any(), any())).willReturn(Result.ok());

        controller().page(1, 10, null, null);

        verify(statementFeign).page(anyInt(), anyInt(), eq(SELF), any(), any(), any());
    }
}

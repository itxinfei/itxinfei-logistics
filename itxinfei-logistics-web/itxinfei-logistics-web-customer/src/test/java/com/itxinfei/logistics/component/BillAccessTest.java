/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：对账单访问校验测试（FEAT-014）
 */
package com.itxinfei.logistics.component;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.StatementFeign;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;

/**
 * {@link BillAccess} 归属校验单测（C4 Step 2.5 / FEAT-014 用例 8：客户 A 传 B 的 billId → 403）。
 *
 * <p>口径：对账单.customer_id == 当前会员 id；散客单（settle_object_id=GUEST_*）不会等于任何会员 id，
 * 天然拒绝，无需额外分支。</p>
 */
@ExtendWith(MockitoExtension.class)
class BillAccessTest {

    @Mock
    private MemberIdentityResolver memberIdentityResolver;

    @Mock
    private StatementFeign statementFeign;

    @InjectMocks
    private BillAccess billAccess;

    private Result detail(String customerId) {
        Map<String, Object> bill = new HashMap<>();
        bill.put("id", 8888L);
        bill.put("customerId", customerId);
        Map<String, Object> vo = new HashMap<>();
        vo.put("bill", bill);
        return Result.ok().put("data", vo);
    }

    @Test
    void requireOwned_sameMember_returnsView() {
        given(memberIdentityResolver.requireCurrentMemberId()).willReturn("9001");
        given(statementFeign.detail(8888L)).willReturn(detail("9001"));

        assertThat(billAccess.requireOwned(8888L)).containsKey("bill");
    }

    @Test
    void requireOwned_otherMember_throws403() {
        given(memberIdentityResolver.requireCurrentMemberId()).willReturn("9001");
        given(statementFeign.detail(8888L)).willReturn(detail("8002"));

        assertThatThrownBy(() -> billAccess.requireOwned(8888L))
                .isInstanceOf(BillAccessException.class)
                .satisfies(e -> assertThat(((BillAccessException) e).getCode()).isEqualTo(403));
    }

    @Test
    void requireOwned_guestBill_throws403() {
        // 散客结算单 settle_object_id=GUEST_*，不属任何会员，必须拒绝而不是放行
        given(memberIdentityResolver.requireCurrentMemberId()).willReturn("9001");
        given(statementFeign.detail(8888L)).willReturn(detail("GUEST_OBJECT"));

        assertThatThrownBy(() -> billAccess.requireOwned(8888L))
                .isInstanceOf(BillAccessException.class)
                .satisfies(e -> assertThat(((BillAccessException) e).getCode()).isEqualTo(403));
    }

    @Test
    void requireOwned_missingBill_throws400() {
        given(memberIdentityResolver.requireCurrentMemberId()).willReturn("9001");
        given(statementFeign.detail(8888L)).willReturn(Result.error(404, "对账单不存在"));

        assertThatThrownBy(() -> billAccess.requireOwned(8888L))
                .isInstanceOf(BillAccessException.class)
                .satisfies(e -> assertThat(((BillAccessException) e).getCode()).isEqualTo(400));
    }
}

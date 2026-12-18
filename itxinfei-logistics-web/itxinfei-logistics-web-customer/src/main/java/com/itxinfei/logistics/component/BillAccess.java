/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：对账单访问校验组件（FEAT-014）
 */
package com.itxinfei.logistics.component;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.StatementFeign;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 对账单归属收口（C4 Step 2.5）：客户 BFF 所有「按 billId 的读写」统一走这里。
 *
 * <p>判定口径：对账单.customer_id == 当前登录会员（member_info.id）。
 * 依据 {@code SettlementServiceImpl}：应收结算单 settle_object_id = order.member_id，
 * 而账单 customer_id 归集自该字段，因此账单归属即会员归属。
 * 二者不等、账单不存在一律拒绝；散客单（settle_object_id=GUEST_*）不会等于任何会员 id，天然不可见——
 * 与 Step 2.5「GUEST 不开放」一致，无需额外分支。</p>
 *
 * <p>使用方式：{@code Map<String,Object> vo = billAccess.requireOwned(billId); }
 * 拒绝时抛 {@link BillAccessException}，由 BFF advice 统一转 Result。</p>
 *
 * <p>列表接口不走本组件：{@code /statement/page} 直接把当前会员 id 作为 customerId 传下去，
 * 由 oms 侧 eq 收敛，不存在越权面。</p>
 */
@Slf4j
@Component
public class BillAccess {

    /** 越权提示全站唯一口径（与订单侧保持同一句式，便于前端统一处理） */
    private static final String DENY_MSG = "无权访问他人对账单";

    private final MemberIdentityResolver memberIdentityResolver;
    private final StatementFeign statementFeign;

    public BillAccess(MemberIdentityResolver memberIdentityResolver, StatementFeign statementFeign) {
        this.memberIdentityResolver = memberIdentityResolver;
        this.statementFeign = statementFeign;
    }

    /**
     * 取当前会员名下的对账单视图（归属校验唯一入口）。
     *
     * @param billId 对账单 ID
     * @return oms reconcile 视图（bill + settlements + 分项 + 差异）
     * @throws BillAccessException 账单不存在/远程失败 → 400；非本人账单 → 403
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> requireOwned(Long billId) {
        String memberId = memberIdentityResolver.requireCurrentMemberId();
        Result resp = statementFeign.detail(billId);
        Object data = resp == null ? null : resp.get("data");
        if (!(data instanceof Map)) {
            throw new BillAccessException(400, "对账单不存在");
        }
        Map<String, Object> vo = (Map<String, Object>) data;
        Object bill = vo.get("bill");
        String owner = bill instanceof Map ? asString(((Map<String, Object>) bill).get("customerId")) : null;
        if (!memberId.equals(owner)) {
            log.warn("[对账单] 越权访问被拒绝: id={}, memberId={}, owner={}", billId, memberId, owner);
            throw new BillAccessException(403, DENY_MSG);
        }
        return vo;
    }

    private static String asString(Object v) {
        return v == null ? null : String.valueOf(v);
    }
}

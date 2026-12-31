/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：发票访问校验组件（批 2.2 客户对账门户）
 */
package com.itxinfei.logistics.component;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.InvoiceFeign;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 发票归属收口（口径对齐 {@link BillAccess}）：oms 发票表的 customer_id == 当前登录会员。
 *
 * <p>发票由 oms {@code /invoice/apply} 生成，customer_id 取自账单归集的会员，故同一口径。
 * 拒绝时抛 {@link InvoiceAccessException}，由 BFF advice 统一转 Result。</p>
 *
 * <p>列表接口不走本组件：{@code /invoice/page} 直接把当前会员 id 作为 customerId 传下去，
 * 由 oms 侧 eq 收敛，不存在越权面。</p>
 */
@Slf4j
@Component
public class InvoiceAccess {

    /** 越权提示全站唯一口径（与订单/对账单同一句式，便于前端统一处理） */
    private static final String DENY_MSG = "无权访问他人发票";

    private final MemberIdentityResolver memberIdentityResolver;
    private final InvoiceFeign invoiceFeign;

    public InvoiceAccess(MemberIdentityResolver memberIdentityResolver, InvoiceFeign invoiceFeign) {
        this.memberIdentityResolver = memberIdentityResolver;
        this.invoiceFeign = invoiceFeign;
    }

    /**
     * 取当前会员名下的发票（归属校验唯一入口）。
     *
     * @param invoiceId 发票 ID
     * @return 发票实体（oms 出，BFF 不做二次加工）
     * @throws InvoiceAccessException 发票不存在/远程失败 → 400；非本人发票 → 403
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> requireOwned(Long invoiceId) {
        String memberId = memberIdentityResolver.requireCurrentMemberId();
        Result resp = invoiceFeign.detail(invoiceId);
        Object data = resp == null ? null : resp.get("data");
        if (!(data instanceof Map)) {
            throw new InvoiceAccessException(400, "发票不存在");
        }
        Map<String, Object> vo = (Map<String, Object>) data;
        Object owner = vo.get("customerId");
        if (!memberId.equals(owner == null ? null : String.valueOf(owner))) {
            log.warn("[发票] 越权访问被拒绝: id={}, memberId={}, owner={}", invoiceId, memberId, owner);
            throw new InvoiceAccessException(403, DENY_MSG);
        }
        return vo;
    }
}

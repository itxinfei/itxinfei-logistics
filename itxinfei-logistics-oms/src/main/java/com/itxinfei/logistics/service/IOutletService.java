package com.itxinfei.logistics.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.itxinfei.logistics.DTO.OutletArrivalDTO;
import com.itxinfei.logistics.DTO.OutletExceptionCmd;
import com.itxinfei.logistics.DTO.OutletStatsDTO;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 自提点异常件与到货/统计服务（A-6 /《108》§3.3、§3.4、§4.2）
 *
 * <p>只落 oms 自己的订单字段（{@code outlet_exception} / {@code pickup_notice_status} /
 * {@code pickup_org_id}），不跨模块改 work；异常类型一律复用现有 12 态，不新增订单状态
 * （《130》Q-V01 拍板守红线）。</p>
 *
 * @author itxinfei
 * @since 2026-12-28
 */
public interface IOutletService {

    /**
     * 拒收登记：复用现有拒收流程（8/7→9→11），并置 {@code outlet_exception=1}。
     *
     * <p>服务端校验 {@code cmd.orderId} 的 {@code pickup_org_id == cmd.operatorOrgId}，防跨网点越权登记。</p>
     */
    void reject(OutletExceptionCmd cmd);

    /**
     * 退回触发（手动）：置 {@code outlet_exception=2} + {@code pickup_notice_status=3}；
     * 按 2026-12-28 拍板不回写订单状态（状态机无 9→8 边）。
     */
    void returnTrigger(OutletExceptionCmd cmd);

    /**
     * 改址请求：改 {@code pickup_org_id} 为目标自提点并置 {@code outlet_exception=3}，订单状态不变；
     * 成功后重置通知状态并重发到件事件（2026-12-28 拍板）。
     */
    void redirect(OutletExceptionCmd cmd);

    /**
     * 破损登记：置 {@code outlet_exception=4} 并复用客服工单（86）自动建单。
     *
     * @return 新建的客服工单单号（CP 开头）
     */
    String damage(OutletExceptionCmd cmd);

    /**
     * 客户端「我的到件」分页：按登录会员最近一笔自提点订单反查所属网点后过滤。
     *
     * <p>2026-12-28 拍板（Q-V23 落地）：客户↔网点无绑定表，取「该会员最近一笔
     * delivery_mode=2 且未核销（8/9）」订单的 {@code pickup_org_id}；无则返回空页。
     * 前端不传 orgId，杜绝任意 orgId 越权。</p>
     *
     * @param memberId   会员ID（member_info.id，String 遗留口径）
     * @param statusList 状态过滤（可空=不过滤）
     */
    IPage<OutletArrivalDTO> customerArrivals(String memberId, List<Integer> statusList,
                                             Integer page, Integer pageSize);

    /**
     * 本网点到货分页（归属字段统一 {@code oms_order.pickup_org_id}）。
     *
     * @param pickupOrgId 自提点组织ID
     * @param statusList  状态过滤（可空=不过滤）
     */
    IPage<OutletArrivalDTO> arrivals(Long pickupOrgId, List<Integer> statusList, Integer page, Integer pageSize);

    /**
     * 核销统计（§3.4 四项）。
     *
     * @param start 周期起（含，可空=当天 00:00）
     * @param end   周期止（不含，可空=次日 00:00）
     */
    OutletStatsDTO stats(Long pickupOrgId, LocalDateTime start, LocalDateTime end);
}

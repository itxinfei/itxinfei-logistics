package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.common.utils.Result;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;

/**
 * 轨迹查询 Feign 客户端（指向 itxinfei-logistics-netty）。
 *
 * <p>客户小程序需要"凭订单查在途轨迹"，轨迹数据落在 itxinfei-logistics-netty 的 iot_truck_location，
 * 按运输任务 id 关联；客户侧不能直连，须经此 Feign 走内部服务调用。</p>
 */
@FeignClient(name = "itxinfei-logistics-netty")
public interface TraceFeign {

    /**
     * 按运输任务ID批量查询轨迹点。
     *
     * @param taskIds 运输任务ID列表（去重后不超过 50 个）
     * @return Result.data 为轨迹点列表，元素是通用 Map 结构（本端不依赖 itxinfei-logistics-netty 的实体类）
     */
    @GetMapping("/trace/byTasks")
    Result byTasks(@RequestParam("taskIds") List<String> taskIds);

    /**
     * 按订单号查停留点（《93》§SPEC-3.7 / M7 批次4 供给，112 全链路轨迹聚合消费）。
     *
     * <p>调用链与 {@link #byTasks} 一致：经 {@code SameTokenRequestInterceptor} 透传用户 token，
     * netty 侧除 Same-Token 外还要求登录态；归属由 netty 按会员判定
     * （管理端放行 / 司机·快递员拒绝 / 其余按 {@code oms_order.member_id} 比对），
     * BFF 侧另有 {@code OrderAccess.requireOwned} 兜底，两层同口径。</p>
     *
     * @param orderNo   订单号（oms_order.order_no）
     * @param startTime 起始时间（yyyy-MM-dd HH:mm:ss，可空=不限）
     * @param endTime   结束时间（同上，可空=不限）
     * @return Result.data 为停留点列表（升序），元素是通用 Map 结构
     */
    @GetMapping("/trace/staysByOrder")
    Result staysByOrder(@RequestParam("orderNo") String orderNo,
                        @RequestParam(value = "startTime", required = false) String startTime,
                        @RequestParam(value = "endTime", required = false) String endTime);

}

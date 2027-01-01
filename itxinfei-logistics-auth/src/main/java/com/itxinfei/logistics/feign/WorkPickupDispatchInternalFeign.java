package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.common.utils.Result;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.Map;

/**
 * work 侧派件任务内部端点 Feign（《110》§2.2 网点入库离线同步 INBOUND_ARRIVE）。
 *
 * <p>为什么需要它：快递员端在线「入自提点」是两步编排——① oms 写 {@code pickup_arrive_time}
 * ② work 把派件任务置 {@code COMPLETED} + {@code sign_status=已入自提点}（见
 * {@code CourierController#pickupArrive}）。离线队列如果只做第①步，恢复网络后就会留下
 * 「订单已入库、任务还挂在进行中」的假成功，所以第②步也必须能在离线同步里补齐。</p>
 *
 * <p>第①步复用已有的 {@link OmsOrderInternalFeign#pickupVerify} 之外的
 * {@code pickupArrive}；第②步走本接口的 work 内部端点（幂等，重试安全）。</p>
 *
 * <p>包名必须是 {@code com.itxinfei.logistics.feign}：auth 启动类的
 * {@code @EnableFeignClients(basePackages = "com.itxinfei.logistics.feign")} 只扫这个包。</p>
 *
 * <p>返回类型用 {@code Map}：auth 不依赖 work 的 domain 模块（只有 service-auth-domain），
 * 拿不到 {@code TaskPickupDispatchDTO}，按裸对象反序列化成 Map 更省依赖。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
@FeignClient(name = "itxinfei-logistics-work", path = "/pickup-dispatch-task")
public interface WorkPickupDispatchInternalFeign {

    /**
     * 按订单 + 任务类型查派件任务（work 内部端点，只返回 id/status/signStatus）。
     *
     * <p>不用公开的 {@code GET /orderId/{orderId}/{taskType}}：那是全字段查询，实体字段一多
     * 而库里漏补列就整条 500，内部链路只需要这三列。</p>
     *
     * @param orderId  订单主键
     * @param taskType 1=取件 2=派件
     * @return {@code {id, status, signStatus}}；订单无任务时返回 null
     */
    @GetMapping("/internal/by-order")
    Map<String, Object> findByOrderId(@RequestParam("orderId") Long orderId,
                                      @RequestParam("taskType") Integer taskType);

    /**
     * 入自提点：派件任务置「已完成 + 已入自提点」，幂等（重复调用返回成功）。
     *
     * @param id 派件任务id
     */
    @PutMapping("/internal/{id}/pickup-arrived")
    Result pickupArrived(@PathVariable("id") Long id);
}

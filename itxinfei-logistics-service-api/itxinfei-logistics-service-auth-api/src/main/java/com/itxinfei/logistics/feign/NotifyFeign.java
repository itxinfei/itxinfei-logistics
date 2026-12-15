package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.feign.fallback.NotifyFeignFallback;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 站内信内部 Feign（《79》卡 C / MSG-02）。
 *
 * <p>业务模块（dispatch/oms/work）在节点事件里调它把消息投到收件箱，
 * 收件人身份必须由调用方明确给出：{@code receiverType=1} 为 sys_user、{@code 2} 为 member_info。</p>
 *
 * <p>失败返回 false（fallback），调用方按"非关键路径"处理——通知投递失败不能打断主业务事务。</p>
 */
@FeignClient(value = "itxinfei-logistics-auth", fallback = NotifyFeignFallback.class)
public interface NotifyFeign {

    /**
     * 投递一条站内信（同租户同业务同节点同接收人幂等）。
     *
     * @return true=新投递；false=已投过或投递失败
     */
    @PostMapping("/internal/notify/push")
    Boolean push(@RequestParam("receiverType") Integer receiverType,
                 @RequestParam("receiverId") Long receiverId,
                 @RequestParam("type") Integer type,
                 @RequestParam("businessType") String businessType,
                 @RequestParam("businessId") Long businessId,
                 @RequestParam(value = "node", required = false) String node,
                 @RequestParam("title") String title,
                 @RequestParam(value = "content", required = false) String content,
                 @RequestParam(value = "ackRequired", required = false) Boolean ackRequired);
}

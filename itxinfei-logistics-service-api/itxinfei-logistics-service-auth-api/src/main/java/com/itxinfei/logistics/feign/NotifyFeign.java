package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.feign.dto.AuthPageResult;
import com.itxinfei.logistics.feign.dto.NotifyRecordDTO;
import com.itxinfei.logistics.feign.fallback.NotifyFeignFallback;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.PathVariable;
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

    /**
     * 按角色广播站内信（111《111》§SPEC-3.2：补贴月结完成通知）。
     *
     * <p>调用方只给角色 code（如 {@code FINANCE}），成员解析与"财务无人回退 ADMIN"都在 auth 内部完成，
     * 业务模块不需要知道有哪些人。幂等口径同 {@link #push}：同租户同业务同主键同节点同接收人只投一次。</p>
     *
     * @return 实际新投递条数；auth 不可用时降级返回 0
     */
    @PostMapping("/internal/notify/push-to-role")
    Integer pushToRole(@RequestParam("roleCode") String roleCode,
                       @RequestParam("type") Integer type,
                       @RequestParam("businessType") String businessType,
                       @RequestParam("businessId") Long businessId,
                       @RequestParam(value = "node", required = false) String node,
                       @RequestParam("title") String title,
                       @RequestParam(value = "content", required = false) String content,
                       @RequestParam(value = "ackRequired", required = false) Boolean ackRequired);

    /**
     * 我的站内信分页（MSG-01 消息中心合并用；用户身份由公共拦截器透传 userid 头）。
     * readFlag 0 未读 / 1 已读，type 1 订单节点 / 2 调度指令 / 3 系统，均可不传。
     */
    @GetMapping("/notify/page")
    AuthPageResult<NotifyRecordDTO> page(@RequestParam("pageNum") long pageNum,
                                         @RequestParam("pageSize") long pageSize,
                                         @RequestParam(value = "readFlag", required = false) Integer readFlag,
                                         @RequestParam(value = "type", required = false) Integer type);

    /**
     * 单条站内信已读。
     */
    @PutMapping("/notify/{id}/read")
    void read(@PathVariable("id") Long id);

    /**
     * 当前用户未读站内信条数。
     */
    @GetMapping("/notify/unread-count")
    Long unreadCount();
}

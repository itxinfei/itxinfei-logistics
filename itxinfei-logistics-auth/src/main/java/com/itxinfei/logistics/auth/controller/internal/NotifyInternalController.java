package com.itxinfei.logistics.auth.controller.internal;

import com.itxinfei.logistics.auth.common.v1.PageResult;
import com.itxinfei.logistics.auth.entity.SysNotifyRecord;
import com.itxinfei.logistics.auth.service.v1.NotifyService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 站内信内部端点（《79》卡 C / MSG-01、MSG-02）。
 *
 * <p>安全口径与其他 /internal/** 一致：网关不注册该路由、Sa-Token 已放行、仅内网 Feign 可达。
 * 因此这里**不依赖登录态**，接收人 identity 必须由调用方显式传入——BFF 必须先解析出会员身份再调，
 * 禁止把前端传来的 memberId 原样透传。</p>
 *
 * <p>返回值一律裸对象（不包 Result），供 Feign 直接反序列化。</p>
 */
@RestController
@RequestMapping("/internal/notify")
@RequiredArgsConstructor
public class NotifyInternalController {

    private final NotifyService notifyService;

    /**
     * 投递站内信（业务侧：订单节点、调度指令）。
     *
     * @param receiverType 1=用户(sys_user) 2=会员(member_info)
     * @return true=新投递；false=幂等命中（已投过）
     */
    @PostMapping("/push")
    public Boolean push(@RequestParam("receiverType") Integer receiverType,
                        @RequestParam("receiverId") Long receiverId,
                        @RequestParam(value = "type", defaultValue = "1") Integer type,
                        @RequestParam("businessType") String businessType,
                        @RequestParam(value = "businessId", defaultValue = "0") Long businessId,
                        @RequestParam(value = "node", required = false) String node,
                        @RequestParam("title") String title,
                        @RequestParam(value = "content", required = false) String content,
                        @RequestParam(value = "ackRequired", defaultValue = "false") Boolean ackRequired) {
        return notifyService.push(receiverType, receiverId, type, businessType, businessId,
                node, title, content, Boolean.TRUE.equals(ackRequired));
    }

    /**
     * 按角色广播站内信（111《111》§SPEC-3.2：补贴月结完成通知）。
     *
     * <p>业务侧（dispatch 的月结 Job）只知道角色 code，成员解析在 auth 内部完成；
     * 角色下无用户时回退 ADMIN 成员，返回实际新投递条数。</p>
     */
    @PostMapping("/push-to-role")
    public Integer pushToRole(@RequestParam("roleCode") String roleCode,
                              @RequestParam(value = "type", defaultValue = "3") Integer type,
                              @RequestParam("businessType") String businessType,
                              @RequestParam(value = "businessId", defaultValue = "0") Long businessId,
                              @RequestParam(value = "node", required = false) String node,
                              @RequestParam("title") String title,
                              @RequestParam(value = "content", required = false) String content,
                              @RequestParam(value = "ackRequired", defaultValue = "false") Boolean ackRequired) {
        return notifyService.pushToRoleCode(roleCode, type, businessType, businessId,
                node, title, content, Boolean.TRUE.equals(ackRequired));
    }

    /** 会员消息分页（客户 H5 通过 web-customer BFF 调用） */
    @GetMapping("/member/{memberId}/page")
    public PageResult<SysNotifyRecord> memberPage(@PathVariable("memberId") Long memberId,
                                                  @RequestParam(value = "pageNum", defaultValue = "1") long pageNum,
                                                  @RequestParam(value = "pageSize", defaultValue = "10") long pageSize,
                                                  @RequestParam(value = "readFlag", required = false) Integer readFlag,
                                                  @RequestParam(value = "type", required = false) Integer type) {
        return notifyService.memberPage(memberId, pageNum, pageSize, readFlag, type);
    }

    /** 会员未读数 */
    @GetMapping("/member/{memberId}/unread-count")
    public Long memberUnreadCount(@PathVariable("memberId") Long memberId) {
        return notifyService.memberUnreadCount(memberId);
    }

    /** 会员单条已读 */
    @PutMapping("/member/{id}/read")
    public void memberRead(@PathVariable("id") Long id, @RequestParam("memberId") Long memberId) {
        notifyService.memberRead(id, memberId);
    }

    /** 会员全部已读，返回影响条数 */
    @PutMapping("/member/read-all")
    public Integer memberReadAll(@RequestParam("memberId") Long memberId) {
        return notifyService.memberReadAll(memberId);
    }

    /** 会员回执确认 */
    @PutMapping("/member/{id}/ack")
    public void memberAck(@PathVariable("id") Long id, @RequestParam("memberId") Long memberId) {
        notifyService.memberAck(id, memberId);
    }
}

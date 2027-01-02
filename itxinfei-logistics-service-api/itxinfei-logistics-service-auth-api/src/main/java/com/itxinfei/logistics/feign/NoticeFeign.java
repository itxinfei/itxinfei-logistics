package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.feign.dto.AuthPageResult;
import com.itxinfei.logistics.feign.dto.NoticeItemDTO;
import com.itxinfei.logistics.feign.fallback.NoticeFeignFallback;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 公告 Feign（MSG-01 消息中心合并用）。
 *
 * <p>读 auth {@code GET /notices/my}（登录用户可见的已发布公告 + 按当前用户 sys_notice_read 的已读标记）；
 * 用户身份与租户由公共 Feign 拦截器透传 userid/tenantId 头，auth 端直接取上下文。</p>
 *
 * <p>返回类型是拆包后的 data（{@code ResultUnwrapHttpMessageConverter} 对 auth v1 字符串码
 * "00000" 放行并剥壳）；auth 不可用时走 fallback 返回 null。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@FeignClient(value = "itxinfei-logistics-auth", contextId = "noticeFeign", fallback = NoticeFeignFallback.class)
public interface NoticeFeign {

    /**
     * 我的公告分页（已发布、当前用户可见，含 isRead 标记）。
     */
    @GetMapping("/notices/my")
    AuthPageResult<NoticeItemDTO> myPage(@RequestParam("pageNum") long pageNum,
                                         @RequestParam("pageSize") long pageSize,
                                         @RequestParam(value = "title", required = false) String title);
}

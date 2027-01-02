package com.itxinfei.logistics.feign.fallback;

import com.itxinfei.logistics.feign.NoticeFeign;
import com.itxinfei.logistics.feign.dto.AuthPageResult;
import com.itxinfei.logistics.feign.dto.NoticeItemDTO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 公告 Feign 熔断降级（MSG-01 消息中心合并用）。
 *
 * <p>消息中心为展示型查询：auth 不可用时公告段降级为 null（调用方按空段处理），合并视图仍能展示站内信段。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@Slf4j
@Component
public class NoticeFeignFallback implements NoticeFeign {

    @Override
    public AuthPageResult<NoticeItemDTO> myPage(long pageNum, long pageSize, String title) {
        log.warn("[公告降级] auth 不可用，公告段返回 null: pageNum={}, pageSize={}", pageNum, pageSize);
        return null;
    }
}

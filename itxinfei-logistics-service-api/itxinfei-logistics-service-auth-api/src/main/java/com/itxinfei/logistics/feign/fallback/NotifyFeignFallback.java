package com.itxinfei.logistics.feign.fallback;

import com.itxinfei.logistics.feign.NotifyFeign;
import com.itxinfei.logistics.feign.dto.AuthPageResult;
import com.itxinfei.logistics.feign.dto.NotifyRecordDTO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 站内信 Feign 熔断降级。
 *
 * <p>通知属非关键路径：auth 不可用时返回 false 并打警告，绝不让业务事务因"消息没投出去"而回滚。
 * 失败的消息不回补（未做 outbox），需要时可从业务事件重新触发。</p>
 */
@Slf4j
@Component
public class NotifyFeignFallback implements NotifyFeign {

    @Override
    public Boolean push(Integer receiverType, Long receiverId, Integer type, String businessType,
                        Long businessId, String node, String title, String content, Boolean ackRequired) {
        log.warn("[站内信降级] auth 不可用，消息未投递: receiverType={}, receiverId={}, businessType={}, businessId={}, node={}",
                receiverType, receiverId, businessType, businessId, node);
        return false;
    }

    @Override
    public Integer pushToRole(String roleCode, Integer type, String businessType, Long businessId,
                              String node, String title, String content, Boolean ackRequired) {
        log.warn("[站内信降级] auth 不可用，按角色广播未投递: roleCode={}, businessType={}, businessId={}, node={}",
                roleCode, businessType, businessId, node);
        return 0;
    }

    @Override
    public AuthPageResult<NotifyRecordDTO> page(long pageNum, long pageSize, Integer readFlag, Integer type) {
        log.warn("[站内信降级] auth 不可用，站内信段返回 null: pageNum={}, pageSize={}", pageNum, pageSize);
        return null;
    }

    @Override
    public void read(Long id) {
        // 已读是写操作，静默丢失败会让用户以为已读成功——上抛由全局异常处理器转 500 提示重试
        throw new IllegalStateException("[站内信降级] auth 不可用，已读标记未生效: id=" + id);
    }

    @Override
    public Long unreadCount() {
        log.warn("[站内信降级] auth 不可用，未读数返回 0");
        return 0L;
    }
}

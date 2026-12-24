package com.itxinfei.logistics.auth.service.internal;

import com.itxinfei.logistics.auth.config.CacheConfig;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 权限链缓存的「事务提交后清理」执行器（C-2）。
 *
 * <p>为什么不能直接用 {@code @CacheEvict}：该注解没有「事务提交后」语义，默认在方法返回时
 * （事务提交前）就清缓存。从清完到提交之间存在窗口，并发读请求此刻回源会读到尚未提交的旧值，
 * 并把旧值重新灌回缓存——权限被收回/变更后，旧权限可能在缓存里存活到下一次权限变更才失效。</p>
 *
 * <p>本组件把清理动作登记到 {@link TransactionSynchronization#afterCommit()}，
 * 事务真正提交后才清；无事务上下文时（如单条 SQL 的自动提交场景）退化为立即清理。
 * 仅用于带 {@code @Transactional} 的权限链写方法；无事务的写入口仍用 {@code @CacheEvict} 即可。</p>
 */
@Component
public class PermCacheEvictor {

    /** 与 {@link CacheConfig} 中权限链相关的四个缓存名保持一致 */
    private static final String[] PERM_CACHE_NAMES = {
            CacheConfig.CACHE_PERMS,
            CacheConfig.CACHE_ROLES,
            CacheConfig.CACHE_AUTH_MENU_IDS,
            CacheConfig.CACHE_SUPER_ADMIN
    };

    private final CacheManager cacheManager;

    public PermCacheEvictor(CacheManager cacheManager) {
        this.cacheManager = cacheManager;
    }

    /**
     * 事务提交后清空权限链缓存；当前线程无事务时立即清空。
     */
    public void evictAfterCommit() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    clearNow();
                }
            });
        } else {
            clearNow();
        }
    }

    /**
     * 立即清空权限链缓存（供手工补偿调用）。
     */
    public void clearNow() {
        for (String name : PERM_CACHE_NAMES) {
            Cache cache = cacheManager.getCache(name);
            if (cache != null) {
                cache.clear();
            }
        }
    }
}

package com.itxinfei.logistics.auth.service.internal;

import com.itxinfei.logistics.auth.config.CacheConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 权限链缓存「事务提交后清理」测试（C-2）
 *
 * <p>核心断言：有事务时清理动作必须等到 afterCommit 才执行——
 * 提交前清缓存会让并发读把未提交的旧值回灌缓存。</p>
 */
public class PermCacheEvictorTest {

    private CacheManager cacheManager;
    private Cache permsCache;
    private Cache rolesCache;
    private Cache menuIdsCache;
    private Cache superAdminCache;
    private PermCacheEvictor evictor;

    @BeforeEach
    public void setUp() {
        cacheManager = mock(CacheManager.class);
        permsCache = mock(Cache.class);
        rolesCache = mock(Cache.class);
        menuIdsCache = mock(Cache.class);
        superAdminCache = mock(Cache.class);
        when(cacheManager.getCache(CacheConfig.CACHE_PERMS)).thenReturn(permsCache);
        when(cacheManager.getCache(CacheConfig.CACHE_ROLES)).thenReturn(rolesCache);
        when(cacheManager.getCache(CacheConfig.CACHE_AUTH_MENU_IDS)).thenReturn(menuIdsCache);
        when(cacheManager.getCache(CacheConfig.CACHE_SUPER_ADMIN)).thenReturn(superAdminCache);
        evictor = new PermCacheEvictor(cacheManager);
    }

    @AfterEach
    public void tearDown() {
        // clear() 不要求同步处于激活态，避免无事务用例在收尾时抛 IllegalState
        TransactionSynchronizationManager.clear();
    }

    @Test
    @DisplayName("clearNow：四个权限链缓存逐一清空")
    public void testClearNowClearsAllFourCaches() {
        evictor.clearNow();

        verify(permsCache, times(1)).clear();
        verify(rolesCache, times(1)).clear();
        verify(menuIdsCache, times(1)).clear();
        verify(superAdminCache, times(1)).clear();
    }

    @Test
    @DisplayName("无事务上下文：立即清空，不等提交")
    public void testWithoutTransactionClearsImmediately() {
        evictor.evictAfterCommit();

        verify(permsCache, times(1)).clear();
    }

    @Test
    @DisplayName("有事务：提交前不动缓存，afterCommit 后才清")
    public void testWithTransactionDefersUntilAfterCommit() {
        TransactionSynchronizationManager.initSynchronization();

        evictor.evictAfterCommit();
        verify(permsCache, never()).clear();
        verify(rolesCache, never()).clear();

        List<TransactionSynchronization> syncs = TransactionSynchronizationManager.getSynchronizations();
        for (TransactionSynchronization s : syncs) {
            s.afterCommit();
        }

        verify(permsCache, times(1)).clear();
        verify(rolesCache, times(1)).clear();
        verify(menuIdsCache, times(1)).clear();
        verify(superAdminCache, times(1)).clear();
    }
}

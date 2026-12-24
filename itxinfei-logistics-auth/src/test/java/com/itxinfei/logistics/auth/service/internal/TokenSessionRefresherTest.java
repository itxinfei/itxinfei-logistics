package com.itxinfei.logistics.auth.service.internal;

import com.itxinfei.logistics.auth.config.StpInterfaceImpl;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * token-session 授权刷新时机测试。
 *
 * <p>核心断言：写事务内必须等 afterCommit 才刷新会话——提交前刷新会读到未提交的授权，
 * 一旦回滚，BFF 会话里留下的就是库中并不存在的权限。</p>
 */
public class TokenSessionRefresherTest {

    @AfterEach
    void tearDown() {
        // clear() 不要求同步处于激活态，避免无事务用例收尾抛 IllegalState
        TransactionSynchronizationManager.clear();
    }

    /** 真实对象包一层 spy，屏蔽 Sa-Token 静态调用，只观测 refreshUsers 是否被触发 */
    private TokenSessionRefresher spyRefresher() {
        TokenSessionRefresher real = new TokenSessionRefresher(mock(StpInterfaceImpl.class));
        TokenSessionRefresher spy = spy(real);
        doNothing().when(spy).refreshUsers(any());
        return spy;
    }

    @Test
    @DisplayName("有事务：刷新登记到 afterCommit，提交前不执行")
    void testRefreshDeferredUntilAfterCommit() {
        TokenSessionRefresher refresher = spyRefresher();
        TransactionSynchronizationManager.initSynchronization();

        refresher.refreshUsersAfterCommit(List.of(1L, 2L));

        verify(refresher, never()).refreshUsers(any());
        for (TransactionSynchronization s : TransactionSynchronizationManager.getSynchronizations()) {
            s.afterCommit();
        }

        verify(refresher, times(1)).refreshUsers(List.of(1L, 2L));
    }

    @Test
    @DisplayName("无事务上下文：立即刷新（单条自动提交场景）")
    void testWithoutTransactionRefreshesImmediately() {
        TokenSessionRefresher refresher = spyRefresher();

        refresher.refreshUsersAfterCommit(List.of(3L));

        verify(refresher, times(1)).refreshUsers(List.of(3L));
    }

    @Test
    @DisplayName("空用户集合：不登记也不同步刷新")
    void testEmptyUserIdsIgnored() {
        TokenSessionRefresher refresher = spyRefresher();
        TransactionSynchronizationManager.initSynchronization();

        refresher.refreshUsersAfterCommit(List.of());

        verify(refresher, never()).refreshUsers(any());
    }
}

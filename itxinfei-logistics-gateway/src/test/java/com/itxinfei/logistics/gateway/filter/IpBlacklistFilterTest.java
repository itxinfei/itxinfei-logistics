package com.itxinfei.logistics.gateway.filter;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * IpBlacklistFilter 刷新单飞（R-gateway-003）单测。
 *
 * <p>只覆盖「本次请求能不能真正拉取名单」的判定语义：首次必拉、周期内不拉、到期再拉、
 * 已有在途刷新时让路、释放后可再次拉取。{@code shouldRefresh} 不触达 Redis，故不 mock。</p>
 */
class IpBlacklistFilterTest {

    private static final long INTERVAL_MILLIS = 30_000L;

    private static IpBlacklistFilter newFilter() {
        // 本测试只调 shouldRefresh，不触达 Redis，构造参数传 null 即可
        return new IpBlacklistFilter(null);
    }

    private static void setState(IpBlacklistFilter filter, String name, Object value) throws Exception {
        Field field = IpBlacklistFilter.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(filter, value);
    }

    private static boolean refreshing(IpBlacklistFilter filter) throws Exception {
        Field field = IpBlacklistFilter.class.getDeclaredField("refreshing");
        field.setAccessible(true);
        return ((AtomicBoolean) field.get(filter)).get();
    }

    @Test
    void firstRequestAcquiresRefresh() throws Exception {
        IpBlacklistFilter filter = newFilter();
        assertTrue(filter.shouldRefresh(1_000L, INTERVAL_MILLIS));
        assertTrue(refreshing(filter), "抢到锁后 refreshing 必须置 true");
    }

    @Test
    void withinIntervalDoesNotRefresh() throws Exception {
        IpBlacklistFilter filter = newFilter();
        setState(filter, "loadedOnce", true);
        setState(filter, "lastRefreshMillis", 1_000L);

        assertFalse(filter.shouldRefresh(1_000L + INTERVAL_MILLIS - 1, INTERVAL_MILLIS));
        assertFalse(refreshing(filter), "未抢锁不得改动 refreshing");
    }

    @Test
    void expiredIntervalAcquiresRefresh() throws Exception {
        IpBlacklistFilter filter = newFilter();
        setState(filter, "loadedOnce", true);
        setState(filter, "lastRefreshMillis", 1_000L);

        assertTrue(filter.shouldRefresh(1_000L + INTERVAL_MILLIS, INTERVAL_MILLIS),
                "恰好到达刷新周期应重新拉取");
    }

    @Test
    void concurrentRequestYieldsWhileRefreshInFlight() throws Exception {
        IpBlacklistFilter filter = newFilter();
        setState(filter, "loadedOnce", true);
        setState(filter, "lastRefreshMillis", 1_000L);
        setState(filter, "refreshing", new AtomicBoolean(true));

        // 已到期，但已有刷新在途 → 让路，直接用当前缓存判定
        assertFalse(filter.shouldRefresh(1_000L + INTERVAL_MILLIS, INTERVAL_MILLIS));
        assertTrue(refreshing(filter), "在途标记不得被未抢锁者改写");
    }

    @Test
    void acquireAgainAfterRelease() throws Exception {
        IpBlacklistFilter filter = newFilter();
        assertTrue(filter.shouldRefresh(1_000L, INTERVAL_MILLIS));
        // doFinally 复位
        setState(filter, "refreshing", new AtomicBoolean(false));
        setState(filter, "loadedOnce", true);
        setState(filter, "lastRefreshMillis", 1_000L);

        assertTrue(filter.shouldRefresh(1_000L + INTERVAL_MILLIS, INTERVAL_MILLIS),
                "释放后到期的下一次请求应能再抢到锁");
    }
}

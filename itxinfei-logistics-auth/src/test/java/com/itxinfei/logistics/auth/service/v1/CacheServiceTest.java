package com.itxinfei.logistics.auth.service.v1;

import com.itxinfei.logistics.auth.common.BizException;
import com.itxinfei.logistics.auth.common.v1.CacheClearResultVO;
import com.itxinfei.logistics.auth.common.v1.CacheInfoVO;
import com.itxinfei.logistics.auth.common.v1.CacheKeyVO;
import com.itxinfei.logistics.auth.common.v1.CacheNamespaceVO;
import com.itxinfei.logistics.auth.common.v1.CacheValueVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.RedisSystemException;
import org.springframework.data.redis.connection.DataType;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.DefaultTypedTuple;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.ListOperations;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.SetOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.ZSetOperations;

import java.util.List;
import java.util.Map;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 缓存管理服务单测（Redis SCAN/INFO 运维页）：分页参数兜底、扫描上限截断、
 * INFO 指标解析容错、命名空间聚合口径（Authorization 归并、Redisson 内部键不下发、裸 global 不误保护）。
 *
 * <p>只锁 dev 运维页可见行为与"不误伤受保护键"的安全口径，不连真 Redis。</p>
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("缓存管理服务")
class CacheServiceTest {

    @Mock
    private StringRedisTemplate redis;

    private CacheService service;

    @BeforeEach
    void setUp() {
        service = new CacheService(redis);
    }

    // ---------- 样本与工具 ----------

    /** 造一个顺序吐键的假 Cursor（try-with-resources 的 close 由 mock 承担） */
    @SuppressWarnings("unchecked")
    private Cursor<String> cursorOf(String... keys) {
        Cursor<String> cursor = mock(Cursor.class);
        int[] idx = {0};
        when(cursor.hasNext()).thenAnswer(inv -> idx[0] < keys.length);
        when(cursor.next()).thenAnswer(inv -> keys[idx[0]++]);
        return cursor;
    }

    /**
     * 模拟 pipeline 批量取类型/TTL：按调用顺序交替返回（P1 #11 后 page/info 各取一次）。
     * mock 不真正执行 callback，仅按「先类型、后 TTL」的固定顺序回放结果。
     */
    @SuppressWarnings("unchecked")
    private void stubPipeline(String[] types, Long[] ttls) {
        int[] call = {0};
        when(redis.executePipelined(any(RedisCallback.class))).thenAnswer(inv -> {
            int c = call[0]++;
            return c % 2 == 0 ? java.util.Arrays.asList(types) : java.util.Arrays.asList(ttls);
        });
    }

    private Properties infoProps() {
        Properties p = new Properties();
        p.setProperty("redis_version", "7.2.4");
        p.setProperty("uptime_in_seconds", "3600");
        p.setProperty("connected_clients", "abc"); // 非数字 → 容错为 0
        p.setProperty("used_memory", "1024");
        p.setProperty("used_memory_human", "1.0K");
        p.setProperty("maxmemory_human", "0");
        return p;
    }

    // ---------- page ----------

    @Test
    @DisplayName("page：扫描键带类型/TTL，分页按页大小切；pattern 去空白")
    void testPageReturnsTypedKeys() {
        Cursor<String> cursor = cursorOf("user:a", "user:b", "user:c");
        when(redis.scan(any(ScanOptions.class))).thenReturn(cursor);
        // P1 #11：类型/TTL 走 pipeline 批量取（先类型后 TTL）
        stubPipeline(new String[]{"string", "hash", "set"}, new Long[]{10L, 20L, -1L});

        var result = service.page(1, 2, "  user:*  ");

        assertEquals(3L, result.getTotal());
        assertEquals(2, result.getList().size());
        CacheKeyVO first = result.getList().get(0);
        assertEquals("user:a", first.getKey());
        assertEquals("string", first.getType());
        assertEquals(10L, first.getTtl());
        assertEquals("hash", result.getList().get(1).getType());
    }

    @Test
    @DisplayName("page：非法分页参数兜底（页码<1、页大小越界回退默认 10）；偏移越界钳到末尾")
    void testPageParamFallback() {
        // 两次 page 各自触发一次 SCAN，每次返回全新 cursor（同一 cursor 会被耗尽）
        when(redis.scan(any(ScanOptions.class))).thenAnswer(inv -> cursorOf("k1", "k2", "k3"));
        stubPipeline(new String[]{"string", "string", "string"}, new Long[]{-1L, -1L, -1L});

        // pageNum=-1 → 1；pageSize=9999 > 200 → 回退 10 → 3 条全部返回
        var fallback = service.page(-1, 9999, null);
        assertEquals(3L, fallback.getTotal());
        assertEquals(3, fallback.getList().size());

        // 偏移越界：pageNum=99 → offset=980 > 3 → 钳到末尾，空页
        var beyond = service.page(99, 10, null);
        assertEquals(3L, beyond.getTotal());
        assertTrue(beyond.getList().isEmpty());
    }

    @Test
    @DisplayName("page：采样达到 2000 上限即截断，不再继续取键")
    void testPageScanLimitTruncates() {
        Cursor<String> endless = mock(Cursor.class);
        int[] idx = {0};
        when(endless.hasNext()).thenAnswer(inv -> idx[0] < 2001);
        when(endless.next()).thenAnswer(inv -> "k" + (idx[0]++));
        when(redis.scan(any(ScanOptions.class))).thenReturn(endless);
        // 2000 个键只切第一页 10 条，故 pipeline 只需回放 10 组
        stubPipeline(java.util.Collections.nCopies(10, "string").toArray(new String[0]),
                java.util.Collections.nCopies(10, -1L).toArray(new Long[0]));

        var result = service.page(1, 10, null);

        assertEquals(2000L, result.getTotal());
        assertEquals(10, result.getList().size());
        assertEquals("k0", result.getList().get(0).getKey());
    }

    // ---------- info ----------

    @Test
    @DisplayName("info：INFO/DBSIZE 解析（缺失/非数字容错为 0），类型分布按数量降序")
    void testInfoParsesAndAggregates() {
        Cursor<String> cursor = cursorOf("k1", "k2", "k3");
        when(redis.scan(any(ScanOptions.class))).thenReturn(cursor);
        stubPipeline(new String[]{"string", "hash", "string"}, new Long[]{null, null, null});

        // execute 两次：先 INFO（Properties），后 DBSIZE（Long）
        int[] call = {0};
        doAnswer(inv -> {
            RedisCallback<Object> cb = inv.getArgument(0);
            call[0]++;
            org.springframework.data.redis.connection.RedisConnection conn =
                    mock(org.springframework.data.redis.connection.RedisConnection.class);
            if (call[0] == 1) {
                when(conn.info()).thenReturn(infoProps());
            } else {
                when(conn.dbSize()).thenReturn(7L);
            }
            return cb.doInRedis(conn);
        }).when(redis).execute(any(RedisCallback.class));

        CacheInfoVO vo = service.info();

        assertEquals("7.2.4", vo.getRedisVersion());
        assertEquals(3600L, vo.getUptimeSeconds());
        assertEquals(0L, vo.getConnectedClients()); // 非数字容错
        assertEquals(1024L, vo.getUsedMemoryBytes());
        assertEquals("1.0K", vo.getUsedMemoryHuman());
        assertEquals(7L, vo.getDbSize());
        assertEquals(2, vo.getTypeDistribution().size());
        assertEquals("string", vo.getTypeDistribution().get(0).getType());
        assertEquals(2L, vo.getTypeDistribution().get(0).getCount());
        assertEquals("hash", vo.getTypeDistribution().get(1).getType());
    }

    // ---------- namespaces ----------

    @Test
    @DisplayName("namespaces：按首段聚合、Authorization 归并两段、无冒号跳过；Redisson 前缀不下发、裸 global 放行")
    void testNamespacesGroupingAndProtection() {
        Cursor<String> cursor = cursorOf(
                "user:1", "user:2",
                "Authorization:login:token:t1", "Authorization:login:token:t2",
                "toplevel",
                "redisson_lock:1",
                "{redisson_x}:a",
                "global:rate_limit:1");
        when(redis.scan(any(ScanOptions.class))).thenReturn(cursor);

        List<CacheNamespaceVO> list = service.namespaces();

        // 只剩 user / Authorization:login / global，按数量降序（同数保持出现序）
        assertEquals(3, list.size());
        assertEquals("user", list.get(0).getPrefix());
        assertEquals(2L, list.get(0).getCount());
        assertEquals("user:*", list.get(0).getPattern());
        assertEquals("Authorization:login", list.get(1).getPrefix());
        assertEquals("global", list.get(2).getPrefix());
        assertEquals(1L, list.get(2).getCount());
        assertTrue(list.stream().noneMatch(v -> v.getPrefix().toLowerCase().startsWith("redisson")
                || v.getPrefix().toLowerCase().startsWith("{redisson")));
    }

    // ---------- value ----------

    /** 造一个顺序吐元素的容器假 Cursor（hash/list/set/zset 预览共用） */
    @SuppressWarnings("unchecked")
    private <T> Cursor<T> containerCursorOf(T... items) {
        Cursor<T> cursor = mock(Cursor.class);
        int[] idx = {0};
        when(cursor.hasNext()).thenAnswer(inv -> idx[0] < items.length);
        when(cursor.next()).thenAnswer(inv -> items[idx[0]++]);
        return cursor;
    }

    @Test
    @DisplayName("value：缺 key / NONE 类型一律拒绝；短 string 原样返回")
    void testValueGuardsAndShortString() {
        BizException blank = assertThrows(BizException.class, () -> service.value("  "));
        assertTrue(blank.getMessage().contains("缺少 key"));

        when(redis.type("gone")).thenReturn(DataType.NONE);
        BizException none = assertThrows(BizException.class, () -> service.value("gone"));
        assertTrue(none.getMessage().contains("键不存在或已过期"));

        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(valueOps);
        when(redis.type("k:string")).thenReturn(DataType.STRING);
        when(redis.getExpire("k:string")).thenReturn(120L);
        when(valueOps.get("k:string")).thenReturn("hello");

        CacheValueVO vo = service.value("k:string");
        assertEquals("string", vo.getType());
        assertEquals(120L, vo.getTtl());
        assertTrue(vo.isSupported());
        assertFalse(vo.isTruncated());
        assertEquals("hello", vo.getStringValue());
        assertEquals(5L, vo.getTotalSize());
    }

    @Test
    @DisplayName("value：string 超 4096 字节按 UTF-8 字符边界截断，不产生替换字符")
    void testValueStringTruncatesOnBoundary() {
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(valueOps);
        when(redis.type("big")).thenReturn(DataType.STRING);
        when(redis.getExpire("big")).thenReturn(-1L);
        String v = "界".repeat(1500); // 4500 字节 > 4096
        when(valueOps.get("big")).thenReturn(v);

        CacheValueVO vo = service.value("big");

        assertTrue(vo.isTruncated());
        assertEquals(4500L, vo.getTotalSize());
        // 4096 / 3 = 1365 余 1 字节残片，IGNORE 丢弃残片 → 1365 个完整汉字
        assertEquals(1365, vo.getStringValue().length());
        assertFalse(vo.getStringValue().contains("\uFFFD"));
    }

    @Test
    @DisplayName("value：hash/list/set/zset 按容器类型预览，总数与截断标记正确")
    void testValueContainerPreviews() {
        // hash：150 项取前 100 → truncated=true
        HashOperations<String, Object, Object> hashOps = mock(HashOperations.class);
        when(redis.opsForHash()).thenReturn(hashOps);
        when(redis.type("h")).thenReturn(DataType.HASH);
        when(redis.getExpire("h")).thenReturn(-1L);
        when(hashOps.size("h")).thenReturn(150L);
        @SuppressWarnings({"unchecked", "rawtypes"})
        Cursor<Map.Entry<Object, Object>> hashCursor = mock(Cursor.class);
        Map.Entry[] hashItems = {Map.entry("f1", "v1"), Map.entry("f2", "v2")};
        int[] hidx = {0};
        when(hashCursor.hasNext()).thenAnswer(inv -> hidx[0] < hashItems.length);
        when(hashCursor.next()).thenAnswer(inv -> hashItems[hidx[0]++]);
        when(hashOps.scan(eq("h"), any(ScanOptions.class))).thenReturn(hashCursor);

        CacheValueVO hash = service.value("h");
        assertEquals("hash", hash.getType());
        assertEquals(150L, hash.getTotalSize());
        assertTrue(hash.isTruncated());
        assertEquals("f1", hash.getEntries().get(0).getField());
        assertEquals("v1", hash.getEntries().get(0).getValue());

        // list：5 项全取 → truncated=false
        ListOperations<String, String> listOps = mock(ListOperations.class);
        when(redis.opsForList()).thenReturn(listOps);
        when(redis.type("l")).thenReturn(DataType.LIST);
        when(listOps.size("l")).thenReturn(5L);
        when(listOps.range(eq("l"), eq(0L), eq(99L))).thenReturn(List.of("a", "b"));

        CacheValueVO list = service.value("l");
        assertEquals(5L, list.getTotalSize());
        assertFalse(list.isTruncated());
        assertEquals("a", list.getEntries().get(0).getValue());
        assertNull(list.getEntries().get(0).getField());

        // set：2 个成员
        SetOperations<String, String> setOps = mock(SetOperations.class);
        when(redis.opsForSet()).thenReturn(setOps);
        when(redis.type("s")).thenReturn(DataType.SET);
        when(setOps.size("s")).thenReturn(2L);
        Cursor<String> setCursor = containerCursorOf("m1", "m2");
        when(setOps.scan(eq("s"), any(ScanOptions.class))).thenReturn(setCursor);

        CacheValueVO set = service.value("s");
        assertEquals("m1", set.getEntries().get(0).getMember());

        // zset：member + score
        ZSetOperations<String, String> zsetOps = mock(ZSetOperations.class);
        when(redis.opsForZSet()).thenReturn(zsetOps);
        when(redis.type("z")).thenReturn(DataType.ZSET);
        when(zsetOps.zCard("z")).thenReturn(2L);
        when(zsetOps.rangeWithScores(eq("z"), eq(0L), eq(99L))).thenReturn(
                new java.util.LinkedHashSet<>(List.of(
                        new DefaultTypedTuple<>("m1", 1.0), new DefaultTypedTuple<>("m2", 2.0))));

        CacheValueVO zset = service.value("z");
        assertEquals(2L, zset.getTotalSize());
        assertEquals("m1", zset.getEntries().get(0).getMember());
        assertEquals(1.0, zset.getEntries().get(0).getScore());
    }

    @Test
    @DisplayName("value：TYPE 判定后键被异类型重写（WRONGTYPE 竞态）转业务提示而非 500")
    void testValueTypeRaceBecomesBizMessage() {
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(valueOps);
        when(redis.type("race")).thenReturn(DataType.STRING);
        when(valueOps.get("race")).thenThrow(new RedisSystemException(
                "WRONGTYPE Operation against a key holding the wrong kind of value",
                new RuntimeException("WRONGTYPE")));

        BizException ex = assertThrows(BizException.class, () -> service.value("race"));
        assertTrue(ex.getMessage().contains("键状态已变更，请刷新后重试"));
    }

    // ---------- delete ----------

    @Test
    @DisplayName("delete：空输入拒绝；单次超 200 个键整批拒绝")
    void testDeleteInputGuards() {
        BizException blank = assertThrows(BizException.class, () -> service.delete(" , ,"));
        assertTrue(blank.getMessage().contains("缺少 keys"));

        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 201; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append('k').append(i);
        }
        BizException over = assertThrows(BizException.class, () -> service.delete(sb.toString()));
        assertTrue(over.getMessage().contains("单次最多删除 200 个键"));
        verify(redis, never()).delete(anyCollection());
    }

    @Test
    @DisplayName("delete：受保护内部键整批拒绝（不跳过），正常批次返回实际删除数")
    void testDeleteRejectsProtectedKey() {
        BizException ex = assertThrows(BizException.class,
                () -> service.delete("ok:1,redisson_lock"));
        assertTrue(ex.getMessage().contains("受保护的内部键，禁止删除：redisson_lock"));
        verify(redis, never()).delete(anyCollection());
    }

    @Test
    @DisplayName("delete：返回删除计数；底层返回 null 时按 0 计")
    void testDeleteCountsAndNullSafe() {
        when(redis.delete(anyCollection())).thenReturn(2L, null);

        assertEquals(2L, service.delete("a:1,a:2"));
        assertEquals(0L, service.delete("b:1,b:2"));
    }

    // ---------- clearNamespace ----------

    @Test
    @DisplayName("clearNamespace：入参硬校验（空/过短/通配符/反斜杠/受保护前缀）")
    void testClearNamespaceGuards() {
        assertTrue(assertThrows(BizException.class, () -> service.clearNamespace("  "))
                .getMessage().contains("缺少 prefix"));
        assertTrue(assertThrows(BizException.class, () -> service.clearNamespace("ab"))
                .getMessage().contains("前缀长度至少 3 位"));
        assertTrue(assertThrows(BizException.class, () -> service.clearNamespace("ab*"))
                .getMessage().contains("前缀禁止包含通配符"));
        assertTrue(assertThrows(BizException.class, () -> service.clearNamespace("ab\\"))
                .getMessage().contains("前缀禁止包含通配符"));
        assertTrue(assertThrows(BizException.class, () -> service.clearNamespace("redissonXYZ"))
                .getMessage().contains("受保护的内部前缀，禁止清空"));
        verify(redis, never()).scan(any(ScanOptions.class));
    }

    @Test
    @DisplayName("clearNamespace：逐键兜底跳过受保护后缀键，未触顶正常返回删除数")
    void testClearNamespaceSkipsProtectedKeys() {
        Cursor<String> cursor = cursorOf("app:u1", "{sys_dept}:redisson_options", "app:u2");
        when(redis.scan(any(ScanOptions.class))).thenReturn(cursor);
        when(redis.delete(anyCollection())).thenReturn(2L);

        CacheClearResultVO r = service.clearNamespace("app");

        assertEquals(2L, r.getDeleted());
        assertFalse(r.isCapped());
        assertEquals(2000L, r.getLimit());
        verify(redis, times(1)).delete(anyCollection());
    }

    @Test
    @DisplayName("clearNamespace：累计删除达上限即置 capped 停止，剩余键不再下发")
    void testClearNamespaceCapsAtLimit() {
        // 250 个键：第一批 200 触发删除；底层返回 2000 → deleted>=SCAN_LIMIT → capped break，余下 50 键不处理
        String[] keys = new String[250];
        for (int i = 0; i < keys.length; i++) {
            keys[i] = "app:k" + i;
        }
        Cursor<String> cursor = cursorOf(keys);
        when(redis.scan(any(ScanOptions.class))).thenReturn(cursor);
        when(redis.delete(anyCollection())).thenReturn(2000L);

        CacheClearResultVO r = service.clearNamespace("app");

        assertEquals(2000L, r.getDeleted());
        assertTrue(r.isCapped());
        assertEquals(2000L, r.getLimit());
        verify(redis, times(1)).delete(anyCollection());
    }
}

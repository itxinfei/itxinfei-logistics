package com.itxinfei.logistics.service.impl;

import com.itxinfei.logistics.DTO.PickupLockDTO;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.entity.Order;
import com.itxinfei.logistics.enums.OrderDeliveryMode;
import com.itxinfei.logistics.service.IOrderService;
import com.itxinfei.logistics.service.support.PickupVerifyAttemptGuard;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 自取核销失败锁定的人工解封（《108》Q-V25，2026-12-31 管理端入口）单测。
 *
 * <p>纯 Mockito + 内存 Map 冒充 Redis：不启容器、不连 Redis、不连库。
 * 重点验证四件事——归属校验（跨网点 403 / 非自提订单拒绝）、
 * 解锁要清「订单 + 会员」两个维度（只清一个等于没解开）、
 * 未锁定时解锁幂等不报错、查询回报的剩余分钟与剩余次数口径。</p>
 *
 * <p>用真实 {@link PickupVerifyAttemptGuard} 而不是 mock：
 * 计数键名（{@code tms:pickup:verify:fail:order:/member:}）是这个功能的核心契约，
 * mock 掉 guard 就只能验证「有没有调」，验证不了「清的是哪两个键」。</p>
 */
public class OutletPickupUnlockTest {

    private static final long ORG_ID = 42010202L;
    private static final long OTHER_ORG_ID = 42010602L;
    private static final long ORDER_ID = 2026123100000001L;
    private static final long MEMBER_ID = 66001L;
    private static final String ORDER_KEY = PickupVerifyAttemptGuard.KEY_PREFIX + "order:" + ORDER_ID;
    private static final String MEMBER_KEY = PickupVerifyAttemptGuard.KEY_PREFIX + "member:" + MEMBER_ID;

    private IOrderService orderService;
    private OutletServiceImpl service;
    /** 冒充 Redis 的计数存储：key → 计数值 */
    private Map<String, String> store;

    @BeforeEach
    void setUp() {
        store = new HashMap<>();
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(valueOps);
        when(valueOps.get(anyString())).thenAnswer(inv -> store.get(inv.<String>getArgument(0)));
        when(redis.delete(anyString())).thenAnswer(inv -> store.remove(inv.<String>getArgument(0)) != null);
        // 锁定剩余 15 分钟：900 秒
        when(redis.getExpire(anyString(), any(TimeUnit.class))).thenReturn(900L);

        PickupVerifyAttemptGuard guard = new PickupVerifyAttemptGuard(redis);
        // @Value 注入的阈值在纯单测里不会生效，手工设成线上默认口径
        ReflectionTestUtils.setField(guard, "maxFailCount", 5);
        ReflectionTestUtils.setField(guard, "failWindowMinutes", 30L);
        ReflectionTestUtils.setField(guard, "lockMinutes", 30L);

        orderService = mock(IOrderService.class);
        when(orderService.getById(ORDER_ID)).thenReturn(pickupOrder(ORG_ID));

        service = new OutletServiceImpl();
        ReflectionTestUtils.setField(service, "orderService", orderService);
        ReflectionTestUtils.setField(service, "pickupVerifyAttemptGuard", guard);
    }

    private static Order pickupOrder(Long pickupOrgId) {
        Order order = new Order();
        order.setId(ORDER_ID);
        order.setOrderNo("XFTMS20261231001");
        order.setDeliveryMode(OrderDeliveryMode.PICKUP_POINT_SELF_PICK.getCode());
        order.setPickupOrgId(pickupOrgId);
        order.setMemberId(MEMBER_ID);
        return order;
    }

    @Test
    @DisplayName("查询：两维度达阈值时回报锁定中、剩余 15 分钟、可试次数 0")
    void queryReportsLockedState() {
        store.put(ORDER_KEY, "5");
        store.put(MEMBER_KEY, "3");

        PickupLockDTO dto = service.queryPickupLock(ORG_ID, String.valueOf(ORDER_ID));

        assertTrue(dto.isLocked());
        assertEquals(5, dto.getFailCount());
        assertEquals(0, dto.getRemainingAttempts());
        assertEquals(15L, dto.getRemainMinutes());
        assertTrue(dto.isProtectionEnabled());
        assertFalse(dto.isDegraded());
        assertEquals("XFTMS20261231001", dto.getOrderNo());
    }

    @Test
    @DisplayName("查询：未达阈值时回报剩余可试次数，不锁定")
    void queryReportsRemainingAttempts() {
        store.put(ORDER_KEY, "2");

        PickupLockDTO dto = service.queryPickupLock(ORG_ID, String.valueOf(ORDER_ID));

        assertFalse(dto.isLocked());
        assertEquals(2, dto.getFailCount());
        assertEquals(3, dto.getRemainingAttempts());
        assertEquals(0L, dto.getRemainMinutes());
    }

    @Test
    @DisplayName("解锁：订单维度与会员维度一起清掉，解锁后不再锁定")
    void unlockClearsBothDimensions() {
        store.put(ORDER_KEY, "5");
        store.put(MEMBER_KEY, "5");

        PickupLockDTO dto = service.unlockPickupLock(ORG_ID, String.valueOf(ORDER_ID), "88");

        assertTrue(dto.isLockedBefore());
        assertFalse(dto.isLocked());
        assertEquals(0, dto.getFailCount());
        assertEquals(5, dto.getRemainingAttempts());
        assertTrue(store.isEmpty(), "两个维度的计数都应被删除，实际残留: " + store.keySet());
        verify(orderService).getById(ORDER_ID);
    }

    @Test
    @DisplayName("解锁：本来未锁定时幂等成功，不报错，也要清掉残留计数")
    void unlockIsIdempotentWhenNotLocked() {
        store.put(MEMBER_KEY, "1");

        PickupLockDTO dto = service.unlockPickupLock(ORG_ID, String.valueOf(ORDER_ID), "88");

        assertFalse(dto.isLockedBefore());
        assertFalse(dto.isLocked());
        assertTrue(store.isEmpty());
    }

    @Test
    @DisplayName("解锁：订单不属于该网点直接 403，不写任何计数")
    void rejectCrossOrgUnlock() {
        store.put(ORDER_KEY, "5");

        XfException ex = assertThrows(XfException.class,
                () -> service.unlockPickupLock(OTHER_ORG_ID, String.valueOf(ORDER_ID), "88"));

        assertEquals(403, ex.getCode());
        assertEquals("5", store.get(ORDER_KEY), "越权请求不能动计数");
    }

    @Test
    @DisplayName("查询：非自提点自取订单拒绝（送货上门单没有取件码，谈不上锁定）")
    void rejectNonPickupOrder() {
        Order delivery = pickupOrder(ORG_ID);
        delivery.setPickupOrgId(null);
        delivery.setDeliveryMode(OrderDeliveryMode.DOOR_DELIVERY.getCode());
        when(orderService.getById(ORDER_ID)).thenReturn(delivery);

        XfException ex = assertThrows(XfException.class,
                () -> service.queryPickupLock(ORG_ID, String.valueOf(ORDER_ID)));

        assertEquals("仅自提点自取订单可查看取件锁定", ex.getMessage());
    }

    @Test
    @DisplayName("查询：订单ID格式非法按业务错返回，不抛 500")
    void rejectBadOrderId() {
        XfException ex = assertThrows(XfException.class, () -> service.queryPickupLock(ORG_ID, "abc"));
        assertEquals("订单ID格式错误", ex.getMessage());
    }
}

package com.itxinfei.logistics.common.base;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 状态枚举基类单测：Lookup 按 code 注册/查找、null 与未命中返回 null、getAll 拷贝隔离。
 */
@DisplayName("状态枚举基类")
class BaseStatusEnumTest {

    enum OrderStatus implements BaseStatusEnum<Integer, String> {
        PENDING(23000, "PENDING"),
        RECEIVED(23009, "RECEIVED");

        private final Integer code;
        private final String value;

        OrderStatus(Integer code, String value) {
            this.code = code;
            this.value = value;
        }

        @Override
        public Integer getCode() {
            return code;
        }

        @Override
        public String getValue() {
            return value;
        }

        static final Lookup<Integer, String, OrderStatus> LOOKUP = new OrderStatusLookup();
    }

    /**
     * Lookup 是抽象类，需具体子类承载（构造器 protected）。
     */
    static final class OrderStatusLookup extends BaseStatusEnum.Lookup<Integer, String, OrderStatus> {
        OrderStatusLookup() {
            super(OrderStatus.class);
        }
    }

    @Test
    @DisplayName("getCode/getValue 暴露枚举自身字段")
    void accessors() {
        assertEquals(23000, OrderStatus.PENDING.getCode());
        assertEquals("PENDING", OrderStatus.PENDING.getValue());
    }

    @Test
    @DisplayName("Lookup 按 code 命中枚举")
    void lookupByCode() {
        assertEquals(OrderStatus.PENDING, OrderStatus.LOOKUP.lookup(23000));
        assertEquals(OrderStatus.RECEIVED, OrderStatus.LOOKUP.lookup(23009));
    }

    @Test
    @DisplayName("code 为 null 或不存在时返回 null，不抛异常")
    void lookupMissReturnsNull() {
        assertNull(OrderStatus.LOOKUP.lookup(null));
        assertNull(OrderStatus.LOOKUP.lookup(99999));
    }

    @Test
    @DisplayName("getAll 返回全部注册项，且为拷贝（改动不影响查找器）")
    void getAllIsCopy() {
        var all = OrderStatus.LOOKUP.getAll();
        assertEquals(2, all.size());
        assertTrue(all.containsKey(23000));
        all.clear();
        assertEquals(2, OrderStatus.LOOKUP.getAll().size());
    }
}

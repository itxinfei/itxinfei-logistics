package com.itxinfei.logistics.common.utils;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * 公用返回值单测：默认构造、error/ok 工厂口径、put 链式返回自身。
 */
@DisplayName("公用返回值")
class ResultTest {

    @Test
    @DisplayName("无参构造 code=0/msg=success")
    void defaultConstructor() {
        Result result = new Result();
        assertEquals(0, result.get("code"));
        assertEquals("success", result.get("msg"));
    }

    @Test
    @DisplayName("error() 默认 500 + 固定文案；error(msg) 保持 500")
    void errorFactories() {
        Result noArg = Result.error();
        assertEquals(500, noArg.get("code"));
        assertEquals("未知异常，请联系管理员", noArg.get("msg"));

        Result withMsg = Result.error("订单不存在");
        assertEquals(500, withMsg.get("code"));
        assertEquals("订单不存在", withMsg.get("msg"));

        Result withCode = Result.error(403, "无权限");
        assertEquals(403, withCode.get("code"));
        assertEquals("无权限", withCode.get("msg"));
    }

    @Test
    @DisplayName("ok() 保留 code=0；ok(msg) 覆盖 msg；ok(map) 平铺展开")
    void okFactories() {
        assertEquals(0, Result.ok().get("code"));
        assertEquals("success", Result.ok().get("msg"));

        Result okMsg = Result.ok("保存成功");
        assertEquals(0, okMsg.get("code"));
        assertEquals("保存成功", okMsg.get("msg"));

        Map<String, Object> data = new HashMap<>();
        data.put("id", 7L);
        Result okMap = Result.ok(data);
        assertEquals(0, okMap.get("code"));
        assertEquals(7L, okMap.get("id"));
    }

    @Test
    @DisplayName("put 返回自身支持链式调用")
    void putReturnsSelf() {
        Result result = new Result();
        assertSame(result, result.put("data", "x"));
        assertEquals("x", result.get("data"));
    }
}

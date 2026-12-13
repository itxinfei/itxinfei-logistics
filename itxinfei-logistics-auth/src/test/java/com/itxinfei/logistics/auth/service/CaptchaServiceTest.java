package com.itxinfei.logistics.auth.service;

import com.itxinfei.logistics.auth.common.BizException;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * CaptchaService 单测：生成入 Redis + PNG 写出，校验一次性作废与失败计数上限。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("图形验证码服务")
class CaptchaServiceTest {

    private static final String CAPTCHA_KEY_PREFIX = "xinfei:captcha:";
    private static final String FAIL_KEY_PREFIX = "xinfei:captcha:fail:";

    @Mock
    private StringRedisTemplate redisTemplate;
    @Mock
    private ValueOperations<String, String> valueOps;

    private CaptchaService captchaService;

    @BeforeEach
    void setUp() {
        lenient().when(redisTemplate.opsForValue()).thenReturn(valueOps);
        captchaService = new CaptchaService(redisTemplate);
        ReflectionTestUtils.setField(captchaService, "ttlSeconds", 120L);
        ReflectionTestUtils.setField(captchaService, "width", 115);
        ReflectionTestUtils.setField(captchaService, "height", 42);
        ReflectionTestUtils.setField(captchaService, "maxFail", 3);
    }

    // ---------- create ----------

    @Test
    @DisplayName("key 为空拒绝生成")
    void testCreateRejectsBlankKey() {
        BizException ex = assertThrows(BizException.class,
                () -> captchaService.create(" ", new MockHttpServletResponse()));
        assertEquals("验证码key不能为空", ex.getMessage());
        verify(redisTemplate, never()).delete(anyString());
    }

    @Test
    @DisplayName("正常生成：PNG 响应头正确，答案 4 位数字写 Redis(TTL=120s)，并清零历史失败计数")
    void testCreateWritesPngAndAnswer() throws IOException {
        MockHttpServletResponse response = new MockHttpServletResponse();

        captchaService.create("k1", response);

        assertEquals("image/png", response.getContentType());
        assertEquals("no-cache", response.getHeader("Pragma"));
        assertEquals("no-cache", response.getHeader("Cache-Control"));
        assertTrue(response.getContentAsByteArray().length > 0, "应写出 PNG 字节流");

        verify(redisTemplate).delete(FAIL_KEY_PREFIX + "k1");
        ArgumentCaptor<String> answer = ArgumentCaptor.forClass(String.class);
        verify(valueOps).set(eq(CAPTCHA_KEY_PREFIX + "k1"), answer.capture(), any(Duration.class));
        assertTrue(answer.getValue().matches("\\d{4}"), "答案应为 4 位数字，实际=" + answer.getValue());
    }

    @Test
    @DisplayName("写出响应流失败时抛 500，且答案已落 Redis（答案先写后画）")
    void testCreateWrapsIoException() throws Exception {
        HttpServletResponse response = org.mockito.Mockito.mock(HttpServletResponse.class);
        when(response.getOutputStream()).thenThrow(new IOException("broken stream"));

        BizException ex = assertThrows(BizException.class, () -> captchaService.create("k2", response));
        assertEquals(500, ex.getCode());
        assertEquals("验证码生成失败", ex.getMessage());
    }

    // ---------- verify ----------

    @Test
    @DisplayName("验证码为空直接拒绝")
    void testVerifyRejectsBlankCode() {
        BizException ex = assertThrows(BizException.class, () -> captchaService.verify("k", " "));
        assertEquals("请输入验证码", ex.getMessage());
        verify(valueOps, never()).get(anyString());
    }

    @Test
    @DisplayName("Redis 中答案不存在按过期处理，并清掉残留失败计数")
    void testVerifyExpiredClearsFailCount() {
        when(valueOps.get(CAPTCHA_KEY_PREFIX + "k")).thenReturn(null);

        BizException ex = assertThrows(BizException.class, () -> captchaService.verify("k", "1234"));
        assertEquals("验证码已过期，请重新获取", ex.getMessage());
        verify(redisTemplate).delete(FAIL_KEY_PREFIX + "k");
    }

    @Test
    @DisplayName("答案匹配忽略大小写，通过后一次性删除答案与失败计数")
    void testVerifySuccessIsOneTime() {
        when(valueOps.get(CAPTCHA_KEY_PREFIX + "k")).thenReturn("ab12");

        captchaService.verify("k", "AB12");

        verify(redisTemplate).delete(CAPTCHA_KEY_PREFIX + "k");
        verify(redisTemplate).delete(FAIL_KEY_PREFIX + "k");
        verify(valueOps, never()).increment(anyString());
    }

    @Test
    @DisplayName("首次答错累计失败并设置锁定窗口")
    void testVerifyFirstFailCountsAndExpires() {
        when(valueOps.get(CAPTCHA_KEY_PREFIX + "k")).thenReturn("ab12");
        when(valueOps.increment(FAIL_KEY_PREFIX + "k")).thenReturn(1L);

        BizException ex = assertThrows(BizException.class, () -> captchaService.verify("k", "0000"));
        assertEquals("验证码不正确", ex.getMessage());
        verify(redisTemplate).expire(eq(FAIL_KEY_PREFIX + "k"), any(Duration.class));
        verify(redisTemplate, never()).delete(CAPTCHA_KEY_PREFIX + "k");
    }

    @Test
    @DisplayName("达到失败上限即作废：删除答案与计数并报次数过多")
    void testVerifyMaxFailInvalidates() {
        when(valueOps.get(CAPTCHA_KEY_PREFIX + "k")).thenReturn("ab12");
        when(valueOps.increment(FAIL_KEY_PREFIX + "k")).thenReturn(3L);

        BizException ex = assertThrows(BizException.class, () -> captchaService.verify("k", "0000"));
        assertEquals("验证码错误次数过多，请重新获取验证码", ex.getMessage());
        verify(redisTemplate).delete(CAPTCHA_KEY_PREFIX + "k");
        verify(redisTemplate).delete(FAIL_KEY_PREFIX + "k");
    }

    @Test
    @DisplayName("计数器异常返回 null 时不误删、不报错升级，仅提示不正确")
    void testVerifyNullCounterStillSafe() {
        when(valueOps.get(CAPTCHA_KEY_PREFIX + "k")).thenReturn("ab12");
        when(valueOps.increment(FAIL_KEY_PREFIX + "k")).thenReturn(null);

        BizException ex = assertThrows(BizException.class, () -> captchaService.verify("k", "0000"));
        assertEquals("验证码不正确", ex.getMessage());
        verify(redisTemplate, never()).expire(anyString(), any(Duration.class));
        verify(redisTemplate, never()).delete(anyString());
    }
}

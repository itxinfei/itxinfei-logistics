package com.itxinfei.logistics.service;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.itxinfei.logistics.entity.LocationEntity;
import com.itxinfei.logistics.enums.CoordSystem;
import com.itxinfei.logistics.enums.LocationSource;
import io.netty.channel.embedded.EmbeddedChannel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * {@link NettyServerHandler} 报文处理单测（《65》Layer 1 · TCP 上报链路）。
 *
 * <p>用 Netty 自带的 {@link EmbeddedChannel} 走完整 {@code channelRead} 流程，
 * 不依赖端口与网络，也不需要 Docker：</p>
 * <ul>
 *   <li>合法报文 → 回 {@code OK}，消息投递 RabbitMQ（businessId 作为 routingKey）；</li>
 *   <li>TCP 入口缺省字段自动回填：{@code source=NETTY_TCP}、{@code coordSystem=BD09}、{@code tenantId}；</li>
 *   <li>非法报文（空行 / JSON 错 / 必填缺失 / 坐标系来源非法 / 境外）→ 回 {@code ERR:bad-request} 且不进 MQ。</li>
 * </ul>
 */
class NettyServerHandlerTest {

    private static final String VALID_JSON =
            "{\"businessId\":\"truck-001\",\"type\":\"truck\",\"currentTime\":\"20261007143000\","
                    + "\"lng\":\"116.40\",\"lat\":\"39.90\"}";

    /** 每个用例独立建链，避免 Sharable handler 的活跃连接组互相污染 */
    private static EmbeddedChannel newChannel(RabbitSender sender) {
        // 异步投递用已完成 Future 打桩：回调在调用线程同步执行，ACK 断言保持确定性
        org.mockito.Mockito.when(sender.sendGpsTraceAsync(any(), any()))
                .thenReturn(java.util.concurrent.CompletableFuture.completedFuture(true));
        NettyServerHandler h = new NettyServerHandler(sender);
        ReflectionTestUtils.setField(h, "defaultTenantId", 1L);
        // 连接上限是 @Value 注入的护栏（生产默认 1000）：单测不配会退化成 0，
        // channelActive 直接判定超限并 close，writeInbound 抛 ClosedChannelException
        ReflectionTestUtils.setField(h, "maxConnections", 1000);
        return new EmbeddedChannel(h);
    }

    @Test
    @DisplayName("合法报文：回 OK，消息带默认来源/坐标系/租户投递 MQ")
    void testValidMessageDeliveredToMq() {
        RabbitSender rabbitSender = mock(RabbitSender.class);
        EmbeddedChannel channel = newChannel(rabbitSender);

        channel.writeInbound(VALID_JSON);

        assertEquals("OK\n", channel.readOutbound());
        ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
        verify(rabbitSender).sendGpsTraceAsync(eq("truck-001"), captor.capture());
        JSONObject sent = JSON.parseObject(captor.getValue());
        assertEquals(LocationSource.NETTY_TCP.getCode(), sent.getString("source"), "TCP 入口默认来源");
        assertEquals(CoordSystem.BD09.getCode(), sent.getString("coordSystem"), "TCP 入口默认坐标系");
        assertEquals("1", sent.getString("tenantId"), "未自带租户时回落默认租户");
        assertEquals("truck-001", sent.getString("businessId"));
        channel.finish();
    }

    @Test
    @DisplayName("报文自带字段不被默认值覆盖：来源/坐标系/租户以设备为准")
    void testDeviceProvidedFieldsKept() {
        RabbitSender rabbitSender = mock(RabbitSender.class);
        EmbeddedChannel channel = newChannel(rabbitSender);
        String body = "{\"businessId\":\"courier-02\",\"type\":\"courier\","
                + "\"currentTime\":\"20261007143000\",\"lng\":\"121.47\",\"lat\":\"31.23\","
                + "\"source\":\"JT808\",\"coordSystem\":\"WGS84\",\"tenantId\":\"9\"}";

        channel.writeInbound(body);

        assertEquals("OK\n", channel.readOutbound());
        ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
        verify(rabbitSender).sendGpsTraceAsync(eq("courier-02"), captor.capture());
        JSONObject sent = JSON.parseObject(captor.getValue());
        assertEquals("JT808", sent.getString("source"));
        assertEquals("WGS84", sent.getString("coordSystem"));
        assertEquals("9", sent.getString("tenantId"));
        channel.finish();
    }

    @Test
    @DisplayName("非法报文一律拒收并回 ERR，不进 MQ")
    void testInvalidMessagesRejected() {
        RabbitSender rabbitSender = mock(RabbitSender.class);
        EmbeddedChannel channel = newChannel(rabbitSender);

        String[] badBodies = {
                "",
                "   ",
                "not-a-json",
                "{\"type\":\"truck\"}",                                    // 缺 businessId 等必填
                "{\"businessId\":\"t\",\"type\":\"train\","
                        + "\"currentTime\":\"20261007143000\",\"lng\":\"116.4\",\"lat\":\"39.9\"}",
                "{\"businessId\":\"t\",\"type\":\"truck\",\"currentTime\":\"20261307143000\","
                        + "\"lng\":\"116.4\",\"lat\":\"39.9\"}",               // 非法日期
                "{\"businessId\":\"t\",\"type\":\"truck\",\"currentTime\":\"20261007143000\","
                        + "\"lng\":\"139.69\",\"lat\":\"35.68\"}",             // 东京，境外
                "{\"businessId\":\"t\",\"type\":\"truck\",\"currentTime\":\"20261007143000\","
                        + "\"lng\":\"116.4\",\"lat\":\"39.9\",\"source\":\"UNKNOWN_SOURCE\"}",
                "{\"businessId\":\"t\",\"type\":\"truck\",\"currentTime\":\"20261007143000\","
                        + "\"lng\":\"116.4\",\"lat\":\"39.9\",\"coordSystem\":\"MARS-XYZ\"}",
        };

        for (String body : badBodies) {
            channel.writeInbound(body);
            assertEquals("ERR:bad-request\n", channel.readOutbound(), "非法报文应回 ERR：" + body);
        }
        verify(rabbitSender, never()).sendGpsTraceAsync(any(), any());
        channel.finish();
    }

    @Test
    @DisplayName("报文行末换行符不影响解析")
    void testTrailingNewlineTolerated() {
        RabbitSender rabbitSender = mock(RabbitSender.class);
        EmbeddedChannel channel = newChannel(rabbitSender);

        channel.writeInbound(VALID_JSON + "\n");

        assertEquals("OK\n", channel.readOutbound());
        verify(rabbitSender).sendGpsTraceAsync(eq("truck-001"), any());
        channel.finish();
    }

    @Test
    @DisplayName("TCP 与 HTTP 共用同一套校验：非法/合法判定一致")
    void testSharedValidatorConsistency() {
        LocationEntity valid = parseWithDefaults(VALID_JSON);
        assertNull(com.itxinfei.logistics.utils.GpsLocationValidator.validateRequired(valid));

        LocationEntity outsideChina = parseWithDefaults(
                "{\"businessId\":\"t\",\"type\":\"truck\",\"currentTime\":\"20261007143000\","
                        + "\"lng\":\"139.69\",\"lat\":\"35.68\"}");
        assertEquals("仅支持中国境内经纬度",
                com.itxinfei.logistics.utils.GpsLocationValidator.validateRequired(outsideChina));
    }

    /** 模拟 TCP 入口回填缺省字段后的实体，再交给共享校验器判一次 */
    private static LocationEntity parseWithDefaults(String json) {
        LocationEntity entity = JSON.parseObject(json.trim(), LocationEntity.class);
        if (entity.getCoordSystem() == null || entity.getCoordSystem().isBlank()) {
            entity.setCoordSystem(CoordSystem.BD09.getCode());
        }
        if (entity.getSource() == null || entity.getSource().isBlank()) {
            entity.setSource(LocationSource.NETTY_TCP.getCode());
        }
        return entity;
    }
}

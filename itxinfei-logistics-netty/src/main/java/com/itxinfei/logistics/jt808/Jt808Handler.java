package com.itxinfei.logistics.jt808;

import com.alibaba.fastjson2.JSON;
import com.itxinfei.logistics.entity.LocationEntity;
import com.itxinfei.logistics.enums.CoordSystem;
import com.itxinfei.logistics.enums.LocationSource;
import com.itxinfei.logistics.service.RabbitSender;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.SimpleChannelInboundHandler;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * JT/T 808 业务处理器（《79》卡 H-8 / BDS-02）
 *
 * <p><b>只做接入层</b>：把 808 报文转成与既有 TCP/HTTP 入口<b>完全相同</b>的
 * {@link LocationEntity} JSON 投入 RabbitMQ，后续落库、告警、围栏、到场打卡全部复用既有链路。
 * 这样接真终端时不需改消费侧一行代码——卡 H-8 的验收口径就是"模拟器上报走通 808 协议入库"。</p>
 *
 * <p>坐标口径：808 终端上报的是 CGCS2000（与 WGS84 差异在米级，营运车辆可视为一致），
 * 落库前由既有消费链路统一归一为 WGS84（见《07》坐标系口径）；此处标记 {@code coordSystem=CGCS2000}
 * 便于溯源，不做二次换算。</p>
 *
 * <p>终端号 → 车辆：默认用 {@code jt808.terminal-map}（手机号=车辆ID）显式映射；
 * 未配置时按"终端手机号即车辆ID"处理（模拟器与联调阶段够用），并在日志里说明。</p>
 */
@Slf4j
@Component
@ChannelHandler.Sharable
public class Jt808Handler extends SimpleChannelInboundHandler<byte[]> {

    private final RabbitSender rabbitSender;

    /** 平台下发的流水号（应答用），单节点内自增即可，不要求全局唯一 */
    private final AtomicInteger replySerial = new AtomicInteger(0);

    /** 默认租户（设备直连无 HTTP 头，与既有 TCP 入口同口径） */
    @Value("${gps.tenant.default-id:1}")
    private long defaultTenantId;

    /** 终端手机号 → 车辆ID 映射，格式 "13800138000:9001,13800138001:9002" */
    @Value("${jt808.terminal-map:}")
    private String terminalMap;

    public Jt808Handler(RabbitSender rabbitSender) {
        this.rabbitSender = Objects.requireNonNull(rabbitSender, "rabbitSender must not be null");
    }

    @Override
    protected void channelRead0(ChannelHandlerContext ctx, byte[] message) {
        Jt808Codec.Message parsed = Jt808Codec.parse(message);
        if (parsed == null) {
            log.warn("[JT808] 消息头解析失败，remote={}", ctx.channel().remoteAddress());
            return;
        }
        log.info("[JT808] 收到消息 msgId=0x{} phone={} serial={} bodyLen={} remote={}",
                Integer.toHexString(parsed.msgId()), parsed.terminalPhone(), parsed.serial(),
                parsed.bodyLength(), ctx.channel().remoteAddress());

        switch (parsed.msgId()) {
            case Jt808Codec.MSG_REGISTER -> {
                // 注册：接入层不做鉴权/白名单（硬件未到，先打通链路），只回成功并记日志
                log.info("[JT808] 终端注册 phone={}", parsed.terminalPhone());
                reply(ctx, parsed, 0);
            }
            case Jt808Codec.MSG_HEARTBEAT -> reply(ctx, parsed, 0);
            case Jt808Codec.MSG_LOCATION_REPORT -> handleLocation(ctx, parsed);
            default -> {
                // 未实现的消息：按部标回"不支持"，让设备知道平台没接这条，而不是静默丢弃
                log.info("[JT808] 未接入的消息类型 msgId=0x{} phone={}", Integer.toHexString(parsed.msgId()),
                        parsed.terminalPhone());
                reply(ctx, parsed, 3);
            }
        }
    }

    /**
     * 处理位置汇报：转成既有 LocationEntity JSON 投 MQ
     */
    private void handleLocation(ChannelHandlerContext ctx, Jt808Codec.Message parsed) {
        Jt808Codec.LocationReport report = Jt808Codec.parseLocation(parsed.body());
        if (report == null) {
            log.warn("[JT808] 位置汇报消息体长度不足，phone={}", parsed.terminalPhone());
            reply(ctx, parsed, 2);
            return;
        }
        String truckId = resolveTruckId(parsed.terminalPhone());
        if (truckId == null) {
            log.warn("[JT808] 终端 {} 未映射到车辆，丢弃该位置（请在 jt808.terminal-map 配置）", parsed.terminalPhone());
            reply(ctx, parsed, 1);
            return;
        }

        LocationEntity entity = new LocationEntity();
        entity.setBusinessId(truckId);
        entity.setType("truck");
        entity.setLng(String.format("%.6f", report.longitude()));
        entity.setLat(String.format("%.6f", report.latitude()));
        // 时间：设备时钟异常时用服务端时间兜底，避免脏时间把轨迹排序打乱
        entity.setCurrentTime(report.reportTime() == null || report.reportTime().isEmpty()
                ? java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
                : report.reportTime());
        entity.setCoordSystem(CoordSystem.CGCS2000.getCode());
        entity.setSource(LocationSource.JT808.getCode());
        entity.setTenantId(String.valueOf(defaultTenantId));

        String json = JSON.toJSONString(entity);
        // 异步投递：EventLoop 不阻塞在 MQ IO 上；按真实结果回应答码（0 成功 / 1 失败）
        rabbitSender.sendGpsTraceAsync(truckId, json).whenComplete((sent, ex) -> {
            boolean ok = ex == null && Boolean.TRUE.equals(sent);
            log.info("[JT808] 位置投递{} truckId={} lng={} lat={} speed={}km/h time={}",
                    ok ? "成功" : "失败", truckId, entity.getLng(), entity.getLat(),
                    report.speedKmh(), entity.getCurrentTime());
            Runnable replyTask = () -> reply(ctx, parsed, ok ? 0 : 1);
            if (ctx.executor().inEventLoop()) {
                replyTask.run();
            } else {
                ctx.executor().execute(replyTask);
            }
        });
    }

    /**
     * 终端号 → 车辆ID：先查显式映射，命中即用；否则按"终端号即车辆ID"回落
     */
    private String resolveTruckId(String terminalPhone) {
        if (terminalPhone == null) {
            return null;
        }
        Map<String, String> map = parseTerminalMap();
        String mapped = map.get(terminalPhone);
        if (mapped != null && !mapped.isBlank()) {
            return mapped;
        }
        return terminalPhone.isBlank() ? null : terminalPhone;
    }

    /** 解析配置 "phone:truckId,phone:truckId"（每次读字段而不是缓存，改配置重启即可生效） */
    private Map<String, String> parseTerminalMap() {
        Map<String, String> map = new HashMap<>();
        if (terminalMap == null || terminalMap.isBlank()) {
            return map;
        }
        for (String pair : terminalMap.split(",")) {
            String[] kv = pair.split(":");
            if (kv.length == 2 && !kv[0].isBlank() && !kv[1].isBlank()) {
                map.put(kv[0].trim(), kv[1].trim());
            }
        }
        return map;
    }

    /** 回通用应答（0x8001） */
    private void reply(ChannelHandlerContext ctx, Jt808Codec.Message parsed, int result) {
        int serial = replySerial.incrementAndGet() & 0xFFFF;
        byte[] frame = Jt808Codec.buildCommonReply(parsed.terminalPhone(), serial, parsed.serial(),
                parsed.msgId(), result);
        ctx.writeAndFlush(io.netty.buffer.Unpooled.wrappedBuffer(frame));
    }

    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
        log.error("[JT808] 连接异常，关闭通道 remote={}", ctx.channel().remoteAddress(), cause);
        ctx.close();
    }

    /**
     * 读空闲超时关连接：车载终端正常会 30~60s 发一次心跳，
     * 长时间静默说明是僵死连接（掉网/断电），占着句柄没意义。
     */
    @Override
    public void userEventTriggered(ChannelHandlerContext ctx, Object evt) throws Exception {
        if (evt instanceof io.netty.handler.timeout.IdleStateEvent) {
            log.warn("[JT808] 读空闲超时，关闭连接 remote={}", ctx.channel().remoteAddress());
            ctx.close();
            return;
        }
        super.userEventTriggered(ctx, evt);
    }
}

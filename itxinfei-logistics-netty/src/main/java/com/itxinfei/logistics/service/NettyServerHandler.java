package com.itxinfei.logistics.service;

import com.alibaba.fastjson2.JSON;
import com.itxinfei.logistics.config.GpsMetrics;
import com.itxinfei.logistics.entity.LocationEntity;
import com.itxinfei.logistics.enums.CoordSystem;
import com.itxinfei.logistics.enums.LocationSource;
import com.itxinfei.logistics.utils.GpsLocationValidator;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.group.ChannelGroup;
import io.netty.channel.group.DefaultChannelGroup;
import io.netty.handler.timeout.IdleStateEvent;
import io.netty.util.concurrent.GlobalEventExecutor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Map;

/**
 * netty 业务处理
 *
 * <p>链路约定：
 * <ul>
 *   <li>报文以换行符 {@code \n} 分隔，pipeline 中 LineBasedFrameDecoder 已完成拆包/粘包处理，
 *       StringDecoder 已将整行解码为 String（换行符已被剥除），本类不再处理 ByteBuf 边界；</li>
 *   <li>必填字段与经纬度校验与 HTTP 入口一致，非法报文回复 ERR 行且不进 RabbitMQ；</li>
 *   <li>通过 {@link ChannelGroup} 统一管理活跃连接，并限制最大连接数；</li>
 *   <li>读空闲超时（120s 无数据）主动关闭僵死连接。</li>
 * </ul>
 * 处理结果向设备回写一行简单应答（OK / ERR:原因），便于设备感知上报结果。</p>
 */
@Slf4j
@Component
@ChannelHandler.Sharable
public class NettyServerHandler extends ChannelInboundHandlerAdapter {

    /**
     * 最大活跃连接数（P1 #14：原硬编码 1000，改为可配；GPS 设备长连接，超限直接拒绝新连接）
     */
    @Value("${netty.max-connections:1000}")
    private int maxConnections;

    /**
     * 读空闲秒数（P1 #14：与 {@code NettyServer} 的 IdleStateHandler 共用同一配置键，避免两处漂移；仅用于日志文案）
     */
    @Value("${netty.reader-idle-seconds:120}")
    private int readIdleSeconds;

    /**
     * 活跃连接组（ChannelGroup 会在连接关闭后自动移除，手动 remove 仅用于日志计数即时准确）
     */
    private final ChannelGroup activeChannels = new DefaultChannelGroup(GlobalEventExecutor.INSTANCE);

    /**
     * businessId → 通道：同一设备重复接入时踢掉旧通道，避免旧连接继续上报造成轨迹重复/双写（R-netty-012）
     */
    private final Map<String, io.netty.channel.Channel> deviceChannels = new ConcurrentHashMap<>();

    private final RabbitSender rabbitSender;

    /**
     * 帧解析线程池（R-netty-015）：把 JSON 解析 + 必填/坐标系校验挪出 EventLoop。
     * 未装配时（如纯单测直接 new）退化为同步执行，行为与改造前一致。
     */
    @Autowired(required = false)
    private java.util.concurrent.ThreadPoolExecutor gpsFrameParseExecutor;

    /** 丢帧/异常计数（R-netty-021），未装配 actuator 时为 null 且计数静默跳过 */
    @Autowired(required = false)
    private GpsMetrics gpsMetrics;

    /**
     * 默认租户ID：TCP 报文未自带 tenantId 时回落（设备直连无 HTTP 头）
     */
    @Value("${gps.tenant.default-id:1}")
    private long defaultTenantId;

    @Autowired
    public NettyServerHandler(RabbitSender rabbitSender) {
        this.rabbitSender = Objects.requireNonNull(rabbitSender, "rabbitSender must not be null");
    }

    @Override
    public void channelActive(ChannelHandlerContext ctx) {
        // 连接上限保护，防止异常设备重连风暴耗尽文件句柄。
        // size+add 必须原子（DefaultChannelGroup 非线程安全），否则并发建连瞬间可突破上限（R-netty-010）
        synchronized (activeChannels) {
            if (activeChannels.size() >= maxConnections) {
                log.warn("[TCP连接] 活跃连接数已达上限 {}，拒绝新连接: remote={}",
                        maxConnections, ctx.channel().remoteAddress());
                ctx.writeAndFlush("ERR:too-many-connections\n");
                ctx.close();
                return;
            }
            activeChannels.add(ctx.channel());
            log.info("[TCP连接] 新连接接入: remote={}, 当前活跃连接数={}",
                    ctx.channel().remoteAddress(), activeChannels.size());
        }
    }

    @Override
    public void channelInactive(ChannelHandlerContext ctx) {
        synchronized (activeChannels) {
            activeChannels.remove(ctx.channel());
            log.info("[TCP连接] 连接断开: remote={}, 当前活跃连接数={}",
                    ctx.channel().remoteAddress(), activeChannels.size());
        }
        // 只清「仍指向本通道」的设备映射，避免误删已接管的新通道
        deviceChannels.entrySet().removeIf(e -> e.getValue() == ctx.channel());
    }

    /**
     * 同一设备重复接入时踢旧：旧通道继续收发会造成同一车辆轨迹双写（R-netty-012）。
     */
    private void kickOldDeviceChannel(String businessId, ChannelHandlerContext ctx) {
        if (businessId == null || businessId.isBlank()) {
            return;
        }
        io.netty.channel.Channel old = deviceChannels.put(businessId, ctx.channel());
        if (old != null && old.isActive() && old != ctx.channel()) {
            log.warn("[TCP连接] 同设备重复接入，踢旧通道: businessId={}, old={}, new={}",
                    businessId, old.remoteAddress(), ctx.channel().remoteAddress());
            old.writeAndFlush("ERR:duplicated-connection\n");
            old.close();
        }
    }

    @Override
    public void channelRead(ChannelHandlerContext ctx, Object msg) {
        // msg 已是去掉换行符的整行字符串，不存在半包/粘包问题
        String line = (String) msg;
        // P1 #15：高频上报下逐帧 info 刷盘是纯浪费，降 debug（异常/拒收分支仍保留 warn）
        log.debug("[TCP上报] 收到报文: remote={}, body={}", ctx.channel().remoteAddress(), line);

        // R-netty-015：解析校验是 CPU 工作，放在 EventLoop 上会在大流量下放大事件循环延迟；
        // 提交到独立线程池执行，EventLoop 只做收发。未装配线程池时（单测/降级）保持同步链路。
        java.util.concurrent.ThreadPoolExecutor executor = this.gpsFrameParseExecutor;
        if (executor == null) {
            handleFrame(ctx, line);
            return;
        }
        try {
            executor.execute(() -> handleFrame(ctx, line));
        } catch (java.util.concurrent.RejectedExecutionException e) {
            // 池满说明流量远超水位：回 ERR 让设备重传，绝不静默丢帧
            log.warn("[TCP上报] 解析线程池已满，拒收: remote={}", ctx.channel().remoteAddress());
            ctx.writeAndFlush("ERR:busy\n");
        }
    }

    /**
     * 解析 + 投递（可能在业务线程执行，{@code writeAndFlush} 本身线程安全）。
     *
     * <p>为什么异步后仍然回 OK/ERR：设备协议是请求-应答式，异步只改变处理线程，
     * 不改变应答语义；解析失败、MQ 发送失败仍如实回 ERR。</p>
     */
    private void handleFrame(ChannelHandlerContext ctx, String line) {
        LocationEntity message = parseMessage(line);
        if (message == null) {
            ctx.writeAndFlush("ERR:bad-request\n");
            return;
        }

        // 同设备重复接入踢旧通道，避免旧连接继续上报造成轨迹双写（R-netty-012）
        kickOldDeviceChannel(message.getBusinessId(), ctx);

        // 发送至 RabbitMQ：发送在专用线程池执行，EventLoop 绝不阻塞在 MQ IO 上；
        // 依据真实投递结果回 OK/ERR，发失败不再回 OK 造成轨迹静默丢失。
        // P1 #15：直接复用 parseMessage 解析出的实体与默认值，不再二次 JSON.parseObject
        String businessId = message.getBusinessId();
        String payload = JSON.toJSONString(message);
        rabbitSender.sendGpsTraceAsync(businessId, payload)
                .whenComplete((sent, ex) -> {
                    boolean ok = ex == null && Boolean.TRUE.equals(sent);
                    Runnable reply = () -> {
                        if (ctx.channel().isActive()) {
                            ctx.writeAndFlush(ok ? "OK\n" : "ERR:mq-send-failed\n");
                        }
                    };
                    if (ctx.executor().inEventLoop()) {
                        reply.run();
                    } else {
                        ctx.executor().execute(reply);
                    }
                });
    }

    /**
     * 解析报文（与 HTTP 入口同口径校验，TCP 入口默认 source=NETTY_TCP / coordSystem=BD09）
     *
     * <p>设备不同报文也不同，本次设备为移动端，直接使用json格式传输。
     * 后续接 JT/T 808 北斗终端时，按协议解析后改为 source=JT808 + coordSystem=CGCS2000。</p>
     *
     * @param body 已按行切分的报文原文
     * @return 校验通过并补齐默认值的实体（调用方直接序列化即可投递）；非法返回 null
     */
    private LocationEntity parseMessage(String body) {
        if (body == null || body.trim().isEmpty()) {
            log.warn("[TCP上报] 报文为空");
            return null;
        }
        LocationEntity message;
        try {
            message = JSON.parseObject(body.trim(), LocationEntity.class);
        } catch (Exception e) {
            log.warn("[TCP上报] 报文JSON格式非法: body={}", body);
            return null;
        }
        if (message == null) {
            log.warn("[TCP上报] 报文内容异常");
            return null;
        }

        // 必填字段 + 经纬度统一校验（HTTP/TCP 一致）
        String invalidMsg = GpsLocationValidator.validateRequired(message);
        if (invalidMsg != null) {
            log.warn("[TCP上报] 报文校验未通过被拒: msg={}, body={}", invalidMsg, body);
            return null;
        }

        // 坐标系校验，缺失补默认 BD09，非法值拒绝
        String coordSystem = message.getCoordSystem();
        if (coordSystem == null || coordSystem.trim().isEmpty()) {
            message.setCoordSystem(CoordSystem.BD09.getCode());
        } else if (!CoordSystem.isValid(coordSystem)) {
            log.warn("[TCP上报] 坐标系非法被拒: businessId={}, coordSystem={}", message.getBusinessId(), coordSystem);
            return null;
        }
        // 来源校验，TCP 入口默认 NETTY_TCP，非法值拒绝
        String source = message.getSource();
        if (source == null || source.trim().isEmpty()) {
            message.setSource(LocationSource.NETTY_TCP.getCode());
        } else if (!LocationSource.isValid(source)) {
            log.warn("[TCP上报] 来源非法被拒: businessId={}, source={}", message.getBusinessId(), source);
            return null;
        }

        // 租户兜底：TCP 报文未自带 tenantId 时回落默认租户，保证消费端能拿到
        if (message.getTenantId() == null || message.getTenantId().trim().isEmpty()) {
            message.setTenantId(String.valueOf(defaultTenantId));
        }

        return message;
    }

    @Override
    public void channelReadComplete(ChannelHandlerContext ctx) {
        // flush 写出区域，保持连接不关闭（GPS设备需持久连接）
        ctx.flush();
    }

    @Override
    public void userEventTriggered(ChannelHandlerContext ctx, Object evt) throws Exception {
        if (evt instanceof IdleStateEvent) {
            // 读空闲超时：设备长时间无上报，判定为僵死连接，主动关闭释放资源。
            // 车辆在线状态不依赖连接本身，而由心跳超时扫描 base_truck.last_heartbeat_time 置离线。
            log.warn("[TCP连接] 读空闲 {}s 无数据，关闭连接: remote={}",
                    readIdleSeconds, ctx.channel().remoteAddress());
            // 计数（R-netty-013/021）：重连风暴观测点。这里不做「延迟关闭」——
            // 连接已判定僵死，继续占用句柄只会加剧重连风暴下的资源压力；
            // 防风暴由 max-connections 上限 + 同设备踢旧 + 客户端指数退避承担。
            if (gpsMetrics != null) {
                gpsMetrics.channelIdleClosed();
            }
            ctx.close();
            return;
        }
        super.userEventTriggered(ctx, evt);
    }

    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
        log.error("Netty连接异常，关闭channel: remote={}", ctx.channel().remoteAddress(), cause);
        if (gpsMetrics != null) {
            gpsMetrics.channelError();
        }
        ctx.close();
    }
}

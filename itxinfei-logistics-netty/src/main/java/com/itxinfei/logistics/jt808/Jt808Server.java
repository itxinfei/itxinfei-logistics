package com.itxinfei.logistics.jt808;

import io.netty.bootstrap.ServerBootstrap;
import io.netty.buffer.PooledByteBufAllocator;
import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.ChannelOption;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.MultiThreadIoEventLoopGroup;
import io.netty.channel.WriteBufferWaterMark;
import io.netty.channel.nio.NioIoHandler;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import io.netty.handler.timeout.IdleStateHandler;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

/**
 * JT/T 808 接入网关（《79》卡 H-8 / BDS-02，P2 🔩）
 *
 * <p><b>为什么单独一个端口、不塞进既有 8194</b>：既有 8194 是"一行一个 JSON"的自定义文本协议，
 * 808 是二进制帧（7E 界定 + 转义 + 校验）。两种协议共用端口只能靠嗅探首字节，出问题极难排查；
 * 分开端口后，哪个通道出问题一目了然，也方便在防火墙上只对车载终端网段放行。</p>
 *
 * <p><b>默认关闭</b>：硬件未到位时开着只是多一个监听端口，容易被人误以为已接北斗。
 * 联调时用 {@code jt808.enabled=true}（或环境变量 {@code JT808_ENABLED=true}）打开，
 * 再用 {@code Jt808Simulator} 模拟终端上报。</p>
 *
 * <p>流水线：{@link Jt808FrameDecoder}（拆帧/去转义/验校验）→ {@link Jt808Handler}（业务分发）。</p>
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "jt808", name = "enabled", havingValue = "true")
public class Jt808Server implements CommandLineRunner {

    @Autowired
    private Jt808Handler jt808Handler;

    /** 丢帧计数（R-netty-021），未装配 actuator 时为 null */
    @Autowired(required = false)
    private com.itxinfei.logistics.config.GpsMetrics gpsMetrics;

    /** 监听端口（默认 8613，与既有 TCP 8194 / HTTP 8192 错开，避免端口冲突） */
    @Value("${jt808.port:8613}")
    private int port;

    /** 读空闲秒数：808 终端心跳通常 30~60s，给到 180s 容错，超时关连接 */
    @Value("${jt808.read-idle-seconds:180}")
    private int readIdleSeconds;

    private EventLoopGroup bossGroup;
    private EventLoopGroup workerGroup;
    private ChannelFuture future;

    @Override
    public void run(String... args) throws Exception {
        bossGroup = new MultiThreadIoEventLoopGroup(1, NioIoHandler.newFactory());
        workerGroup = new MultiThreadIoEventLoopGroup(NioIoHandler.newFactory());
        ServerBootstrap bootstrap = new ServerBootstrap();
        bootstrap.group(bossGroup, workerGroup)
                .option(ChannelOption.SO_BACKLOG, 128)
                // 与既有 TCP 接入（NettyServer）同姿势：池化分配 + 慢终端写水位，防异常终端拖垮 EventLoop（R-netty-004）
                .option(ChannelOption.ALLOCATOR, PooledByteBufAllocator.DEFAULT)
                .childOption(ChannelOption.ALLOCATOR, PooledByteBufAllocator.DEFAULT)
                .childOption(ChannelOption.SO_KEEPALIVE, true)
                .childOption(ChannelOption.TCP_NODELAY, true)
                .childOption(ChannelOption.WRITE_BUFFER_WATER_MARK,
                        new WriteBufferWaterMark(32 * 1024, 64 * 1024))
                .channel(NioServerSocketChannel.class)
                .childHandler(new ChannelInitializer<SocketChannel>() {
                    @Override
                    protected void initChannel(SocketChannel ch) {
                        ch.pipeline().addLast(new IdleStateHandler(readIdleSeconds, 0, 0, TimeUnit.SECONDS));
                        ch.pipeline().addLast(new Jt808FrameDecoder(gpsMetrics));
                        ch.pipeline().addLast(jt808Handler);
                    }
                });
        future = bootstrap.bind(port).sync();
        if (!future.isSuccess()) {
            throw new IllegalStateException("JT808 接入端口绑定失败: " + port, future.cause());
        }
        log.info("JT/T 808 接入网关已启动，端口：{}（读空闲 {}s）", port, readIdleSeconds);
    }

    /**
     * 优雅关闭：释放 Netty 线程组，避免重启时端口未释放导致下次绑定失败
     */
    @PreDestroy
    public void destroy() {
        log.info("JT/T 808 接入网关正在关闭...");
        try {
            if (future != null && future.channel() != null) {
                future.channel().close();
            }
        } catch (Exception e) {
            log.error("JT808 关闭 channel 失败", e);
        }
        // 先停拉新连接，再等在途任务排空（发布时在途帧不直接断）（R-netty-014）
        if (bossGroup != null) {
            bossGroup.shutdownGracefully().awaitUninterruptibly(5, TimeUnit.SECONDS);
        }
        if (workerGroup != null) {
            workerGroup.shutdownGracefully().awaitUninterruptibly(5, TimeUnit.SECONDS);
        }
        log.info("JT/T 808 接入网关已关闭");
    }
}

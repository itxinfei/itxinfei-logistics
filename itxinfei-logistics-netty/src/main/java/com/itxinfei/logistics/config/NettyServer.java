package com.itxinfei.logistics.config;

import com.itxinfei.logistics.service.NettyServerHandler;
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
import io.netty.handler.codec.LineBasedFrameDecoder;
import io.netty.handler.codec.string.StringDecoder;
import io.netty.handler.codec.string.StringEncoder;
import io.netty.handler.timeout.IdleStateHandler;
import io.netty.util.ResourceLeakDetector;
import io.netty.util.concurrent.DefaultThreadFactory;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;
import jakarta.annotation.PreDestroy;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/**
 * netty 服务启动类
 */
@Component
@Slf4j
public class NettyServer implements CommandLineRunner {
    /**
     * 业务处理器（Sharable 单例，内部用 ChannelGroup 管理连接，故必须复用同一实例）
     */
    @Autowired
    private NettyServerHandler nettyServerHandler;

    @Value("${netty.port}")
    private int port;

    /** P1 #14：boss 线程数，0=Netty 默认（1）；仅 accept 新连接，一般不需要多开 */
    @Value("${netty.boss-threads:0}")
    private int bossThreads;

    /** P1 #14：worker 线程数，0=Netty 默认（CPU*2）；所有收发与业务处理都在这里 */
    @Value("${netty.worker-threads:0}")
    private int workerThreads;

    /** P1 #14：accept 队列长度（原硬编码 128，设备突发重连时容易打满后直接拒连） */
    @Value("${netty.so-backlog:512}")
    private int soBacklog;

    /** P1 #14：读空闲判定秒数（原硬编码 120s，设备异常断链靠它对端超时兜底） */
    @Value("${netty.reader-idle-seconds:120}")
    private int readerIdleSeconds;

    /** P1 #14：单帧最大字节数（原硬编码 4096），防超长报文把解码缓冲撑爆 */
    @Value("${netty.max-frame-length:4096}")
    private int maxFrameLength;

    /**
     * P1 #14：内存泄漏检测级别（disabled/simple/paranoid）。
     * 默认 simple——生产长期跑足够定位泄漏；paranoid 每次分配都抽样，性能代价大，只在排查期临时开。
     */
    @Value("${netty.leak-detection-level:simple}")
    private String leakDetectionLevel;

    private EventLoopGroup mainGroup;
    private EventLoopGroup subGroup;
    private ServerBootstrap server;
    private ChannelFuture future;

    @Override
    public void run(String... args) throws Exception {
        applyLeakDetection();

        // NIO线程组在启动时按配置创建（构造器执行早于 @Value 注入，不能放构造器里读配置）
        mainGroup = new MultiThreadIoEventLoopGroup(bossThreads, new DefaultThreadFactory("netty-boss"), NioIoHandler.newFactory());
        subGroup = new MultiThreadIoEventLoopGroup(workerThreads, new DefaultThreadFactory("netty-worker"), NioIoHandler.newFactory());

        // 服务初始化工具，封装初始化服务的复杂代码
        server = new ServerBootstrap();

        // 配置netty服务端（nettyServerHandler 及其依赖此时已注入完毕）
        server.group(mainGroup, subGroup)
                .option(ChannelOption.SO_BACKLOG, soBacklog)// accept 队列长度
                // 池化内存分配：高频小报文场景下显著降低 GC 与内存碎片
                .option(ChannelOption.ALLOCATOR, PooledByteBufAllocator.DEFAULT)
                .childOption(ChannelOption.ALLOCATOR, PooledByteBufAllocator.DEFAULT)
                .childOption(ChannelOption.SO_KEEPALIVE, true)
                // 关闭 Nagle，GPS 小包实时上报不等聚合
                .childOption(ChannelOption.TCP_NODELAY, true)
                // 慢客户端保护：对端不收数据时写缓冲到高水位就停写，避免内存被拖垮
                .childOption(ChannelOption.WRITE_BUFFER_WATER_MARK,
                        new WriteBufferWaterMark(32 * 1024, 64 * 1024))
                .channel(NioServerSocketChannel.class)// 指定使用NioServerSocketChannel产生一个Channel用来接收连接
                // childHandler 接收的是每个入站连接（NioSocketChannel），
                // 泛型误写 NioServerSocketChannel 会致 initChannel 每连接 ClassCastException（2026-10-17 修复）
                .childHandler(new ChannelInitializer<SocketChannel>() {
                    @Override
                    protected void initChannel(SocketChannel ch) {
                        // 报文约定：以换行符 \n 分隔。LineBasedFrameDecoder 解决 TCP 拆包/粘包，
                        // 单帧超上限抛 TooLongFrameException（由 exceptionCaught 关连接）
                        ch.pipeline().addLast(new LineBasedFrameDecoder(maxFrameLength));
                        ch.pipeline().addLast(new StringDecoder(StandardCharsets.UTF_8));
                        ch.pipeline().addLast(new StringEncoder(StandardCharsets.UTF_8));
                        ch.pipeline().addLast(new IdleStateHandler(readerIdleSeconds, 0, 0, TimeUnit.SECONDS));
                        ch.pipeline().addLast(nettyServerHandler);
                    }
                });//具体处理网络IO事件

        log.info("Netty 参数: boss={}, worker={}, backlog={}, readerIdle={}s, maxFrame={}, leak={}",
                bossThreads, workerThreads, soBacklog, readerIdleSeconds, maxFrameLength, leakDetectionLevel);

        // 启动netty服务端，绑定端口
        this.future = server.bind(port);
        this.future.sync();
        if (!this.future.isSuccess()) {
            throw new IllegalStateException("Netty 绑定端口失败: " + port, this.future.cause());
        }
        log.info("Netty Server 启动成功，端口：{}", port);
    }

    /** 设置 ByteBuf 泄漏检测级别；非法值回落 simple */
    private void applyLeakDetection() {
        ResourceLeakDetector.Level level;
        try {
            level = ResourceLeakDetector.Level.valueOf(leakDetectionLevel.trim().toUpperCase());
        } catch (Exception e) {
            log.warn("netty.leak-detection-level={} 非法，回落 simple", leakDetectionLevel);
            level = ResourceLeakDetector.Level.SIMPLE;
        }
        ResourceLeakDetector.setLevel(level);
    }

    /**
     * 优雅关闭，释放 Netty 资源
     */
    @PreDestroy
    public void destroy() {
        log.info("Netty Server 正在关闭...");
        try {
            if (future != null && future.channel() != null) {
                future.channel().close();
            }
        } catch (Exception e) {
            log.error("Netty关闭channel失败", e);
        }
        // 先停拉新连接，再等在途任务排空，避免发布时在途帧被直接断掉（R-netty-014）
        if (mainGroup != null) {
            mainGroup.shutdownGracefully().awaitUninterruptibly(5, java.util.concurrent.TimeUnit.SECONDS);
        }
        if (subGroup != null) {
            subGroup.shutdownGracefully().awaitUninterruptibly(5, java.util.concurrent.TimeUnit.SECONDS);
        }
        log.info("Netty Server 已关闭");
    }
}

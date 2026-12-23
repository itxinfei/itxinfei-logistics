package com.itxinfei.logistics.jt808;

import com.itxinfei.logistics.service.RabbitSender;
import io.netty.bootstrap.ServerBootstrap;
import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.ChannelOption;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import io.netty.handler.timeout.IdleStateHandler;

import java.lang.reflect.Field;
import java.util.concurrent.TimeUnit;

/**
 * JT/T 808 本地冒烟台（《79》卡 H-8）
 *
 * <p><b>为什么需要它</b>：接真终端前必须证明"二进制帧能被正确拆开、位置能转成 MQ 消息"。
 * 但完整启动 netty 服务要连 Nacos/MySQL/RabbitMQ，只为验协议太重。
 * 本类用真实 Netty 流水线（{@link Jt808FrameDecoder} + {@link Jt808Handler}）起一个临时端口，
 * 只把 MQ 发送换成打印，其余代码路径与生产完全一致。</p>
 *
 * <p>跑法（itxinfei-logistics-netty 模块根目录）：</p>
 * <pre>
 * mvn -q test-compile
 * java -cp target/test-classes;target/classes com.itxinfei.logistics.jt808.Jt808LocalHarness
 * </pre>
 * <p>它会：起监听 18613 → 调 {@link Jt808Simulator} 上报 5 个点 → 打印收到的 MQ 报文 → 关闭。</p>
 */
public final class Jt808LocalHarness {
private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(Jt808LocalHarness.class);

    /** 冒烟台端口，特意避开生产的 8613，防止误连 */
    private static final int PORT = 18613;

    private Jt808LocalHarness() {
    }

    public static void main(String[] args) throws Exception {
        // 用打印版 sender 替换 MQ 发送，验证 handler 组装的报文内容
        RabbitSender stub = new RabbitSender() {
            @Override
            public java.util.concurrent.CompletableFuture<Boolean> sendGpsTraceAsync(String truckId, String message) {
                log.info("[冒烟台] 捕获到轨迹消息 truckId={} json={}", truckId, message);
                return java.util.concurrent.CompletableFuture.completedFuture(true);
            }
        };
        Jt808Handler handler = new Jt808Handler(stub);
        // @Value 字段在非 Spring 环境下不会注入，这里手工赋值模拟真实配置
        setField(handler, "defaultTenantId", 1L);
        setField(handler, "terminalMap", "");

        EventLoopGroup boss = new NioEventLoopGroup(1);
        EventLoopGroup worker = new NioEventLoopGroup();
        try {
            ServerBootstrap bootstrap = new ServerBootstrap();
            bootstrap.group(boss, worker)
                    .option(ChannelOption.SO_BACKLOG, 16)
                    .channel(NioServerSocketChannel.class)
                    .childHandler(new ChannelInitializer<SocketChannel>() {
                        @Override
                        protected void initChannel(SocketChannel ch) {
                            ch.pipeline().addLast(new IdleStateHandler(30, 0, 0, TimeUnit.SECONDS));
                            ch.pipeline().addLast(new Jt808FrameDecoder());
                            ch.pipeline().addLast(handler);
                        }
                    });
            ChannelFuture future = bootstrap.bind(PORT).sync();
            log.info("[冒烟台] 已监听 {}", PORT + "，开始模拟终端上报…");

            Jt808Simulator.main(new String[]{"127.0.0.1", String.valueOf(PORT), "13800138000", "5", "100"});

            Thread.sleep(500);
            future.channel().close();
            log.info("[冒烟台] 结束");
        } finally {
            boss.shutdownGracefully();
            worker.shutdownGracefully();
        }
    }

    private static void setField(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }
}

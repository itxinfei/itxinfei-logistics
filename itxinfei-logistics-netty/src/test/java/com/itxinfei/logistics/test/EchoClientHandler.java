package com.itxinfei.logistics.test;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.SimpleChannelInboundHandler;
import io.netty.util.CharsetUtil;
import java.nio.charset.Charset;

public class EchoClientHandler extends SimpleChannelInboundHandler<ByteBuf> {
private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(EchoClientHandler.class);

    @Override
    public void channelActive(ChannelHandlerContext ctx) throws Exception {
        log.info("client channelActive..");
        ctx.writeAndFlush(Unpooled.copiedBuffer("{\"businessId\": \"640203744219136\",  \"currentTime\": \"20200608144843\",\"lat\": \"30\",\"licensePlate\": \"test6666666\",\"lng\": \"30\",\"name\": \"testsiji001\",\"team\": \"string\",\"transportTaskId\": \"2453329636626432\",\"type\": \"truck\"}", CharsetUtil.UTF_8)); // 必须有flush
    }

    @Override
    protected void channelRead0(ChannelHandlerContext ctx, ByteBuf msg) throws Exception {
        log.info("client channelRead..");
        ByteBuf buf = msg.readBytes(msg.readableBytes());
        log.info("Client received:{}; The value is:{}", ByteBufUtil.hexDump(buf), buf.toString(Charset.forName("utf-8")));
        //ctx.channel().close().sync();// client关闭channel连接
    }

    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) throws Exception {
        log.error("", cause);
        ctx.close();
    }

}
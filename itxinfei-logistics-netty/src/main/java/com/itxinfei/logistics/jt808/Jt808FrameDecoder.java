package com.itxinfei.logistics.jt808;

import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.codec.ByteToMessageDecoder;
import com.itxinfei.logistics.config.GpsMetrics;
import lombok.extern.slf4j.Slf4j;

import java.util.List;

/**
 * JT/T 808 帧解码器（《79》卡 H-8 / BDS-02）
 *
 * <p>808 报文的物理格式是：{@code 7E | 消息头+消息体+校验码（转义后） | 7E}，
 * 其中转义规则为 {@code 0x7E → 0x7D 0x02}、{@code 0x7D → 0x7D 0x01}。
 * 本解码器负责三件事：找帧、去转义、验校验；<b>不解析业务字段</b>
 * （业务解析在 {@link Jt808Handler}，两者分开才不会把协议细节和业务口径搅在一起）。</p>
 *
 * <p><b>为什么校验失败只丢这一帧而不是关连接</b>：车载终端在弱网下偶发半包/错包是常态，
 * 关连接会让车辆长时间失联，代价远大于丢一帧。丢帧会 warn，便于定位设备质量。</p>
 */
@Slf4j
public class Jt808FrameDecoder extends ByteToMessageDecoder {

    /** 帧头/帧尾标识 */
    static final byte FLAG = 0x7E;

    /** 转义字符 */
    static final byte ESCAPE = 0x7D;

    /** 转义还原：7D 02 → 7E */
    static final byte ESCAPE_FLAG = 0x02;

    /** 转义还原：7D 01 → 7D */
    static final byte ESCAPE_ESCAPE = 0x01;

    /** 单帧最大长度（含标识位）：808 位置汇报正常不到 100 字节，留足扩展余量防内存打爆 */
    private static final int MAX_FRAME_LENGTH = 4096;

    /**
     * 丢帧计数（R-netty-021），可为 null（联调 harness 直接 new 时不装配 actuator，计数跳过）。
     */
    private final GpsMetrics gpsMetrics;

    public Jt808FrameDecoder() {
        this(null);
    }

    public Jt808FrameDecoder(GpsMetrics gpsMetrics) {
        this.gpsMetrics = gpsMetrics;
    }

    @Override
    protected void decode(ChannelHandlerContext ctx, ByteBuf in, List<Object> out) {
        // 1. 丢弃帧头之前的噪声字节（设备重连时可能残留上次的半帧）
        while (in.isReadable() && in.getByte(in.readerIndex()) != FLAG) {
            in.readByte();
        }
        if (in.readableBytes() < 2) {
            return;
        }
        // 2. 找帧尾：从帧头后一个字节开始找下一个 0x7E
        int start = in.readerIndex();
        int end = -1;
        for (int i = start + 1; i < in.writerIndex(); i++) {
            if (in.getByte(i) == FLAG) {
                end = i;
                break;
            }
            if (i - start > MAX_FRAME_LENGTH) {
                log.warn("[JT808] 单帧超过 {} 字节仍未见帧尾，丢弃该连接缓冲", MAX_FRAME_LENGTH);
                if (gpsMetrics != null) {
                    gpsMetrics.frameOverlong();
                }
                in.skipBytes(in.readableBytes());
                return;
            }
        }
        if (end < 0) {
            // 半包：等下一批数据
            return;
        }
        // 3. 取帧内字节（不含两侧 7E）
        int payloadLength = end - start - 1;
        if (payloadLength <= 0) {
            // 空帧（连续两个 7E）：跳过帧头即可
            in.skipBytes(1);
            return;
        }
        byte[] escaped = new byte[payloadLength];
        in.getBytes(start + 1, escaped);
        in.readerIndex(end + 1);

        // 4. 去转义
        byte[] raw = unescape(escaped);
        if (raw == null || raw.length < 2) {
            log.warn("[JT808] 去转义后长度不足，丢弃该帧");
            if (raw == null && gpsMetrics != null) {
                gpsMetrics.frameUnescapeInvalid();
            }
            return;
        }

        // 5. 校验：最后一个字节是校验码，此前所有字节异或
        byte checksum = raw[raw.length - 1];
        byte actual = 0;
        for (int i = 0; i < raw.length - 1; i++) {
            actual ^= raw[i];
        }
        if (checksum != actual) {
            log.warn("[JT808] 校验码不匹配（期望 {} 实际 {}），丢弃该帧", checksum & 0xFF, actual & 0xFF);
            if (gpsMetrics != null) {
                gpsMetrics.frameChecksumMismatch();
            }
            return;
        }

        // 6. 去掉校验码后交给业务处理器
        byte[] message = new byte[raw.length - 1];
        System.arraycopy(raw, 0, message, 0, message.length);
        out.add(message);
    }

    /**
     * 转义还原：7D 02 → 7E、7D 01 → 7D，其余原样
     *
     * @param escaped 转义后的字节
     * @return 还原后的字节；转义序列非法返回 null
     */
    private byte[] unescape(byte[] escaped) {
        byte[] result = new byte[escaped.length];
        int pos = 0;
        for (int i = 0; i < escaped.length; i++) {
            byte b = escaped[i];
            if (b == ESCAPE) {
                if (i + 1 >= escaped.length) {
                    return null;
                }
                byte next = escaped[++i];
                if (next == ESCAPE_FLAG) {
                    result[pos++] = FLAG;
                } else if (next == ESCAPE_ESCAPE) {
                    result[pos++] = ESCAPE;
                } else {
                    return null;
                }
            } else {
                result[pos++] = b;
            }
        }
        byte[] trimmed = new byte[pos];
        System.arraycopy(result, 0, trimmed, 0, pos);
        return trimmed;
    }
}

package com.itxinfei.logistics.jt808;

import java.nio.charset.StandardCharsets;

/**
 * JT/T 808 报文的编解码工具（《79》卡 H-8 / BDS-02）
 *
 * <p>只做协议层的字节拼装/拆解：消息头解析、位置汇报（0x0200）解析、
 * 通用应答（0x8001）组装、转义与校验。<b>不碰业务</b>（谁的车、落哪张表由 {@link Jt808Handler} 决定），
 * 这样模拟器与服务端可以共用同一套字节逻辑，避免"模拟器能过、真设备过不了"。</p>
 *
 * <p>808 消息头（2013 版，共 12 字节）：</p>
 * <pre>
 * 消息ID(2) | 消息体属性(2) | 终端手机号(6,BCD) | 消息流水号(2) | [消息包封装项(4, 仅分包时)]
 * 消息体属性：bit0-9 消息体长度，bit10-12 加密方式，bit13 分包标志，bit14 版本标识
 * </pre>
 */
public final class Jt808Codec {

    /** 终端注册 */
    public static final int MSG_REGISTER = 0x0100;

    /** 心跳 */
    public static final int MSG_HEARTBEAT = 0x0002;

    /** 位置信息汇报 */
    public static final int MSG_LOCATION_REPORT = 0x0200;

    /** 平台通用应答 */
    public static final int MSG_COMMON_REPLY = 0x8001;

    /** 消息头长度（不含分包封装项） */
    public static final int HEADER_LENGTH = 12;

    private Jt808Codec() {
    }

    /**
     * 解析出的消息头
     *
     * @param msgId        消息ID
     * @param bodyLength   消息体长度
     * @param terminalPhone 终端手机号（BCD 解出的十进制字符串，如 "13800138000"）
     * @param serial       消息流水号
     * @param subpackage   是否分包（分包消息本接入层只记录不复原：位置汇报不分包）
     * @param body         消息体
     */
    public record Message(int msgId, int bodyLength, String terminalPhone, int serial,
                          boolean subpackage, byte[] body) {
    }

    /**
     * 解析消息头 + 切出消息体
     *
     * @param message 已去转义、已去校验码的整帧字节
     * @return 解析结果；长度不足返回 null
     */
    public static Message parse(byte[] message) {
        if (message == null || message.length < HEADER_LENGTH) {
            return null;
        }
        int msgId = ((message[0] & 0xFF) << 8) | (message[1] & 0xFF);
        int props = ((message[2] & 0xFF) << 8) | (message[3] & 0xFF);
        int bodyLength = props & 0x03FF;
        boolean subpackage = ((props >> 13) & 0x01) == 1;

        String terminalPhone = decodeBcdPhone(message, 4, 6);
        int serial = ((message[10] & 0xFF) << 8) | (message[11] & 0xFF);

        int bodyStart = HEADER_LENGTH + (subpackage ? 4 : 0);
        int available = message.length - bodyStart;
        int realLength = Math.min(bodyLength, Math.max(available, 0));
        byte[] body = new byte[realLength];
        if (realLength > 0) {
            System.arraycopy(message, bodyStart, body, 0, realLength);
        }
        return new Message(msgId, realLength, terminalPhone, serial, subpackage, body);
    }

    /**
     * 解析位置汇报（0x0200）消息体
     *
     * <p>字段顺序（部标）：报警标志(4) 状态(4) 纬度(4) 经度(4) 高程(2) 速度(2) 方向(2) 时间(6 BCD)。
     * 纬度/经度单位是 1e-6 度，速度单位是 0.1km/h。</p>
     *
     * @param body 消息体
     * @return 位置对象；长度不足返回 null
     */
    public static LocationReport parseLocation(byte[] body) {
        if (body == null || body.length < 28) {
            return null;
        }
        long alarmFlag = readUint32(body, 0);
        long status = readUint32(body, 4);
        double lat = readUint32(body, 8) / 1_000_000.0;
        double lng = readUint32(body, 12) / 1_000_000.0;
        int altitude = ((body[16] & 0xFF) << 8) | (body[17] & 0xFF);
        double speedKmh = (((body[18] & 0xFF) << 8) | (body[19] & 0xFF)) / 10.0;
        int direction = ((body[20] & 0xFF) << 8) | (body[21] & 0xFF);
        String reportTime = decodeBcdTime(body, 22);
        return new LocationReport(lat, lng, altitude, speedKmh, direction, reportTime, alarmFlag, status);
    }

    /**
     * 位置汇报值对象
     *
     * @param latitude   纬度（度）
     * @param longitude  经度（度）
     * @param altitude   高程（米）
     * @param speedKmh   速度（km/h）
     * @param direction  方向（0~359 度）
     * @param reportTime 终端上报时间（yyyyMMddHHmmss，14 位；异常时为空串）
     * @param alarmFlag  报警标志位（部标定义，本接入层原样透传）
     * @param status     车辆状态位
     */
    public record LocationReport(double latitude, double longitude, int altitude, double speedKmh,
                                 int direction, String reportTime, long alarmFlag, long status) {
    }

    /**
     * 组装平台通用应答（0x8001），设备侧据此判定上报是否被接收
     *
     * @param terminalPhone 终端手机号
     * @param serial        本平台消息流水号
     * @param replySerial   被应答消息的流水号
     * @param replyMsgId    被应答消息的消息ID
     * @param result        结果：0 成功 / 1 失败 / 2 消息有误 / 3 不支持
     * @return 可直接写回通道的完整帧（含 7E 标识与转义）
     */
    public static byte[] buildCommonReply(String terminalPhone, int serial, int replySerial,
                                          int replyMsgId, int result) {
        byte[] body = new byte[5];
        body[0] = (byte) ((replySerial >> 8) & 0xFF);
        body[1] = (byte) (replySerial & 0xFF);
        body[2] = (byte) ((replyMsgId >> 8) & 0xFF);
        body[3] = (byte) (replyMsgId & 0xFF);
        body[4] = (byte) result;
        return buildFrame(MSG_COMMON_REPLY, terminalPhone, serial, body);
    }

    /**
     * 组装一帧 808 报文（含转义与校验），模拟器与服务端共用
     *
     * @param msgId         消息ID
     * @param terminalPhone 终端手机号（11 位十进制或更短）
     * @param serial        流水号
     * @param body          消息体
     * @return 完整帧字节
     */
    public static byte[] buildFrame(int msgId, String terminalPhone, int serial, byte[] body) {
        int bodyLength = body == null ? 0 : body.length;
        byte[] frame = new byte[HEADER_LENGTH + bodyLength + 1];
        frame[0] = (byte) ((msgId >> 8) & 0xFF);
        frame[1] = (byte) (msgId & 0xFF);
        // 消息体属性：仅低位 10 位放长度，不加密、不分包（够位置汇报与模拟器用）
        frame[2] = (byte) ((bodyLength >> 8) & 0x03);
        frame[3] = (byte) (bodyLength & 0xFF);
        encodeBcdPhone(frame, 4, terminalPhone);
        frame[10] = (byte) ((serial >> 8) & 0xFF);
        frame[11] = (byte) (serial & 0xFF);
        if (bodyLength > 0) {
            System.arraycopy(body, 0, frame, HEADER_LENGTH, bodyLength);
        }
        // 校验码：从头到消息体末的异或
        byte checksum = 0;
        for (int i = 0; i < frame.length - 1; i++) {
            checksum ^= frame[i];
        }
        frame[frame.length - 1] = checksum;
        return escape(frame);
    }

    /**
     * 组装位置汇报（0x0200）消息体，供模拟器使用（与 {@link #parseLocation} 严格对称）
     *
     * @param lat        纬度（度）
     * @param lng        经度（度）
     * @param altitude   高程（米）
     * @param speedKmh   速度（km/h）
     * @param direction  方向（度）
     * @param bcdTime    6 字节 BCD 时间 yyMMddHHmmss
     * @return 28 字节消息体
     */
    public static byte[] buildLocationBody(double lat, double lng, int altitude, double speedKmh,
                                           int direction, byte[] bcdTime) {
        byte[] body = new byte[28];
        writeUint32(body, 0, 0L);
        writeUint32(body, 4, 0L);
        writeUint32(body, 8, Math.round(lat * 1_000_000));
        writeUint32(body, 12, Math.round(lng * 1_000_000));
        body[16] = (byte) ((altitude >> 8) & 0xFF);
        body[17] = (byte) (altitude & 0xFF);
        int speedRaw = (int) Math.round(speedKmh * 10);
        body[18] = (byte) ((speedRaw >> 8) & 0xFF);
        body[19] = (byte) (speedRaw & 0xFF);
        body[20] = (byte) ((direction >> 8) & 0xFF);
        body[21] = (byte) (direction & 0xFF);
        System.arraycopy(bcdTime, 0, body, 22, 6);
        return body;
    }

    /**
     * 时间转 6 字节 BCD（yyMMddHHmmss）
     *
     * @param time 时间，格式 yyyy-MM-dd HH:mm:ss
     * @return BCD 字节；解析失败返回 null
     */
    public static byte[] bcdTimeOf(String time) {
        if (time == null || time.length() < 19) {
            return null;
        }
        String digits = time.replaceAll("[^0-9]", "");
        if (digits.length() < 14) {
            return null;
        }
        // 部标 BCD 时间是 6 字节 yyMMddHHmmss，**不含世纪**；
        // 入参是 14 位 yyyyMMddHHmmss，故跳过前 2 位世纪（否则会错位成 yy=20、MM=26 被判定非法）
        String shortDigits = digits.substring(2, 14);
        byte[] bcd = new byte[6];
        for (int i = 0; i < 6; i++) {
            int high = shortDigits.charAt(2 * i) - '0';
            int low = shortDigits.charAt(2 * i + 1) - '0';
            bcd[i] = (byte) ((high << 4) | low);
        }
        return bcd;
    }

    /**
     * 整帧转义：7E → 7D 02、7D → 7D 01，并补两侧 7E 标识
     */
    private static byte[] escape(byte[] raw) {
        byte[] temp = new byte[raw.length * 2 + 2];
        int pos = 0;
        temp[pos++] = Jt808FrameDecoder.FLAG;
        for (byte b : raw) {
            if (b == Jt808FrameDecoder.FLAG) {
                temp[pos++] = Jt808FrameDecoder.ESCAPE;
                temp[pos++] = Jt808FrameDecoder.ESCAPE_FLAG;
            } else if (b == Jt808FrameDecoder.ESCAPE) {
                temp[pos++] = Jt808FrameDecoder.ESCAPE;
                temp[pos++] = Jt808FrameDecoder.ESCAPE_ESCAPE;
            } else {
                temp[pos++] = b;
            }
        }
        temp[pos++] = Jt808FrameDecoder.FLAG;
        byte[] result = new byte[pos];
        System.arraycopy(temp, 0, result, 0, pos);
        return result;
    }

    /** 读无符号 32 位（大端） */
    private static long readUint32(byte[] src, int offset) {
        return ((long) (src[offset] & 0xFF) << 24)
                | ((long) (src[offset + 1] & 0xFF) << 16)
                | ((long) (src[offset + 2] & 0xFF) << 8)
                | (src[offset + 3] & 0xFF);
    }

    /** 写无符号 32 位（大端） */
    private static void writeUint32(byte[] dst, int offset, long value) {
        dst[offset] = (byte) ((value >> 24) & 0xFF);
        dst[offset + 1] = (byte) ((value >> 16) & 0xFF);
        dst[offset + 2] = (byte) ((value >> 8) & 0xFF);
        dst[offset + 3] = (byte) (value & 0xFF);
    }

    /**
     * 手机号 BCD 编码（12 位补前导 0 的 BCD，部标要求 6 字节）
     *
     * <p>不足 12 位左侧补 '0'。例："13800138000" → 01 38 00 13 80 00（高位在前）。</p>
     */
    private static void encodeBcdPhone(byte[] dst, int offset, String phone) {
        String digits = phone == null ? "" : phone.replaceAll("[^0-9]", "");
        while (digits.length() < 12) {
            digits = "0" + digits;
        }
        if (digits.length() > 12) {
            digits = digits.substring(digits.length() - 12);
        }
        for (int i = 0; i < 6; i++) {
            int high = digits.charAt(2 * i) - '0';
            int low = digits.charAt(2 * i + 1) - '0';
            dst[offset + i] = (byte) ((high << 4) | low);
        }
    }

    /**
     * 手机号 BCD 解码：去掉前导 0 后返回十进制字符串
     */
    private static String decodeBcdPhone(byte[] src, int offset, int length) {
        StringBuilder sb = new StringBuilder(length * 2);
        for (int i = 0; i < length; i++) {
            int high = (src[offset + i] >> 4) & 0x0F;
            int low = src[offset + i] & 0x0F;
            sb.append(high).append(low);
        }
        String digits = sb.toString().replaceFirst("^0+", "");
        return digits.isEmpty() ? "0" : digits;
    }

    /**
     * 6 字节 BCD 时间 → yyyyMMddHHmmss（14 位，年份按 2000 年段补全，与部标 2000~2099 口径一致）。
     *
     * <p>必须是 14 位紧凑格式：全链路（GpsLocationValidator / 轨迹缓存 / 落库）只认这一种，
     * 带分隔符的 dashed 串会被整批判非法丢弃（R-netty-001）。</p>
     */
    private static String decodeBcdTime(byte[] src, int offset) {
        int yy = bcdByte(src[offset]);
        int mm = bcdByte(src[offset + 1]);
        int dd = bcdByte(src[offset + 2]);
        int hh = bcdByte(src[offset + 3]);
        int mi = bcdByte(src[offset + 4]);
        int ss = bcdByte(src[offset + 5]);
        // 六个字段统一判界：非法 BCD（-1）一律拦下，避免出现 "-1" 分钟这类脏时间（R-netty-008）
        if (yy < 0 || mm < 1 || mm > 12 || dd < 1 || dd > 31
                || hh < 0 || hh > 23 || mi < 0 || mi > 59 || ss < 0 || ss > 59) {
            // 设备时钟异常（未校时）时不能塞脏时间，回落空串由业务侧决定是否丢弃
            return "";
        }
        return String.format("20%02d%02d%02d%02d%02d%02d", yy, mm, dd, hh, mi, ss);
    }

    /** 单字节 BCD → 十进制，非法返回 -1 */
    private static int bcdByte(byte value) {
        int high = (value >> 4) & 0x0F;
        int low = value & 0x0F;
        if (high > 9 || low > 9) {
            return -1;
        }
        return high * 10 + low;
    }

    /** 仅用于日志/调试：把字节转十六进制串 */
    public static String hex(byte[] bytes) {
        if (bytes == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format("%02X", b));
        }
        return sb.toString();
    }

    /** 终端手机号转字节（模拟器/调试用） */
    public static byte[] phoneBytes(String phone) {
        return phone == null ? new byte[0] : phone.getBytes(StandardCharsets.US_ASCII);
    }
}

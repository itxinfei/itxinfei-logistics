package com.itxinfei.logistics.jt808;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * JT/T 808 终端模拟器（《79》卡 H-8 / BDS-02 联调用）
 *
 * <p><b>用途</b>：硬件到位前，用纯 JDK Socket 模拟一台北斗终端：注册 → 心跳 → 每秒一次位置汇报，
 * 报文与真实终端完全同构（7E 转义 + 异或校验 + 部标消息头），用来验证接入层能否"上报走通入库"。</p>
 *
 * <p><b>怎么跑</b>（在 itxinfei-logistics-netty 模块根目录，先让 netty 带 {@code jt808.enabled=true} 起来）：</p>
 * <pre>
 * mvn -q test-compile
 * java -cp target/test-classes;target/classes com.itxinfei.logistics.jt808.Jt808Simulator
 *
 * # 自定义：host port phone 点数 间隔毫秒
 * java -cp target/test-classes;target/classes com.itxinfei.logistics.jt808.Jt808Simulator \
 *      127.0.0.1 8613 13800138000 20 1000
 * </pre>
 *
 * <p>手机号默认 {@code 13800138000}；若 netty 未配 {@code jt808.terminal-map}，
 * 接入层会把终端号直接当车辆ID，所以联调时请保证库里有 id=13800138000 的车，
 * 或配 {@code jt808.terminal-map=13800138000:9001} 指向真实车辆。</p>
 *
 * <p>注意：本类只在 {@code src/test/java} 下，不会打进生产 jar。</p>
 */
public final class Jt808Simulator {
private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(Jt808Simulator.class);

    /** 默认终端手机号（与 netty 的 jt808.terminal-map 对齐即可） */
    private static final String DEFAULT_PHONE = "13800138000";

    /** 模拟轨迹起点：武汉江汉区（纬度、经度，单位度） */
    private static final double START_LAT = 30.592800;

    private static final double START_LNG = 114.305500;

    /** 每步位移（度）：约 0.0009 度 ≈ 100 米，看得出在动又不会飞出城区 */
    private static final double STEP = 0.0009;

    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private Jt808Simulator() {
    }

    public static void main(String[] args) throws Exception {
        String host = args.length > 0 ? args[0] : "127.0.0.1";
        int port = args.length > 1 ? Integer.parseInt(args[1]) : 8613;
        String phone = args.length > 2 ? args[2] : DEFAULT_PHONE;
        int points = args.length > 3 ? Integer.parseInt(args[3]) : 10;
        long intervalMs = args.length > 4 ? Long.parseLong(args[4]) : 1000L;

        System.out.printf("[模拟器] 连接 %s:%d，终端号=%s，上报 %d 个点，间隔 %dms%n",
                host, port, phone, points, intervalMs);
        try (Socket socket = new Socket(host, port)) {
            socket.setSoTimeout(5000);
            InputStream in = socket.getInputStream();
            OutputStream out = socket.getOutputStream();
            // 独立线程收平台应答：808 是双向协议，只发不收会看不到平台是否受理
            Thread reader = new Thread(() -> readReplies(in), "jt808-reply-reader");
            reader.setDaemon(true);
            reader.start();

            int serial = 1;
            // 1) 注册（0x0100）：消息体按部标放省域/市县/制造商/终端型号/终端ID，模拟器给最简占位
            byte[] registerBody = new byte[37];
            registerBody[0] = 0x00;
            registerBody[1] = 0x00;
            registerBody[2] = 0x00;
            registerBody[3] = 0x2A;
            byte[] terminalId = phone.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
            System.arraycopy(terminalId, 0, registerBody, 4, Math.min(terminalId.length, 20));
            out.write(Jt808Codec.buildFrame(Jt808Codec.MSG_REGISTER, phone, serial++, registerBody));
            out.flush();
            Thread.sleep(300);

            double lat = START_LAT;
            double lng = START_LNG;
            for (int i = 0; i < points; i++) {
                // 2) 位置汇报（0x0200）：时间用设备本地时间，坐标按 CGCS2000 口径（接入层原样透传）
                String now = LocalDateTime.now().format(TIME_FORMAT);
                byte[] bcdTime = Jt808Codec.bcdTimeOf(now);
                byte[] body = Jt808Codec.buildLocationBody(lat, lng, 25, 42.0, 90, bcdTime);
                byte[] frame = Jt808Codec.buildFrame(Jt808Codec.MSG_LOCATION_REPORT, phone, serial++, body);
                out.write(frame);
                out.flush();
                System.out.printf("[模拟器] #%d 上报 lng=%.6f lat=%.6f time=%s frame=%s%n",
                        i + 1, lng, lat, now, Jt808Codec.hex(frame));
                lat += STEP;
                lng += STEP;
                Thread.sleep(intervalMs);

                // 3) 每 5 个点发一次心跳（0x0002），验证心跳分支
                if ((i + 1) % 5 == 0) {
                    out.write(Jt808Codec.buildFrame(Jt808Codec.MSG_HEARTBEAT, phone, serial++, new byte[0]));
                    out.flush();
                    log.info("[模拟器] 心跳已发送");
                }
            }
            Thread.sleep(600);
            log.info("[模拟器] 发送完毕，退出");
        }
    }

    /**
     * 收平台应答（0x8001）并打印，便于确认平台受理结果（0 成功 / 1 失败 / 2 消息有误 / 3 不支持）
     */
    private static void readReplies(InputStream in) {
        byte[] buffer = new byte[1024];
        try {
            int len;
            while ((len = in.read(buffer)) > 0) {
                byte[] chunk = new byte[len];
                System.arraycopy(buffer, 0, chunk, 0, len);
                log.info("[模拟器] 收到平台应答: {}", Jt808Codec.hex(chunk));
            }
        } catch (Exception e) {
            log.info("[模拟器] 应答读取结束: {}", e.getMessage());
        }
    }
}

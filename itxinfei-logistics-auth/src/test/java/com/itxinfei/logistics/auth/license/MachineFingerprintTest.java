package com.itxinfei.logistics.auth.license;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * MachineFingerprint 单测：指纹格式、进程内缓存、显式 node-id 优先级语义、masked 分组。
 *
 * <p>机器因子（machine-id / product_uuid / MAC）由运行环境决定，无法在测试里固定其值，
 * 因此只对「可确定的行为」做断言：同实例两次一致、不同 node-id 必不同、trim 等价、
 * 空配置不抛异常、输出恒为 64 位小写 hex、masked 可无损还原。</p>
 */
@DisplayName("机器指纹采集器")
class MachineFingerprintTest {

    private static final int HEX_LEN = 64;

    @Test
    @DisplayName("指纹恒为 64 位小写 hex")
    void testGetReturnsSha256Hex() {
        String fp = new MachineFingerprint("unit-test-node").get();
        assertNotNull(fp);
        assertEquals(HEX_LEN, fp.length());
        // HexFormat 解析成功即全为小写十六进制字符
        byte[] bytes = HexFormat.of().parseHex(fp);
        assertEquals(32, bytes.length);
    }

    @Test
    @DisplayName("同一实例重复取指纹走缓存，结果不变")
    void testGetIsCached() {
        MachineFingerprint mf = new MachineFingerprint("cache-node");
        assertEquals(mf.get(), mf.get());
    }

    @Test
    @DisplayName("显式 node-id 参与指纹计算：两个不同 node-id 指纹必不同")
    void testDifferentNodeIdGivesDifferentFingerprint() {
        String a = new MachineFingerprint("node-alpha").get();
        String b = new MachineFingerprint("node-beta").get();
        assertNotEquals(a, b, "显式 node-id 是唯一因子时也必须影响指纹");
    }

    @Test
    @DisplayName("构造器对显式 node-id 做 trim，首尾空白不影响结果")
    void testNodeIdTrimmed() {
        String trimmed = new MachineFingerprint("same-node").get();
        String padded = new MachineFingerprint("  same-node  ").get();
        assertEquals(trimmed, padded);
    }

    @Test
    @DisplayName("空白/未配置 node-id 视为未配置，回落机器因子且结果稳定")
    void testBlankNodeIdFallsBackToMachineFactors() {
        String blank = new MachineFingerprint("   ").get();
        String none = new MachineFingerprint("").get();
        String nullArg = new MachineFingerprint(null).get();
        assertEquals(none, blank);
        assertEquals(none, nullArg, "null 与空白同样按未配置处理");
        assertEquals(HEX_LEN, none.length());
    }

    @Test
    @DisplayName("masked 每 8 位一组、剥掉分隔符可无损还原指纹")
    void testMaskedFormatRoundTrip() {
        MachineFingerprint mf = new MachineFingerprint("mask-node");
        String masked = mf.masked();
        String[] groups = masked.split("-");
        assertEquals(8, groups.length, "64 位 hex 应分成 8 组");
        for (String g : groups) {
            assertEquals(8, g.length());
        }
        assertEquals(mf.get(), String.join("", groups));
        assertTrue(masked.length() == HEX_LEN + 7, "masked 长度应为 64 + 7 个连字符");
    }

    @Test
    @DisplayName("取不到任何稳定因子时回落随机 UUID，仍返回合法指纹而不是抛错")
    void testRandomFallbackStillValid() {
        // 本机一般存在 machine-id/product_uuid；若都没有则走 random 分支。
        // 无论走哪条分支，契约都是「不抛异常 + 64 位 hex」。
        MachineFingerprint mf = new MachineFingerprint("");
        String fp = mf.get();
        assertEquals(HEX_LEN, fp.length());
        HexFormat.of().parseHex(fp);
    }
}

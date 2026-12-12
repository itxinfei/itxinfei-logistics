package com.itxinfei.logistics.utils;

import com.itxinfei.logistics.entity.LocationEntity;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link GpsLocationValidator} 单测（《65》Layer 1 · netty 报文校验口径）。
 *
 * <p>HTTP 与 TCP 两个上报入口共用这一套校验，任一放错都会让脏数据进 RabbitMQ，
 * 所以口径变化必须先过这里：</p>
 * <ul>
 *   <li>经纬度必须是十进制数字（拒绝 NaN/Infinity/科学计数法）；</li>
 *   <li>经度 [-180,180]、纬度 [-90,90]；</li>
 *   <li>设备时间必须真实存在（yyyyMMddHHmmss，严格解析，0230/2 月 30 日拒绝）；</li>
 *   <li>type 仅 truck/courier，大小写不敏感；</li>
 * </ul>
 *
 * <p>境内判定走 {@link CoordTransform#outOfChina}，口径为 eviltransform 标准包围盒
 * （2026-12-12 回退了会误伤西北/东北城市的“细化矩形”版）。曾被误判的城市已全部写进
 * {@link #testMajorChineseCitiesAreWithinChina()}，防止回退。</p>
 */
class GpsLocationValidatorTest {

    // ==================== 经纬度格式与范围 ====================

    @Test
    @DisplayName("合法十进制经纬度：含负号、小数、边界值")
    void testValidLngLat() {
        assertTrue(GpsLocationValidator.isValidLngLat("116.40", "39.90"));
        assertTrue(GpsLocationValidator.isValidLngLat("-73.9857", "40.7484"), "允许负经度（西半球格式合法，境内判定在下游）");
        assertTrue(GpsLocationValidator.isValidLngLat("180", "90"), "上边界含端点");
        assertTrue(GpsLocationValidator.isValidLngLat("-180", "-90"), "下边界含端点");
        assertTrue(GpsLocationValidator.isValidLngLat(" 116.4 ", " 39.9 "), "允许首尾空白");
    }

    @Test
    @DisplayName("非法经纬度：null / 非数字 / NaN / Infinity / 科学计数 / 多重小数点")
    void testInvalidLngLatFormat() {
        assertFalse(GpsLocationValidator.isValidLngLat(null, "39.9"));
        assertFalse(GpsLocationValidator.isValidLngLat("116.4", null));
        assertFalse(GpsLocationValidator.isValidLngLat("", "39.9"));
        assertFalse(GpsLocationValidator.isValidLngLat("abc", "39.9"));
        assertFalse(GpsLocationValidator.isValidLngLat("NaN", "39.9"));
        assertFalse(GpsLocationValidator.isValidLngLat("Infinity", "39.9"));
        assertFalse(GpsLocationValidator.isValidLngLat("1e5", "39.9"), "科学计数法一律拒绝");
        assertFalse(GpsLocationValidator.isValidLngLat("116.4.1", "39.9"));
        assertFalse(GpsLocationValidator.isValidLngLat("--116.4", "39.9"));
        assertFalse(GpsLocationValidator.isValidLngLat("１１６.４", "39.9"), "全角数字不是合法格式");
    }

    @Test
    @DisplayName("经纬度超出全球范围：拒绝")
    void testOutOfRangeLngLat() {
        assertFalse(GpsLocationValidator.isValidLngLat("180.0001", "39.9"));
        assertFalse(GpsLocationValidator.isValidLngLat("116.4", "90.0001"));
        assertFalse(GpsLocationValidator.isValidLngLat("-180.0001", "39.9"));
        assertFalse(GpsLocationValidator.isValidLngLat("116.4", "-90.0001"));
    }

    // ==================== 设备时间 ====================

    @Test
    @DisplayName("设备时间：真实存在的 yyyyMMddHHmmss 才通过")
    void testValidCurrentTime() {
        assertTrue(GpsLocationValidator.isValidCurrentTime("20261007143000"));
        assertTrue(GpsLocationValidator.isValidCurrentTime("20240229120000"), "2024 是闰年，2 月 29 日合法");
        assertTrue(GpsLocationValidator.isValidCurrentTime(" 20261007143000 "), "允许首尾空白");
    }

    @Test
    @DisplayName("设备时间：长度/格式/非法日期全部拒绝")
    void testInvalidCurrentTime() {
        assertFalse(GpsLocationValidator.isValidCurrentTime(null));
        assertFalse(GpsLocationValidator.isValidCurrentTime(""));
        assertFalse(GpsLocationValidator.isValidCurrentTime("20261007"), "位数不足");
        assertFalse(GpsLocationValidator.isValidCurrentTime("202610071430001"), "位数超长");
        assertFalse(GpsLocationValidator.isValidCurrentTime("2026100a143000"), "含非数字");
        assertFalse(GpsLocationValidator.isValidCurrentTime("20261307143000"), "13 月不存在");
        assertFalse(GpsLocationValidator.isValidCurrentTime("20260230143000"), "2 月 30 日不存在");
        assertFalse(GpsLocationValidator.isValidCurrentTime("20230229143000"), "2023 非闰年，2 月 29 日不存在");
        assertFalse(GpsLocationValidator.isValidCurrentTime("20261007253000"), "25 时不存在");
    }

    // ==================== 境内判定 ====================

    @Test
    @DisplayName("国内主要城市必须判为境内（含曾被误判的西北/东北城市）")
    void testMajorChineseCitiesAreWithinChina() {
        double[][] cities = {
                {116.40, 39.90},   // 北京
                {121.47, 31.23},   // 上海
                {113.26, 23.13},   // 广州
                {120.15, 30.27},   // 杭州
                {118.78, 32.07},   // 南京
                {104.07, 30.67},   // 成都
                {108.94, 34.34},   // 西安
                {126.53, 45.80},   // 哈尔滨
                {87.62, 43.82},    // 乌鲁木齐（旧“细化矩形”版会误判为境外）
                {103.83, 36.06},   // 兰州
                {91.11, 29.66},    // 拉萨
                {102.72, 25.04},   // 昆明
                {101.78, 36.62},   // 西宁
                {109.51, 18.25},   // 三亚（旧版把海南岛判为境外）
        };
        for (double[] c : cities) {
            assertTrue(GpsLocationValidator.isWithinChina(c[0], c[1]),
                    String.format("城市坐标 (%.2f, %.2f) 被误判为境外", c[0], c[1]));
        }
    }

    @Test
    @DisplayName("包围盒端点含边界：恰好落在边界上仍算境内")
    void testBoundingBoxEndpointsInclusive() {
        assertTrue(GpsLocationValidator.isWithinChina(72.004, 30.0), "经度下界含端点");
        assertTrue(GpsLocationValidator.isWithinChina(137.8347, 40.0), "经度上界含端点");
        assertTrue(GpsLocationValidator.isWithinChina(116.4, 0.8293), "纬度下界含端点");
        assertTrue(GpsLocationValidator.isWithinChina(116.4, 55.8271), "纬度上界含端点");
        // 越界即境外
        assertFalse(GpsLocationValidator.isWithinChina(72.0039, 30.0));
        assertFalse(GpsLocationValidator.isWithinChina(137.8348, 40.0));
    }

    @Test
    @DisplayName("境外坐标：拒绝")
    void testOutsideChinaRejected() {
        assertFalse(GpsLocationValidator.isWithinChina(139.69, 35.68), "东京");
        assertFalse(GpsLocationValidator.isWithinChina(-0.13, 51.51), "伦敦");
        assertFalse(GpsLocationValidator.isWithinChina(116.40, 60.00), "超出纬度上界");
        assertFalse(GpsLocationValidator.isWithinChina(116.40, 0.50), "低于纬度下界");
        assertFalse(GpsLocationValidator.isWithinChina(150.00, 39.90), "超出经度上界");
    }

    // ==================== 必填项统一校验 ====================

    private static LocationEntity validMessage() {
        LocationEntity e = new LocationEntity();
        e.setBusinessId("truck-001");
        e.setType("truck");
        e.setCurrentTime("20261007143000");
        e.setLng("116.40");
        e.setLat("39.90");
        return e;
    }

    @Test
    @DisplayName("合法报文：校验通过返回 null")
    void testValidateRequiredPasses() {
        assertNull(GpsLocationValidator.validateRequired(validMessage()));
    }

    @Test
    @DisplayName("type 大小写不敏感：TRUCK/Courier 均接受")
    void testTypeIsCaseInsensitive() {
        LocationEntity upper = validMessage();
        upper.setType("TRUCK");
        assertNull(GpsLocationValidator.validateRequired(upper));

        LocationEntity mixed = validMessage();
        mixed.setType("Courier");
        assertNull(GpsLocationValidator.validateRequired(mixed));
    }

    @Test
    @DisplayName("逐项必填缺失：返回对应中文错误")
    void testValidateRequiredErrorMessages() {
        assertEquals("上报数据不能为空", GpsLocationValidator.validateRequired(null));

        LocationEntity noBusinessId = validMessage();
        noBusinessId.setBusinessId("  ");
        assertEquals("businessId 不能为空（车辆id或快递员id）",
                GpsLocationValidator.validateRequired(noBusinessId));

        LocationEntity noType = validMessage();
        noType.setType(null);
        assertEquals("type 不能为空（truck/courier）", GpsLocationValidator.validateRequired(noType));

        LocationEntity badType = validMessage();
        badType.setType("train");
        assertEquals("type 非法，仅支持 truck/courier", GpsLocationValidator.validateRequired(badType));

        LocationEntity badTime = validMessage();
        badTime.setCurrentTime("2026-10-07 14:30:00");
        assertEquals("currentTime 非法，格式必须为真实的 yyyyMMddHHmmss（如 20261007143000）",
                GpsLocationValidator.validateRequired(badTime));

        LocationEntity noLngLat = validMessage();
        noLngLat.setLng(null);
        noLngLat.setLat(null);
        assertEquals("经纬度不能为空", GpsLocationValidator.validateRequired(noLngLat));

        LocationEntity badLngLat = validMessage();
        badLngLat.setLng("1e5");
        assertEquals("经纬度格式或范围非法，要求经度[-180,180]、纬度[-90,90]的十进制数字",
                GpsLocationValidator.validateRequired(badLngLat));

        LocationEntity outOfRange = validMessage();
        outOfRange.setLng("200");
        assertEquals("经纬度格式或范围非法，要求经度[-180,180]、纬度[-90,90]的十进制数字",
                GpsLocationValidator.validateRequired(outOfRange));

        LocationEntity outsideChina = validMessage();
        outsideChina.setLng("139.69");
        outsideChina.setLat("35.68");
        assertEquals("仅支持中国境内经纬度", GpsLocationValidator.validateRequired(outsideChina));
    }
}

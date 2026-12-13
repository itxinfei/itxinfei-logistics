package com.itxinfei.logistics.utils;

import com.itxinfei.logistics.common.geo.BaiduGeoClient;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link CoordTransform}（netty）与 {@code BaiduGeoClient}（common）坐标实现一致性测试。
 *
 * <p>两处各持有一份“同源”转换 + 境内判定（BaiduGeoClient 注释自认“后续可收敛下沉 common”）。
 * 在真正下沉之前，必须有一个测试钉住两边结果一致，否则任何一处单独改公式都会产生口径分叉：
 * netty 上报链路与 common 百度外呼链路会算出不同坐标，且没有任何报错。</p>
 *
 * <p>BaiduGeoClient 的转换方法是 private static，只能反射调用；这里不为此改生产代码可见性。</p>
 */
class CoordTransformConsistencyTest {

    /** 代表性采样点：华北/华东/华南/西南/东北/西北省会 + 曾被误判的海南岛 */
    private static final double[][] SAMPLES = {
            {116.404, 39.915},   // 北京
            {121.473, 31.230},   // 上海
            {113.264, 23.129},   // 广州
            {120.155, 30.274},   // 杭州
            {118.796, 32.060},   // 南京
            {104.066, 30.572},   // 成都
            {108.940, 34.341},   // 西安
            {126.534, 45.803},   // 哈尔滨
            {87.616, 43.825},    // 乌鲁木齐（旧版细化矩形曾判为境外）
            {103.834, 36.061},   // 兰州
            {91.117, 29.646},    // 拉萨
            {102.833, 24.881},   // 昆明
            {101.778, 36.617},   // 西宁
            {109.511, 18.252},   // 三亚（整个海南岛旧版曾判为境外）
    };

    /**
     * 真正在包围盒之外的采样点：应原样返回、不加偏移。
     *
     * <p>注意别拿首尔 (127.02,37.57)、曼谷 (100.50,13.76) 当“境外”样本——它们落在
     * eviltransform 标准包围盒内，按现行口径会被当作境内并加 GCJ02 偏移。这是该标准的
     * 固有粗糙度（盒内还含朝鲜半岛西部与日本西部），两处实现行为一致，不是分叉。</p>
     */
    private static final double[][] OUTSIDE_SAMPLES = {
            {139.691, 35.689},    // 东京（经度 > 137.8347）
            {-0.127, 51.507},     // 伦敦（经度 < 72.004）
            {151.209, -33.868},   // 悉尼（纬度 < 0.8293）
            {-74.006, 40.713},    // 纽约
            {-122.419, 37.775},   // 旧金山
    };

    /** 落在包围盒内的“地理上不在中国”点：按现行口径视为境内，两处必须同样偏移（用于锁住一致性而非正确性） */
    private static final double[][] INSIDE_BOX_BUT_FOREIGN = {
            {127.024, 37.566},    // 首尔
            {100.501, 13.756},    // 曼谷
            {135.502, 34.694},    // 大阪
    };

    // ==================== 转换逐位一致 ====================

    @Test
    @DisplayName("wgs84ToGcj02：两处实现结果逐位一致")
    void testWgs84ToGcj02Identical() throws Exception {
        Method m = transform("wgs84ToGcj02");
        for (double[] p : SAMPLES) {
            double[] a = CoordTransform.wgs84ToGcj02(p[0], p[1]);
            double[] b = (double[]) m.invoke(null, p[0], p[1]);
            assertEquals(a[0], b[0], 0.0, "经度不一致 " + p[0] + "," + p[1]);
            assertEquals(a[1], b[1], 0.0, "纬度不一致 " + p[0] + "," + p[1]);
        }
    }

    @Test
    @DisplayName("gcj02ToWgs84 / gcj02ToBd09 / bd09ToGcj02 / wgs84ToBd09 / bd09ToWgs84：两处逐位一致")
    void testOtherTransformsIdentical() throws Exception {
        String[][] pairs = {
                {"wgs84ToGcj02", "wgs84ToGcj02"},
                {"gcj02ToWgs84", "gcj02ToWgs84"},
                {"gcj02ToBd09", "gcj02ToBd09"},
                {"bd09ToGcj02", "bd09ToGcj02"},
                {"wgs84ToBd09", "wgs84ToBd09"},
                {"bd09ToWgs84", "bd09ToWgs84"},
        };
        for (String[] pair : pairs) {
            Method other = transform(pair[1]);
            for (double[] p : SAMPLES) {
                double[] a = invoke(CoordTransform.class, pair[0], p[0], p[1]);
                double[] b = (double[]) other.invoke(null, p[0], p[1]);
                assertEquals(a[0], b[0], 0.0, pair[0] + " 经度不一致 " + p[0] + "," + p[1]);
                assertEquals(a[1], b[1], 0.0, pair[0] + " 纬度不一致 " + p[0] + "," + p[1]);
            }
        }
    }

    // ==================== 境外不偏移 ====================

    @Test
    @DisplayName("境外坐标：两处都原样返回，不加 GCJ02 偏移")
    void testOutsideChinaUnshifted() throws Exception {
        Method other = transform("wgs84ToGcj02");
        for (double[] p : OUTSIDE_SAMPLES) {
            assertArrayEquals(new double[]{p[0], p[1]}, CoordTransform.wgs84ToGcj02(p[0], p[1]), 1e-12);
            assertArrayEquals(new double[]{p[0], p[1]}, (double[]) other.invoke(null, p[0], p[1]), 1e-12);
        }
    }

    @Test
    @DisplayName("包围盒内的涉外点（首尔/曼谷/大阪）：两处同样偏移，结果逐位一致")
    void testInsideBoxForeignPointsAgree() throws Exception {
        Method other = transform("wgs84ToGcj02");
        for (double[] p : INSIDE_BOX_BUT_FOREIGN) {
            assertFalse(CoordTransform.outOfChina(p[0], p[1]),
                    "样本应落在包围盒内：" + p[0] + "," + p[1]);
            double[] a = CoordTransform.wgs84ToGcj02(p[0], p[1]);
            double[] b = (double[]) other.invoke(null, p[0], p[1]);
            assertEquals(a[0], b[0], 0.0);
            assertEquals(a[1], b[1], 0.0);
            assertFalse(a[0] == p[0] && a[1] == p[1], "包围盒内应被偏移：" + p[0] + "," + p[1]);
        }
    }

    // ==================== 境内外判定一致 ====================

    @Test
    @DisplayName("outOfChina：两处判定在所有采样点与包围盒端点上一致")
    void testOutOfChinaAgrees() throws Exception {
        Method other = BaiduGeoClient.class.getDeclaredMethod("outOfChina", double.class, double.class);
        other.setAccessible(true);

        // 全部采样点 + 包围盒四个端点 + 端点内侧/外侧各一
        double[][] points = {
                {116.404, 39.915}, {87.616, 43.825}, {109.511, 18.252},
                {139.691, 35.689}, {100.501, 13.756}, {-0.127, 51.507},
                {72.004, 0.8293}, {137.8347, 55.8271},          // 端点含边界 = 境内
                {72.0039, 30.0}, {137.8348, 30.0},              // 经度外侧
                {100.0, 0.8292}, {100.0, 55.8272},              // 纬度外侧
        };
        for (double[] p : points) {
            boolean expected = CoordTransform.outOfChina(p[0], p[1]);
            assertEquals(expected, (Boolean) other.invoke(null, p[0], p[1]),
                    "境内外判定不一致 " + p[0] + "," + p[1]);
        }
    }

    @Test
    @DisplayName("包围盒端点判定：四个角点为境内，紧邻外侧为境外")
    void testBoundingBoxEndpoints() throws Exception {
        // 端点含边界（用 <= / >= 判定），所以角点是境内
        assertFalse(CoordTransform.outOfChina(72.004, 0.8293));
        assertFalse(CoordTransform.outOfChina(137.8347, 55.8271));
        // 紧邻外侧一个最小浮点量即境外
        assertTrue(CoordTransform.outOfChina(Math.nextDown(72.004), 30.0));
        assertTrue(CoordTransform.outOfChina(Math.nextUp(137.8347), 30.0));
        assertTrue(CoordTransform.outOfChina(100.0, Math.nextDown(0.8293)));
        assertTrue(CoordTransform.outOfChina(100.0, Math.nextUp(55.8271)));
    }

    // ==================== 辅助 ====================

    private static Method transform(String name) throws NoSuchMethodException {
        Method m = BaiduGeoClient.class.getDeclaredMethod(name, double.class, double.class);
        m.setAccessible(true);
        return m;
    }

    private static double[] invoke(Class<?> owner, String name, double lng, double lat) throws Exception {
        if (owner == CoordTransform.class) {
            switch (name) {
                case "wgs84ToGcj02": return CoordTransform.wgs84ToGcj02(lng, lat);
                case "gcj02ToWgs84": return CoordTransform.gcj02ToWgs84(lng, lat);
                case "gcj02ToBd09": return CoordTransform.gcj02ToBd09(lng, lat);
                case "bd09ToGcj02": return CoordTransform.bd09ToGcj02(lng, lat);
                case "wgs84ToBd09": return CoordTransform.wgs84ToBd09(lng, lat);
                case "bd09ToWgs84": return CoordTransform.bd09ToWgs84(lng, lat);
                default: throw new IllegalArgumentException(name);
            }
        }
        throw new IllegalArgumentException(owner.getName());
    }
}

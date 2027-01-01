package com.itxinfei.logistics.common.gps;

/**
 * 轨迹抽稀档位（《93》§SPEC-3.4：容差越大点越少）。
 *
 * <p>三档对应三种典型路况，不要按"高/中/低质量"理解——它们只是容差大小不同：
 * 村级小路要保住 S 弯，用 10m；高速长直用 100m 能把 6 万点压到几十个。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
public enum SimplifyLevel {

    /** 10m 容差：村级小路（保留最密形状） */
    HIGH(10.0),

    /** 30m 容差：省道县道（平衡压缩与精度） */
    MEDIUM(30.0),

    /** 100m 容差：高速干线（最大压缩） */
    LOW(100.0);

    private final double toleranceMeters;

    SimplifyLevel(double toleranceMeters) {
        this.toleranceMeters = toleranceMeters;
    }

    public double toleranceMeters() {
        return toleranceMeters;
    }

    /**
     * 语义名 → 枚举（不区分大小写），未知返回 null。
     * 与 {@code smartSimplify(roadType)} 的映射分离：道路类型归道路类型，档位归档位。
     */
    public static SimplifyLevel ofName(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        for (SimplifyLevel level : values()) {
            if (level.name().equalsIgnoreCase(name.trim())) {
                return level;
            }
        }
        return null;
    }
}

package com.itxinfei.logistics.optimizer.engine;

import com.itxinfei.logistics.optimizer.api.dto.ConstraintViolationDto;
import com.itxinfei.logistics.optimizer.api.dto.LoadOrderInput;
import com.itxinfei.logistics.optimizer.api.dto.LoadVehicleInput;
import com.itxinfei.logistics.optimizer.api.dto.SolveLoadPlanRequest;
import com.itxinfei.logistics.optimizer.config.OptimizerProperties;
import com.itxinfei.logistics.optimizer.domain.OptimizerRequestException;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 配载请求归一化与基础硬约束诊断。
 */
@Component
public class LoadPlanPreparator {

    private final OptimizerProperties properties;

    public LoadPlanPreparator(OptimizerProperties properties) {
        this.properties = properties;
    }

    public PreparedLoadProblem prepare(SolveLoadPlanRequest request) {
        if (request.orders().size() > properties.maxOrderCount()) {
            throw new OptimizerRequestException("订单数量超过求解上限: " + properties.maxOrderCount());
        }
        if (request.vehicles().size() > properties.maxVehicleCount()) {
            throw new OptimizerRequestException("车辆数量超过求解上限: " + properties.maxVehicleCount());
        }
        if (request.timeLimitMs() != null && request.timeLimitMs() <= 0) {
            throw new OptimizerRequestException("timeLimitMs 必须大于 0");
        }

        List<PreparedLoadOrder> orders = prepareOrders(request.orders());
        List<PreparedVehicle> vehicles = prepareVehicles(request.vehicles());
        List<ConstraintViolationDto> violations = new ArrayList<>();

        double totalWeight = orders.stream().mapToDouble(PreparedLoadOrder::weightKg).sum();
        double totalVolume = orders.stream().mapToDouble(PreparedLoadOrder::volumeM3).sum();
        int totalPieces = orders.stream().mapToInt(PreparedLoadOrder::pieceCount).sum();

        List<PreparedVehicle> eligible = vehicles.stream().filter(PreparedVehicle::eligible).toList();
        if (eligible.isEmpty()) {
            violations.add(ConstraintViolationDto.hard(
                    "NO_ELIGIBLE_VEHICLE",
                    "没有可用车辆：车辆必须 available=true、gpsOnline=true、licenseValid=true"));
        } else {
            double maxWeight = eligible.stream().mapToDouble(PreparedVehicle::effectiveWeightKg).max().orElse(0d);
            double maxVolume = eligible.stream().mapToDouble(PreparedVehicle::effectiveVolumeM3).max().orElse(0d);
            for (PreparedLoadOrder order : orders) {
                if (order.weightKg() > maxWeight + 1e-9d) {
                    violations.add(ConstraintViolationDto.hard(
                            "ORDER_EXCEEDS_ALL_VEHICLE_WEIGHT",
                            "单票重量超过所有候选车的安全载重",
                            order.orderId(),
                            null,
                            format(order.weightKg()) + "kg",
                            format(maxWeight) + "kg"));
                }
                if (order.volumeM3() > maxVolume + 1e-9d) {
                    violations.add(ConstraintViolationDto.hard(
                            "ORDER_EXCEEDS_ALL_VEHICLE_VOLUME",
                            "单票体积超过所有候选车的可用体积",
                            order.orderId(),
                            null,
                            format(order.volumeM3()) + "m3",
                            format(maxVolume) + "m3"));
                }
            }

            double eligibleWeight = eligible.stream().mapToDouble(PreparedVehicle::effectiveWeightKg).sum();
            double eligibleVolume = eligible.stream().mapToDouble(PreparedVehicle::effectiveVolumeM3).sum();
            if (totalWeight > eligibleWeight + 1e-9d) {
                violations.add(ConstraintViolationDto.hard(
                        "INSUFFICIENT_TOTAL_WEIGHT_CAPACITY",
                        "候选车总安全载重不足",
                        null,
                        null,
                        format(totalWeight) + "kg",
                        format(eligibleWeight) + "kg"));
            }
            if (totalVolume > eligibleVolume + 1e-9d) {
                violations.add(ConstraintViolationDto.hard(
                        "INSUFFICIENT_TOTAL_VOLUME_CAPACITY",
                        "候选车总可用体积不足",
                        null,
                        null,
                        format(totalVolume) + "m3",
                        format(eligibleVolume) + "m3"));
            }
        }

        return new PreparedLoadProblem(orders, vehicles, violations, totalWeight, totalVolume, totalPieces);
    }

    private List<PreparedLoadOrder> prepareOrders(List<LoadOrderInput> source) {
        Set<String> ids = new HashSet<>();
        List<PreparedLoadOrder> result = new ArrayList<>();
        for (LoadOrderInput order : source) {
            if (!ids.add(order.orderId())) {
                throw new OptimizerRequestException("订单 ID 重复: " + order.orderId());
            }
            // 非有限值/超大量级会变成 MIP 里的 Infinity 或天文系数，轻则求解异常、重则误判不可行
            requireFiniteRange("weightKg", order.weightKg(), MAX_SINGLE_WEIGHT_KG);
            requireFiniteRange("volumeM3", order.volumeM3(), MAX_SINGLE_VOLUME_M3);
            int priority = order.priority() == null ? 0 : order.priority();
            result.add(new PreparedLoadOrder(order, priority));
        }
        return result;
    }

    private List<PreparedVehicle> prepareVehicles(List<LoadVehicleInput> source) {
        Set<String> ids = new HashSet<>();
        List<PreparedVehicle> result = new ArrayList<>();
        for (LoadVehicleInput vehicle : source) {
            if (!ids.add(vehicle.vehicleId())) {
                throw new OptimizerRequestException("车辆 ID 重复: " + vehicle.vehicleId());
            }
            requireFiniteRange("allowableLoadKg", vehicle.allowableLoadKg(), MAX_VEHICLE_CAPACITY);
            requireFiniteRange("allowableVolumeM3", vehicle.allowableVolumeM3(), MAX_VEHICLE_CAPACITY);
            // 时间字段允许 null（=该维度不约束），但给了就必须落在合理量级，
            // 否则超大值参与 slack 上界乘法会溢出成错误约束（R-opt-003）
            requireTimeRange("departureTimeMinutes", vehicle.departureTimeMinutes(), MAX_EPOCH_MINUTES);
            requireTimeRange("estimatedTravelMinutes", vehicle.estimatedTravelMinutes(), MAX_TRAVEL_MINUTES);
            requireTimeRange("maxArrivalMinutes", vehicle.maxArrivalMinutes(), MAX_EPOCH_MINUTES);
            boolean available = !Boolean.FALSE.equals(vehicle.available());
            boolean gpsOnline = !Boolean.FALSE.equals(vehicle.gpsOnline());
            boolean licenseValid = !Boolean.FALSE.equals(vehicle.licenseValid());
            boolean eligible = available && gpsOnline && licenseValid;
            String reason = null;
            if (!eligible) {
                if (!available) {
                    reason = "VEHICLE_NOT_AVAILABLE";
                } else if (!gpsOnline) {
                    reason = "VEHICLE_GPS_OFFLINE";
                } else {
                    reason = "VEHICLE_LICENSE_INVALID";
                }
            }
            double effectiveWeight = round(vehicle.allowableLoadKg() * properties.weightSafetyFactor());
            double effectiveVolume = round(vehicle.allowableVolumeM3() * properties.volumeFillFactor());
            result.add(new PreparedVehicle(vehicle, eligible, reason, effectiveWeight, effectiveVolume));
        }
        return result;
    }

    /** 单票重量上限（kg）：超出视为异常数据，拒绝而不是喂给求解器。 */
    private static final double MAX_SINGLE_WEIGHT_KG = 1_000_000d;
    /** 单票体积上限（m3）。 */
    private static final double MAX_SINGLE_VOLUME_M3 = 1_000_000d;
    /** 单车容量上限（kg/m3 共用同一量级）。 */
    private static final double MAX_VEHICLE_CAPACITY = 1_000_000d;

    /**
     * epoch 分钟上限（发车/最晚到达）：约 1902 年，足够覆盖任何真实时间戳，
     * 又能挡掉「把毫秒/微秒当分钟」这类量级错误进入 MIP 乘法。
     */
    private static final long MAX_EPOCH_MINUTES = 1_000_000_000L;

    /** 单程耗时上限（分钟，非 epoch）：约 1.9 年。 */
    private static final long MAX_TRAVEL_MINUTES = 1_000_000L;

    private static void requireFiniteRange(String field, Double value, double max) {
        if (value == null || !Double.isFinite(value) || value <= 0 || value > max) {
            throw new OptimizerRequestException(field + " 必须在 (0, " + max + "] 区间且为有限值，实际=" + value);
        }
    }

    /**
     * 时间字段范围校验：null 表示该维度不约束（合法），非 null 时须落在 [0, max]。
     */
    private static void requireTimeRange(String field, Number value, long max) {
        if (value == null) {
            return;
        }
        long actual = value.longValue();
        if (actual < 0 || actual > max) {
            throw new OptimizerRequestException(field + " 必须在 [0, " + max + "] 区间，实际=" + actual);
        }
    }

    public static double round(double value) {
        return Math.round(value * 10000d) / 10000d;
    }

    public static double format(double value) {
        return round(value);
    }
}

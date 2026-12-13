package com.itxinfei.logistics.optimizer.engine;

import java.util.ArrayList;
import java.util.List;

/**
 * 求解过程中的单车装载箱。
 */
public class BinAssignment {

    private final PreparedVehicle vehicle;
    private final List<PreparedLoadOrder> orders = new ArrayList<>();
    private double totalWeightKg;
    private double totalVolumeM3;
    private int totalPieceCount;

    public BinAssignment(PreparedVehicle vehicle) {
        this.vehicle = vehicle;
    }

    public PreparedVehicle vehicle() {
        return vehicle;
    }

    public List<PreparedLoadOrder> orders() {
        return List.copyOf(orders);
    }

    public double totalWeightKg() {
        return totalWeightKg;
    }

    public double totalVolumeM3() {
        return totalVolumeM3;
    }

    public int totalPieceCount() {
        return totalPieceCount;
    }

    public boolean canFit(PreparedLoadOrder order) {
        return vehicle.eligible()
                && totalWeightKg + order.weightKg() <= vehicle.effectiveWeightKg() + 1e-9d
                && totalVolumeM3 + order.volumeM3() <= vehicle.effectiveVolumeM3() + 1e-9d;
    }

    public void add(PreparedLoadOrder order) {
        if (!canFit(order)) {
            throw new IllegalArgumentException("订单超过车辆剩余硬约束容量: " + order.orderId());
        }
        orders.add(order);
        totalWeightKg += order.weightKg();
        totalVolumeM3 += order.volumeM3();
        totalPieceCount += order.pieceCount();
    }

    /**
     * 从车辆上移除一单，回滚对应的重量/体积/件数。
     * 供 RuleBinMerger 空车合并时"挪货失败回滚"使用。
     */
    public void remove(PreparedLoadOrder order) {
        int removed = orders.remove(order) ? 1 : 0;
        if (removed > 0) {
            totalWeightKg -= order.weightKg();
            totalVolumeM3 -= order.volumeM3();
            totalPieceCount -= order.pieceCount();
        }
    }

    public double remainingWeightKg() {
        return Math.max(0d, vehicle.effectiveWeightKg() - totalWeightKg);
    }

    public double remainingVolumeM3() {
        return Math.max(0d, vehicle.effectiveVolumeM3() - totalVolumeM3);
    }
}

package com.itxinfei.logistics.optimizer.engine;

import com.itxinfei.logistics.optimizer.OptimizerTestFixtures;
import com.itxinfei.logistics.optimizer.api.dto.LoadOrderInput;
import com.itxinfei.logistics.optimizer.api.dto.LoadVehicleInput;
import com.itxinfei.logistics.optimizer.api.dto.SolveLoadPlanRequest;
import com.itxinfei.logistics.optimizer.config.OptimizerProperties;
import com.itxinfei.logistics.optimizer.domain.EngineName;
import com.itxinfei.logistics.optimizer.domain.OptimizerRequestException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LoadPlanPreparatorTest {

    private final OptimizerProperties properties = OptimizerTestFixtures.properties();
    private final LoadPlanPreparator preparator = new LoadPlanPreparator(properties);

    @Test
    void shouldApplyWeightSafetyFactorAndVolumeFillFactor() {
        SolveLoadPlanRequest request = OptimizerTestFixtures.request(
                List.of(OptimizerTestFixtures.order("O1", 1, 1d, 1d)),
                List.of(OptimizerTestFixtures.vehicle("V1", 100d, 10d)),
                EngineName.RULE,
                true
        );

        PreparedLoadProblem problem = preparator.prepare(request);

        PreparedVehicle vehicle = problem.vehicles().getFirst();
        assertThat(vehicle.effectiveWeightKg()).isEqualTo(98d);
        assertThat(vehicle.effectiveVolumeM3()).isEqualTo(8.5d);
    }

    @Test
    void shouldRejectDuplicateOrderIds() {
        SolveLoadPlanRequest request = OptimizerTestFixtures.request(
                List.of(
                        OptimizerTestFixtures.order("O1", 1, 1d, 1d),
                        OptimizerTestFixtures.order("O1", 1, 1d, 1d)
                ),
                List.of(OptimizerTestFixtures.vehicle("V1", 100d, 10d)),
                EngineName.RULE,
                true
        );

        assertThatThrownBy(() -> preparator.prepare(request))
                .isInstanceOf(OptimizerRequestException.class)
                .hasMessageContaining("订单 ID 重复");
    }

    @Test
    void shouldRejectDuplicateVehicleIds() {
        SolveLoadPlanRequest request = OptimizerTestFixtures.request(
                List.of(OptimizerTestFixtures.order("O1", 1, 1d, 1d)),
                List.of(
                        OptimizerTestFixtures.vehicle("V1", 100d, 10d),
                        OptimizerTestFixtures.vehicle("V1", 100d, 10d)
                ),
                EngineName.RULE,
                true
        );

        assertThatThrownBy(() -> preparator.prepare(request))
                .isInstanceOf(OptimizerRequestException.class)
                .hasMessageContaining("车辆 ID 重复");
    }

    @Test
    void shouldRejectOrdersBeyondConfiguredLimit() {
        OptimizerProperties smallLimitProperties = new OptimizerProperties(
                EngineName.RULE, 1_000, 1_000, 1, 10,
                0.98d, 0.85d, 90, true, null
        );
        LoadPlanPreparator smallLimitPreparator = new LoadPlanPreparator(smallLimitProperties);
        SolveLoadPlanRequest request = OptimizerTestFixtures.request(
                List.of(
                        OptimizerTestFixtures.order("O1", 1, 1d, 1d),
                        OptimizerTestFixtures.order("O2", 1, 1d, 1d)
                ),
                List.of(OptimizerTestFixtures.vehicle("V1", 100d, 10d)),
                EngineName.RULE,
                true
        );

        assertThatThrownBy(() -> smallLimitPreparator.prepare(request))
                .isInstanceOf(OptimizerRequestException.class)
                .hasMessageContaining("订单数量超过求解上限");
    }

    @Test
    void shouldRejectOversizedEpochMinutes() {
        // R-opt-003：epoch 分钟量级错误（如把毫秒当分钟）必须拒绝，不能喂给 MIP 乘法
        LoadVehicleInput oversized = new LoadVehicleInput("V1", "TRIPS-001", "DRIVER-001", "TRUCK-4M2",
                true, true, true, 100d, 10d, 100d, 1,
                2_000_000_000L, null, null, null, null);
        SolveLoadPlanRequest request = OptimizerTestFixtures.request(
                List.of(OptimizerTestFixtures.order("O1", 1, 1d, 1d)),
                List.of(oversized),
                EngineName.RULE,
                true
        );

        assertThatThrownBy(() -> preparator.prepare(request))
                .isInstanceOf(OptimizerRequestException.class)
                .hasMessageContaining("departureTimeMinutes");
    }

    @Test
    void shouldRejectOversizedTravelMinutes() {
        // R-opt-003：单程耗时上限比 epoch 更紧（约 1.9 年），同样不允许天文值
        LoadVehicleInput oversized = new LoadVehicleInput("V1", "TRIPS-001", "DRIVER-001", "TRUCK-4M2",
                true, true, true, 100d, 10d, 100d, 1,
                null, 2_000_000, null, null, null);
        SolveLoadPlanRequest request = OptimizerTestFixtures.request(
                List.of(OptimizerTestFixtures.order("O1", 1, 1d, 1d)),
                List.of(oversized),
                EngineName.RULE,
                true
        );

        assertThatThrownBy(() -> preparator.prepare(request))
                .isInstanceOf(OptimizerRequestException.class)
                .hasMessageContaining("estimatedTravelMinutes");
    }
}

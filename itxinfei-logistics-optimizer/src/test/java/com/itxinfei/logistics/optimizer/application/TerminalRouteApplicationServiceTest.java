package com.itxinfei.logistics.optimizer.application;

import com.itxinfei.logistics.optimizer.OptimizerTestFixtures;
import com.itxinfei.logistics.optimizer.api.dto.SolveTerminalRouteRequest;
import com.itxinfei.logistics.optimizer.api.dto.TerminalRouteSolveResponse;
import com.itxinfei.logistics.optimizer.domain.OptimizerRequestException;
import com.itxinfei.logistics.optimizer.engine.ortools.OrToolsRuntimeProbe;
import com.itxinfei.logistics.optimizer.engine.ortools.OrToolsTerminalRouteEngine;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

/**
 * 末端 TSP 求解：降级口径 + 入参校验 + OR-Tools 真实求解（原生库可用才跑）。
 */
class TerminalRouteApplicationServiceTest {

    private static SolveTerminalRouteRequest request(long[][] matrix) {
        return new SolveTerminalRouteRequest("tenant-001", List.of("A", "B", "C"), matrix, 0, null, false);
    }

    private static OrToolsRuntimeProbe unavailableProbe() {
        OrToolsRuntimeProbe probe = Mockito.mock(OrToolsRuntimeProbe.class);
        when(probe.probe()).thenReturn(new OrToolsRuntimeProbe.ProbeResult(
                OrToolsRuntimeProbe.ProbeStatus.UNAVAILABLE, "test", "native lib unavailable", Instant.now()));
        return probe;
    }

    @Test
    void shouldReturnFailedStatusWhenEngineUnavailableSoCallerCanFallback() {
        TerminalRouteApplicationService service =
                new TerminalRouteApplicationService(new OrToolsTerminalRouteEngine(unavailableProbe()));

        TerminalRouteSolveResponse response = service.solve(request(new long[][]{
                {0, 100, 200},
                {100, 0, 150},
                {200, 150, 0}
        }));

        assertThat(response.status()).isEqualTo(TerminalRouteSolveResponse.STATUS_FAILED);
        assertThat(response.visitOrder()).isEmpty();
        assertThat(response.message()).contains("native lib unavailable");
    }

    @Test
    void shouldRejectNegativeDistance() {
        TerminalRouteApplicationService service =
                new TerminalRouteApplicationService(new OrToolsTerminalRouteEngine(unavailableProbe()));

        assertThatThrownBy(() -> service.solve(request(new long[][]{
                {0, -1, 200},
                {100, 0, 150},
                {200, 150, 0}
        }))).isInstanceOf(OptimizerRequestException.class)
                .hasMessageContaining("负值");
    }

    @Test
    void shouldRejectDepotOutOfRange() {
        TerminalRouteApplicationService service =
                new TerminalRouteApplicationService(new OrToolsTerminalRouteEngine(unavailableProbe()));

        SolveTerminalRouteRequest badDepot = new SolveTerminalRouteRequest(
                "tenant-001", List.of("A", "B"),
                new long[][]{{0, 10}, {10, 0}}, 5, null, false);

        assertThatThrownBy(() -> service.solve(badDepot))
                .isInstanceOf(OptimizerRequestException.class)
                .hasMessageContaining("起点下标越界");
    }

    /**
     * 真实 OR-Tools 求解：仅在原生库可用时执行，避免无原生库的环境直接红。
     * 三角形 A(0,0) B(0,3) C(4,0)：开放路线从 A 出发最短为 A→B→C = 3+5 = 8。
     */
    @Test
    void shouldSolveOpenRouteWithRealOrToolsWhenAvailable() {
        OrToolsRuntimeProbe probe = new OrToolsRuntimeProbe(OptimizerTestFixtures.properties());
        org.junit.jupiter.api.Assumptions.assumeTrue(probe.probe().available(),
                "OR-Tools 原生库不可用，跳过真实求解断言");

        TerminalRouteApplicationService service =
                new TerminalRouteApplicationService(new OrToolsTerminalRouteEngine(probe));

        TerminalRouteSolveResponse response = service.solve(request(new long[][]{
                {0, 3, 4},
                {3, 0, 5},
                {4, 5, 0}
        }));

        assertThat(response.status()).isEqualTo(TerminalRouteSolveResponse.STATUS_SOLVED);
        assertThat(response.algorithm()).isEqualTo(TerminalRouteSolveResponse.ALGORITHM_OR_TOOLS);
        assertThat(response.totalMeters()).isEqualTo(8L);
        assertThat(response.visitOrder()).containsExactlyInAnyOrder(0, 1, 2);
    }
}

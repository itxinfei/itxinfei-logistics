/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：末端 TSP 本地求解器（贪心最近邻 + 2-opt）自测
 */
package com.itxinfei.logistics.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 不启 Spring：纯算法，只锁顺序合法性、起点固定与 2-opt 不劣化。
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
@DisplayName("末端 TSP 本地求解器")
class TerminalRouteSolverTest {

    private final TerminalRouteSolver solver = new TerminalRouteSolver();

    @Test
    @DisplayName("直线上的点按最近邻走，不绕路")
    void shouldWalkAlongLine() {
        // 0 -- 1 -- 2 -- 3 等距 1000m
        long[][] matrix = {
                {0, 1000, 2000, 3000},
                {1000, 0, 1000, 2000},
                {2000, 1000, 0, 1000},
                {3000, 2000, 1000, 0}
        };

        TerminalRouteSolver.Solution solution = solver.solve(4, matrix, 0);

        assertEquals(List.of(0, 1, 2, 3), solution.visitOrder());
        assertEquals(3000L, solution.totalMeters());
    }

    @Test
    @DisplayName("2-opt 结果不劣于同一矩阵上的纯贪心最近邻")
    void shouldNotBeWorseThanPlainGreedy() {
        long[][] matrix = {
                {0, 900, 1000, 1400},
                {1200, 0, 1100, 700},
                {800, 1300, 0, 900},
                {1500, 600, 950, 0}
        };

        long greedyTotal = greedyTotal(matrix, 0);
        TerminalRouteSolver.Solution solution = solver.solve(4, matrix, 0);
        List<Integer> order = solution.visitOrder();

        assertEquals(0, order.get(0), "起点必须固定在第 0 位");
        assertEquals(4, order.stream().distinct().count(), "每个点恰好访问一次");
        assertTrue(solution.totalMeters() <= greedyTotal,
                "2-opt 不该比贪心更差: " + solution.totalMeters() + " vs " + greedyTotal);
        assertEquals(solution.totalMeters(), solver.pathLength(order, matrix));
    }

    /** 独立实现的纯贪心最近邻（作为对照基线，不含 2-opt） */
    private long greedyTotal(long[][] matrix, int depot) {
        int n = matrix.length;
        boolean[] visited = new boolean[n];
        int current = depot;
        visited[current] = true;
        long total = 0L;
        for (int step = 1; step < n; step++) {
            int next = -1;
            long best = Long.MAX_VALUE;
            for (int candidate = 0; candidate < n; candidate++) {
                if (!visited[candidate] && matrix[current][candidate] < best) {
                    best = matrix[current][candidate];
                    next = candidate;
                }
            }
            total += best;
            visited[next] = true;
            current = next;
        }
        return total;
    }

    @Test
    @DisplayName("点数=1 时原样返回起点")
    void shouldHandleSinglePoint() {
        TerminalRouteSolver.Solution solution = solver.solve(1, new long[][]{{0}}, 0);
        assertEquals(List.of(0), solution.visitOrder());
        assertEquals(0L, solution.totalMeters());
    }

    @Test
    @DisplayName("非法入参直接抛异常，不静默出错")
    void shouldRejectInvalidInput() {
        assertThrows(IllegalArgumentException.class, () -> solver.solve(0, new long[0][0], 0));
        assertThrows(IllegalArgumentException.class, () -> solver.solve(2, new long[][]{{0}}, 0));
        assertThrows(IllegalArgumentException.class, () -> solver.solve(2, new long[][]{{0, 0}, {0, 0}}, 5));
    }
}

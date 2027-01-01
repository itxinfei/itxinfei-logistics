package com.itxinfei.logistics.service;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 末端路径（TSP）本地求解器（《109》§SPEC-3，optimizer 不可用时的兜底）。
 *
 * <p>算两步：从起点做贪心最近邻得初始解，再跑 2-opt 消除交叉。纯内存计算、不碰 IO，
 * 因此「optimizer 超时/无解/原生库缺失」时本求解器永远可用——这是《109》§SPEC-0
 * 「绝不因求解失败让排线失败」的落点。</p>
 *
 * <p>为什么不是主路径：《109》§SPEC-0 已拍板复用 optimizer 的 OR-Tools 模型，
 * 本类的定位是兜底，不追求最优（2-opt 只是局部改进）。</p>
 *
 * <p>开放路线口径：终点自由（快递员送完即止），所以不做回到起点的闭环优化；
 * depot 固定为序列第 0 个点。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
@Component
public class TerminalRouteSolver {

    /** 算法码：贪心 + 2-opt（与 terminal_route_snapshot.algorithm 口径一致，本模块只产出不落该表） */
    public static final int ALGORITHM_GREEDY_2OPT = 2;

    /** 2-opt 最大迭代轮数：点数很小（≤50），够用且防止病态矩阵下无限循环 */
    private static final int MAX_2OPT_ROUNDS = 100;

    /**
     * 求解结果：访问下标序列（第 0 位是起点）+ 总距离（米）。
     */
    public record Solution(List<Integer> visitOrder, long totalMeters) {
    }

    /**
     * 贪心最近邻 + 2-opt。
     *
     * @param pointCount  点数
     * @param matrixMeters 距离矩阵（米；matrixMeters[i][j] 为 i→j；允许不对称，对角线应为 0）
     * @param depotIndex  起点下标
     * @return 访问顺序（含起点在首位）与总距离
     * @throws IllegalArgumentException 入参不合法（点数 &lt; 1、下标越界、矩阵尺寸不符）
     */
    public Solution solve(int pointCount, long[][] matrixMeters, int depotIndex) {
        validate(pointCount, matrixMeters, depotIndex);

        List<Integer> order = greedyNearestNeighbor(pointCount, matrixMeters, depotIndex);
        order = twoOpt(order, matrixMeters);
        long total = pathLength(order, matrixMeters);
        return new Solution(order, total);
    }

    private void validate(int pointCount, long[][] matrixMeters, int depotIndex) {
        if (pointCount < 1) {
            throw new IllegalArgumentException("末端路线点数必须 >= 1");
        }
        if (depotIndex < 0 || depotIndex >= pointCount) {
            throw new IllegalArgumentException("起点下标越界: " + depotIndex);
        }
        if (matrixMeters == null || matrixMeters.length != pointCount) {
            throw new IllegalArgumentException("距离矩阵行数与点数不一致");
        }
        for (long[] row : matrixMeters) {
            if (row == null || row.length != pointCount) {
                throw new IllegalArgumentException("距离矩阵列数与点数不一致");
            }
        }
    }

    /**
     * 贪心最近邻：从 depot 出发，每次挑未访问且距离当前点最近的点。
     */
    private List<Integer> greedyNearestNeighbor(int pointCount, long[][] matrix, int depotIndex) {
        boolean[] visited = new boolean[pointCount];
        List<Integer> order = new ArrayList<>(pointCount);
        int current = depotIndex;
        visited[current] = true;
        order.add(current);

        for (int step = 1; step < pointCount; step++) {
            int next = -1;
            long best = Long.MAX_VALUE;
            for (int candidate = 0; candidate < pointCount; candidate++) {
                if (visited[candidate]) {
                    continue;
                }
                long cost = matrix[current][candidate];
                if (cost < best) {
                    best = cost;
                    next = candidate;
                }
            }
            if (next < 0) {
                break;
            }
            visited[next] = true;
            order.add(next);
            current = next;
        }
        return order;
    }

    /**
     * 2-opt 局部改进：保持起点（下标 0 位置）不动，反转区间消除交叉。
     */
    private List<Integer> twoOpt(List<Integer> order, long[][] matrix) {
        List<Integer> route = new ArrayList<>(order);
        int n = route.size();
        if (n <= 2) {
            return route;
        }
        for (int round = 0; round < MAX_2OPT_ROUNDS; round++) {
            boolean improved = false;
            // i 从 1 开始：起点位置不可动
            for (int i = 1; i < n - 1; i++) {
                for (int j = i + 1; j < n; j++) {
                    long before = leg(matrix, route, i - 1, i) + leg(matrix, route, j, j + 1 < n ? j + 1 : -1);
                    long after = leg(matrix, route, i - 1, j) + leg(matrix, route, i, j + 1 < n ? j + 1 : -1);
                    if (after < before) {
                        reverse(route, i, j);
                        improved = true;
                    }
                }
            }
            if (!improved) {
                break;
            }
        }
        return route;
    }

    /** 取路线中 from→to 的边长；to < 0 表示「末尾之后没有边」，返回 0 */
    private long leg(long[][] matrix, List<Integer> route, int from, int to) {
        if (to < 0) {
            return 0L;
        }
        return matrix[route.get(from)][route.get(to)];
    }

    private void reverse(List<Integer> route, int from, int to) {
        while (from < to) {
            int tmp = route.get(from);
            route.set(from, route.get(to));
            route.set(to, tmp);
            from++;
            to--;
        }
    }

    /** 路线总长度（相邻点距离之和，开放路线不含回起点） */
    public long pathLength(List<Integer> order, long[][] matrix) {
        long total = 0L;
        for (int i = 0; i + 1 < order.size(); i++) {
            total += matrix[order.get(i)][order.get(i + 1)];
        }
        return total;
    }
}

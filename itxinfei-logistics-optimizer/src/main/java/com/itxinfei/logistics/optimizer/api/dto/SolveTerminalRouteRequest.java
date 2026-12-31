package com.itxinfei.logistics.optimizer.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 末端路径（TSP）求解请求（《109》§SPEC-3 / M3 缺口 6）。
 *
 * <p>只传「点 ID + 距离矩阵」，不传坐标：实际道路距离由调用方（dispatch）用
 * M1/直线距离算好后传入，optimizer 保持无状态、不做地理编码。</p>
 *
 * <p>矩阵口径：{@code matrixMeters[i][j]} = 点 i 到点 j 的行驶距离（米），对角线为 0。
 * 不对称矩阵允许（单行线/村村路常见）。</p>
 */
public record SolveTerminalRouteRequest(
        @NotBlank String tenantId,
        @NotEmpty @Size(min = 2, max = 50) List<@NotBlank String> pointIds,
        @NotEmpty long[][] matrixMeters,
        Integer depotIndex,
        Integer timeLimitMs,
        Boolean closedRoute
) {
}

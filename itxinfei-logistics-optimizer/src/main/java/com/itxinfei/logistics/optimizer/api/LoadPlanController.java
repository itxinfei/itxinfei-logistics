package com.itxinfei.logistics.optimizer.api;

import com.itxinfei.logistics.optimizer.api.dto.LoadPlanSolveResponse;
import com.itxinfei.logistics.optimizer.api.dto.SolveLoadPlanRequest;
import com.itxinfei.logistics.optimizer.api.dto.SolveTerminalRouteRequest;
import com.itxinfei.logistics.optimizer.api.dto.TerminalRouteSolveResponse;
import com.itxinfei.logistics.optimizer.application.LoadPlanApplicationService;
import com.itxinfei.logistics.optimizer.application.TerminalRouteApplicationService;
import com.itxinfei.logistics.optimizer.domain.OptimizerUnsupportedException;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/optimizer")
public class LoadPlanController {

    private final LoadPlanApplicationService applicationService;
    private final TerminalRouteApplicationService terminalRouteApplicationService;

    public LoadPlanController(LoadPlanApplicationService applicationService,
                              TerminalRouteApplicationService terminalRouteApplicationService) {
        this.applicationService = applicationService;
        this.terminalRouteApplicationService = terminalRouteApplicationService;
    }

    @PostMapping("/load-plans/solve")
    public LoadPlanSolveResponse solveLoadPlan(@Valid @RequestBody SolveLoadPlanRequest request) {
        return applicationService.solveLoadPlan(request);
    }

    /**
     * 末端路径（TSP）求解（《109》§SPEC-3）。
     *
     * <p>无解/引擎不可用返回 {@code status=FAILED}（HTTP 200），由调用方降级本地贪心，
     * 不让末端排线整体失败。</p>
     */
    @PostMapping("/routes/solve")
    public TerminalRouteSolveResponse solveTerminalRoute(@Valid @RequestBody SolveTerminalRouteRequest request) {
        return terminalRouteApplicationService.solve(request);
    }

    @PostMapping("/schedules/solve")
    @ResponseStatus(HttpStatus.NOT_IMPLEMENTED)
    public void solveSchedule() {
        throw new OptimizerUnsupportedException("司机/月台/波次排班属于 P2 Timefold 评估范围");
    }

    @PostMapping("/replay")
    @ResponseStatus(HttpStatus.NOT_IMPLEMENTED)
    public void replay() {
        throw new OptimizerUnsupportedException("历史快照回放需要等 disp_optimization_job/solution 落库后开启");
    }
}

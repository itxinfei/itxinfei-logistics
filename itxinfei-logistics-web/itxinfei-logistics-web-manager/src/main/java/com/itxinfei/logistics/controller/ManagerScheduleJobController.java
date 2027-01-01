package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.ScheduleJobFeign;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 管理端定时调度任务（DSP-06）—— 薄转发至 itxinfei-logistics-dispatch，网关前缀 {@code /api/manager/schedule}。
 *
 * <p>补齐调度任务的管理端入口：按机构树展示任务（cron / 参数 / 状态 / 备注），
 * 支持新增/编辑、立即执行、暂停/恢复、删除。执行记录与详情复用 {@code /api/manager/dispatch-ops}。</p>
 *
 * <p>权限码（禁用通配）：
 * <ul>
 *   <li>{@code dispatch:schedule:list}：查看任务树</li>
 *   <li>{@code dispatch:schedule:save}：新增/修改</li>
 *   <li>{@code dispatch:schedule:delete}：删除</li>
 *   <li>{@code dispatch:schedule:run}：立即执行</li>
 *   <li>{@code dispatch:schedule:pause}：暂停/恢复</li>
 * </ul></p>
 */
@RestController
@RequestMapping("schedule")
@RequiredArgsConstructor
@Tag(name = "定时调度任务")
public class ManagerScheduleJobController {

    private final ScheduleJobFeign scheduleJobFeign;

    @Operation(summary = "机构任务树")
    @GetMapping("/page")
    @SaCheckPermission("dispatch:schedule:list")
    public Result page(@RequestParam(required = false) Map<String, Object> params) {
        List<Map<String, Object>> list = scheduleJobFeign.page(params == null ? Map.of() : params);
        return Result.ok().put("data", list);
    }

    @Operation(summary = "任务详情")
    @GetMapping("/{id}")
    @SaCheckPermission("dispatch:schedule:list")
    public Result info(@PathVariable("id") Long id) {
        return Result.ok().put("data", scheduleJobFeign.info(id));
    }

    @Operation(summary = "按机构查任务")
    @GetMapping("/dispatch/{id}")
    @SaCheckPermission("dispatch:schedule:list")
    public Result dispatchInfo(@PathVariable("id") Long id) {
        return scheduleJobFeign.dispatchInfo(id);
    }

    @Operation(summary = "新增或修改机构任务")
    @PostMapping("/dispatch")
    @SaCheckPermission("dispatch:schedule:save")
    public Result dispatch(@RequestBody Map<String, Object> dto) {
        return scheduleJobFeign.dispatch(dto);
    }

    @Operation(summary = "修改任务")
    @PutMapping
    @SaCheckPermission("dispatch:schedule:save")
    public Result update(@RequestBody Map<String, Object> dto) {
        return scheduleJobFeign.update(dto);
    }

    @Operation(summary = "批量删除任务")
    @DeleteMapping
    @SaCheckPermission("dispatch:schedule:delete")
    public Result delete(@RequestBody Long[] ids) {
        return scheduleJobFeign.delete(ids);
    }

    @Operation(summary = "立即执行")
    @PutMapping("/run/{id}")
    @SaCheckPermission("dispatch:schedule:run")
    public Result run(@PathVariable("id") Long id) {
        return scheduleJobFeign.run(id);
    }

    @Operation(summary = "暂停")
    @PutMapping("/pause/{id}")
    @SaCheckPermission("dispatch:schedule:pause")
    public Result pause(@PathVariable("id") Long id) {
        return scheduleJobFeign.pause(id);
    }

    @Operation(summary = "恢复")
    @PutMapping("/resume/{id}")
    @SaCheckPermission("dispatch:schedule:pause")
    public Result resume(@PathVariable("id") Long id) {
        return scheduleJobFeign.resume(id);
    }
}

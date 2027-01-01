package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.common.utils.Result;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;
import java.util.Map;

/**
 * 定时调度任务内部 Feign（DSP-06）—— 与 itxinfei-logistics-dispatch 的 {@code ScheduleJobController} 一一对应。
 *
 * <p>dispatch 没有独立 api 模块，按本仓既有做法（同 {@link DispatchOpsFeign}）在 web-manager 内声明本地 Feign。</p>
 */
@FeignClient(name = "itxinfei-logistics-dispatch")
public interface ScheduleJobFeign {

    /** 机构任务树（机构节点挂 jobId/cronExpression/params/jobStatus/remark） */
    @GetMapping("/schedule/page")
    List<Map<String, Object>> page(@RequestParam Map<String, Object> params);

    /** 单个任务详情 */
    @GetMapping("/schedule/{id}")
    Map<String, Object> info(@PathVariable("id") Long id);

    /** 按机构查任务（无任务时 dispatch 返回 404 Result） */
    @GetMapping("/schedule/dispatch/{id}")
    Result dispatchInfo(@PathVariable("id") Long id);

    /** 新增或修改机构任务（有 id 走修改，无 id 走新增并补 beanName=dispatchTask） */
    @PostMapping("/schedule/dispatch")
    Result dispatch(@RequestBody Map<String, Object> dto);

    /** 修改任务 */
    @PutMapping("/schedule")
    Result update(@RequestBody Map<String, Object> dto);

    /** 批量删除任务 */
    @DeleteMapping("/schedule")
    Result delete(@RequestBody Long[] ids);

    /** 立即执行 */
    @PutMapping("/schedule/run/{id}")
    Result run(@PathVariable("id") Long id);

    /** 暂停 */
    @PutMapping("/schedule/pause/{id}")
    Result pause(@PathVariable("id") Long id);

    /** 恢复 */
    @PutMapping("/schedule/resume/{id}")
    Result resume(@PathVariable("id") Long id);
}

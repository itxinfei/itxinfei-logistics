package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.DTO.LoadPlanAdjustDTO;
import com.itxinfei.logistics.DTO.LoadPlanConfirmDTO;
import com.itxinfei.logistics.DTO.LoadPlanQueryDTO;
import com.itxinfei.logistics.DTO.LoadPlanReassignDTO;
import com.itxinfei.logistics.DTO.LoadPlanScanDTO;
import com.itxinfei.logistics.DTO.LoadPlanSealDTO;
import com.itxinfei.logistics.feign.fallback.LoadPlanFeignFallback;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;
import java.util.Map;

/**
 * 配载方案内部 Feign（C8《77》§8.2），对接 itxinfei-logistics-work /load-plan。
 *
 * <p>自动调度与 BFF 通过本接口完成"货量汇总 → 方案确认 → 扫码/封签 → 发运"链路；
 * 关键结果一律判空：返回 null 即视为失败，调用方必须转人工或补偿，不允许静默成功。</p>
 */
@FeignClient(value = "itxinfei-logistics-work", fallback = LoadPlanFeignFallback.class, path = "/load-plan")
@Hidden
public interface LoadPlanFeign {

    @PostMapping("/confirm")
    Result confirm(@RequestBody LoadPlanConfirmDTO dto);

    @GetMapping("/{id}")
    Result detail(@PathVariable("id") Long id);

    /**
     * 方案分页：WORK 控制器统一返回 {@link Result}（code/msg/data），data 内才是分页对象，
     * 因此这里声明为 Result，由调用方解析 data；直接声明 PageResponse 会得到全空分页。
     */
    @PostMapping("/page")
    Result page(@RequestBody(required = false) LoadPlanQueryDTO query,
                @RequestParam(value = "page", required = false) Integer page,
                @RequestParam(value = "pageSize", required = false) Integer pageSize);

    @GetMapping("/task/{taskId}")
    Result task(@PathVariable("taskId") Long taskId);

    @GetMapping("/active")
    Result active(@RequestParam(value = "truckId", required = false) Long truckId,
                  @RequestParam(value = "driverId", required = false) Long driverId);

    /** 批量在途占用车辆ID（调度候选去重用） */
    @PostMapping("/active/trucks")
    Result occupiedTrucks(@RequestBody List<Long> truckIds);

    @PostMapping("/{id}/adjust")
    Result adjust(@PathVariable("id") Long id, @RequestBody LoadPlanAdjustDTO dto);

    @PostMapping("/{id}/scan")
    Result scan(@PathVariable("id") Long id, @RequestBody LoadPlanScanDTO dto);

    @PostMapping("/{id}/seal")
    Result seal(@PathVariable("id") Long id, @RequestBody(required = false) LoadPlanSealDTO dto);

    @PostMapping("/{id}/unseal")
    Result unseal(@PathVariable("id") Long id,
                  @RequestParam(value = "remark", required = false) String remark);

    @PostMapping("/{id}/manual-confirm")
    Result manualConfirm(@PathVariable("id") Long id,
                         @RequestParam("transportOrderId") Long transportOrderId,
                         @RequestParam(value = "exceptionCode", required = false) String exceptionCode,
                         @RequestParam(value = "exceptionRemark", required = false) String exceptionRemark);

    @PostMapping("/{id}/cancel")
    Result cancel(@PathVariable("id") Long id,
                  @RequestParam(value = "reason", required = false) String reason);

    @PostMapping("/{id}/departure")
    Result departure(@PathVariable("id") Long id);

    @PostMapping("/{id}/arrival")
    Result arrival(@PathVariable("id") Long id);

    /**
     * 改派（换车/换人，在途转人工）。
     *
     * <p>语义由 work 侧单事务完成：状态门禁 → 改任务车 + 方案车/司机 → 旧作业单置「改派」→ 建新作业单。
     * 返回体 outcome 为 NEED_MANUAL / SKIPPED_* 时不是失败，调用方据此转人工或跳过。</p>
     */
    @PostMapping("/{id}/reassign")
    Result reassign(@PathVariable("id") Long id, @RequestBody LoadPlanReassignDTO dto);

    /**
     * 受影响可改派任务查询（《85》批 16 自动改派编排用，内部端点无身份校验）。
     *
     * <p>MQ 消费线程没有 userid 头，走不了 {@code denyIfNoIdentity}，故与
     * {@code /transport-task/internal/**} 同惯例提供 internal 版本。</p>
     */
    @GetMapping("/internal/reassign-tasks")
    Result reassignTasks(@RequestParam(value = "truckId", required = false) Long truckId,
                         @RequestParam(value = "driverId", required = false) Long driverId);

    /**
     * 内部改派：与 {@link #reassign} 同语义，但不校验用户身份（自动链路无登录态）。
     */
    @PostMapping("/internal/reassign/{id}")
    Result internalReassign(@PathVariable("id") Long id, @RequestBody LoadPlanReassignDTO dto);
}

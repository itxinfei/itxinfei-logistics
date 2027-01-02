package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.itxinfei.logistics.common.utils.PageResponse;
import com.itxinfei.logistics.common.utils.IdUtils;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.DTO.LoadPlanAdjustDTO;
import com.itxinfei.logistics.DTO.LoadPlanConfirmDTO;
import com.itxinfei.logistics.DTO.LoadPlanDTO;
import com.itxinfei.logistics.DTO.LoadPlanFreightDTO;
import com.itxinfei.logistics.DTO.LoadPlanQueryDTO;
import com.itxinfei.logistics.DTO.LoadPlanReassignDTO;
import com.itxinfei.logistics.DTO.LoadPlanScanDTO;
import com.itxinfei.logistics.DTO.LoadPlanSealDTO;
import com.itxinfei.logistics.DTO.LoadPlanStopSaveDTO;
import com.itxinfei.logistics.DTO.OrgDTO;
import com.itxinfei.logistics.DTO.transportline.TransportLineDto;
import com.itxinfei.logistics.enums.loadplan.LoadPlanSource;
import com.itxinfei.logistics.feign.LoadPlanFeign;
import com.itxinfei.logistics.feign.OrgFeign;
import com.itxinfei.logistics.feign.TransportTaskFeign;
import com.itxinfei.logistics.feign.transportline.TransportLineFeign;
import com.itxinfei.logistics.service.LoadPlanPreviewService;
import com.itxinfei.logistics.service.LoadPlanStatusLinkageService;
import com.itxinfei.logistics.vo.dispatch.LoadPlanConfirmForm;
import com.itxinfei.logistics.vo.dispatch.LoadPlanListVO;
import com.itxinfei.logistics.vo.dispatch.LoadPlanPreviewForm;
import com.itxinfei.logistics.vo.dispatch.LoadPlanPreviewVO;
import com.itxinfei.logistics.vo.dispatch.StatusLinkageVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 配载方案管理端 API（C8《77》§8.9 / §9.1）
 *
 * <p>路径前缀 {@code /dispatch/load-plan}，与调度看板同域，供人工预览、确认、调整与封签。
 * 写操作一律透传 WORK 的 {@link Result}（含 code/msg/data），由前端按 code 判成败；
 * BFF 不做"失败当成功"的兜底。</p>
 *
 * @author itxinfei（心飞为你飞）
 */
@Slf4j
@RestController
@Tag(name = "配载方案API")
@RequestMapping("dispatch/load-plan")
public class ManagerLoadPlanController {

    private final LoadPlanPreviewService loadPlanPreviewService;
    private final LoadPlanFeign loadPlanFeign;
    private final TransportLineFeign transportLineFeign;
    private final OrgFeign orgFeign;
    private final TransportTaskFeign transportTaskFeign;
    private final LoadPlanStatusLinkageService statusLinkageService;

    public ManagerLoadPlanController(LoadPlanPreviewService loadPlanPreviewService,
                              LoadPlanFeign loadPlanFeign,
                              TransportLineFeign transportLineFeign,
                              OrgFeign orgFeign,
                              TransportTaskFeign transportTaskFeign,
                              LoadPlanStatusLinkageService statusLinkageService) {
        this.loadPlanPreviewService = loadPlanPreviewService;
        this.loadPlanFeign = loadPlanFeign;
        this.transportLineFeign = transportLineFeign;
        this.orgFeign = orgFeign;
        this.transportTaskFeign = transportTaskFeign;
        this.statusLinkageService = statusLinkageService;
    }

    @Operation(summary = "配载预览：聚合订单货量 + 车辆资源，调规则引擎试算（不落库）")
    @PostMapping("/preview")
    @SaCheckPermission("dispatch:board:assign")
    public LoadPlanPreviewVO preview(@RequestBody LoadPlanPreviewForm form) {
        return loadPlanPreviewService.preview(form);
    }

    @Operation(summary = "人工确认配载方案（转 WORK confirm，容量强校验在 WORK 侧重算）")
    @PostMapping("/confirm")
    @SaCheckPermission("dispatch:board:assign")
    public Result confirm(@RequestBody LoadPlanConfirmForm form) {
        if (form == null || form.getTransportLineId() == null || form.getTruckId() == null) {
            return Result.error(400, "线路与车辆不能为空");
        }
        if (form.getOrders() == null || form.getOrders().isEmpty()) {
            return Result.error(400, "配载清单不能为空");
        }
        // 起止机构由线路补齐：WORK confirm 强校验起止机构非空，缺一个都会建单失败
        TransportLineDto line = transportLineFeign.fineById(String.valueOf(form.getTransportLineId()));
        if (line == null) {
            return Result.error(400, "运输线路不存在");
        }

        LoadPlanConfirmDTO dto = new LoadPlanConfirmDTO();
        dto.setClassifyId(form.getClassifyId());
        dto.setTransportLineId(form.getTransportLineId());
        dto.setTripsId(form.getTripsId());
        dto.setTruckId(form.getTruckId());
        dto.setDriverId(form.getDriverId());
        dto.setPlanDepartureTime(form.getPlanDepartureTime());
        dto.setAllowableLoad(form.getAllowableLoad());
        dto.setAllowableVolume(form.getAllowableVolume());
        dto.setMeasureLong(form.getMeasureLong());
        dto.setMeasureWidth(form.getMeasureWidth());
        dto.setMeasureHigh(form.getMeasureHigh());
        dto.setRemark(StringUtils.isNotBlank(form.getRemark()) ? form.getRemark() : "管理端人工配载");
        dto.setSource(LoadPlanSource.MANUAL.getCode());
        dto.setStartOrgId(toLong(line.getStartAgencyId()));
        dto.setEndOrgId(toLong(line.getEndAgencyId()));
        // 起终点坐标（《79》卡 H-3）：人工配载同样要落坐标，否则该任务的 GPS 到场自动打卡形同虚设
        fillOrgCoordinates(dto, dto.getStartOrgId(), dto.getEndOrgId());

        List<LoadPlanConfirmDTO.Item> items = new ArrayList<>();
        int seq = 1;
        for (LoadPlanConfirmForm.Item item : form.getOrders()) {
            if (item == null || item.getOrderId() == null) {
                continue;
            }
            LoadPlanConfirmDTO.Item confirmItem = new LoadPlanConfirmDTO.Item();
            confirmItem.setOrderId(item.getOrderId());
            confirmItem.setQuantity(item.getQuantity() == null ? 0 : item.getQuantity());
            confirmItem.setWeight(item.getWeight());
            confirmItem.setVolume(item.getVolume());
            confirmItem.setLoadSeq(seq++);
            items.add(confirmItem);
        }
        if (items.isEmpty()) {
            return Result.error(400, "配载清单缺少有效订单");
        }
        dto.setOrders(items);

        Result result = loadPlanFeign.confirm(dto);
        if (result == null || !Integer.valueOf(0).equals(result.get("code"))) {
            log.warn("[C8] 管理端配载确认失败: truck={}, orders={}, msg={}", form.getTruckId(), items.size(),
                    result == null ? "itxinfei-logistics-work 无响应" : result.get("msg"));
        }
        return result == null ? Result.error("itxinfei-logistics-work 不可用，配载确认失败") : result;
    }

    @Operation(summary = "配载方案分页（名称由 BFF 批量补齐）")
    @PostMapping("/page")
    @SaCheckPermission("loadplan:list")
    public PageResponse<LoadPlanListVO> page(@RequestBody(required = false) LoadPlanQueryDTO query,
                                             @RequestParam(value = "page", required = false) Integer page,
                                             @RequestParam(value = "pageSize", required = false) Integer pageSize) {
        return loadPlanPreviewService.list(query, page, pageSize);
    }

    @Operation(summary = "配载方案详情")
    @GetMapping("/{id}")
    @SaCheckPermission("loadplan:list")
    public Result detail(@PathVariable("id") Long id) {
        return loadPlanFeign.detail(id);
    }

    @Operation(summary = "按运输任务查配载方案（含清单，供任务详情展示装载进度）")
    @GetMapping("/task/{taskId}")
    @SaCheckPermission("loadplan:list")
    public Result task(@PathVariable("taskId") Long taskId) {
        LoadPlanDTO plan = loadPlanPreviewService.getByTask(taskId);
        // 任务尚未配载时 data 为 null，前端按"暂无方案"处理，不算错误
        return Result.ok().put("data", plan);
    }

    @Operation(summary = "改派挂起中任务列表（《85》批 22 · 调度页「改派联动」面板）")
    @GetMapping("/reassign-pending")
    @SaCheckPermission("loadplan:list")
    public List<Map<String, Object>> reassignPending(
            @RequestParam(value = "limit", required = false) Integer limit) {
        // 展示型查询：work Fallback 已降级为空列表，前端据此呈现空态而非报错
        return transportTaskFeign.reassignPending(limit);
    }

    /**
     * 车辆/司机状态联动预览（CAP-02 / C14b 第 10 步）：故障车辆 + 离岗司机当前名单。
     *
     * <p>与上面的「改派挂起中任务」配合使用：调度页「改派联动」面板先看源头状态，
     * 再看受影响挂起任务，形成「状态 → 事件 → 挂起 → 改派」完整闭环。上游异常时降级为空列表。</p>
     */
    @Operation(summary = "车辆/司机状态联动预览（CAP-02）")
    @GetMapping("/status-linkage")
    @SaCheckPermission("loadplan:list")
    public StatusLinkageVO statusLinkage() {
        return statusLinkageService.statusLinkage();
    }

    @Operation(summary = "发车前调整清单/车辆/车次")
    @PostMapping("/{id}/adjust")
    @SaCheckPermission("loadplan:operate")
    public Result adjust(@PathVariable("id") Long id, @RequestBody LoadPlanAdjustDTO dto) {
        return loadPlanFeign.adjust(id, dto);
    }

    /**
     * 人工改派（换车／换人）。与 {@link #adjust} 的分工：adjust 只用于未配载完成前的常规调整，
     * 本接口面向「车/人异常」场景——含已装车与在途任务，由调度填明原因码后强制改绑，
     * WORK 侧落库并写合规留痕（TYPE_REASSIGN）。
     */
    @Operation(summary = "人工改派（换车/换人；在途需填原因码并留痕）")
    @PostMapping("/{id}/reassign")
    @SaCheckPermission("loadplan:operate")
    public Result reassign(@PathVariable("id") Long id, @RequestBody LoadPlanReassignDTO dto) {
        return loadPlanFeign.reassign(id, dto);
    }

    @Operation(summary = "异常件人工豁免")
    @PostMapping("/{id}/manual-confirm")
    @SaCheckPermission("loadplan:operate")
    public Result manualConfirm(@PathVariable("id") Long id,
                                @RequestParam("transportOrderId") Long transportOrderId,
                                @RequestParam(value = "exceptionCode", required = false) String exceptionCode,
                                @RequestParam(value = "exceptionRemark", required = false) String exceptionRemark) {
        return loadPlanFeign.manualConfirm(id, transportOrderId, exceptionCode, exceptionRemark);
    }

    @Operation(summary = "管理端代封签")
    @PostMapping("/{id}/seal")
    @SaCheckPermission("loadplan:operate")
    public Result seal(@PathVariable("id") Long id, @RequestBody(required = false) LoadPlanSealDTO dto) {
        return loadPlanFeign.seal(id, dto);
    }

    @Operation(summary = "发车前解封")
    @PostMapping("/{id}/unseal")
    @SaCheckPermission("loadplan:operate")
    public Result unseal(@PathVariable("id") Long id,
                         @RequestParam(value = "remark", required = false) String remark) {
        return loadPlanFeign.unseal(id, remark);
    }

    @Operation(summary = "发车：方案须已封签，触发运输任务转 PROCESSING")
    @PostMapping("/{id}/departure")
    @SaCheckPermission("loadplan:operate")
    public Result departure(@PathVariable("id") Long id) {
        return loadPlanFeign.departure(id);
    }

    @Operation(summary = "到车：全部卸车核验完成后方可调用，方案转已卸车")
    @PostMapping("/{id}/arrival")
    @SaCheckPermission("loadplan:operate")
    public Result arrival(@PathVariable("id") Long id) {
        return loadPlanFeign.arrival(id);
    }

    @Operation(summary = "取消方案并释放资源")
    @PostMapping("/{id}/cancel")
    @SaCheckPermission("loadplan:operate")
    public Result cancel(@PathVariable("id") Long id,
                         @RequestParam(value = "reason", required = false) String reason) {
        return loadPlanFeign.cancel(id, reason);
    }

    // ==================== POD-07 零担拼车运费按比例拆分 ====================

    @Operation(summary = "运费分摊试算（整车运费按件/按重/按体积拆到各订单，不落库）")
    @PostMapping("/{id}/freight/preview")
    @SaCheckPermission("loadplan:operate")
    public Result freightPreview(@PathVariable("id") Long id, @RequestBody LoadPlanFreightDTO dto) {
        return loadPlanFeign.freightPreview(id, dto);
    }

    @Operation(summary = "运费分摊确认（幂等覆盖，装车重量变化后可重算）")
    @PostMapping("/{id}/freight")
    @SaCheckPermission("loadplan:operate")
    public Result freightAllocate(@PathVariable("id") Long id, @RequestBody LoadPlanFreightDTO dto) {
        return loadPlanFeign.freightAllocate(id, dto);
    }

    @Operation(summary = "查该方案当前运费分摊明细")
    @GetMapping("/{id}/freight")
    @SaCheckPermission("loadplan:list")
    public Result freightList(@PathVariable("id") Long id) {
        return loadPlanFeign.freightList(id);
    }

    // ==================== FTL-01 整车多点装卸 ====================

    @Operation(summary = "查停靠序列（整票多点装卸，含每点明细与完成度）")
    @GetMapping("/{id}/stops")
    @SaCheckPermission("loadplan:list")
    public Result stopList(@PathVariable("id") Long id) {
        return loadPlanFeign.stopList(id);
    }

    @Operation(summary = "生成初始停靠序列（一装一卸，全部订单挂点）")
    @PostMapping("/{id}/stops/generate")
    @SaCheckPermission("loadplan:operate")
    public Result stopGenerate(@PathVariable("id") Long id,
                               @RequestParam(value = "overwrite", required = false, defaultValue = "false") boolean overwrite) {
        return loadPlanFeign.stopGenerate(id, overwrite);
    }

    @Operation(summary = "全量保存停靠序列（重排 + 明细重建，已打卡不可重排）")
    @PutMapping("/{id}/stops")
    @SaCheckPermission("loadplan:operate")
    public Result stopSave(@PathVariable("id") Long id, @RequestBody LoadPlanStopSaveDTO dto) {
        return loadPlanFeign.stopSave(id, dto);
    }

    @Operation(summary = "停靠点到达打卡")
    @PostMapping("/{id}/stops/{stopId}/arrive")
    @SaCheckPermission("loadplan:operate")
    public Result stopArrive(@PathVariable("id") Long id, @PathVariable("stopId") Long stopId,
                             @RequestParam(value = "picture", required = false) String picture) {
        return loadPlanFeign.stopArrive(id, stopId, picture);
    }

    @Operation(summary = "停靠点完成打卡（按顺序执行，回写方案装载量）")
    @PostMapping("/{id}/stops/{stopId}/complete")
    @SaCheckPermission("loadplan:operate")
    public Result stopComplete(@PathVariable("id") Long id, @PathVariable("stopId") Long stopId,
                               @RequestParam(value = "picture", required = false) String picture) {
        return loadPlanFeign.stopComplete(id, stopId, picture);
    }

    @Operation(summary = "跳过停靠点（须填原因，跳点不计入装卸汇总）")
    @PostMapping("/{id}/stops/{stopId}/skip")
    @SaCheckPermission("loadplan:operate")
    public Result stopSkip(@PathVariable("id") Long id, @PathVariable("stopId") Long stopId,
                           @RequestParam(value = "reason", required = false) String reason) {
        return loadPlanFeign.stopSkip(id, stopId, reason);
    }

    /**
     * 按起止网点补起终点坐标（《79》卡 H-3 / TRK-04）
     *
     * <p>为什么放在 BFF：网点数据属 base/auth 域，WORK 不持有网点表访问能力，
     * 而轨迹消费端判定"是否到场"只能用 work_task_transport 上的坐标。
     * 由 BFF 通过 {@link OrgFeign} 取网点中心坐标随配载确认一起下发，是唯一不改跨域边界的做法。</p>
     *
     * <p>失败不影响建单：网点没维护坐标或 base 服务抖动时只记 warn，
     * 坐标留空（到场判定降级为不触发），不能让"缺坐标"把派单挡死。</p>
     */
    private void fillOrgCoordinates(LoadPlanConfirmDTO dto, Long startOrgId, Long endOrgId) {
        try {
            if (startOrgId != null) {
                OrgDTO startOrg = orgFeign.get(startOrgId);
                if (startOrg != null) {
                    dto.setPickupLongitude(toDecimal(startOrg.getLongitude()));
                    dto.setPickupLatitude(toDecimal(startOrg.getLatitude()));
                }
            }
            if (endOrgId != null) {
                OrgDTO endOrg = orgFeign.get(endOrgId);
                if (endOrg != null) {
                    dto.setDeliverLongitude(toDecimal(endOrg.getLongitude()));
                    dto.setDeliverLatitude(toDecimal(endOrg.getLatitude()));
                }
            }
            if (dto.getDeliverLongitude() == null || dto.getDeliverLatitude() == null) {
                log.warn("[配载] 目的网点[{}]未维护经纬度，该运输任务的 GPS 到场打卡不会触发", endOrgId);
            }
        } catch (Exception e) {
            log.warn("[配载] 网点坐标补全失败（已降级，不影响建单）: startOrg={}, endOrg={}", startOrgId, endOrgId, e);
        }
    }

    /** OrgDTO 的经纬度是字符串（网点维护时手工录入），解析失败返回 null 走"无坐标"降级 */
    private BigDecimal toDecimal(String value) {
        if (StringUtils.isBlank(value)) {
            return null;
        }
        try {
            return new BigDecimal(value.trim());
        } catch (NumberFormatException e) {
            log.warn("[配载] 网点坐标格式非法，忽略: {}", value);
            return null;
        }
    }

    /** 外部串统一走 IdUtils：非法返回 null，避免 NFE 落 500 */
    private Long toLong(String value) {
        return IdUtils.parseOrNull(value);
    }
}

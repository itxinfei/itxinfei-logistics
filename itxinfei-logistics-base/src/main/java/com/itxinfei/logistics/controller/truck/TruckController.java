package com.itxinfei.logistics.controller.truck;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.itxinfei.logistics.DTO.truck.TruckDto;
import com.itxinfei.logistics.common.utils.Constant;
import com.itxinfei.logistics.common.utils.PageQuery;
import com.itxinfei.logistics.common.utils.PageResponse;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.controller.support.IdConverter;
import com.itxinfei.logistics.entity.agency.XfFleet;
import com.itxinfei.logistics.entity.truck.XfTruck;
import com.itxinfei.logistics.event.VehicleStatusChangedEvent;
import com.itxinfei.logistics.mq.EventPublisher;
import com.itxinfei.logistics.service.agency.IPdFleetService;
import com.itxinfei.logistics.service.truck.IPdTruckService;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.util.ObjectUtils;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * TruckController
 */
@Slf4j
@RestController
@RequestMapping("base/truck")
public class TruckController {
    @Autowired
    private IPdTruckService truckService;

    @Autowired
    private IPdFleetService fleetService;

    /**
     * 领域事件发布器（CAP-02 /《85》批 16：车辆故障/停用/启用的状态变更事件，
     * 由 work 挂起任务、dispatch 编排自动改派）。事件发送失败只告警，不影响档案操作本身。
     */
    @Autowired
    private EventPublisher eventPublisher;

    /**
     * 添加车辆
     *
     * @param dto 车辆信息
     * @return 车辆信息
     */
    @PostMapping("")
    public TruckDto saveTruck(@RequestBody TruckDto dto) {
        XfTruck xfTruck = new XfTruck();
        BeanUtils.copyProperties(dto, xfTruck);
        fillEntity(dto, xfTruck);
        xfTruck = truckService.saveTruck(xfTruck);
        return toDto(xfTruck);
    }

    /**
     * 根据id获取车辆详情
     *
     * @param id 车辆id
     * @return 车辆信息
     */
    @GetMapping("/{id}")
    public TruckDto findById(@PathVariable(name = "id") String id) {
        XfTruck xfTruck = truckService.getById(IdConverter.toLong(id));
        if (ObjectUtils.isEmpty(xfTruck)) {
            return null;
        }
        return toDto(xfTruck);
    }

    /**
     * 获取车辆分页数据
     *
     * @param page         页码
     * @param pageSize     页尺寸
     * @param truckTypeId  车辆类型id
     * @param licensePlate 车牌号码
     * @param fleetId      车队id
     * @param fleetName    车队名称（可选，与fleetId互斥，按名称模糊查询）
     * @return 车辆分页数据
     */
    @GetMapping("/page")
    public PageResponse<TruckDto> findByPage(@RequestParam(name = "page") Integer page,
                                             @RequestParam(name = "pageSize") Integer pageSize,
                                             @RequestParam(name = "truckTypeId", required = false) String truckTypeId,
                                             @RequestParam(name = "licensePlate", required = false) String licensePlate,
                                             @RequestParam(name = "fleetId", required = false) String fleetId,
                                             @RequestParam(name = "fleetName", required = false) String fleetName) {
        Long truckTypeIdValue = IdConverter.toLong(truckTypeId);
        // 分页参数统一走 PageQuery：既防 page=0/超大 pageSize 打穿，也让回显值与实际查询口径一致（R-base-011）
        int normalizedPage = PageQuery.normalizePage(page, pageSize);
        int normalizedSize = PageQuery.normalizeSize(page, pageSize);
        IPage<XfTruck> truckPage;
        if (StringUtils.isNotBlank(fleetName) && StringUtils.isBlank(fleetId)) {
            // 按车队名称模糊查询：先查匹配的车队，再按车队ID列表查车辆
            // 车辆页按车队名筛选，只取启用状态的车队。
            // 车队规模有限，取满页上限即可覆盖；原硬编码 1000 超过 PageQuery 每页 500 的封顶口径（R-base-011）
            IPage<XfFleet> fleetPage = fleetService.findByPage(PageQuery.DEFAULT_PAGE, PageQuery.MAX_PAGE_SIZE,
                    fleetName, null, null, Constant.DATA_DEFAULT_STATUS);
            List<Long> fleetIds = fleetPage.getRecords().stream()
                    .map(XfFleet::getId)
                    .toList();
            truckPage = truckService.findByPageByFleetIds(normalizedPage, normalizedSize, truckTypeIdValue,
                    licensePlate, fleetIds);
        } else {
            truckPage = truckService.findByPage(normalizedPage, normalizedSize, truckTypeIdValue, licensePlate,
                    IdConverter.toLong(fleetId));
        }
        List<TruckDto> dtoList = new ArrayList<>();
        truckPage.getRecords().forEach(xfTruck -> dtoList.add(toDto(xfTruck)));
        return PageResponse.<TruckDto>builder().items(dtoList).pagesize(normalizedSize).page(normalizedPage)
                .counts(truckPage.getTotal()).pages(truckPage.getPages()).build();
    }

    /**
     * 统计车辆数量
     *
     * @param fleetId 车队id
     * @return 车辆数量
     */
    @GetMapping("/count")
    public Integer count(@RequestParam(name = "fleetId", required = false) String fleetId) {
        return truckService.count(IdConverter.toLong(fleetId));
    }

    /**
     * 获取车辆列表
     *
     * @param ids 车辆id列表
     * @return 车辆列表
     */
    @GetMapping("")
    public List<TruckDto> findAll(@RequestParam(name = "ids", required = false) List<String> ids,
                                  @RequestParam(name = "fleetId", required = false) String fleetId) {
        return truckService.findAll(IdConverter.toLongList(ids), IdConverter.toLong(fleetId)).stream()
                .map(this::toDto)
                .toList();
    }

    /**
     * 更新车辆信息
     *
     * @param id  车辆id
     * @param dto 车辆信息
     * @return 车辆信息
     */
    @PutMapping("/{id}")
    public TruckDto update(@PathVariable(name = "id") String id, @RequestBody TruckDto dto) {
        Long truckId = IdConverter.toLong(id);
        XfTruck xfTruck = new XfTruck();
        BeanUtils.copyProperties(dto, xfTruck);
        fillEntity(dto, xfTruck);
        xfTruck.setId(truckId);
        // 变更前快照：仅用于判断 status/fault 是否真的变了，避免每次资料编辑都发事件
        XfTruck before = truckService.getById(truckId);
        truckService.updateById(xfTruck);
        publishStatusChangeIfNeeded(truckId, before, xfTruck);
        dto.setId(id);
        return dto;
    }

    /**
     * 通用编辑里的状态/故障变更事件发布（CAP-02）。
     *
     * <p>专用端点（{@code /disable}、{@code /fault}）已各自发布，这里只兜住「走通用编辑改这两列」的路径；
     * 入参未携带该列（null）不算变更，不发布。</p>
     */
    private void publishStatusChangeIfNeeded(Long truckId, XfTruck before, XfTruck after) {
        if (truckId == null || after == null) {
            return;
        }
        Integer oldStatus = before == null ? null : before.getStatus();
        if (after.getStatus() != null && !after.getStatus().equals(oldStatus)) {
            boolean disabled = Constant.DATA_DISABLE_STATUS.equals(after.getStatus());
            publishEvent(truckId, disabled ? VehicleStatusChangedEvent.DISABLED
                            : VehicleStatusChangedEvent.ENABLED,
                    disabled ? "车辆禁用（资料编辑）" : "车辆启用（资料编辑）");
        }
        Integer oldFault = before == null ? null : before.getFault();
        if (after.getFault() != null && !after.getFault().equals(oldFault)) {
            boolean fault = Integer.valueOf(1).equals(after.getFault());
            publishEvent(truckId, fault ? VehicleStatusChangedEvent.FAULT_MARK
                            : VehicleStatusChangedEvent.FAULT_CLEAR,
                    fault ? "车辆标记故障（资料编辑）" : "车辆故障修复（资料编辑）");
        }
    }

    /**
     * 发布车辆状态变更事件：发送异常只记日志，绝不因通知失败回滚车管操作。
     */
    private void publishEvent(Long truckId, String changeType, String reason) {
        try {
            eventPublisher.publish(new VehicleStatusChangedEvent(truckId, changeType, reason, null));
        } catch (Exception e) {
            log.error("[车辆事件] 发布失败: truckId={}, changeType={}", truckId, changeType, e);
        }
    }

    /**
     * 删除车辆（逻辑删除：置为禁用状态）
     *
     * @param id 车辆id
     * @return 返回信息
     */
    @PutMapping("/{id}/disable")
    public Result disable(@PathVariable(name = "id") String id) {
        Long truckId = IdConverter.toLong(id);
        // 删除前检查车辆当前状态：已禁用/不存在时不允许重复操作
        XfTruck xfTruck = truckService.getById(truckId);
        if (ObjectUtils.isEmpty(xfTruck)) {
            return Result.error(400, "车辆不存在");
        }
        if (com.itxinfei.logistics.common.utils.Constant.DATA_DISABLE_STATUS.equals(xfTruck.getStatus())) {
            return Result.error(400, "车辆已处于禁用状态，请勿重复操作");
        }
        // 非空闲状态校验：在途运输任务校验已由管理端(web-manager deleteTruck)在删除前拦截，
        // 此处完成基础状态(存在性/重复禁用)校验
        truckService.disableById(truckId);
        // CAP-02 /《85》批 16：删车即停用，广播状态事件（work 挂起在途任务、dispatch 编排改派）
        publishEvent(truckId, VehicleStatusChangedEvent.DISABLED, "车辆禁用（删除车辆）");
        return Result.ok();
    }

    /**
     * 更新车辆在线状态与心跳时间（P0-4 心跳键错配修复）
     *
     * <p>由 itxinfei-logistics-netty GpsTraceConsumer 收到 GPS 上报后调用：
     * ① 收到 type=truck 的 GPS 上报 → online_status=1 + last_heartbeat_time=服务端now()
     * ② itxinfei-logistics-netty 每 60s 扫描心跳超时（>5min 无上报）的车辆置 online_status=0</p>
     *
     * <p>注意：HTTP 查询参数名保留为 {@code deviceGpsId} 以兼容 itxinfei-logistics-service-base-api 中
     * 既有的 TruckFeign 接口（本次不允许修改 itxinfei-logistics-service-api），但其值的语义是
     * <b>车辆主键 id</b>，不是 GPS 设备号。</p>
     *
     * @param deviceGpsId 车辆主键 id（参数名仅为兼容保留）
     * @param heartbeatTime 心跳时间（ISO 格式，由 itxinfei-logistics-netty 服务端生成）
     * @return 更新结果
     */
    @PutMapping("/heartbeat")
    public Result updateHeartbeat(@RequestParam(name = "deviceGpsId") String deviceGpsId,
                                  @RequestParam(name = "heartbeatTime")
                                  @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE_TIME)
                                  LocalDateTime heartbeatTime) {
        boolean ok = truckService.updateHeartbeat(IdConverter.toLong(deviceGpsId), heartbeatTime);
        return ok ? Result.ok() : Result.error(400, "车辆不存在或已禁用");
    }

    /**
     * 批量将心跳超时车辆置为离线
     *
     * <p>由 itxinfei-logistics-netty @Scheduled 定时任务调用。</p>
     *
     * @param threshold 心跳超时阈值（ISO 格式）
     * @return 受影响行数
     */
    @PutMapping("/heartbeat/mark-offline")
    public Result markOffline(@RequestParam(name = "threshold")
                              @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE_TIME)
                              LocalDateTime threshold) {
        int affected = truckService.markOfflineByHeartbeat(threshold);
        return Result.ok().put("data", affected);
    }

    /**
     * 更新车辆任务态（《79》卡 H-6 / CAP-02 状态联动）
     *
     * <p>由 itxinfei-logistics-work 在运输任务离场（任务态=1）/完成或取消（任务态=0）时经 Feign 调用。
     * 与 {@code /heartbeat} 严格分开：心跳只代表设备在线，任务态只代表车是否被派了活，
     * 两个维度并存才不会出现"任务中的车被心跳扫描标成空闲"这类错判。</p>
     *
     * @param id    车辆主键 id
     * @param value 任务态：1 任务中 / 0 空闲
     * @return 更新结果
     */
    @PutMapping("/{id}/task-status")
    public Result updateTaskStatus(@PathVariable(name = "id") Long id,
                                   @RequestParam(name = "value") Integer value) {
        boolean ok = truckService.updateTaskStatus(id, value);
        return ok ? Result.ok() : Result.error(400, "车辆不存在、已删除或任务态取值非法（仅 0/1）");
    }

    /**
     * 更新车辆故障态（CAP-02 / C14b：故障车禁派门禁的输入端）
     *
     * <p>车队在管理端「故障维护」里把车置为故障中（1）或修好恢复（0）；
     * 调度侧配载读到 fault=1 直接把该车从候选剔除（原因 TRUCK_FAULT），
     * 与「删除车辆」（status=0）是两回事，修好不用重建档案。</p>
     *
     * @param id    车辆主键 id
     * @param value 故障态：0 无故障 / 1 故障中
     * @return 更新结果
     */
    @PutMapping("/{id}/fault")
    public Result updateFault(@PathVariable(name = "id") Long id,
                              @RequestParam(name = "value") Integer value) {
        boolean ok = truckService.updateFault(id, value);
        if (ok) {
            // CAP-02 /《85》批 16：故障标记/修复都要广播（work 挂起/解除、dispatch 改派/恢复）
            boolean fault = Integer.valueOf(1).equals(value);
            publishEvent(id, fault ? VehicleStatusChangedEvent.FAULT_MARK : VehicleStatusChangedEvent.FAULT_CLEAR,
                    fault ? "车辆标记故障" : "车辆故障修复");
        }
        return ok ? Result.ok() : Result.error(400, "车辆不存在、已删除或故障态取值非法（仅 0/1）");
    }

    /**
     * DTO 差异字段填充：车辆类型/车队/行驶证 id（String→Long）
     */
    private void fillEntity(TruckDto dto, XfTruck entity) {
        entity.setTruckTypeId(IdConverter.toLong(dto.getTruckTypeId()));
        entity.setFleetId(IdConverter.toLong(dto.getFleetId()));
        entity.setTruckLicenseId(IdConverter.toLong(dto.getTruckLicenseId()));
    }

    /**
     * 实体 → DTO：各关联 id（Long→String），onlineStatus/lastHeartbeatTime 同名直接拷贝
     */
    private TruckDto toDto(XfTruck entity) {
        TruckDto dto = new TruckDto();
        BeanUtils.copyProperties(entity, dto);
        dto.setId(IdConverter.toStr(entity.getId()));
        dto.setTruckTypeId(IdConverter.toStr(entity.getTruckTypeId()));
        dto.setFleetId(IdConverter.toStr(entity.getFleetId()));
        dto.setTruckLicenseId(IdConverter.toStr(entity.getTruckLicenseId()));
        return dto;
    }
}

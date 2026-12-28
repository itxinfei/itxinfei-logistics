package com.itxinfei.logistics.controller.user;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.itxinfei.logistics.DTO.user.TruckDriverDto;
import com.itxinfei.logistics.DTO.user.TruckDriverLicenseDto;
import com.itxinfei.logistics.common.utils.PageResponse;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.controller.support.IdConverter;
import com.itxinfei.logistics.entity.transportline.XfTransportTripsTruckDriver;
import com.itxinfei.logistics.entity.user.XfTruckDriver;
import com.itxinfei.logistics.entity.user.XfTruckDriverLicense;
import com.itxinfei.logistics.event.DriverStatusChangedEvent;
import com.itxinfei.logistics.mq.EventPublisher;
import com.itxinfei.logistics.service.transportline.IPdTransportTripsTruckDriverService;
import com.itxinfei.logistics.service.user.IPdTruckDriverLicenseService;
import com.itxinfei.logistics.service.user.IPdTruckDriverService;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;
import jakarta.validation.Valid;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.List;

/**
 * 司机相关
 */
@Slf4j
@RestController
@RequestMapping("sys/driver")
public class DriverController {
    @Autowired
    private IPdTruckDriverService truckDriverService;
    @Autowired
    private IPdTruckDriverLicenseService truckDriverLicenseService;
    @Autowired
    private IPdTransportTripsTruckDriverService tripsTruckDriverService;

    /**
     * 领域事件发布器（CAP-02 /《85》批 16：司机离岗/上岗状态变更事件，
     * 由 work 挂起任务、dispatch 编排自动改派）。发送失败只告警，不影响在岗状态本身。
     */
    @Autowired
    private EventPublisher eventPublisher;

    /**
     * 保存司机基本信息
     *
     * @param dto 司机基本信息
     * @return 返回信息
     */
    @PostMapping("")
    public TruckDriverDto saveDriver(@Valid @RequestBody TruckDriverDto dto) {
        XfTruckDriver driver = new XfTruckDriver();
        BeanUtils.copyProperties(dto, driver);
        driver.setUserId(IdConverter.toLong(dto.getUserId()));
        driver.setFleetId(IdConverter.toLong(dto.getFleetId()));
        truckDriverService.saveTruckDriver(driver);
        return toDriverDto(driver);
    }

    /**
     * 获取司机基本信息列表
     *
     * @param userIds 司机id列表
     * @return 司机基本信息列表
     */
    @GetMapping("")
    public List<TruckDriverDto> findAllDriver(@RequestParam(name = "userIds", required = false) List<String> userIds,
                                              @RequestParam(name = "fleetId", required = false) String fleetId) {
        return truckDriverService.findAll(IdConverter.toLongList(userIds), IdConverter.toLong(fleetId)).stream()
                .map(this::toDriverDto)
                .toList();
    }

    /**
     * 获取司机基本信息
     *
     * @param id 司机id
     * @return 司机基本信息
     */
    @GetMapping("/{id}")
    public TruckDriverDto findOneDriver(@PathVariable(name = "id") String id) {
        XfTruckDriver xfTruckDriver = truckDriverService.findOne(IdConverter.toLong(id));
        if (xfTruckDriver == null) {
            return new TruckDriverDto();
        }
        return toDriverDto(xfTruckDriver);
    }

    /**
     * 保存司机驾驶证信息
     *
     * @param dto 司机驾驶证信息
     * @return 返回信息
     */
    @PostMapping("/driverLicense")
    public TruckDriverLicenseDto saveDriverLicense(@Valid @RequestBody TruckDriverLicenseDto dto) {
        XfTruckDriverLicense driverLicense = new XfTruckDriverLicense();
        BeanUtils.copyProperties(dto, driverLicense);
        driverLicense.setDriverId(IdConverter.toLong(dto.getUserId()));
        truckDriverLicenseService.saveTruckDriverLicense(driverLicense);
        return toLicenseDto(driverLicense);
    }

    /**
     * 获取司机驾驶证信息
     *
     * @param id 司机id
     * @return 司机驾驶证信息
     */
    @GetMapping("/{id}/driverLicense")
    public TruckDriverLicenseDto findOneDriverLicense(@PathVariable(name = "id") String id) {
        XfTruckDriverLicense driverLicense = truckDriverLicenseService.findOne(IdConverter.toLong(id));
        if (driverLicense == null) {
            return new TruckDriverLicenseDto();
        }
        return toLicenseDto(driverLicense);
    }

    /**
     * 按司机ID批量获取驾驶证（CMP-02 配载禁派装配用）
     *
     * @param userIds 司机 base_truck_driver.id 列表
     * @return 驾驶证列表
     */
    @GetMapping("/driverLicense/list")
    public List<TruckDriverLicenseDto> listDriverLicense(
            @RequestParam(name = "userIds") List<String> userIds) {
        return truckDriverLicenseService.listByDriverIds(IdConverter.toLongList(userIds)).stream()
                .map(this::toLicenseDto)
                .toList();
    }

    /**
     * 统计司机数量
     *
     * @param fleetId 车队id
     * @return 司机数量
     */
    @GetMapping("/count")
    public Integer count(@RequestParam(name = "fleetId", required = false) String fleetId) {
        return truckDriverService.count(IdConverter.toLong(fleetId));
    }

    /**
     * 获取司机分页数据
     *
     * @param page     页码
     * @param pageSize 页尺寸
     * @param fleetId  车队id
     * @return 司机分页数据
     */
    @GetMapping("/page")
    public PageResponse<TruckDriverDto> findByPage(@RequestParam(name = "page") Integer page,
                                                   @RequestParam(name = "pageSize") Integer pageSize,
                                                   @RequestParam(name = "fleetId", required = false) String fleetId) {
        IPage<XfTruckDriver> truckPage = truckDriverService.findByPage(page, pageSize, IdConverter.toLong(fleetId));
        List<TruckDriverDto> dtoList = new ArrayList<>();
        truckPage.getRecords().forEach(xfTruckDriver -> dtoList.add(toDriverDto(xfTruckDriver)));
        return PageResponse.<TruckDriverDto>builder().items(dtoList).pagesize(pageSize).page(page).counts(truckPage.getTotal())
                .pages(truckPage.getPages()).build();
    }


    /**
     * 删除司机档案（逻辑删除）。
     *
     * <p>已被启用中的车次绑定引用时拒绝，避免出现“车次还排着、司机已删”的悬空安排；
     * 与车次域口径一致（安排车司为整单覆盖，先解除再删）。</p>
     *
     * @param id 司机关联账号 sys_user.id
     * @return 统一结果（code=0 成功）
     */
    @DeleteMapping("/{id}")
    public Result removeDriver(@PathVariable(name = "id") String id) {
        Long userId = IdConverter.toLong(id);
        XfTruckDriver driver = truckDriverService.findOne(userId);
        if (driver == null) {
            return Result.error(400, "司机档案不存在或已删除");
        }
        // 绑定表 driver_id 历史数据两种口径并存（档案id / 账号id），两者都查一遍
        List<XfTransportTripsTruckDriver> binds = new ArrayList<>();
        binds.addAll(tripsTruckDriverService.findAll(null, null, driver.getId()));
        binds.addAll(tripsTruckDriverService.findAll(null, null, driver.getUserId()));
        if (!binds.isEmpty()) {
            return Result.error(400, "该司机已被车次安排引用，请先解除安排再删除");
        }
        truckDriverService.removeById(driver.getId());
        return Result.ok();
    }

    @GetMapping("/findAll")
    public List<TruckDriverDto> findAll(@RequestParam(name = "ids", required = false) List<String> ids) {
        List<Long> idList = IdConverter.toLongList(ids);
        LambdaQueryWrapper<XfTruckDriver> wrapper = new LambdaQueryWrapper<>();
        // 空集合必须短路：MP 对空 in 会生成 `id IN ()`，MySQL 直接 1064（R-base-005）
        if (idList != null && !idList.isEmpty()) {
            wrapper.in(XfTruckDriver::getId, idList);
        }
        return truckDriverService.list(wrapper).stream()
                .map(this::toDriverDto)
                .toList();
    }

    /**
     * 更新司机在岗状态（CAP-02 / C14b：离岗司机禁派门禁的输入端）
     *
     * <p>车队在管理端「在岗维护」里把司机置为离岗（0）或恢复在岗（1）；
     * 调度侧配载读到 duty_status=0 就剔除该司机名下的车辆（原因 DRIVER_OFF_DUTY）。
     * 与账号封禁（sys_user.status）是两回事：账号能登录但人今天不当班，走这个字段。</p>
     *
     * @param id    司机档案主键 id（base_truck_driver.id，<b>不是</b> sys_user.id）
     * @param value 在岗状态：1 在岗 / 0 离岗
     * @return 统一结果（code=0 成功）
     */
    @PutMapping("/{id}/duty-status")
    public Result updateDutyStatus(@PathVariable(name = "id") String id,
                                   @RequestParam(name = "value") Integer value) {
        Long driverId = IdConverter.toLong(id);
        boolean ok = truckDriverService.updateDutyStatus(driverId, value);
        if (ok) {
            // CAP-02 /《85》批 16：离岗/上岗广播（work 挂起+宽限、dispatch 换人改派）。
            // 司机档案无「当前车辆」字段，truckId 留空，由 work 按作业单反查在途任务。
            boolean offDuty = Integer.valueOf(0).equals(value);
            publishDriverEvent(driverId, offDuty ? DriverStatusChangedEvent.OFF_DUTY
                            : DriverStatusChangedEvent.ON_DUTY,
                    offDuty ? "司机离岗" : "司机上岗");
        }
        return ok ? Result.ok() : Result.error(400, "司机档案不存在、已删除或在岗状态取值非法（仅 0/1）");
    }

    /**
     * 发布司机状态变更事件：发送异常只记日志，绝不因通知失败回滚在岗状态操作。
     */
    private void publishDriverEvent(Long driverId, String changeType, String reason) {
        try {
            eventPublisher.publish(new DriverStatusChangedEvent(driverId, null, changeType, reason, null));
        } catch (Exception e) {
            log.error("[司机事件] 发布失败: driverId={}, changeType={}", driverId, changeType, e);
        }
    }

    /**
     * 司机实体 → DTO：id/userId/fleetId 转回 String
     */
    private TruckDriverDto toDriverDto(XfTruckDriver entity) {
        TruckDriverDto dto = new TruckDriverDto();
        BeanUtils.copyProperties(entity, dto);
        dto.setId(IdConverter.toStr(entity.getId()));
        dto.setUserId(IdConverter.toStr(entity.getUserId()));
        dto.setFleetId(IdConverter.toStr(entity.getFleetId()));
        return dto;
    }

    /**
     * 驾驶证实体 → DTO：id/driverId 转回 String（driverId 对应 DTO 的 userId）
     */
    private TruckDriverLicenseDto toLicenseDto(XfTruckDriverLicense entity) {
        TruckDriverLicenseDto dto = new TruckDriverLicenseDto();
        BeanUtils.copyProperties(entity, dto);
        dto.setId(IdConverter.toStr(entity.getId()));
        dto.setUserId(IdConverter.toStr(entity.getDriverId()));
        return dto;
    }
}

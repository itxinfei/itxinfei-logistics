package com.itxinfei.logistics.feign.user;

import com.itxinfei.logistics.DTO.user.TruckDriverDto;
import com.itxinfei.logistics.DTO.user.TruckDriverLicenseDto;
import com.itxinfei.logistics.common.utils.PageResponse;
import com.itxinfei.logistics.common.utils.Result;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.*;
import io.swagger.v3.oas.annotations.Hidden;

import java.util.List;

@FeignClient(name = "itxinfei-logistics-base")
// 2026-10-10：Spring Cloud 2025 OpenFeign 禁止接口级 @RequestMapping，前缀下沉到各方法路径（URL 不变）
@Hidden
public interface DriverFeign {
    /**
     * 保存司机基本信息
     *
     * @param dto 司机基本信息
     * @return 返回信息
     */
    @PostMapping("sys/driver")
    TruckDriverDto saveDriver(@RequestBody TruckDriverDto dto);

    /**
     * 获取司机基本信息列表
     *
     * @param userIds 司机id列表
     * @param fleetId 车队id
     * @return 司机基本信息列表
     */
    @GetMapping("sys/driver")
    List<TruckDriverDto> findAllDriver(@RequestParam(name = "userIds",required = false) List<String> userIds, @RequestParam(name = "fleetId",required = false) String fleetId);

    /**
     * 获取司机基本信息
     *
     * @param id 司机id
     * @return 司机基本信息
     */
    @GetMapping("sys/driver/{id}")
    TruckDriverDto findOneDriver(@PathVariable(name = "id") String id);

    /**
     * 保存司机驾驶证信息
     *
     * @param dto 司机驾驶证信息
     * @return 返回信息
     */
    @PostMapping("sys/driver/driverLicense")
    TruckDriverLicenseDto saveDriverLicense(@RequestBody TruckDriverLicenseDto dto);

    /**
     * 获取司机驾驶证信息
     *
     * @param id 司机id
     * @return 司机驾驶证信息
     */
    @GetMapping("sys/driver/{id}/driverLicense")
    TruckDriverLicenseDto findOneDriverLicense(@PathVariable(name = "id") String id);

    /**
     * 按司机ID批量获取驾驶证（CMP-02 配载禁派装配用）
     *
     * @param userIds 司机 base_truck_driver.id 列表
     * @return 驾驶证列表
     */
    @GetMapping("sys/driver/driverLicense/list")
    List<TruckDriverLicenseDto> listDriverLicense(@RequestParam(name = "userIds") List<String> userIds);

    /**
     * 统计司机数量
     *
     * @param fleetId 车队id
     * @return 司机数量
     */
    @GetMapping("sys/driver/count")
    Integer count(@RequestParam(name = "fleetId", required = false) String fleetId);

    /**
     * 获取司机分页数据
     *
     * @param page     页码
     * @param pageSize 页尺寸
     * @param fleetId  车队id
     * @return 司机分页数据
     */
    @GetMapping("sys/driver/page")
    PageResponse<TruckDriverDto> findByPage(@RequestParam(name = "page") Integer page,
                                            @RequestParam(name = "pageSize") Integer pageSize,
                                            @RequestParam(name = "fleetId", required = false) String fleetId);


    /**
     * 查询全部
     * @param ids
     * @return
     */
    @GetMapping("sys/driver/findAll")
    List<TruckDriverDto> findAll(@RequestParam(name = "ids", required = false) List<String> ids);

    /**
     * 删除司机档案（逻辑删除；已被车次安排引用时返回 code=400）
     *
     * @param id 司机关联账号 sys_user.id
     * @return 统一结果（code=0 成功）
     */
    @DeleteMapping("sys/driver/{id}")
    Result removeDriver(@PathVariable(name = "id") String id);

    /**
     * 更新司机在岗状态（CAP-02 / C14b：管理端「在岗维护」→ base）
     *
     * <p>id 为司机档案主键（base_truck_driver.id），不是 sys_user.id。</p>
     *
     * @param id    司机档案主键 id
     * @param value 在岗状态：1 在岗 / 0 离岗
     * @return 更新结果
     */
    @PutMapping("sys/driver/{id}/duty-status")
    Result updateDutyStatus(@PathVariable(name = "id") String id, @RequestParam(name = "value") Integer value);
}

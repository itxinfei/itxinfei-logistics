package com.itxinfei.logistics.controller;

import cn.dev33.satoken.stp.StpUtil;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import com.itxinfei.logistics.DTO.*;
import com.itxinfei.logistics.DTO.angency.AgencyScopeDto;
import com.itxinfei.logistics.DTO.user.CourierScopeDto;
import com.itxinfei.logistics.constant.StaticStation;
import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.enums.ErrorCode;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.geo.GeoClient;
import com.itxinfei.logistics.common.utils.IdUtils;
import com.itxinfei.logistics.common.utils.OwnershipAssert;
import com.itxinfei.logistics.common.utils.PageQuery;
import com.itxinfei.logistics.common.utils.PageResponse;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.util.DriverRx;
import com.itxinfei.logistics.enums.OrderStatus;
import com.itxinfei.logistics.enums.loadplan.LoadPlanStatus;
import com.itxinfei.logistics.enums.driverjob.DriverJobStatus;
import com.itxinfei.logistics.enums.pickuptask.PickupDispatchTaskAssignedStatus;
import com.itxinfei.logistics.enums.pickuptask.PickupDispatchTaskStatus;
import com.itxinfei.logistics.enums.pickuptask.PickupDispatchTaskType;
import com.itxinfei.logistics.enums.transportorder.TransportOrderStatus;
import com.itxinfei.logistics.enums.transporttask.TransportTaskStatus;
import com.itxinfei.logistics.DTO.DriverExceptionReportDTO;
import com.itxinfei.logistics.feign.*;
import com.itxinfei.logistics.feign.DriverExceptionReportFeign;
import com.itxinfei.logistics.feign.agency.AgencyScopeFeign;
import com.itxinfei.logistics.feign.transportline.TransportTripsFeign;
import com.itxinfei.logistics.feign.user.CourierScopeFeign;
import com.itxinfei.logistics.future.DriverXfCompletableFuture;
import com.itxinfei.logistics.vo.AgencyVo;
import com.itxinfei.logistics.vo.DriverAreaSimpleVo;
import com.itxinfei.logistics.vo.SysUserVo;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.Parameters;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.Strings;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Controller;
import org.springframework.util.CollectionUtils;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

/**
 * <p>
 * 运单表 前端控制器
 * </p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2020-03-19
 */
@Slf4j
@Tag(name = "司机作业单")
@Controller
@RequestMapping("business/cargo")
public class DriverCargoController {

    // 地理服务客户端（批3 收敛，替代 EntCoordSyncJob 静态 HTTP 调用）
    @org.springframework.beans.factory.annotation.Autowired
    private GeoClient geoClient;

    /** 异常上报内部令牌（R-netty-019）：与 netty 侧 itxinfei.logistics.alarm.internal-token 同键，未配置时为空串 */
    @org.springframework.beans.factory.annotation.Value("${itxinfei.logistics.alarm.internal-token:}")
    private String alarmInternalToken;

    private final DriverJobFeign driverJobFeign;

    private final OrgFeign orgFeign;

    private final AreaFeign areaFeign;

    private final TransportTripsFeign transportTripsFeign;

    private final UserFeign userFeign;

    private final TransportOrderFeign transportOrderFeign;

    private final TransportTaskFeign transportTaskFeign;

    private final OrderFeign orderFeign;

    private final AgencyScopeFeign agencyScopeFeign;

    private final PickupDispatchTaskFeign pickupDispatchTaskFeign;

    private final CourierScopeFeign courierScopeFeign;

    private final DriverExceptionReportFeign driverExceptionReportFeign;

    /** C8《77》配载方案 Feign：发运前校验封签并走 WORK departure 权威推进 */
    private final LoadPlanFeign loadPlanFeign;

    /** FEAT-028 场站回单 Feign：交付凭证登记为回单，供结算链判定齐备 */
    private final ReceiptFeign receiptFeign;

    /**
     * 运输任务归属校验唯一入口（C4 Step 2.4）：按 transportTaskId 的读写先过这里
     */
    private final com.itxinfei.logistics.util.DriverTaskAccess driverTaskAccess;

    public DriverCargoController(PickupDispatchTaskFeign pickupDispatchTaskFeign, AgencyScopeFeign agencyScopeFeign, OrderFeign orderFeign, TransportTaskFeign transportTaskFeign, DriverJobFeign driverJobFeign, OrgFeign orgFeign, AreaFeign areaFeign, TransportOrderFeign transportOrderFeign, TransportTripsFeign transportTripsFeign, UserFeign userFeign,CourierScopeFeign courierScopeFeign, DriverExceptionReportFeign driverExceptionReportFeign, LoadPlanFeign loadPlanFeign, ReceiptFeign receiptFeign, com.itxinfei.logistics.util.DriverTaskAccess driverTaskAccess) {
        this.pickupDispatchTaskFeign = pickupDispatchTaskFeign;
        this.agencyScopeFeign = agencyScopeFeign;
        this.orderFeign = orderFeign;
        this.transportTaskFeign = transportTaskFeign;
        this.driverJobFeign = driverJobFeign;
        this.orgFeign = orgFeign;
        this.areaFeign = areaFeign;
        this.transportOrderFeign = transportOrderFeign;
        this.transportTripsFeign = transportTripsFeign;
        this.userFeign = userFeign;
        this.courierScopeFeign = courierScopeFeign;
        this.driverExceptionReportFeign = driverExceptionReportFeign;
        this.loadPlanFeign = loadPlanFeign;
        this.receiptFeign = receiptFeign;
        this.driverTaskAccess = driverTaskAccess;
    }

    @SneakyThrows
    @Operation(summary = "获取待提货列表")
    @Parameters({
            @Parameter(name = "page", description = "当前页数", required = true),
            @Parameter(name = "pagesize", description = "每夜个数", required = true)
    })
    @ResponseBody
    @GetMapping("wait")
    public Result waitDelivery(Integer page, Integer pagesize) {

        // R-web-driver-006 分页统一走 PageQuery（page>=1、pageSize<=500），与其余各端口径一致
        page = PageQuery.normalizePage(page, pagesize);
        pagesize = PageQuery.normalizeSize(page, pagesize);

        //  获取司机id 并放入参数
        String driverId = RequestContext.getUserId();
        log.info("待提货列表:{}", driverId);

        DriverJobDTO driverJobDTO = new DriverJobDTO();
        driverJobDTO.setPage(page);
        driverJobDTO.setPageSize(pagesize);
        driverJobDTO.setStatus(DriverJobStatus.PENDING.getCode());
        driverJobDTO.setDriverId(IdUtils.parseOrNull(driverId));

        log.info("待提货列表列表 PARAMS:{}", driverJobDTO);
        // 修改点：远程调用返回 PageResponse 可能为 null，统一通过 DriverRx 安全取值，避免 NPE
        PageResponse<DriverJobDTO> result = driverJobFeign.findByPage(driverJobDTO);
        List<DriverJobDTO> items = DriverRx.items(result);
        log.info("待提货列表列表 RESULT:{}", items);
        if(items.size()>0){
// 查询地址
            Set<Long> agencySet = new HashSet<>();
            agencySet.addAll(items.stream().map(item -> item.getStartOrgId()).collect(Collectors.toSet()));
            agencySet.addAll(items.stream().map(item -> item.getEndOrgId()).collect(Collectors.toSet()));
            CompletableFuture<List<OrgDTO>> agencyListFuture = DriverXfCompletableFuture.agencyListFuture(orgFeign, null, agencySet, null);
            List<OrgDTO> agencyList = agencyListFuture.get();

            // 查询地区
            Set<Long> areaSet = new HashSet<>();
            areaSet.addAll(agencyList.stream().map(item -> item.getProvinceId()).collect(Collectors.toSet()));
            areaSet.addAll(agencyList.stream().map(item -> item.getCityId()).collect(Collectors.toSet()));
            areaSet.addAll(agencyList.stream().map(item -> item.getCountyId()).collect(Collectors.toSet()));

            CompletableFuture<Map> areaMapFuture = DriverXfCompletableFuture.areaMapFuture(areaFeign, null, areaSet);

            Set<Long> taskTransportSet = items.stream().map(item -> item.getTaskTransportId()).collect(Collectors.toSet());
            CompletableFuture<Map<Long, TaskTransportDTO>> taskTransportFuture = DriverXfCompletableFuture.taskTramsportMapFuture(transportTaskFeign, taskTransportSet);

            Map<Long, TaskTransportDTO> taskTransportMap = taskTransportFuture.get();
            Map areaMap = areaMapFuture.get();

            Map<String, AgencyVo> agencyMap = agencyList.stream().map(item -> {
                AgencyVo agencyVo = new AgencyVo();
                BeanUtils.copyProperties(item, agencyVo);
                agencyVo.setId(item.getId().toString());
                agencyVo.setProvince((DriverAreaSimpleVo) areaMap.get(item.getProvinceId()));
                agencyVo.setCity((DriverAreaSimpleVo) areaMap.get(item.getCityId()));
                agencyVo.setCounty((DriverAreaSimpleVo) areaMap.get(item.getCountyId()));
                return agencyVo;
            }).collect(Collectors.toMap(AgencyVo::getId, vo -> vo));


            List<CargoTranTaskDTO> cargoTranTaskDTOS = items.stream().map(item -> new CargoTranTaskDTO(item, taskTransportMap, agencyMap)).collect(Collectors.toList());

            log.info("待提货列表,转换后的数据：{}", cargoTranTaskDTOS);
            if (CollectionUtils.isEmpty(cargoTranTaskDTOS)) {
                return Result.ok().put("data", PageResponse.<CargoTranTaskDTO>builder()
                        .counts(0L).page(page).pagesize(pagesize).pages(0L)
                        .build());
            }


            driverJobDTO.setStatus(DriverJobStatus.PROCESSING.getCode());

            // 校验是否有在途任务
            PageResponse<DriverJobDTO> resultForProcessing = driverJobFeign.findByPage(driverJobDTO);
            if (resultForProcessing == null || CollectionUtils.isEmpty(resultForProcessing.getItems())) {
                // 没有在途任务  第一个置位显示
                if (page == 1) { // 第一页需要设置按钮显示
                    cargoTranTaskDTOS.get(0).setDisable(true);
                }
            }


            log.info("待提货列表结束:{}", cargoTranTaskDTOS);

            return Result.ok().put("data", PageResponse.<CargoTranTaskDTO>builder()
                    .counts(result.getCounts()).page(page).pagesize(pagesize).pages(result.getPages())
                    .items(cargoTranTaskDTOS).build());
        }else{
            return Result.ok().put("data", PageResponse.<CargoTranTaskDTO>builder()
                    .counts(0L).page(page).pagesize(pagesize).pages(0L)
                    .items(Lists.newArrayList()).build());
        }

    }

    @SneakyThrows
    @Operation(summary = "历史列表")
    @Parameters({
            @Parameter(name = "page", description = "当前页数", required = true),
            @Parameter(name = "pagesize", description = "每夜个数", required = true),
            @Parameter(name = "keyword", description = "搜索条件", required = false)
    })
    @ResponseBody
    @GetMapping("history")
    public Result history(Integer page, Integer pagesize, String keyword) {

        // D-05 分页规范化（《12》§8.4）：page>=1、pageSize<=500，非法入参回退默认，不再原样透传
        int[] pp = PageQuery.normalize(page, pagesize);
        page = pp[0];
        pagesize = pp[1];

        //  获取司机id  并放入参数
        String driverId = RequestContext.getUserId();

        DriverJobDTO driverJobDTO = new DriverJobDTO();
        driverJobDTO.setPage(page);
        driverJobDTO.setPageSize(pagesize);
        driverJobDTO.setStatus(DriverJobStatus.COMPLETED.getCode());
        driverJobDTO.setDriverId(IdUtils.parseOrNull(driverId));
        // D-01 一并修：keyword 非数字时不再 Long.valueOf 抛 500，按"无 id 筛选"处理
        driverJobDTO.setId(StringUtils.isBlank(keyword) || !StringUtils.isNumeric(keyword) ? null : Long.valueOf(keyword));

        log.info("历史列表 PARAMS:{}", driverJobDTO);
        // 修改点：远程调用返回 PageResponse 可能为 null，统一通过 DriverRx 安全取值，避免 NPE
        PageResponse<DriverJobDTO> result = driverJobFeign.findByPage(driverJobDTO);
        List<DriverJobDTO> items = DriverRx.items(result);
        log.info("历史列表 RESULT:{}", items);

        List<CargoTranTaskDTO> cargoTranTaskDTOS = items.stream().map(item -> CargoTranTaskDTO.builder()
                .taskNo(item.getTaskTransportId() == null ? null : String.valueOf(item.getTaskTransportId()))
                .actualArrivalTime(item.getActualArrivalTime())
                .status(item.getStatus())
                .id(item.getId() == null ? null : String.valueOf(item.getId()))
                .build()).collect(Collectors.toList());
        log.info("历史列表 返回：{}", cargoTranTaskDTOS);
        return Result.ok().put("data", PageResponse.<CargoTranTaskDTO>builder()
                .counts(result != null ? result.getCounts() : 0L).page(page).pagesize(pagesize).pages(result != null ? result.getPages() : 0L)
                .items(cargoTranTaskDTOS).build());

    }

    @SneakyThrows
    @Operation(summary = "在途任务")
    @ResponseBody
    @GetMapping("onTheWay")
    public Result onTheWay() {

        //  获取司机id  并放入参数
        String driverId = RequestContext.getUserId();

        DriverJobDTO driverJobDTO = new DriverJobDTO();
        driverJobDTO.setPage(1);
        driverJobDTO.setPageSize(1);
        driverJobDTO.setStatus(DriverJobStatus.PROCESSING.getCode());
        driverJobDTO.setDriverId(IdUtils.parseOrNull(driverId));

        log.info("在途任务 PARAMS:{}", driverJobDTO);
        // 修改点：远程调用返回 PageResponse 可能为 null，统一判空避免 NPE
        PageResponse<DriverJobDTO> result = driverJobFeign.findByPage(driverJobDTO);
        // 在途只会有一个
        if (result == null || result.getItems() == null || result.getCounts() == null || result.getCounts() <= 0) {
            return Result.ok().put("data", new CargoTranTaskDTO());
        }
        log.info("在途任务 RESULT:{}", result.getItems());
        DriverJobDTO driverJob = result.getItems().get(0);

        Map<Long, TaskTransportDTO> transportTaskDTOMap = new HashMap<>();
        TaskTransportDTO transportTaskDTO = transportTaskFeign.findById(driverJob.getTaskTransportId());
        if (transportTaskDTO == null) {
            log.warn("运输任务不存在: taskTransportId={}", driverJob.getTaskTransportId());
            return Result.error(500, "运输任务不存在");
        }
        transportTaskDTOMap.put(transportTaskDTO.getId(), transportTaskDTO);

        //查询地址
        Set<Long> agencySet = new HashSet<>();
        agencySet.add(driverJob.getStartOrgId());
        agencySet.add(driverJob.getEndOrgId());
        CompletableFuture<List<OrgDTO>> agencyListFuture = DriverXfCompletableFuture.agencyListFuture(orgFeign, null, agencySet, null);
        List<OrgDTO> agencyList = agencyListFuture.get();

        // 查询地区
        Set<Long> areaSet = new HashSet<>();
        areaSet.addAll(agencyList.stream().map(item -> item.getProvinceId()).collect(Collectors.toSet()));
        areaSet.addAll(agencyList.stream().map(item -> item.getCityId()).collect(Collectors.toSet()));
        areaSet.addAll(agencyList.stream().map(item -> item.getCountyId()).collect(Collectors.toSet()));
        CompletableFuture<Map> areaMapFuture = DriverXfCompletableFuture.areaMapFuture(areaFeign, null, areaSet);

        Set<Long> userSet = agencyList.stream().map(item -> item.getManagerId()).collect(Collectors.toSet());
        CompletableFuture<Map> userMapFuture = DriverXfCompletableFuture.userMapFuture(userFeign, userSet, null, null, null);


        Map areaMap = areaMapFuture.get();
        Map userMap = userMapFuture.get();

        Map<String, AgencyVo> agencyMap = agencyList.stream().map(item -> {
            AgencyVo agencyVo = new AgencyVo();
            BeanUtils.copyProperties(item, agencyVo);
            agencyVo.setId(item.getId().toString());
            agencyVo.setProvince((DriverAreaSimpleVo) areaMap.get(item.getProvinceId()));
            agencyVo.setCity((DriverAreaSimpleVo) areaMap.get(item.getCityId()));
            agencyVo.setCounty((DriverAreaSimpleVo) areaMap.get(item.getCountyId()));
            agencyVo.setManager((SysUserVo) userMap.get(item.getManagerId()));
            return agencyVo;
        }).collect(Collectors.toMap(AgencyVo::getId, vo -> vo));

        // 修复 NPE：onTheWay 中 driverJobDTO 是查询条件对象（只设 status/driverId，taskTransportId 为 null），
        // 当前在途作业单是分页结果里的 driverJob；误传查询对象会使构造器 map.get(null) 得到 null，
        // 进而在 CargoTranTaskDTO 构造器 getPickupPicture() 处 NPE。必须传真实结果 driverJob。
        CargoTranTaskDTO cargoTranTaskDTO = new CargoTranTaskDTO(driverJob, transportTaskDTOMap, agencyMap);
        return Result.ok().put("data", cargoTranTaskDTO);
    }

    @SneakyThrows
    @Operation(summary = "获取车次明细")
    @Parameter(name = "id", description = "主键", required = true)
    @ResponseBody
    @GetMapping("detail")
    public Result detail(String id) {
        // 原写法 Long.valueOf(id) 遇非数字直接 NumberFormatException 打成 500；宽松解析后给明确 400
        Long driverJobId = IdUtils.parseOrNull(id);
        if (driverJobId == null) {
            return Result.error(400, "作业单ID不合法");
        }
        DriverJobDTO driverJobDTO = driverJobFeign.findById(driverJobId);
        if (driverJobDTO == null) {
            return Result.error(404, "司机作业单不存在");
        }
        // 归属校验：作业单必须属于当前登录司机，防止越权查看他人车次明细
        Result deny = OwnershipAssert.checkEquals(String.valueOf(driverJobDTO.getDriverId()), RequestContext.getUserId(), "无权查看他人作业单");
        if (deny != null) {
            return deny;
        }

        Map<Long, TaskTransportDTO> transportTaskDTOMap = new HashMap<>();
        TaskTransportDTO transportTaskDTO = transportTaskFeign.findById(driverJobDTO.getTaskTransportId());
        if (transportTaskDTO == null) {
            return Result.error(404, "运输任务不存在");
        }
        transportTaskDTOMap.put(transportTaskDTO.getId(), transportTaskDTO);

        //查询地址
        Set<Long> agencySet = new HashSet<>();
        agencySet.add(driverJobDTO.getStartOrgId());
        agencySet.add(driverJobDTO.getEndOrgId());
        CompletableFuture<List<OrgDTO>> agencyListFuture = DriverXfCompletableFuture.agencyListFuture(orgFeign, null, agencySet, null);
        List<OrgDTO> agencyList = agencyListFuture.get();

        // 查询地区
        Set<Long> areaSet = new HashSet<>();
        areaSet.addAll(agencyList.stream().map(item -> item.getProvinceId()).collect(Collectors.toSet()));
        areaSet.addAll(agencyList.stream().map(item -> item.getCityId()).collect(Collectors.toSet()));
        areaSet.addAll(agencyList.stream().map(item -> item.getCountyId()).collect(Collectors.toSet()));
        CompletableFuture<Map> areaMapFuture = DriverXfCompletableFuture.areaMapFuture(areaFeign, null, areaSet);

        Set<Long> userSet = agencyList.stream().map(item -> item.getManagerId()).collect(Collectors.toSet());
        CompletableFuture<Map> userMapFuture = DriverXfCompletableFuture.userMapFuture(userFeign, userSet, null, null, null);


        Map areaMap = areaMapFuture.get();
        Map userMap = userMapFuture.get();

        Map<String, AgencyVo> agencyMap = agencyList.stream().map(item -> {
            AgencyVo agencyVo = new AgencyVo();
            BeanUtils.copyProperties(item, agencyVo);
            agencyVo.setId(item.getId().toString());
            agencyVo.setProvince((DriverAreaSimpleVo) areaMap.get(item.getProvinceId()));
            agencyVo.setCity((DriverAreaSimpleVo) areaMap.get(item.getCityId()));
            agencyVo.setCounty((DriverAreaSimpleVo) areaMap.get(item.getCountyId()));
            agencyVo.setManager((SysUserVo) userMap.get(item.getManagerId()));
            return agencyVo;
        }).collect(Collectors.toMap(AgencyVo::getId, vo -> vo));

        CargoTranTaskDTO cargoTranTaskDTO = new CargoTranTaskDTO(driverJobDTO, transportTaskDTOMap, agencyMap);
        return Result.ok().put("data", cargoTranTaskDTO);
    }

    @Operation(summary = "获取货物明细(不分页)")
    @Parameters({
            @Parameter(name = "id", description = "主键", required = true),
            @Parameter(name = "keyword", description = "搜索条件", required = false)
    })
    @ResponseBody
    @GetMapping("orders")
    public Result orders(String keyword, String id) {
        log.info("获取货物明细：{} {}", keyword, id);
        if (StringUtils.isBlank(id)) {
            return Result.ok().put("data", PageResponse.<String>builder()
                    .counts(0L).page(0).pagesize(0).pages(0L).build());
        }

        Long driverJobId = IdUtils.parseOrNull(id);
        if (driverJobId == null) {
            return Result.ok().put("data", PageResponse.<String>builder()
                    .counts(0L).page(0).pagesize(0).pages(0L).build());
        }
        DriverJobDTO driverJob = driverJobFeign.findById(driverJobId);
        log.info("获取货物明细 司机任务： {}", driverJob);
        if (driverJob == null) {
            return Result.ok().put("data", PageResponse.<String>builder()
                    .counts(0L).page(0).pagesize(0).pages(0L).build());
        }
        // 归属校验：作业单必须属于当前登录司机，防止越权拉取他人货物明细
        Result deny = OwnershipAssert.checkEquals(String.valueOf(driverJob.getDriverId()), RequestContext.getUserId(), "无权查看他人作业单");
        if (deny != null) {
            return deny;
        }
        TaskTransportDTO transportTaskDTO = transportTaskFeign.findById(driverJob.getTaskTransportId());
        // 运输任务缺失或字段为空时按空明细返回，避免 NPE（原代码直接 .getTransportOrderIds().stream() 且 Long.valueOf(可空 count) 拆箱必崩）
        List<Long> transportOrderIds = transportTaskDTO == null || transportTaskDTO.getTransportOrderIds() == null
                ? new ArrayList<>() : transportTaskDTO.getTransportOrderIds();
        int orderCount = transportTaskDTO == null || transportTaskDTO.getTransportOrderCount() == null
                ? 0 : transportTaskDTO.getTransportOrderCount();
        List<String> result = transportOrderIds.stream()
                .map(String::valueOf).collect(Collectors.toList());
        log.info("获取货物明细 运输任务： {}", transportTaskDTO);

        if (StringUtils.isNotBlank(keyword)) {
            result = result.stream().filter(item -> item.contains(keyword)).collect(Collectors.toList());
        }

        log.info("获取货物明细 最终返回： {}", result);

        return Result.ok().put("data", PageResponse.<String>builder()
                .counts((long) orderCount).page(1).pagesize(orderCount).pages(1L)
                .items(result).build());
    }

    @Operation(summary = "提货")
    @ResponseBody
    @PutMapping("pickUp")
    public Result pickUp(@RequestBody TaskTransportDTO taskTransportDTO) {

        //  获取司机id  并放入参数
        String driverId = RequestContext.getUserId();

        // 先按请求体id取作业单，归属校验必须在任何业务判断之前
        DriverJobDTO driverJob = driverJobFeign.findById(taskTransportDTO.getId());
        if (driverJob == null) {
            return Result.error(400, "司机作业单不存在");
        }
        Result ownershipDeny = OwnershipAssert.checkEquals(String.valueOf(driverJob.getDriverId()), driverId, "无权操作他人作业单");
        if (ownershipDeny != null) {
            return ownershipDeny;
        }

        Long taskTransportId = driverJob.getTaskTransportId();
        if (taskTransportId == null) {
            return Result.error(400, "运输任务ID为空");
        }
        // 获取运输任务（在途判断与后续更新都要用）
        TaskTransportDTO taskTransport = transportTaskFeign.findById(taskTransportId);
        if (taskTransport == null) {
            return Result.error(400, "运输任务不存在");
        }

        // 校验当前司机是否存在在途作业单
        DriverJobDTO processingQuery = new DriverJobDTO();
        processingQuery.setPage(1);
        processingQuery.setPageSize(10);
        processingQuery.setStatus(DriverJobStatus.PROCESSING.getCode());
        processingQuery.setDriverId(IdUtils.parseOrNull(driverId));
        PageResponse<DriverJobDTO> processingPage = driverJobFeign.findByPage(processingQuery);
        List<DriverJobDTO> processingJobs = DriverRx.items(processingPage);
        if (!processingJobs.isEmpty()) {
            // 断点续提放行条件：在途作业单有且只有当前这一单即可续提。
            // 不能附加"运输任务未推进到 PROCESSING"——WORK departure 会先把任务推到 PROCESSING，
            // 若 BFF 在 departure 之后的步骤（凭证/交接人/订单回写）失败，重试会因任务已在途而被自己拦死，
            // 该单永远无法补齐。后续步骤均为幂等写入（凭证覆盖、交接人补写、订单同值更新），允许续提。
            boolean onlyCurrentJob = processingJobs.stream()
                    .allMatch(item -> driverJob.getId().equals(item.getId()));
            if (!onlyCurrentJob) {
                return Result.error(ErrorCode.ONTHEWAY, "在途任务尚未结束，无法提货");
            }
            log.info("断点续提：作业单{}上次提货中途失败，允许继续提货", driverJob.getId());
        }

        // C8《77》§8.7 发运门禁与权威推进：先经 WORK departure（其自带“必须已封签”门禁），
        // 成功后再由 BFF 补写凭证并回写 OMS；任务/作业单/运单的状态推进不再由本方法重复写。
        Result departureDeny = requireSealedAndDeparture(taskTransportId, taskTransport.getStatus());
        if (departureDeny != null) {
            return departureDeny;
        }

        Long startOrgId = driverJob.getStartOrgId();
        // Feign 直接返回裸 DTO，远程不存在或降级时为 null
        OrgDTO org = orgFeign.get(startOrgId);
        if (org == null) {
            return Result.error(ErrorCode.ONTHEWAY, "起始机构不存在");
        }

        // 提货凭证（照片/经纬度/实际提货时间）由 BFF 补写；不含状态字段，避免与 departure 的状态推进冲突
        TaskTransportDTO proofUpdate = new TaskTransportDTO();
        proofUpdate.setId(taskTransportId);
        proofUpdate.setCargoPicture(taskTransportDTO.getCargoPicture());
        proofUpdate.setPickupPicture(taskTransportDTO.getPickupPicture());
        proofUpdate.setPickupLatitude(taskTransportDTO.getPickupLatitude());
        proofUpdate.setPickupLongitude(taskTransportDTO.getPickupLongitude());
        proofUpdate.setActualPickUpTime(LocalDateTime.now());
        TaskTransportDTO proofResult = transportTaskFeign.updateById(taskTransportId, proofUpdate);
        if (proofResult == null) {
            log.error("提货失败：提货凭证写入未生效 taskTransportId={}", taskTransportId);
            throw new XfException("提货凭证写入失败", 500);
        }

        // 司机作业单：departure 已将状态推到 PROCESSING，这里只补交接人（不设状态，避免覆盖）
        // 交接人取自机构经理；机构未配经理时为空，此时调 updateById 只会带 id + 全 null 字段，
        // MyBatis-Plus 生成空 SET 子句直接报 SQL 错误，导致已发运的提货整单失败——故有值才写
        if (StringUtils.isNotBlank(org.getManager())) {
            DriverJobDTO driverJobProof = new DriverJobDTO();
            driverJobProof.setId(driverJob.getId());
            driverJobProof.setStartHandover(org.getManager());
            DriverJobDTO driverJobResult = driverJobFeign.updateById(driverJob.getId(), driverJobProof);
            if (driverJobResult == null) {
                log.error("提货失败：司机作业单交接人写入未生效 driverJobId={}", driverJob.getId());
                throw new XfException("司机作业单交接人写入失败", 500);
            }
        } else {
            log.info("提货：机构{}未配经理，跳过作业单交接人写入 driverJobId={}", startOrgId, driverJob.getId());
        }

        List<Long> transportOrderIds = taskTransport.getTransportOrderIds();
        if (transportOrderIds == null || transportOrderIds.isEmpty()) {
            log.warn("提货：运输任务无关联运单，跳过订单回写 taskTransportId={}", taskTransportId);
            return Result.ok();
        }

        // 批量取数替代逐单 findById（N+1 → 各 1 次远程调用）
        Map<Long, TransportOrderDTO> transportOrderMap = new LinkedHashMap<>();
        for (TransportOrderDTO to : DriverRx.list(transportOrderFeign.listByIds(transportOrderIds))) {
            if (to != null && to.getId() != null) {
                transportOrderMap.put(to.getId(), to);
            }
        }
        List<String> orderIds = transportOrderIds.stream()
                .map(transportOrderMap::get)
                .filter(Objects::nonNull)
                .map(TransportOrderDTO::getOrderId)
                .filter(Objects::nonNull)
                .map(String::valueOf)
                .distinct()
                .collect(Collectors.toList());
        Map<String, OrderDTO> orderMap = new LinkedHashMap<>();
        if (!orderIds.isEmpty()) {
            for (OrderDTO o : DriverRx.list(orderFeign.findByIds(orderIds))) {
                if (o != null && StringUtils.isNotBlank(o.getId())) {
                    orderMap.put(o.getId(), o);
                }
            }
        }

        // 全量校验前置：任一运单缺失/无关联订单/订单不存在，直接抛错且尚未写过任何订单，
        // 避免原实现「前几单已改、后一单才发现缺单」留下的半发运状态
        for (Long transportOrderId : transportOrderIds) {
            TransportOrderDTO transportOrder = transportOrderMap.get(transportOrderId);
            if (transportOrder == null || transportOrder.getOrderId() == null) {
                // D8：与交付（finish）口径一致，不允许静默跳过——否则运单已 LOADED、订单停 网点入库(5) 脱钩，
                // 且任务/作业单已推进，司机端却收到成功。抛错让 App 明确失败并可重试。
                log.error("提货失败：运单不存在或无关联订单: transportOrderId={}", transportOrderId);
                throw new XfException("运单不存在或无关联订单", 500);
            }
            if (!orderMap.containsKey(String.valueOf(transportOrder.getOrderId()))) {
                log.error("提货失败：订单不存在 orderId={}", transportOrder.getOrderId());
                throw new XfException("订单不存在", 500);
            }
        }

        // 修改订单（OMS 侧由 BFF 回写：WORK departure 不推 OMS）
        // 记录已写入订单的原状态，写失败时逐一回退，避免同批订单状态不一致
        Set<String> writtenOrderIds = new HashSet<>();
        for (Long transportOrderId : transportOrderIds) {
            TransportOrderDTO transportOrder = transportOrderMap.get(transportOrderId);
            String orderId = String.valueOf(transportOrder.getOrderId());
            OrderDTO orderDTO = new OrderDTO();
            // 修复：原实现误将枚举值字符串 "IN_TRANSIT" 写入 currentAgencyId，应写入起始机构ID
            orderDTO.setCurrentAgencyId(startOrgId == null ? null : String.valueOf(startOrgId));
            orderDTO.setStatus(OrderStatus.IN_TRANSIT.getCode());
            OrderDTO orderUpdateResult = orderFeign.updateById(orderId, orderDTO);
            if (orderUpdateResult == null || orderUpdateResult.getId() == null) {
                rollbackOrders(orderFeign, orderMap, writtenOrderIds);
                log.error("提货失败：订单状态更新未生效 orderId={}", orderId);
                throw new XfException("订单状态更新失败", 500);
            }
            writtenOrderIds.add(orderId);
            log.info("修改订单状态和当前机构: {} {}", orderId, orderDTO);
        }
        return Result.ok();
    }

    /**
     * C8《77》§8.7 发运门禁与权威推进。
     *
     * <p>无配载方案（任务未走配载闭环）或未 SEALED 一律阻断；任务已处于在途（上次 departure
     * 成功后的断点重试）幂等放行；否则调用 WORK {@code departure}，由 WORK 本地事务推进
     * 任务/作业单/运单状态并写实际发车时间，BFF 不再重复写这些状态。</p>
     */
    /** Feign 解码后的数字字段统一按值解析，兼容 Number/String（ Jackson3/其他解码器差异） */
    private static Long toLongQuietly(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number) {
            return ((Number) value).longValue();
        }
        try {
            return Long.valueOf(String.valueOf(value).trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Integer toIntQuietly(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number) {
            return ((Number) value).intValue();
        }
        try {
            return Integer.valueOf(String.valueOf(value).trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private Result requireSealedAndDeparture(Long taskTransportId, Integer taskStatus) {
        Result taskResult = loadPlanFeign.task(taskTransportId);
        Object data = taskResult == null ? null : taskResult.get("data");
        if (!(data instanceof Map)) {
            return Result.error(400, "未找到配载方案，请先完成配载封签后再发运");
        }
        Object statusValue = ((Map<?, ?>) data).get("status");
        Object planIdValue = ((Map<?, ?>) data).get("id");
        // Feign 解码后数字字段可能是 Number，也可能是 String（取决于解码器与序列化配置），
        // 统一按值解析；同时打日志保留证据，避免"数据异常"这类无类型信息的黑盒报错
        log.info("[C8] 发运门禁 task={} planIdValue={}({}), statusValue={}({})",
                taskTransportId, planIdValue,
                planIdValue == null ? "null" : planIdValue.getClass().getSimpleName(),
                statusValue,
                statusValue == null ? "null" : statusValue.getClass().getSimpleName());
        Long planId = toLongQuietly(planIdValue);
        Integer planStatus = toIntQuietly(statusValue);
        if (planId == null || planId <= 0 || planStatus == null) {
            return Result.error(400, "配载方案数据异常，请刷新后重试");
        }
        // 幂等优先：任务已在途说明上一次发运已成功（可能方案已落 DEPARTED），直接放行
        if (TransportTaskStatus.PROCESSING.getCode().equals(taskStatus)) {
            log.info("运输任务{}已在途，跳过重复发运", taskTransportId);
            return null;
        }
        if (planStatus == LoadPlanStatus.DEPARTED.getCode()) {
            return Result.error(400, "配载方案已发车，请刷新任务状态");
        }
        if (planStatus != LoadPlanStatus.SEALED.getCode()) {
            return Result.error(400, "请先完成装车核验并封签");
        }
        Result departureResult = loadPlanFeign.departure(planId);
        if (departureResult == null || !Integer.valueOf(0).equals(departureResult.get("code"))) {
            log.warn("[C8] 发运失败: taskId={}, msg={}", taskTransportId,
                    departureResult == null ? "itxinfei-logistics-work 无响应" : departureResult.get("msg"));
            return Result.error(400, departureResult == null ? "itxinfei-logistics-work 不可用，发运失败"
                    : String.valueOf(departureResult.get("msg")));
        }
        return null;
    }

    @Operation(summary = "交付")
    @ResponseBody
    @PutMapping("finish")
    public Result finish(@RequestBody TaskTransportDTO taskTransportDTO) {
        if (taskTransportDTO == null || taskTransportDTO.getId() == null) {
            return Result.error(400, "运输任务ID不能为空");
        }

        DriverJobDTO driverJob = driverJobFeign.findById(taskTransportDTO.getId());
        if (driverJob == null) {
            return Result.error(400, "司机作业单不存在");
        }
        // 归属校验：作业单必须属于当前登录司机，防止越权交付
        Result ownershipDeny = OwnershipAssert.checkEquals(String.valueOf(driverJob.getDriverId()), RequestContext.getUserId(), "无权操作他人作业单");
        if (ownershipDeny != null) {
            return ownershipDeny;
        }
        // 幂等：作业单已完成说明上次交付已走完，App 重试直接返回成功，不重复建派件任务
        if (DriverJobStatus.COMPLETED.getCode().equals(driverJob.getStatus())) {
            log.info("作业单已完成，幂等返回成功 driverJobId={}", driverJob.getId());
            return Result.ok();
        }
        Long taskTransportId = driverJob.getTaskTransportId();
        if (taskTransportId == null) {
            return Result.error(400, "运输任务ID为空");
        }
        Long endOrgId = driverJob.getEndOrgId();
        // Feign 直接返回裸 DTO，远程不存在或降级时为 null
        OrgDTO org = orgFeign.get(endOrgId);
        if (org == null) {
            return Result.error(ErrorCode.ONTHEWAY, "目的机构不存在");
        }
        // 获取全部运单
        TaskTransportDTO taskTransport = transportTaskFeign.findById(taskTransportId);
        if (taskTransport == null) {
            return Result.error(400, "运输任务不存在");
        }

        // ---- 批量预取 + 全量校验（都在改状态之前）----
        // 必须在作业单/任务被置 COMPLETED 之前做：否则数据不全时抛错，App 重试会被幂等放行，订单永远不回写
        List<Long> transportOrderIds = taskTransport.getTransportOrderIds();
        if (transportOrderIds == null || transportOrderIds.isEmpty()) {
            log.warn("交付：运输任务无关联运单，跳过状态回写 taskTransportId={}", taskTransportId);
            return Result.ok();
        }
        Map<Long, TransportOrderDTO> transportOrderMap = new LinkedHashMap<>();
        for (TransportOrderDTO to : DriverRx.list(transportOrderFeign.listByIds(transportOrderIds))) {
            if (to != null && to.getId() != null) {
                transportOrderMap.put(to.getId(), to);
            }
        }
        List<String> orderIds = transportOrderIds.stream()
                .map(transportOrderMap::get)
                .filter(Objects::nonNull)
                .map(TransportOrderDTO::getOrderId)
                .filter(Objects::nonNull)
                .map(String::valueOf)
                .distinct()
                .collect(Collectors.toList());
        Map<String, OrderDTO> orderMap = new LinkedHashMap<>();
        if (!orderIds.isEmpty()) {
            for (OrderDTO o : DriverRx.list(orderFeign.findByIds(orderIds))) {
                if (o != null && StringUtils.isNotBlank(o.getId())) {
                    orderMap.put(o.getId(), o);
                }
            }
        }
        for (Long transportOrderId : transportOrderIds) {
            TransportOrderDTO transportOrder = transportOrderMap.get(transportOrderId);
            if (transportOrder == null || transportOrder.getOrderId() == null) {
                log.error("交付失败：运单不存在或未关联订单 transportOrderId={}", transportOrderId);
                throw new XfException("运单不存在或未关联订单", 400);
            }
            if (!orderMap.containsKey(String.valueOf(transportOrder.getOrderId()))) {
                log.error("交付失败：订单不存在 orderId={}", transportOrder.getOrderId());
                throw new XfException("订单不存在", 400);
            }
        }

        // 判断送达网点是否是终点  如果是终点 更改订单状态
        // R-web-driver-004：远程降级/fallback 返回 null 时 .stream() 会 NPE，交付流程中断；用 DriverRx 安全取值
        List<AgencyScopeDto> agencyScope = DriverRx.list(agencyScopeFeign.findAllAgencyScope(null, String.valueOf(endOrgId), null, null));
        // 当前网点业务范围
        List<String> areaIds = agencyScope.stream().map(item -> item.getAreaId()).collect(Collectors.toList());
        log.info("当点机构：{} 业务范围：{}", endOrgId, areaIds);

        // 派件任务幂等预查：一次按全部订单id查回，按 orderId 取首个非取消任务，替代循环内逐单 findAll
        Map<Long, TaskPickupDispatchDTO> existDispatchTaskMap = new HashMap<>();
        if (!orderIds.isEmpty()) {
            TaskPickupDispatchDTO dispatchQuery = new TaskPickupDispatchDTO();
            dispatchQuery.setOrderIds(orderIds.stream().map(Long::valueOf).collect(Collectors.toList()));
            dispatchQuery.setTaskType(PickupDispatchTaskType.DISPATCH.getCode());
            for (TaskPickupDispatchDTO item : DriverRx.list(pickupDispatchTaskFeign.findAll(dispatchQuery))) {
                if (item != null && item.getOrderId() != null
                        && !PickupDispatchTaskStatus.CANCELLED.getCode().equals(item.getStatus())) {
                    existDispatchTaskMap.putIfAbsent(item.getOrderId(), item);
                }
            }
        }

        // 修改司机作业单
        DriverJobDTO driverJobDTO = new DriverJobDTO();
        driverJobDTO.setId(driverJob.getId());
        driverJobDTO.setStatus(DriverJobStatus.COMPLETED.getCode());
        driverJobDTO.setFinishHandover(org.getManager());
        driverJobDTO.setActualArrivalTime(LocalDateTime.now());
        DriverJobDTO driverJobResult = driverJobFeign.updateById(driverJob.getId(), driverJobDTO);
        if (driverJobResult == null) {
            log.error("交付失败：司机作业单更新未生效 driverJobId={}", driverJob.getId());
            throw new XfException("司机作业单更新失败", 500);
        }
        // 到达确认前置（2 进行中 → 3 待确认）：
        // 运输任务状态机只允许 1→2→3→4，交付要写 4 就必须先落一次到达确认。
        // 此前司机端没有这个入口（只有 GPS 到场自动打卡，装终端才覆盖），导致点"交付"必被
        // StateTransitionValidator 拒绝（2 -> 4），前端只看到"运输任务更新失败"。
        // 已是 3/4 时 work 侧幂等返回成功，重试安全。
        Result arriveResult = transportTaskFeign.arrive(taskTransportId);
        if (arriveResult == null || !Integer.valueOf(0).equals(arriveResult.get("code"))) {
            log.error("交付失败：到达确认未通过 taskTransportId={}, msg={}",
                    taskTransportId, arriveResult == null ? "work 无响应" : arriveResult.get("msg"));
            return Result.error(500, arriveResult == null ? "到达确认失败，请稍后重试" : String.valueOf(arriveResult.get("msg")));
        }
        // 修改运输任务表
        TaskTransportDTO taskTransportUpdate = new TaskTransportDTO();
        taskTransportUpdate.setId(taskTransport.getId());
        taskTransportUpdate.setIds(taskTransport.getIds());
        taskTransportUpdate.setTransportOrderIds(taskTransport.getTransportOrderIds());
        taskTransportUpdate.setStatus(TransportTaskStatus.COMPLETED.getCode());
        taskTransportUpdate.setCertificatePicture(taskTransportDTO.getCertificatePicture());
        taskTransportUpdate.setDeliverPicture(taskTransportDTO.getDeliverPicture());
        taskTransportUpdate.setDeliverLatitude(taskTransportDTO.getDeliverLatitude());
        taskTransportUpdate.setDeliverLongitude(taskTransportDTO.getDeliverLongitude());
        taskTransportUpdate.setActualArrivalTime(driverJobDTO.getActualArrivalTime());
        // 修复自赋值 bug：原代码把 actualDeliveryTime 设成它自己（恒为 null），
        // 实际交付时间应使用本次取到的实际到达时间
        taskTransportUpdate.setActualDeliveryTime(driverJobDTO.getActualArrivalTime());

        TaskTransportDTO transportTaskResult = transportTaskFeign.updateById(taskTransportId, taskTransportUpdate);
        if (transportTaskResult == null) {
            log.error("交付失败：运输任务更新未生效 taskTransportId={}", taskTransportId);
            throw new XfException("运输任务更新失败", 500);
        }

        log.info("到达机构：{}.运输任务更新状态：{}", endOrgId, taskTransportUpdate);

        // FEAT-028：司机交付凭证登记为回单（source=2）；缺失时结算链会按回单挂账处理。失败仅告警，不阻塞交付
        registerDeliverReceipt(taskTransportId, taskTransportUpdate.getDeliverPicture());

        // 修改订单（循环内只做计算与写入，运单/订单/派件任务均已批量预取；记录已写 id 供失败回退）
        Set<Long> writtenTransportOrderIds = new HashSet<>();
        Set<String> writtenOrderIds = new HashSet<>();
        for (Long transportOrderId : transportOrderIds) {
            // 修改运单
            TransportOrderDTO transportOrderDTO = new TransportOrderDTO();

            // 批量预取的数据直接取用（缺失已在循环前全量校验，这里必然存在）
            TransportOrderDTO transportOrder = transportOrderMap.get(transportOrderId);
            String orderId = String.valueOf(transportOrder.getOrderId());

            // 修改订单状态
            OrderDTO orderDTO = orderMap.get(orderId);
            OrderDTO orderDTOUpdate = new OrderDTO();
            orderDTOUpdate.setCurrentAgencyId(String.valueOf(taskTransport.getEndOrgId()));
            //查询订单位置信息
            OrderLocationDto orderLocationDto = orderFeign.selectByOrderId(orderId);
            boolean isFinal = false;
            if(orderLocationDto==null){
                if(areaIds.contains(orderDTO.getReceiverCountyId())){
                    isFinal=true;
                }
            }else{
                if(Strings.CS.equals(String.valueOf(endOrgId),orderLocationDto.getReceiveAgentId())){
                    isFinal=true;
                }
            }
//            if (areaIds.contains(orderDTO.getReceiverCountyId())) {
            if(isFinal){
                log.info("订单到达最终网点：{},{}", transportOrderId, orderId);
                // 到达目的地
                transportOrderDTO.setStatus(TransportOrderStatus.ARRIVED_END.getCode());
                orderDTOUpdate.setStatus(OrderStatus.OUTLETS_EX_WAREHOUSE.getCode());
                // 幂等关键：派件任务在循环前一次性按全部订单id查回（内存取首个非取消），
                // 已存在非取消任务则直接复用，防止 App 重试新建第二条导致下游 getOne 抛 TooManyResultsException
                TaskPickupDispatchDTO existDispatchTask = existDispatchTaskMap.get(toLongQuietly(orderId));

                if (existDispatchTask != null) {
                    log.info("派件任务已存在，幂等复用 orderId={}, taskId={}", orderId, existDispatchTask.getId());
                } else {
                    // 仅首次创建时才需要分配快递员
                    String courierId = getCourierId(orderDTO);
                    if (StringUtils.isBlank(courierId)) {
                        //岗位id
                        Long stationId = StaticStation.COURIER_ID;
                        // Feign 直接返回裸 List，降级时为 null，经 DriverRx.list 安全取值
                        List<UserDTO> userList = DriverRx.list(userFeign.list(null, stationId, null, endOrgId));
                        if (!userList.isEmpty()) {
                            UserDTO user = userList.get(0);
                            courierId = user.getId().toString();
                        }
                    }

                    log.info("网点出库分配快递员:{},快递员:{}", endOrgId, courierId);

                    TaskPickupDispatchDTO pickupDispatchTaskDTO = new TaskPickupDispatchDTO();
                    pickupDispatchTaskDTO.setOrderId(Long.valueOf(orderDTO.getId()));
                    pickupDispatchTaskDTO.setTaskType(PickupDispatchTaskType.DISPATCH.getCode());
                    pickupDispatchTaskDTO.setStatus(PickupDispatchTaskStatus.PENDING.getCode());
                    pickupDispatchTaskDTO.setAssignedStatus(StringUtils.isNotBlank(courierId) ? PickupDispatchTaskAssignedStatus.DISTRIBUTED.getCode() : PickupDispatchTaskAssignedStatus.TO_BE_MANUAL_DISTRIBUTED.getCode());
                    pickupDispatchTaskDTO.setCreateTime(LocalDateTime.now());
                    pickupDispatchTaskDTO.setOrgId(endOrgId);
                    // 网点可能没有在岗快递员：此时转人工分配，不能对空串做 Long.valueOf（会 500 打断交付）
                    if (StringUtils.isNotBlank(courierId)) {
                        pickupDispatchTaskDTO.setCourierId(Long.valueOf(courierId));
                    }
                    pickupDispatchTaskDTO.setEstimatedStartTime(LocalDateTime.now());
                    pickupDispatchTaskDTO.setEstimatedEndTime(LocalDateTime.now().plusHours(1));
                    TaskPickupDispatchDTO savedDispatchTask = pickupDispatchTaskFeign.save(pickupDispatchTaskDTO);
                    if (savedDispatchTask == null) {
                        log.error("交付失败：派件任务保存未生效 orderId={}", orderId);
                        throw new XfException("派件任务保存失败", 500);
                    }
                    log.info("保存快递员派件任务信息：{}", pickupDispatchTaskDTO);
                }
            } else {
                transportOrderDTO.setStatus(TransportOrderStatus.ARRIVED.getCode());
                // 中转网点到达：货物入库等待下一段派单。
                // 原先写 IN_TRANSIT(6)，订单既不在「网点入库」也不会再上调度看板，直接卡死在中转场
                orderDTOUpdate.setStatus(OrderStatus.OUTLETS_WAREHOUSE.getCode());
            }
            TransportOrderDTO transportOrderUpdateResult = transportOrderFeign.updateById(transportOrderId, transportOrderDTO);
            if (transportOrderUpdateResult == null) {
                rollbackDelivered(transportOrderFeign, transportOrderMap, writtenTransportOrderIds,
                        orderFeign, orderMap, writtenOrderIds);
                log.error("交付失败：运单状态更新未生效 transportOrderId={}", transportOrderId);
                throw new XfException("运单状态更新失败", 500);
            }
            writtenTransportOrderIds.add(transportOrderId);
            log.info("修改运单状态: {} {}", transportOrderId, transportOrderDTO);
            OrderDTO orderUpdateResult = orderFeign.updateById(orderId, orderDTOUpdate);
            // OMS 失败时返回的是 Result 错误体，Feign 会解析成 id 为空的 DTO：
            // 只判 null 会让交付「成功」但订单状态没推进（曾导致订单卡在网点入库）
            if (orderUpdateResult == null || orderUpdateResult.getId() == null) {
                rollbackDelivered(transportOrderFeign, transportOrderMap, writtenTransportOrderIds,
                        orderFeign, orderMap, writtenOrderIds);
                log.error("交付失败：订单状态更新未生效 orderId={}, targetStatus={}", orderId, orderDTOUpdate.getStatus());
                throw new XfException("订单状态更新失败：状态流转不合法或订单不存在", 500);
            }
            writtenOrderIds.add(orderId);
            log.info("修改订单状态和当前机构: {} {}", orderId, orderDTOUpdate);
        }

        return Result.ok();
    }

    /**
     * 批量写订单失败后的回退：把本次已成功的订单按原状态/原当前机构写回。
     * <p>best-effort：回退本身失败只留 error 日志供人工核对，不掩盖原始失败原因
     * （与 RoutePlanAssignService 撤回复用同一口径）。</p>
     */
    private void rollbackOrders(OrderFeign orderFeign, Map<String, OrderDTO> originMap, Set<String> writtenOrderIds) {
        if (writtenOrderIds == null || writtenOrderIds.isEmpty()) {
            return;
        }
        for (String orderId : writtenOrderIds) {
            OrderDTO origin = originMap.get(orderId);
            if (origin == null) {
                continue;
            }
            try {
                OrderDTO back = new OrderDTO();
                back.setStatus(origin.getStatus());
                back.setCurrentAgencyId(origin.getCurrentAgencyId());
                OrderDTO result = orderFeign.updateById(orderId, back);
                if (result == null || result.getId() == null) {
                    log.error("[回退] 订单状态回退未生效，需人工核对: orderId={}, originStatus={}", orderId, origin.getStatus());
                } else {
                    log.info("[回退] 订单状态已还原: orderId={}, status={}", orderId, origin.getStatus());
                }
            } catch (RuntimeException e) {
                log.error("[回退] 订单状态回退异常，需人工核对: orderId={}", orderId, e);
            }
        }
    }

    /**
     * 批量写运单失败后的回退：把本次已成功的运单按原状态写回（best-effort，同上）。
     */
    private void rollbackTransportOrders(TransportOrderFeign transportOrderFeign,
                                         Map<Long, TransportOrderDTO> originMap,
                                         Set<Long> writtenTransportOrderIds) {
        if (writtenTransportOrderIds == null || writtenTransportOrderIds.isEmpty()) {
            return;
        }
        for (Long transportOrderId : writtenTransportOrderIds) {
            TransportOrderDTO origin = originMap.get(transportOrderId);
            if (origin == null) {
                continue;
            }
            try {
                TransportOrderDTO back = new TransportOrderDTO();
                back.setStatus(origin.getStatus());
                TransportOrderDTO result = transportOrderFeign.updateById(transportOrderId, back);
                if (result == null || result.getId() == null) {
                    log.error("[回退] 运单状态回退未生效，需人工核对: transportOrderId={}, originStatus={}",
                            transportOrderId, origin.getStatus());
                } else {
                    log.info("[回退] 运单状态已还原: transportOrderId={}, status={}", transportOrderId, origin.getStatus());
                }
            } catch (RuntimeException e) {
                log.error("[回退] 运单状态回退异常，需人工核对: transportOrderId={}", transportOrderId, e);
            }
        }
    }

    /** 交付回退入口：先回退运单，再回退订单；两批互不影响，各自 best-effort */
    private void rollbackDelivered(TransportOrderFeign transportOrderFeign,
                                   Map<Long, TransportOrderDTO> transportOrderMap,
                                   Set<Long> writtenTransportOrderIds,
                                   OrderFeign orderFeign,
                                   Map<String, OrderDTO> orderMap,
                                   Set<String> writtenOrderIds) {
        rollbackTransportOrders(transportOrderFeign, transportOrderMap, writtenTransportOrderIds);
        rollbackOrders(orderFeign, orderMap, writtenOrderIds);
    }

    private String getCourierId(OrderDTO orderDTO) {
        // 修复：派件应按【收件区县】查快递员范围，原误用发件区县（深圳）导致查不到广州快递员
        String receiverCountyId = orderDTO.getReceiverCountyId();
        List<CourierScopeDto> courierScopeDtoList = courierScopeFeign.findAllCourierScope(receiverCountyId, null);
        if(courierScopeDtoList==null || courierScopeDtoList.size()==0){
            return "";
        }
        String location = geoClient.geocode(orderDTO.getReceiverAddress());
        Result res = calcuateCourier(location, courierScopeDtoList);
        if (!res.get("code").toString().equals("0")) {
            // 百度地图不可用导致点选失败：确定性取收件区县配置的第一个快递员，
            // 不依赖外网、结果可重复，保证末端派件一定有人可派（广州天河对应 9202）
            String fallbackUserId = courierScopeDtoList.get(0).getUserId();
            log.info("百度点选失败，按收件区县[{}]确定性匹配快递员[{}]", receiverCountyId, fallbackUserId);
            return fallbackUserId;
        }
        return res.get("userId").toString();
    }

    private Result calcuateCourier(String location, List<CourierScopeDto> courierScopeDtoList) {
        try{
            Map courierMap = Maps.newHashMap();
            for (CourierScopeDto courierScopeDto : courierScopeDtoList) {
                List<List<Map>> mutiPoints = courierScopeDto.getMutiPoints();
                for (List<Map> list : mutiPoints) {
                    for (Map map :list) {
                        String point = getPoint(map);
                        Double distance = geoClient.drivingDistance(location, point);
                        courierMap.put(courierScopeDto.getUserId(),distance);
                    }
                }
            }
            //获取map中最小距离的网点
            List<Map.Entry<String, Double>> list = new ArrayList(courierMap.entrySet());
            list.sort(Comparator.comparingDouble(Map.Entry::getValue));
            String userId = list.get(0).getKey();
            return Result.ok().put("userId",userId);
        }catch (Exception e){
            log.error("操作失败", e);
            return Result.error(5000,"获取最短距离快递员失败");
        }
    }
    private String getPoint(Map pointMap) {
        String lng = pointMap.getOrDefault("lng", "").toString();
        String lat = pointMap.getOrDefault("lat", "").toString();
        return lng + "," + lat;
    }



    /**
     * 在途异常上报（D-57 · 定案 T-4 · 2026-10-08 新增）
     *
     * <p>司机在运输途中上报车辆故障/货物损失/延误，<b>落库复用 itxinfei-logistics-netty 的
     * {@code iot_alarm_record}</b>——与 GPS 自动告警同表，按 alarmType 区分来源。</p>
     *
     * <p><b>入参遵循 D-46「类型 + 照片 + 备注」三要素</b>，由 itxinfei-logistics-netty 侧统一校验；
     * 无照片凭证的异常不予受理。</p>
     *
     * <p><b>上报人ID 由服务端从 token 取</b>（{@link RequestContext#getUserId()}），
     * 不接受前端传他人 ID——否则可冒名上报。</p>
     *
     * @param dto 在途异常上报入参
     * @return 落库后的告警记录（含 id 供前端追单）
     */
    @Operation(summary = "在途异常上报（车辆故障/货物损失/延误）")
    @ResponseBody
    @PostMapping("exception/report")
    public Result reportException(@RequestBody DriverExceptionReportDTO dto) {
        String driverId = RequestContext.getUserId();
        if (dto == null) {
            return Result.error(400, "上报内容不能为空");
        }
        // 服务端覆盖上报人：绝不相信前端传入的 reporterId（防冒名上报）
        dto.setReporterId(driverId);
        // 归属校验（唯一入口，C4 Step 2.4）：transportTaskId 必须落在本人作业单覆盖的运输任务上，
        // 否则可用他人 taskId 对他人任务写异常记录。taskId 为空时按「无归属资源」放行。
        driverTaskAccess.checkTaskOwned(dto.getTransportTaskId());
        // 上报人姓名从 BFF 自身 token-session 取（网关不注入 name 头，避免 HTTP 头 ISO-8859-1 乱码），
        // 经 body 透传给 netty（netty 侧无登录态，取该值落库）
        dto.setReporterName(currentUserName());
        dto.setCourier(false);
        Result result = driverExceptionReportFeign.report(dto, alarmInternalToken);
        log.info("司机在途异常上报: driverId={}, type={}, task={}", driverId, dto.getExceptionType(), dto.getTransportTaskId());
        return result;
    }

    /**
     * 取当前登录用户姓名（sa-token 会话键 "name"，由 AuthLoginService 写入）。
     * <p>取不到时返回 null：姓名是展示字段，缺失不阻断上报，绝不能因它导致业务失败。</p>
     */
    private String currentUserName() {
        try {
            Object name = StpUtil.getTokenSession().get("name");
            return name == null ? null : String.valueOf(name);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * FEAT-028 司机交付凭证登记回单（fail-open）。
     *
     * <p>口径：送达提交的签收照片即「司机交付凭证」（source=2），按运输任务写入回单，
     * 结算链据此判定回单齐备；没有照片或登记失败仅告警，不影响交付结果。</p>
     */
    private void registerDeliverReceipt(Long taskTransportId, String fileUrl) {
        if (taskTransportId == null || StringUtils.isBlank(fileUrl)) {
            return;
        }
        try {
            ReceiptUploadDTO dto = new ReceiptUploadDTO();
            dto.setTaskTransportId(taskTransportId);
            // 来源常量见 work 侧 WorkReceipt：2=司机交付凭证
            dto.setSource(2);
            dto.setFileUrl(StringUtils.trim(fileUrl));
            dto.setRemark("司机交付凭证");
            Result result = receiptFeign.upload(dto);
            if (result == null || !Integer.valueOf(0).equals(result.get("code"))) {
                log.warn("[回单登记] 司机交付凭证登记失败 taskId={}, msg={}",
                        taskTransportId, result == null ? "work 无响应" : result.get("msg"));
            }
        } catch (Exception e) {
            log.warn("[回单登记] 司机交付凭证登记异常 taskId={}, err={}", taskTransportId, e.getMessage());
        }
    }
}

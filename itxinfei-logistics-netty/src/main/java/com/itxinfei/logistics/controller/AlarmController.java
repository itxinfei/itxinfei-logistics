package com.itxinfei.logistics.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.controller.support.IdConverter;
import com.itxinfei.logistics.DTO.AlarmHandleDTO;
import com.itxinfei.logistics.DTO.ExceptionReportDTO;
import com.itxinfei.logistics.client.TruckBaseClient;
import com.itxinfei.logistics.entity.AlarmRecord;
import com.itxinfei.logistics.enums.AlarmTypeEnum;
import com.itxinfei.logistics.enums.ExceptionType;
import com.itxinfei.logistics.service.GpsAlertService;
import com.itxinfei.logistics.service.IAlarmRecordService;
import com.itxinfei.logistics.common.utils.PageQuery;
import com.itxinfei.logistics.utils.TextTruncator;
import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.stp.StpUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * GPS告警查询与处置接口
 *
 * <p>基于落库的 {@link AlarmRecord}（iot_alarm_record 表）提供：
 * 按运输任务/告警类型/处理状态过滤的分页查询、标记已处理，以及一线人员异常上报。</p>
 */
@Slf4j
@RestController
@RequestMapping("/alarm")
@Tag(name = "GPS告警查询与处置")
public class AlarmController {

    /**
     * 告警内容列长度（iot_alarm_record.alarm_content 为 VARCHAR(255)）
     */
    private static final int ALARM_CONTENT_MAX_LENGTH = 255;

    /**
     * 处置说明列长度（iot_alarm_record.handle_remark 为 VARCHAR(500)）
     */
    private static final int HANDLE_REMARK_MAX_LENGTH = 500;

    /**
     * token-session 中处理人名称的键，由 itxinfei-logistics-auth 登录时写入（AuthLoginService）
     */
    private static final String SESSION_HANDLER_NAME = "name";

    @Autowired
    private IAlarmRecordService alarmRecordService;

    @Autowired
    private TruckBaseClient truckBaseClient;

    /**
     * 异常上报内部令牌（R-netty-019）：留空表示未启用校验；非空时带 userid 头的请求必须持相同令牌。
     */
    @Value("${itxinfei.logistics.alarm.internal-token:}")
    private String alarmInternalToken;

    /** 车牌展示缓存 TTL：60s 内同车不重复远程查（R-netty-006） */
    private static final long PLATE_CACHE_TTL_MS = 60_000L;

    /** 车牌缓存容量上限，超限整体清空（防伪造/异常 ID 撑爆内存） */
    private static final int PLATE_CACHE_MAX = 5000;

    private final Map<Long, PlateEntry> plateCache = new ConcurrentHashMap<>();

    /**
     * 带缓存的车牌查询（display-only，fail-open）：命中直接用，未命中才走 base；
     * 查不到（null）也缓存，避免不存在的 ID 反复穿透。
     */
    private String resolvePlateCached(Long truckId) {
        long now = System.currentTimeMillis();
        PlateEntry entry = plateCache.get(truckId);
        if (entry != null && now - entry.at < PLATE_CACHE_TTL_MS) {
            return entry.plate;
        }
        if (plateCache.size() >= PLATE_CACHE_MAX) {
            plateCache.clear();
        }
        String plate = truckBaseClient.truckPlate(String.valueOf(truckId));
        plateCache.put(truckId, new PlateEntry(plate, now));
        return plate;
    }

    /** 车牌缓存项（plate 可为 null，表示已查证不存在） */
    private record PlateEntry(String plate, long at) {
    }

    /**
     * GPS/系统告警统一入口（《79》卡 H-2：ETA 偏离告警走同一落库与去重口径）
     */
    @Autowired
    private GpsAlertService gpsAlertService;

    /**
     * 分页查询：按运输任务ID/告警类型/处理状态筛选
     *
     * @param transportTaskId 运输任务ID（可选）
     * @param alarmType       告警类型语义码（可选），见 {@link AlarmTypeEnum}
     * @param status          处理状态（可选）：0未处理 1已处理
     * @param page            页码，默认1
     * @param pageSize        每页条数，默认10，最大200
     * @return 分页结果
     */
    @Operation(summary = "告警分页查询")
    @SaCheckPermission("alarm:list")
    @GetMapping
    public Result page(@RequestParam(value = "transportTaskId", required = false) String transportTaskId,
                       @RequestParam(value = "alarmType", required = false) String alarmType,
                       @RequestParam(value = "status", required = false) Integer status,
                       @RequestParam(value = "page", defaultValue = "1") Integer page,
                       @RequestParam(value = "pageSize", defaultValue = "10") Integer pageSize) {
        // 分页参数防御性校验：非法或越界时返回 400，避免 500
        if (page == null || pageSize == null || page < 1 || pageSize < 1 || pageSize > 200) {
            log.warn("[告警查询] 分页参数越界: page={}, pageSize={}", page, pageSize);
            return Result.error(400, "分页参数越界：page>=1，1<=pageSize<=200");
        }

        Long transportTaskIdValue = IdConverter.toLong(transportTaskId);
        Integer alarmTypeValue = null;
        if (StringUtils.isNotBlank(alarmType)) {
            alarmTypeValue = AlarmTypeEnum.codeOfKey(alarmType);
            if (alarmTypeValue == null) {
                return Result.error(400, "alarmType 不合法，可选语义码见 AlarmTypeEnum");
            }
        }

        LambdaQueryWrapper<AlarmRecord> wrapper = new LambdaQueryWrapper<>();
        if (transportTaskIdValue != null) {
            wrapper.eq(AlarmRecord::getTransportTaskId, transportTaskIdValue);
        }
        if (alarmTypeValue != null) {
            wrapper.eq(AlarmRecord::getAlarmType, alarmTypeValue);
        }
        if (status != null) {
            wrapper.eq(AlarmRecord::getStatus, status);
        }
        wrapper.orderByDesc(AlarmRecord::getAlarmTime);

        IPage<AlarmRecord> result = alarmRecordService.page(new Page<>(PageQuery.normalizePage(page, pageSize), PageQuery.normalizeSize(page, pageSize)), wrapper);
        // 展示富化（display-only，fail-open）：按 truckId 查车牌，带 60s 本地缓存，
        // 避免分页（pageSize 上限 200）逐行串行调 base 的 N+1 远程调用（R-netty-006）；
        // itxinfei-logistics-base 不可用/查不到时保持 null，前端回落显示 truckId，不阻断主流程
        for (AlarmRecord record : result.getRecords()) {
            if (record.getTruckId() != null) {
                record.setTruckPlate(resolvePlateCached(record.getTruckId()));
            }
        }
        Map<String, Object> data = new HashMap<>();
        data.put("items", result.getRecords());
        data.put("total", result.getTotal());
        data.put("pages", result.getPages());
        data.put("page", page);
        data.put("pageSize", pageSize);
        return Result.ok().put("data", data);
    }

    /**
     * 标记告警已处理，并写入处置留痕（R6-3：处理人/时间/说明，保留 ≥6 月）
     *
     * <p>处理人取自登录态（Sa-Token loginId = sys_user.id，name 由 itxinfei-logistics-auth 登录时写入 token-session），
     * 不接受前端传入，避免冒充他人处置。</p>
     *
     * @param id    告警记录ID
     * @param param 处置入参（可选），仅 remark
     * @return 更新后的告警记录
     */
    @Operation(summary = "标记告警已处理")
    @SaCheckPermission("alarm:handle")
    @PutMapping("/{id}/handle")
    public Result handle(@PathVariable("id") String id,
                         @RequestBody(required = false) AlarmHandleDTO param) {
        Long idValue = IdConverter.toLong(id);
        if (idValue == null) {
            return Result.error(400, "id不能为空且必须为数字");
        }
        AlarmRecord record = alarmRecordService.getById(idValue);
        if (record == null) {
            return Result.error(404, "告警记录不存在");
        }
        // 已是已处理状态则幂等返回成功，不覆盖首次处置留痕
        if (record.getStatus() != null && record.getStatus() == 1) {
            return Result.ok().put("data", record);
        }
        record.setStatus(1);
        record.setHandlerId(StpUtil.getLoginIdAsLong());
        Object handlerName = StpUtil.getTokenSession().get(SESSION_HANDLER_NAME);
        record.setHandlerName(handlerName == null ? null : String.valueOf(handlerName));
        record.setHandleTime(LocalDateTime.now());
        record.setHandleRemark(param == null ? null
                : TextTruncator.truncate(param.getRemark(), HANDLE_REMARK_MAX_LENGTH));
        boolean updated = alarmRecordService.updateById(record);
        if (!updated) {
            return Result.error("标记已处理失败");
        }
        return Result.ok().put("data", record);
    }

    /**
     * 一线人员异常上报（移动三端 · D-41 快递员异常上报 / D-57 司机在途异常上报）
     *
     * <p>入参遵循定案 D-46「类型 + 照片 + 备注」三要素，照片为合规凭证，无凭证不予受理。
     * 与 GPS 自动检测告警同表共存，按 alarm_type 数字码区分。</p>
     *
     * @param dto 上报入参
     * @return 落库后的告警记录（含id 供前端追单）
     */
    @Operation(summary = "异常上报（快递员/司机）")
    @PostMapping("/report")
    public Result report(@RequestBody ExceptionReportDTO dto, HttpServletRequest request) {
        // 0. 内部令牌校验（R-netty-019，2026-12-25 拍板）：
        //    本端点免登录校验，采信网关注入的 userid 头；若端口可被直连，任何人都能自带 userid 冒名上报。
        //    配置了令牌后，凡带 userid 头的请求必须同时带 X-Internal-Token，且值匹配才受理。
        //    管理端/终端直连（无 userid 头、走 Sa-Token 登录态）不受影响。
        String userIdHeader = request.getHeader("userid");
        if (StringUtils.isNotBlank(alarmInternalToken) && StringUtils.isNotBlank(userIdHeader)
                && !alarmInternalToken.equals(request.getHeader("X-Internal-Token"))) {
            log.warn("[异常上报] 内部令牌缺失或不匹配，拒绝: reporter={}", userIdHeader);
            return Result.error(403, "内部令牌校验失败");
        }
        // 1. 入参基础校验（三要素：D-46）
        if (dto == null) {
            return Result.error(400, "上报内容不能为空");
        }
        if (StringUtils.isBlank(dto.getExceptionType())) {
            return Result.error(400, "异常类型不能为空");
        }
        ExceptionType exceptionType = ExceptionType.of(dto.getExceptionType());
        if (exceptionType == null) {
            return Result.error(400, "异常类型不合法，可选值：" + Arrays.toString(ExceptionType.values()));
        }
        if (dto.getAttachmentIds() == null || dto.getAttachmentIds().isEmpty()) {
            // 照片是合规凭证，无凭证不予受理（D-46）
            return Result.error(400, "必须上传照片凭证（attachmentIds 不能为空）");
        }
        if (StringUtils.isBlank(dto.getRemark())) {
            return Result.error(400, "备注不能为空");
        }
        // 角色与类型一致性校验：快递员侧只能报配送类，误报会被拦下
        if (dto.isCourier() && !ExceptionType.isCourierScoped(dto.getExceptionType())) {
            return Result.error(400, "该异常类型不属于配送环节可上报范围");
        }

        // 2. 组装并落库（复用既有幂等写入）
        LocalDateTime now = LocalDateTime.now();
        AlarmRecord record = new AlarmRecord();
        // 人工 7 种均已在 AlarmTypeEnum（10-16），code 必非 null
        record.setAlarmType(AlarmTypeEnum.codeOfKey(exceptionType.name()));
        record.setTransportTaskId(IdConverter.toLong(dto.getTransportTaskId()));
        // 上报人记入 driverId（快递员/司机均属“人”，与 GPS 侧车辆区分）。
        // 取值优先级（2026-12-12 修复 BFF 转发 401：本端点排除登录校验后无 Sa-Token 登录态）：
        //   ① 网关注入/服务间透传的 userid 头——内部调用可信来源（外部流量过不了 Same-Token 闸门）；
        //   ② Sa-Token 登录态——管理端/终端直连场景。
        // 不采信前端传入的 reporterId，否则前端可冒他人名义上报。
        Long reporterIdValue = resolveReporterId(request);
        if (reporterIdValue == null) {
            return Result.error(400, "上报人ID不能为空");
        }
        record.setDriverId(reporterIdValue);
        // 上报人姓名：有登录态时取 token-session（与 handle()/handlerName 同款口径）；
        // 内部调用（BFF 转发）无登录态，取 BFF 从自身登录态填入并透传的 reporterName。
        String reporterName = resolveReporterName(dto, request);
        record.setReporterName(reporterName);
        record.setLongitude(toBigDecimal(dto.getLongitude()));
        record.setLatitude(toBigDecimal(dto.getLatitude()));
        record.setAlarmContent(TextTruncator.truncate(dto.getRemark() + " | 凭证：" + dto.getAttachmentIds(), ALARM_CONTENT_MAX_LENGTH));
        record.setAlarmTime(now);
        record.setStatus(0);
        record.setCreateTime(now);
        boolean inserted = alarmRecordService.saveIfNotDuplicate(record);
        if (!inserted) {
            // 命中幂等：同一任务 + 同类型已有未处理记录，视为重复上报
            log.info("[异常上报] 命中幂等跳过: reporter={}, type={}", dto.getReporterId(), exceptionType);
            return Result.ok().put("data", record).put("duplicated", true);
        }
        log.info("[异常上报] 已受理: reporter={}, type={}, task={}", dto.getReporterId(), exceptionType, dto.getTransportTaskId());
        return Result.ok().put("data", record);
    }

    /**
     * 解析上报人ID：优先取网关注入/服务间透传的 {@code userid} 头，其次取 Sa-Token 登录态。
     *
     * <p>本端点（/alarm/report）已排除登录校验（BFF 经 Feign 转发时不携带登录 token），
     * 若只认登录态，BFF 链路将恒为「未登录」而 401。{@code userid} 头由网关 JWT 校验后写入、
     * 经 BFF 的 RequestHeaderInterceptor 透传，外部流量无法伪造（过不了 Same-Token 闸门）。</p>
     */
    private Long resolveReporterId(HttpServletRequest request) {
        String userIdHeader = request.getHeader("userid");
        if (StringUtils.isNotBlank(userIdHeader)) {
            try {
                return Long.valueOf(userIdHeader.trim());
            } catch (NumberFormatException e) {
                log.warn("[异常上报] userid 头非法，回退登录态: {}", userIdHeader);
            }
        }
        try {
            return StpUtil.getLoginIdAsLong();
        } catch (Exception e) {
            // 无登录态（内部 Feign 调用且未透传 userid）时按空处理，由调用方给出友好报错
            return null;
        }
    }

    /**
     * 解析上报人姓名：有登录态取 token-session（口径与 handle() 一致）；
     * 无登录态（BFF 转发）取 BFF 从自身登录态填入并透传的 {@code reporterName}。
     */
    private String resolveReporterName(ExceptionReportDTO dto, HttpServletRequest request) {
        try {
            Object sessionName = StpUtil.getTokenSession().get(SESSION_HANDLER_NAME);
            if (sessionName != null) {
                return String.valueOf(sessionName);
            }
        } catch (Exception e) {
            // 无登录态时忽略，走 BFF 透传值
        }
        return dto.getReporterName();
    }

    /**
     * 预计时效偏离告警（《79》卡 H-2 / DSP-05 ETA）
     *
     * <p>触发方：itxinfei-logistics-dispatch 的 XXL 任务 {@code etaDeviationScanTask}。
     * 为什么由 dispatch 扫、netty 落：任务表在 work、任务计划到达时间只有运营侧知道该迟多久算异常；
     * 而 iot_alarm_record 属轨迹域（本服务唯一写方）。dispatch 扫出来后经本端点落库，
     * 保证"一个域只写自己的表"。</p>
     *
     * <p>与 {@code /alarm/report} 的区别：那是人工上报（要照片凭证、记上报人），
     * 本端点是系统检测结果（无凭证、无上报人），走 {@link com.itxinfei.logistics.service.GpsAlertService}，
     * 告警类型固定 ETA_DEVIATION，并复用"同任务同类型未处理即去重"的幂等。</p>
     */
    @Operation(summary = "预计时效偏离告警（内部，供调度扫描调用）")
    @PostMapping("/internal/eta-deviation")
    public Result etaDeviation(@RequestParam("transportTaskId") Long transportTaskId,
                               @RequestParam(value = "truckId", required = false) Long truckId,
                               @RequestParam("delayMinutes") Long delayMinutes,
                               @RequestParam(value = "planArrivalTime", required = false) String planArrivalTime) {
        if (transportTaskId == null) {
            return Result.error(400, "运输任务ID不能为空");
        }
        if (delayMinutes == null || delayMinutes <= 0) {
            return Result.error(400, "超时分钟数必须为正数");
        }
        String message = String.format("预计时效偏离提醒: 运输任务=%d 计划到达=%s 已超时%d分钟仍未到达",
                transportTaskId,
                StringUtils.isBlank(planArrivalTime) ? "-" : planArrivalTime,
                delayMinutes);
        boolean inserted = gpsAlertService.alertEtaDeviation(transportTaskId, truckId, message);
        return Result.ok().put("data", inserted);
    }

    /**
     * Double → BigDecimal，null 安全
     */
    private BigDecimal toBigDecimal(Double value) {
        return value == null ? null : BigDecimal.valueOf(value);
    }
}

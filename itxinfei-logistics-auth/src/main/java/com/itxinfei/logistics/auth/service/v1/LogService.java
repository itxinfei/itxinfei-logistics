package com.itxinfei.logistics.auth.service.v1;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.itxinfei.logistics.auth.common.v1.LogQuery;
import com.itxinfei.logistics.auth.common.v1.LogVO;
import com.itxinfei.logistics.auth.common.v1.PageResult;
import com.itxinfei.logistics.auth.common.v1.VisitOverviewDetail;
import com.itxinfei.logistics.auth.common.v1.VisitTrendDetail;
import com.itxinfei.logistics.common.operationlog.SysOperationLog;
import com.itxinfei.logistics.auth.mapper.SysOperationLogMapper;
import com.itxinfei.logistics.common.utils.SensitiveMasker;
import com.itxinfei.logistics.common.utils.PageQuery;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 操作日志（youlai 契约 /api/v1/logs）：分页查询 + 访问统计。
 */
@Service
@RequiredArgsConstructor
public class LogService {

    private final SysOperationLogMapper logMapper;

    /** 单次导出行数上限：防全表导出拖垮内存（dev 单表量小，上线后由调度任务归档控制总量） */
    public static final int EXPORT_MAX_ROWS = 50_000;

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    /**
     * 落一条日志（登录埋点 / 写请求拦截器共用）。createTime 显式赋值——
     * 实体未标注 @TableField(fill)，不经过 AuditMetaObjectHandler；tenant_id 由租户插件填充。
     */
    public void record(SysOperationLog row) {
        if (row.getCreateTime() == null) {
            row.setCreateTime(LocalDateTime.now());
        }
        if (!StringUtils.hasText(row.getLogType())) {
            row.setLogType(SysOperationLog.TYPE_OPER);
        }
        // 落库前统一脱敏（《69》E2：日志禁止明文密码/验证码/token/手机号/身份证）
        row.setContent(SensitiveMasker.mask(row.getContent()));
        row.setRequestUri(SensitiveMasker.mask(row.getRequestUri()));
        row.setErrorMsg(SensitiveMasker.mask(row.getErrorMsg()));
        logMapper.insert(row);
    }

    public PageResult<LogVO> page(long pageNum, long pageSize, LogQuery query) {
        LogQuery q = query == null ? LogQuery.empty() : query;
        IPage<SysOperationLog> res = logMapper.selectPage(new Page<>(PageQuery.normalizePage(pageNum, pageSize), PageQuery.normalizeSize(pageNum, pageSize)),
                buildWrapper(q).orderByDesc(SysOperationLog::getId));
        List<LogVO> list = res.getRecords().stream().map(this::toVO).toList();
        return new PageResult<>(list, res.getTotal());
    }

    /** 导出：与分页同筛选条件，封顶 {@link #EXPORT_MAX_ROWS}，按 id 倒序 */
    public List<SysOperationLog> listForExport(LogQuery query) {
        LogQuery q = query == null ? LogQuery.empty() : query;
        return logMapper.selectList(buildWrapper(q)
                .orderByDesc(SysOperationLog::getId)
                .last("LIMIT " + EXPORT_MAX_ROWS));
    }

    /**
     * 统一筛选：关键字（IP/操作人）、时间区间、日志类型、模块、动作类型、对象类型、业务对象ID。
     * objectType/objectId 为 FEAT-023 新增维度，用于定位「哪个资源被谁动过」。
     */
    private com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<SysOperationLog> buildWrapper(LogQuery q) {
        return Wrappers.<SysOperationLog>lambdaQuery()
                .and(StringUtils.hasText(q.keywords()), w -> w
                        .like(SysOperationLog::getIp, q.keywords())
                        .or().like(SysOperationLog::getOperatorName, q.keywords()))
                .ge(StringUtils.hasText(q.startTime()), SysOperationLog::getCreateTime, parse(q.startTime()))
                .le(StringUtils.hasText(q.endTime()), SysOperationLog::getCreateTime, parse(q.endTime()))
                .eq(StringUtils.hasText(q.logType()), SysOperationLog::getLogType, q.logType())
                .eq(StringUtils.hasText(q.module()), SysOperationLog::getModule, q.module())
                .eq(StringUtils.hasText(q.actionType()), SysOperationLog::getActionType, q.actionType())
                .eq(StringUtils.hasText(q.objectType()), SysOperationLog::getObjectType, q.objectType())
                .eq(StringUtils.hasText(q.objectId()), SysOperationLog::getObjectId, q.objectId());
    }

    /** 访问趋势：按天 PV/UV，日期区间内缺失的天补 0 */
    public VisitTrendDetail trend(String startDate, String endDate) {
        LocalDate start = parseDay(startDate, LocalDate.now().minusDays(6));
        LocalDate end = parseDay(endDate, LocalDate.now());
        Map<String, long[]> stat = new HashMap<>();
        for (Map<String, Object> row : logMapper.groupByDay(
                start.atStartOfDay().format(FMT), end.atTime(23, 59, 59).format(FMT))) {
            Object day = row.get("day");
            if (day == null) {
                continue;
            }
            String key = day instanceof java.sql.Date sqlDate
                    ? sqlDate.toLocalDate().format(DAY)
                    : String.valueOf(day);
            stat.put(key, new long[]{
                    toLong(row.get("pv")),
                    toLong(row.get("uv"))
            });
        }
        List<String> dates = new ArrayList<>();
        List<Long> pv = new ArrayList<>();
        List<Long> uv = new ArrayList<>();
        for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) {
            String key = d.format(DAY);
            long[] v = stat.getOrDefault(key, new long[]{0L, 0L});
            dates.add(key);
            pv.add(v[0]);
            uv.add(v[1]);
        }
        VisitTrendDetail t = new VisitTrendDetail();
        t.setDates(dates);
        t.setPvList(pv);
        t.setUvList(uv);
        return t;
    }

    /** 访问概览：今日/累计 PV/UV 及较昨日增长率 */
    public VisitOverviewDetail overview() {
        String today = LocalDate.now().format(DAY);
        String yesterday = LocalDate.now().minusDays(1).format(DAY);
        long todayPv = nullToZero(logMapper.countByDay(today));
        long todayUv = nullToZero(logMapper.distinctOperatorByDay(today));
        long yPv = nullToZero(logMapper.countByDay(yesterday));
        long yUv = nullToZero(logMapper.distinctOperatorByDay(yesterday));

        VisitOverviewDetail o = new VisitOverviewDetail();
        o.setTodayPvCount(todayPv);
        o.setTodayUvCount(todayUv);
        o.setTotalPvCount(nullToZero(logMapper.totalCount()));
        o.setTotalUvCount(nullToZero(logMapper.totalDistinctOperator()));
        o.setPvGrowthRate(growth(todayPv, yPv));
        o.setUvGrowthRate(growth(todayUv, yUv));
        return o;
    }

    private double growth(long today, long yesterday) {
        if (yesterday <= 0) {
            return today <= 0 ? 0d : 100d;
        }
        return round2((today - yesterday) * 100d / yesterday);
    }

    private double round2(double v) {
        return Math.round(v * 100d) / 100d;
    }

    private long nullToZero(Long v) {
        return v == null ? 0L : v;
    }

    private long toLong(Object v) {
        return v == null ? 0L : Long.parseLong(String.valueOf(v));
    }

    private LocalDate parseDay(String s, LocalDate def) {
        if (!StringUtils.hasText(s)) {
            return def;
        }
        try {
            return LocalDate.parse(s.trim(), DAY);
        } catch (Exception e) {
            return def;
        }
    }

    private LocalDateTime parse(String s) {
        if (!StringUtils.hasText(s)) {
            return null;
        }
        String v = s.trim().replace('T', ' ');
        try {
            return LocalDateTime.parse(v.length() > 19 ? v.substring(0, 19) : v, FMT);
        } catch (Exception e) {
            return null;
        }
    }

    private LogVO toVO(SysOperationLog l) {
        LogVO v = new LogVO();
        v.setId(l.getId());
        v.setModule(l.getModule());
        v.setActionType(l.getActionType());
        v.setTitle(l.getTitle());
        v.setObjectType(l.getObjectType());
        v.setObjectId(l.getObjectId());
        // 读路径再兜底脱敏一次：历史行入库时未脱敏（mask 幂等，重复调用无副作用）
        v.setContent(SensitiveMasker.mask(l.getContent()));
        // 变更前后值可能含敏感字段，读路径与 content 同口径脱敏（FEAT-023）
        v.setBeforeValue(SensitiveMasker.mask(l.getBeforeValue()));
        v.setAfterValue(SensitiveMasker.mask(l.getAfterValue()));
        v.setOperatorId(l.getOperatorId());
        v.setOperatorName(l.getOperatorName());
        v.setRequestUri(SensitiveMasker.mask(l.getRequestUri()));
        v.setRequestMethod(l.getRequestMethod());
        v.setIp(l.getIp());
        v.setRegion(l.getRegion());
        v.setDevice(l.getDevice());
        v.setBrowser(l.getBrowser());
        v.setOs(l.getOs());
        v.setStatus(l.getStatus());
        v.setExecutionTime(l.getExecutionTime());
        v.setErrorMsg(SensitiveMasker.mask(l.getErrorMsg()));
        v.setCreateTime(l.getCreateTime() == null ? null : l.getCreateTime().format(FMT));
        return v;
    }
}
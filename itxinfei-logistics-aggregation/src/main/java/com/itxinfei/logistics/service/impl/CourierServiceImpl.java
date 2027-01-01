package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.itxinfei.logistics.DTO.AppCourierQueryDTO;
import com.itxinfei.logistics.DTO.TaskPickupDispatchDTO;
import com.itxinfei.logistics.common.config.dynamic.DynamicConfigService;
import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.utils.PageResponse;
import com.itxinfei.logistics.mapper.CourierMapper;
import com.itxinfei.logistics.service.CourierService;
import com.itxinfei.logistics.common.utils.PageQuery;
import com.itxinfei.logistics.support.PageResponses;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * 快递员取派件任务聚合查询实现：分页参数透传 mapper，结果包装为 PageResponse。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CourierServiceImpl implements CourierService {

    private final CourierMapper courierMapper;

    /** 抢单开关（pickup.grab.enabled）：关闭时抢单池返回空，前端入口随之不出现；缺省/异常按开启处理 */
    @Autowired(required = false)
    private DynamicConfigService dynamicConfigService;

    @Override
    public PageResponse<TaskPickupDispatchDTO> findByPage(AppCourierQueryDTO dto) {
        int reqPage = PageQuery.normalizePage(dto.getPage(), dto.getPageSize());
        int reqSize = PageQuery.normalizeSize(dto.getPage(), dto.getPageSize());

        // R-agg-004 越权防御：courierId 不信任调用方入参——不传时回退网关注入的操作人；
        // 两者都取不到（系统态/直连）则返回空页，避免「漏传 courierId 看全员任务」
        String courierId = isBlank(dto.getCourierId()) ? RequestContext.getUserId() : dto.getCourierId();
        if (isBlank(courierId)) {
            log.warn("[AppCourier] 无法确定快递员身份，拒绝返回任务列表");
            return PageResponse.<TaskPickupDispatchDTO>builder()
                    .counts(0L).pages(0L).page(reqPage).pagesize(reqSize).build();
        }
        dto.setCourierId(courierId);
        normalizeCoord(dto);

        IPage<TaskPickupDispatchDTO> iPage = courierMapper.findByPage(
                new Page<>(reqPage, reqSize), dto);
        // 回显统一用规范化后的 page/pagesize，避免与实际查询口径不一致（R-agg-002）
        return PageResponses.of(iPage, reqPage, reqSize);
    }

    @Override
    public PageResponse<TaskPickupDispatchDTO> grabPool(AppCourierQueryDTO dto) {
        int reqPage = PageQuery.normalizePage(dto.getPage(), dto.getPageSize());
        int reqSize = PageQuery.normalizeSize(dto.getPage(), dto.getPageSize());
        // 抢单池必须限定网点：orgId 缺失直接返回空页，避免退化成全网任务列表
        if (dto.getOrgId() == null) {
            log.warn("[AppCourier] 抢单池缺少 orgId，拒绝返回任务列表");
            return PageResponse.<TaskPickupDispatchDTO>builder()
                    .counts(0L).pages(0L).page(reqPage).pagesize(reqSize).build();
        }
        if (!grabEnabled()) {
            log.info("[AppCourier] 抢单开关已关闭（pickup.grab.enabled=false），抢单池返回空");
            return PageResponse.<TaskPickupDispatchDTO>builder()
                    .counts(0L).pages(0L).page(reqPage).pagesize(reqSize).build();
        }
        normalizeCoord(dto);
        IPage<TaskPickupDispatchDTO> iPage = courierMapper.findGrabPool(
                new Page<>(reqPage, reqSize), dto);
        log.info("[AppCourier] 抢单池查询: orgId={}, taskType={}, count={}",
                dto.getOrgId(), dto.getTaskType(), iPage.getTotal());
        return PageResponses.of(iPage, reqPage, reqSize);
    }

    /** 抢单开关：缺省 true；配置读取异常按开启处理（抢单动作在 work 侧还有一次同样校验） */
    private boolean grabEnabled() {
        if (dynamicConfigService == null) {
            return true;
        }
        try {
            String value = dynamicConfigService.get("pickup.grab.enabled", "true");
            if (isBlank(value)) {
                return true;
            }
            value = value.trim();
            return "true".equalsIgnoreCase(value) || "1".equals(value);
        } catch (Exception e) {
            log.warn("[AppCourier] 读取 pickup.grab.enabled 失败，按开启处理: {}", e.getMessage());
            return true;
        }
    }

    /** 坐标入参校验：非数字或越界一律清空（按无定位处理，不阻断列表） */
    private static void normalizeCoord(AppCourierQueryDTO dto) {
        if (!validCoord(dto.getLng(), 180.0) || !validCoord(dto.getLat(), 90.0)) {
            dto.setLng(null);
            dto.setLat(null);
        }
    }

    private static boolean validCoord(String value, double maxAbs) {
        if (isBlank(value)) {
            return false;
        }
        try {
            double v = Double.parseDouble(value.trim());
            return !Double.isNaN(v) && Math.abs(v) <= maxAbs;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}

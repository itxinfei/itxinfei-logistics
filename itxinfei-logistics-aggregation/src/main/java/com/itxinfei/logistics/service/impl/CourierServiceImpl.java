package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.itxinfei.logistics.DTO.AppCourierQueryDTO;
import com.itxinfei.logistics.DTO.TaskPickupDispatchDTO;
import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.utils.PageResponse;
import com.itxinfei.logistics.mapper.CourierMapper;
import com.itxinfei.logistics.service.CourierService;
import com.itxinfei.logistics.common.utils.PageQuery;
import com.itxinfei.logistics.support.PageResponses;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 快递员取派件任务聚合查询实现：分页参数透传 mapper，结果包装为 PageResponse。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CourierServiceImpl implements CourierService {

    private final CourierMapper courierMapper;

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

        IPage<TaskPickupDispatchDTO> iPage = courierMapper.findByPage(
                new Page<>(reqPage, reqSize), dto);
        // 回显统一用规范化后的 page/pagesize，避免与实际查询口径不一致（R-agg-002）
        return PageResponses.of(iPage, reqPage, reqSize);
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}

package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.itxinfei.logistics.DTO.AppCourierQueryDTO;
import com.itxinfei.logistics.DTO.TaskPickupDispatchDTO;
import com.itxinfei.logistics.common.utils.PageResponse;
import com.itxinfei.logistics.mapper.CourierMapper;
import com.itxinfei.logistics.service.CourierService;
import com.itxinfei.logistics.common.utils.PageQuery;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 快递员取派件任务聚合查询实现：分页参数透传 mapper，结果包装为 PageResponse。
 */
@Service
@RequiredArgsConstructor
public class CourierServiceImpl implements CourierService {

    private final CourierMapper courierMapper;

    @Override
    public PageResponse<TaskPickupDispatchDTO> findByPage(AppCourierQueryDTO dto) {
        Page<TaskPickupDispatchDTO> page = new Page<>(PageQuery.normalizePage(dto.getPage(), dto.getPageSize()), PageQuery.normalizeSize(dto.getPage(), dto.getPageSize()));
        IPage<TaskPickupDispatchDTO> iPage = courierMapper.findByPage(page, dto);
        return PageResponse.<TaskPickupDispatchDTO>builder()
                .counts(iPage.getTotal())
                .pages(iPage.getPages())
                .pagesize(dto.getPageSize())
                .page(dto.getPage())
                .items(iPage.getRecords())
                .build();
    }
}

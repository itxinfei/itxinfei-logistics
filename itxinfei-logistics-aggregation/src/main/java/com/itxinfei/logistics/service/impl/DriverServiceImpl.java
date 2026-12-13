package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.itxinfei.logistics.DTO.AppDriverQueryDTO;
import com.itxinfei.logistics.DTO.DriverJobDTO;
import com.itxinfei.logistics.common.utils.PageResponse;
import com.itxinfei.logistics.mapper.DriverMapper;
import com.itxinfei.logistics.service.DriverService;
import com.itxinfei.logistics.support.PageResponses;
import com.itxinfei.logistics.common.utils.PageQuery;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class DriverServiceImpl implements DriverService {

    @Autowired
    private DriverMapper driverMapper;

    @Override
    public PageResponse<DriverJobDTO> findByPage(AppDriverQueryDTO dto) {
        int page = PageResponses.page(dto.getPage());
        int pageSize = PageResponses.pageSize(dto.getPageSize());
        IPage<DriverJobDTO> iPage = new Page<>(PageQuery.normalizePage(page, pageSize), PageQuery.normalizeSize(page, pageSize));
        driverMapper.findByPage(iPage, dto);
        return PageResponses.of(iPage, page, pageSize);
    }
}

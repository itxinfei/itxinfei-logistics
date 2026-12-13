package com.itxinfei.logistics.service;

import com.itxinfei.logistics.DTO.AppDriverQueryDTO;
import com.itxinfei.logistics.DTO.DriverJobDTO;
import com.itxinfei.logistics.common.utils.PageResponse;

public interface DriverService {
    PageResponse<DriverJobDTO> findByPage(AppDriverQueryDTO dto);
}

/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：订单批量导入接口
 */
package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.DTO.OrderImportRequestDTO;
import com.itxinfei.logistics.DTO.OrderImportResultDTO;
import com.itxinfei.logistics.DTO.OrderImportSubmitResultDTO;
import com.itxinfei.logistics.service.orderimport.IOrderImportService;
import jakarta.validation.Valid;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 批量导入下单（FEAT-002 / ORD-01）。
 *
 * <p>由 BFF（web-manager）聚合后暴露给管理端：BFF 负责地址簿解析与会员校验，
 * 本控制器只做「字段校验 + 试算 + 落库」。两段式：先 preview 确认，再 submit 入库。</p>
 */
@Slf4j
@RestController
@RequestMapping("order/import")
public class OrderImportController {

    @Autowired
    private IOrderImportService orderImportService;

    /**
     * 预检：逐行字段校验 + 运费试算，不落库。
     */
    @PostMapping("preview")
    public List<OrderImportResultDTO> preview(@Valid @RequestBody OrderImportRequestDTO request) {
        return orderImportService.preview(request);
    }

    /**
     * 提交：落批次并逐行独立事务建单，允许部分成功。
     */
    @PostMapping("submit")
    public OrderImportSubmitResultDTO submit(@Valid @RequestBody OrderImportRequestDTO request) {
        return orderImportService.submit(request);
    }
}

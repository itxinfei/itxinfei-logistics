/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：管理端订单导入接口
 */
package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.stp.StpUtil;
import com.itxinfei.logistics.DTO.OrderImportRequestDTO;
import com.itxinfei.logistics.DTO.OrderImportResultDTO;
import com.itxinfei.logistics.DTO.OrderImportSubmitResultDTO;
import com.itxinfei.logistics.service.OrderImportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 管理端订单批量导入（FEAT-002 / ORD-01）。
 *
 * <p>只负责鉴权与登录态注入，业务聚合见 {@link OrderImportService}：
 * 地址簿解析 + 会员校验在本层完成，oms 只做字段校验/计费/落库。</p>
 *
 * <p>权限码 order:import（按钮挂在订单管理菜单下，授权 ADMIN / OPS_DISPATCHER / CUSTOMER_SERVICE）。</p>
 */
@Slf4j
@RestController
@Tag(name = "订单批量导入API")
@RequestMapping("order-manager/order/import")
public class ManagerOrderImportController {

    @Autowired
    private OrderImportService orderImportService;

    /**
     * 预检：逐行校验 + 试算，不落库；失败行给出行号 + 字段 + 原因。
     */
    @Operation(summary = "批量导入预检（地址簿解析+会员校验后透传 oms 校验试算，不落库）")
    @PostMapping("/preview")
    @SaCheckPermission("order:import")
    public List<OrderImportResultDTO> preview(@RequestBody OrderImportRequestDTO request) {
        applyOperator(request);
        return orderImportService.preview(request);
    }

    /**
     * 提交：落批次并逐行独立事务建单，允许部分成功。
     */
    @Operation(summary = "批量导入提交（落批次+逐行建单，允许部分成功）")
    @PostMapping("/submit")
    @SaCheckPermission("order:import")
    public OrderImportSubmitResultDTO submit(@RequestBody OrderImportRequestDTO request) {
        applyOperator(request);
        return orderImportService.submit(request);
    }

    private void applyOperator(OrderImportRequestDTO request) {
        request.setOperatorId(StpUtil.isLogin() ? StpUtil.getLoginIdAsLong() : null);
    }
}

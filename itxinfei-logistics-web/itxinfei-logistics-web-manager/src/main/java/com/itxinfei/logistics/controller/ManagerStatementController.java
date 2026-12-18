/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：管理端对账单接口（FEAT-014）
 */
package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.StatementFeign;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 管理端对账单（财务导出）—— FEAT-014，薄转发至 itxinfei-logistics-oms /statement。
 *
 * <p>与 {@link ManagerFreightBillController} 的分工：管理端「看账单/出账/核销」走 freight-bill；
 * 本控制器只补财务侧的<b>对账单导出口子</b>（列白名单 + 差异行原因标记 + 导出留痕）。
 * 客户视角列表/详情/在线确认在 web-customer，不经这里。</p>
 *
 * <p>权限沿用 {@code finance:freight-bill:detail}（对账单是账单的对外视图，不新造权限码，
 * 避免 sys_menu 种子与前端 v-hasPerm 二次收口）；禁用通配符。</p>
 */
@RestController
@RequestMapping("statement")
@RequiredArgsConstructor
@Tag(name = "对账单(导出)")
public class ManagerStatementController {

    private final StatementFeign statementFeign;

    @Operation(summary = "对账单导出（含差异行原因标记）")
    @GetMapping("/{id}/export")
    @SaCheckPermission("finance:freight-bill:detail")
    public Result export(@PathVariable("id") Long id) {
        return statementFeign.export(id);
    }
}

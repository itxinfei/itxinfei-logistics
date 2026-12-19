package com.itxinfei.logistics.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.itxinfei.logistics.DTO.MemberDTO;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.InvoiceFeign;
import com.itxinfei.logistics.feign.MemberFeign;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 管理端电子发票（开票）—— 薄转发至 itxinfei-logistics-oms，网关前缀 /api/manager/invoice。
 *
 * <p>P0-6c 的网关暴露层（内部服务 itxinfei-logistics-oms 网关无路由，须由此聚合）。不接真实税控。
 * 权限码 {@code finance:invoice:*}。</p>
 *
 * <p>客户名回填：oms Invoice 实体直出只有 customerId（member_info.id 或 GUEST），
 * oms 无会员数据访问能力，由本层经 MemberFeign 批量翻译 nickname 附 customerName；
 * 翻译失败降级展示 customerId，不阻断列表。</p>
 */
@Slf4j
@RestController
@RequestMapping("invoice")
@RequiredArgsConstructor
@Tag(name = "电子发票(开票)")
public class ManagerInvoiceController {

    private final InvoiceFeign invoiceFeign;
    private final MemberFeign memberFeign;

    /** oms IdConverter 不在本模块 classpath，本地等价实现：非数字（如 GUEST）返回 null */
    private static Long toLong(String id) {
        if (id == null || id.trim().isEmpty()) {
            return null;
        }
        try {
            return Long.parseLong(id.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    @Operation(summary = "申请开票（按账单）")
    @PostMapping("/apply")
    @SaCheckPermission("finance:invoice:apply")
    public Result apply(@RequestParam("billId") Long billId,
                        @RequestParam(value = "type", required = false) Integer type,
                        @RequestParam(value = "taxNo", required = false) String taxNo,
                        @RequestParam(value = "mailAddress", required = false) String mailAddress) {
        return invoiceFeign.apply(billId, type, taxNo, mailAddress);
    }

    @Operation(summary = "提交申请（1待申请→2已申请）")
    @PostMapping("/{id}/submit")
    @SaCheckPermission("finance:invoice:submit")
    public Result submit(@PathVariable("id") Long id) {
        return invoiceFeign.submit(id);
    }

    @Operation(summary = "开具（自编发票号）")
    @PostMapping("/{id}/issue")
    @SaCheckPermission("finance:invoice:issue")
    public Result issue(@PathVariable("id") Long id) {
        return invoiceFeign.issue(id);
    }

    @Operation(summary = "红冲（出一张红字发票，金额=-原票）")
    @PostMapping("/{id}/red")
    @SaCheckPermission("finance:invoice:red")
    public Result redIssue(@PathVariable("id") Long id, @RequestParam("reason") String reason) {
        return invoiceFeign.redIssue(id, reason);
    }

    @Operation(summary = "邮寄（3→4）")
    @PostMapping("/{id}/mail")
    @SaCheckPermission("finance:invoice:mail")
    public Result mail(@PathVariable("id") Long id) {
        return invoiceFeign.mail(id);
    }

    @Operation(summary = "作废（→5，原因必填）")
    @PostMapping("/{id}/void")
    @SaCheckPermission("finance:invoice:void")
    public Result voidInvoice(@PathVariable("id") Long id, @RequestParam("reason") String reason) {
        return invoiceFeign.voidInvoice(id, reason);
    }

    @Operation(summary = "分页查询")
    @GetMapping("/page")
    @SaCheckPermission("finance:invoice:page")
    public Result page(@RequestParam(value = "page", required = false) Integer page,
                       @RequestParam(value = "pageSize", required = false) Integer pageSize,
                       @RequestParam(value = "customerId", required = false) String customerId,
                       @RequestParam(value = "status", required = false) Integer status) {
        Result result = invoiceFeign.page(page, pageSize, customerId, status);
        enrichCustomerName(result);
        return result;
    }

    /**
     * 把 page 结果 records 里的 customerId（member_info.id，散客 GUEST 跳过）翻译成会员昵称，
     * 原地附加 customerName 字段；会员接口不可用时静默降级，customerId 原样返回。
     */
    @SuppressWarnings("unchecked")
    private void enrichCustomerName(Result result) {
        Object data = result.get("data");
        if (!(data instanceof Map<?, ?> pageData)
                || !(pageData.get("records") instanceof List<?> records)
                || records.isEmpty()) {
            return;
        }
        Set<Long> ids = new LinkedHashSet<>();
        for (Object row : records) {
            if (row instanceof Map<?, ?> m) {
                Long id = toLong(Objects.toString(m.get("customerId"), null));
                if (id != null) {
                    ids.add(id);
                }
            }
        }
        if (ids.isEmpty()) {
            return;
        }
        Map<Long, String> nameById;
        try {
            nameById = memberFeign.listByIds(new ArrayList<>(ids)).stream()
                    .filter(m -> toLong(m.getId()) != null)
                    .collect(Collectors.toMap(m -> toLong(m.getId()), m -> Objects.toString(m.getName(), ""), (a, b) -> a, LinkedHashMap::new));
        } catch (Exception e) {
            log.warn("[发票列表] 客户名回填失败，降级展示 customerId: ids={}", ids, e);
            return;
        }
        if (nameById.isEmpty()) {
            return;
        }
        for (Object row : records) {
            if (row instanceof Map<?, ?> m) {
                Long id = toLong(Objects.toString(m.get("customerId"), null));
                String name = id != null ? nameById.get(id) : null;
                if (name != null && !name.isBlank()) {
                    ((Map<String, Object>) m).put("customerName", name);
                }
            }
        }
    }
}

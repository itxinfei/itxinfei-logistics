package com.itxinfei.logistics.controller.courier;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.itxinfei.logistics.DTO.courier.CourierProviderDTO;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.entity.courier.CourierProviderConfig;
import com.itxinfei.logistics.mapper.courier.CourierProviderConfigMapper;
import com.itxinfei.logistics.service.courier.CourierQuotaScanService;
import com.itxinfei.logistics.support.courier.CourierProviderRegistry;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 多快递渠道内部接口（111《111》§SPEC-2.2 / §SPEC-2.3）—— base 域，只经服务发现被
 * dispatch（配额扫描 Job）与管理端 BFF 调用，网关不注册。
 *
 * <p>权限码在对外的 BFF 端点上校验，base 不重复鉴权，与 waybill 等同口径。
 * 返回用 {@code Result.ok().put("data", ...)}——{@code Result} 是裸类，不带泛型、
 * 也没有 success 方法，别想当然。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-30
 */
@RestController
@RequestMapping("courier-provider")
@Tag(name = "多快递渠道（内部）")
@RequiredArgsConstructor
public class CourierProviderController {

    private final CourierProviderConfigMapper providerMapper;
    private final CourierQuotaScanService quotaScanService;
    private final CourierProviderRegistry registry;

    @Operation(summary = "渠道配置清单（按优先级，含停用项与实现注册标记）")
    @GetMapping("/list")
    public Result list() {
        List<CourierProviderConfig> rows = providerMapper.selectList(Wrappers.<CourierProviderConfig>lambdaQuery()
                .orderByAsc(CourierProviderConfig::getPriority)
                .orderByAsc(CourierProviderConfig::getId));
        Set<String> registered = Set.copyOf(registry.codes());
        List<CourierProviderDTO> data = rows.stream().map(row -> toDto(row, registered)).collect(Collectors.toList());
        return Result.ok().put("data", data);
    }

    @Operation(summary = "已注册的适配器 code（诊断用：表里有但这里没有说明实现未上线）")
    @GetMapping("/registered")
    public Result registered() {
        return Result.ok().put("data", registry.codes());
    }

    @Operation(summary = "配额扫描：达预警线告警、用满自动停用（供 XXL-Job 每 10 分钟调用）")
    @PostMapping("/quota-scan")
    public Result quotaScan() {
        return Result.ok().put("data", quotaScanService.scan());
    }

    @Operation(summary = "修改渠道配置（只允许改名称/启停/优先级/月限额/预警阈值；用满被停用后可在此重新启用）")
    @PostMapping("/update")
    public Result update(@Valid @RequestBody CourierProviderDTO dto) {
        if (dto.getId() == null) {
            return Result.error("渠道 id 不能为空");
        }
        CourierProviderConfig row = providerMapper.selectById(dto.getId());
        if (row == null) {
            return Result.error("渠道不存在或已删除");
        }
        if (dto.getName() != null && !dto.getName().isBlank()) {
            row.setName(dto.getName());
        }
        if (dto.getEnabled() != null) {
            row.setEnabled(dto.getEnabled());
        }
        if (dto.getPriority() != null) {
            row.setPriority(dto.getPriority());
        }
        if (dto.getMonthlyQuota() != null) {
            row.setMonthlyQuota(dto.getMonthlyQuota());
        }
        if (dto.getAlertThreshold() != null) {
            row.setAlertThreshold(dto.getAlertThreshold());
        }
        providerMapper.updateById(row);
        Set<String> registered = Set.copyOf(registry.codes());
        return Result.ok().put("data", toDto(row, registered));
    }

    private CourierProviderDTO toDto(CourierProviderConfig row, Set<String> registered) {
        CourierProviderDTO dto = new CourierProviderDTO();
        dto.setId(row.getId());
        dto.setCode(row.getCode());
        dto.setName(row.getName());
        dto.setAdapterClass(row.getAdapterClass());
        dto.setApiEndpoint(row.getApiEndpoint());
        dto.setCredentialRef(row.getCredentialRef());
        dto.setEnabled(row.getEnabled());
        dto.setPriority(row.getPriority());
        dto.setMonthlyQuota(row.getMonthlyQuota());
        dto.setUsedQuota(row.getUsedQuota());
        dto.setAlertThreshold(row.getAlertThreshold());
        dto.setImplemented(registered.contains(row.getCode()));
        return dto;
    }
}

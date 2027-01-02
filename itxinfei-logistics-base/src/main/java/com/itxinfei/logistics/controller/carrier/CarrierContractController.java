package com.itxinfei.logistics.controller.carrier;

import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.controller.support.IdConverter;
import com.itxinfei.logistics.entity.carrier.XfCarrierContract;
import com.itxinfei.logistics.service.carrier.IPdCarrierContractService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 承运商合同台账内部接口（CAP-01）。
 *
 * <p>数据/服务层，网关无 /carrier 路由；对外由 itxinfei-logistics-web-manager 聚合
 * {@code /api/manager/carrier/contract/*} 暴露（见 CarrierFeign）。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@Slf4j
@RestController
@RequestMapping("carrier/contract")
@Tag(name = "承运商合同台账")
public class CarrierContractController {

    @Autowired
    private IPdCarrierContractService carrierContractService;

    private Long currentOperator() {
        String userId = RequestContext.getUserId();
        return StringUtils.isBlank(userId) ? null : IdConverter.toLong(userId);
    }

    private Result denyIfNoIdentity() {
        if (StringUtils.isBlank(RequestContext.getUserId())) {
            return Result.error(401, "未登录或身份信息缺失");
        }
        return null;
    }

    @Operation(summary = "新增/修改合同")
    @PostMapping("")
    public Result save(@RequestBody XfCarrierContract contract) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            return Result.ok().put("data", carrierContractService.saveContract(contract, currentOperator()));
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        }
    }

    @Operation(summary = "承运商合同列表")
    @GetMapping("/list")
    public Result list(@RequestParam("carrierId") Long carrierId) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            return Result.ok().put("data", carrierContractService.listByCarrier(carrierId));
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        }
    }

    @Operation(summary = "终止合同（原因必填，不可逆）")
    @PostMapping("/{id}/terminate")
    public Result terminate(@PathVariable("id") Long id,
                            @RequestParam("reason") String reason) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            boolean ok = carrierContractService.terminate(id, reason, currentOperator());
            return ok ? Result.ok() : Result.error(400, "终止失败");
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        }
    }
}

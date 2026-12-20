package com.itxinfei.logistics.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.utils.IdConverter;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.controller.dto.RateCardSaveRequest;
import com.itxinfei.logistics.entity.RateCard;
import com.itxinfei.logistics.service.IRateCardService;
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

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 费率卡内部接口（FEAT-004）。
 *
 * <p>数据/服务层，网关无 /api/oms 路由；对外由 itxinfei-logistics-web-manager 聚合
 * {@code /api/manager/rate-card/*} 暴露（见 RateCardFeign）。</p>
 *
 * <p>计价优先级：客户协议价 &gt; 费率卡（本服务）&gt; Drools 默认规则；
 * 命中写 price_basis=RATE_CARD、rule_version=CARD:{cardNo}。</p>
 */
@Slf4j
@RestController
@RequestMapping("rate-card")
@Tag(name = "费率卡")
public class RateCardController {

    @Autowired
    private IRateCardService rateCardService;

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

    @Operation(summary = "分页查询（不含明细）")
    @GetMapping("/page")
    public Result page(@RequestParam(value = "page", required = false) Integer page,
                       @RequestParam(value = "pageSize", required = false) Integer pageSize,
                       @RequestParam(value = "keyword", required = false) String keyword,
                       @RequestParam(value = "status", required = false) Integer status,
                       @RequestParam(value = "receiverCityId", required = false) String receiverCityId) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        Page<RateCard> p = rateCardService.page(page, pageSize, keyword, status, receiverCityId);
        return Result.ok().put("data", p);
    }

    @Operation(summary = "详情（卡头 + 明细）")
    @GetMapping("/{id}")
    public Result detail(@PathVariable("id") Long id) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        RateCard card = rateCardService.getById(id);
        if (card == null) {
            return Result.error(404, "费率卡不存在或已删除");
        }
        Map<String, Object> data = new HashMap<>();
        data.put("card", card);
        List<?> items = rateCardService.listItems(id);
        data.put("items", items);
        return Result.ok().put("data", data);
    }

    @Operation(summary = "新增/修改费率卡（含明细整体覆盖）")
    @PostMapping
    public Result save(@RequestBody RateCardSaveRequest body) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        if (body == null || body.getCard() == null) {
            return Result.error(400, "费率卡信息不能为空");
        }
        try {
            RateCard saved = rateCardService.saveCard(body.getCard(), body.getItems(), currentOperator());
            return Result.ok().put("data", saved);
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        } catch (Exception e) {
            log.error("费率卡保存失败", e);
            return Result.error(500, "费率卡保存失败：" + e.getMessage());
        }
    }

    @Operation(summary = "发布费率卡（发布前完整校验）")
    @PostMapping("/{id}/publish")
    public Result publish(@PathVariable("id") Long id) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            boolean ok = rateCardService.publish(id, currentOperator());
            return ok ? Result.ok() : Result.error(404, "费率卡不存在或已删除");
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        }
    }

    @Operation(summary = "停用费率卡（不再参与计费）")
    @PostMapping("/{id}/disable")
    public Result disable(@PathVariable("id") Long id) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        boolean ok = rateCardService.disable(id, currentOperator());
        return ok ? Result.ok() : Result.error(404, "费率卡不存在或已删除");
    }

    @Operation(summary = "启用费率卡（回到已发布态）")
    @PostMapping("/{id}/enable")
    public Result enable(@PathVariable("id") Long id) {
        Result deny = denyIfNoIdentity();
        if (deny != null) {
            return deny;
        }
        try {
            boolean ok = rateCardService.enable(id, currentOperator());
            return ok ? Result.ok() : Result.error(404, "费率卡不存在或已删除");
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        }
    }
}

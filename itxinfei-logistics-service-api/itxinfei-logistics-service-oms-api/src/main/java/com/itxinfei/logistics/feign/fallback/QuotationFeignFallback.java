package com.itxinfei.logistics.feign.fallback;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.QuotationFeign;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 报价单 Feign 熔断降级
 */
@Slf4j
@Component
public class QuotationFeignFallback implements QuotationFeign {

    @Override
    public Result save(Map<String, Object> body) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: quotation.save");
        return Result.error("服务降级，报价单保存失败");
    }

    @Override
    public Result detail(Long id) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: quotation.detail(id={})", id);
        return Result.error("服务降级，报价单详情加载失败");
    }

    @Override
    public Result page(Integer page, Integer pageSize, String memberId, Integer status, String keyword) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: quotation.page");
        return Result.error("服务降级，报价单查询失败");
    }

    @Override
    public Result convert(Long id) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: quotation.convert(id={})", id);
        return Result.error("服务降级，转协议价失败");
    }

    @Override
    public Result voidQuotation(Long id) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: quotation.void(id={})", id);
        return Result.error("服务降级，报价单作废失败");
    }
}

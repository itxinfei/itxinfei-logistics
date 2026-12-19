package com.itxinfei.logistics.feign.fallback;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.ManagerCustomerCreditLimitFeign;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 客户授信额度管理端 Feign 熔断降级。
 *
 * <p>管理端是人工操作场景，降级直接返回错误码（区别于调度侧的 fail-open）：
 * 取不到数据时前端展示错误态并可重试，不能把「查不到」伪装成「无数据」。</p>
 */
@Slf4j
@Component
public class ManagerCustomerCreditLimitFeignFallback implements ManagerCustomerCreditLimitFeign {

    @Override
    public Result page(Integer page, Integer pageSize, String clientId) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: customer-credit-limit.page");
        return Result.error("服务降级，授信额度查询失败");
    }

    @Override
    public Result summary(String clientId) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: customer-credit-limit.summary(clientId={})", clientId);
        return Result.error("服务降级，授信额度查询失败");
    }

    @Override
    public Result save(Map<String, Object> body) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: customer-credit-limit.save");
        return Result.error("服务降级，授信额度保存失败");
    }

    @Override
    public Result update(Map<String, Object> body) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: customer-credit-limit.update");
        return Result.error("服务降级，授信额度修改失败");
    }

    @Override
    public Result changeStatus(Long id, Integer status) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: customer-credit-limit.status(id={}, status={})", id, status);
        return Result.error("服务降级，授信额度状态变更失败");
    }

    @Override
    public Result remove(Long id) {
        log.warn("远程调用 itxinfei-logistics-oms 失败: customer-credit-limit.delete(id={})", id);
        return Result.error("服务降级，授信额度删除失败");
    }
}

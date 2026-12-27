package com.itxinfei.logistics.feign.waybill.fallback;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.waybill.WaybillFeign;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 电子面单 Feign 熔断降级（A-5）。
 *
 * <p>面单是旁挂产物：base 不可用时返回明确错误，绝不伪造面单数据（避免"假成功"导致漏打面单还被当成已交付）。</p>
 */
@Slf4j
@Component
public class WaybillFeignFallback implements WaybillFeign {

    @Override
    public Result generate(Long orderId, String transportOrderNo, Long dispatchTaskId) {
        log.warn("远程调用 itxinfei-logistics-base 失败: waybill generate({})，返回降级结果", orderId);
        return Result.error("服务降级，面单生成失败");
    }

    @Override
    public Result page(int page, int pageSize, String orderNo, Integer status) {
        log.warn("远程调用 itxinfei-logistics-base 失败: waybill page(page={}, pageSize={})，返回降级结果", page, pageSize);
        return Result.error("服务降级，面单列表查询失败");
    }

    @Override
    public Result detail(Long id) {
        log.warn("远程调用 itxinfei-logistics-base 失败: waybill detail({})，返回降级结果", id);
        return Result.error("服务降级，面单详情查询失败");
    }

    @Override
    public Result byOrder(String orderNo) {
        log.warn("远程调用 itxinfei-logistics-base 失败: waybill byOrder({})，返回降级结果", orderNo);
        return Result.error("服务降级，面单查询失败");
    }

    @Override
    public Result byOrderId(Long orderId) {
        log.warn("远程调用 itxinfei-logistics-base 失败: waybill byOrderId({})，返回降级结果", orderId);
        return Result.error("服务降级，面单查询失败");
    }

    @Override
    public Result print(Long id) {
        log.warn("远程调用 itxinfei-logistics-base 失败: waybill print({})，返回降级结果", id);
        return Result.error("服务降级，面单打印状态更新失败");
    }

    @Override
    public byte[] pdf(Long id) {
        // 空数组表示无文件；BFF 层必须转成明确错误响应，不能当成 PDF 回给浏览器
        log.warn("远程调用 itxinfei-logistics-base 失败: waybill pdf({})，返回空内容", id);
        return new byte[0];
    }
}

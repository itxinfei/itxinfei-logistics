/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/logistics
 * 描述：EMS 快递对账 Feign 降级
 */
package com.itxinfei.logistics.feign.fallback;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.EmsReconcileFeign;
import org.springframework.stereotype.Component;

import java.util.Map;

/** EMS 快递对账 Feign 降级：oms 不可用时统一失败，管理端提示重试 */
@Component
public class EmsReconcileFeignFallback implements EmsReconcileFeign {

    @Override
    public Result importBill(Map<String, Object> dto, Long operator) {
        return Result.error("快递对账服务暂不可用，请稍后重试");
    }

    @Override
    public Result billPage(Integer page, Integer pageSize, String providerCode, String billMonth, Integer status) {
        return Result.error("快递对账服务暂不可用，请稍后重试");
    }

    @Override
    public Result billDetail(Long billId) {
        return Result.error("快递对账服务暂不可用，请稍后重试");
    }

    @Override
    public Result reReconcile(Long billId, Long operator) {
        return Result.error("快递对账服务暂不可用，请稍后重试");
    }

    @Override
    public Result handleItem(Long itemId, Integer handleStatus, String remark, Long operator) {
        return Result.error("快递对账服务暂不可用，请稍后重试");
    }

    @Override
    public Result confirm(Long billId, Long operator) {
        return Result.error("快递对账服务暂不可用，请稍后重试");
    }

    @Override
    public Result settle(Long billId, Long operator) {
        return Result.error("快递对账服务暂不可用，请稍后重试");
    }

    @Override
    public Result voidBill(Long billId, String reason, Long operator) {
        return Result.error("快递对账服务暂不可用，请稍后重试");
    }
}

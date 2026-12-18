package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.DTO.SignApplyDTO;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.fallback.SignFeignFallback;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

/**
 * 妥投（签收/拒收）编排 Feign 契约（C2 / SIG-006）。
 *
 * <p>BFF 只做「读校验 + 归属判定」，写编排（运单/订单/派件任务三方状态）下沉到
 * itxinfei-logistics-work，失败由 work 的本地消息表 {@code work_sign_compensation} 补偿。</p>
 *
 * <p>内部端点不经网关暴露（网关无此路由），入站凭证由调用方 Feign 出站拦截器注入 Same-Token。</p>
 */
// 不要在接口上加类级 @RequestMapping（会与 fallback 同时被 MVC 注册，报 Ambiguous mapping）。
@FeignClient(value = "itxinfei-logistics-work", fallback = SignFeignFallback.class)
public interface SignFeign {

    /**
     * 提交妥投编排（幂等：同一 requestNo 重复提交返回同一次结果）
     *
     * @param dto 编排入参
     * @return 处理结果（code=0 成功；失败时 code=500 且 msg 说明已登记补偿）
     */
    @PostMapping("/internal/sign/apply")
    Result apply(@RequestBody SignApplyDTO dto);
}

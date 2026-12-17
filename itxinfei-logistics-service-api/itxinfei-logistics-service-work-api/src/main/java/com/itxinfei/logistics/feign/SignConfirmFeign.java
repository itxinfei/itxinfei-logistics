package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.DTO.SignConfirmRequestDTO;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.fallback.SignConfirmFeignFallback;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

/**
 * 签收补偿内部 Feign（C2 签收跨服务补偿），对接 itxinfei-logistics-work。
 *
 * <p>仅供 itxinfei-logistics-web-courier 的妥投编排调用，非对外接口；
 * 开关 sign.compensation.enabled 关闭时不调用，走原有三段 Feign 写。</p>
 */
@FeignClient(value = "itxinfei-logistics-work", fallback = SignConfirmFeignFallback.class)
public interface SignConfirmFeign {

    /**
     * 签收确认（幂等）：work 本地事务写运单/派件任务并落补偿消息，再中继订单状态到 oms。
     *
     * @param request 签收确认请求
     * @return 处理结果；成功 code=0，失败透传业务码与原因
     */
    @PostMapping("/internal/sign/confirm")
    Result confirm(@RequestBody SignConfirmRequestDTO request);
}

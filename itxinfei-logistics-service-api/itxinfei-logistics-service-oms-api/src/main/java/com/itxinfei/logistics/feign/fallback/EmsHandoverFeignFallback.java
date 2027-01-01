/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/logistics
 * 描述：EMS 发运交接 Feign 降级
 */
package com.itxinfei.logistics.feign.fallback;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.EmsHandoverFeign;
import org.springframework.stereotype.Component;

/** EMS 发运交接 Feign 降级：内部服务不可用时统一失败，管理端提示重试 */
@Component
public class EmsHandoverFeignFallback implements EmsHandoverFeign {

    @Override
    public Result handover(Long lineId, Long fromStationId, Long toStationId,
                          Long handoverBy, String remark) {
        return Result.error("发运交接服务暂不可用，请稍后重试");
    }

    @Override
    public Result handoverPage(Integer page, Integer pageSize, Long lineId) {
        return Result.error("交接记录服务暂不可用，请稍后重试");
    }
}

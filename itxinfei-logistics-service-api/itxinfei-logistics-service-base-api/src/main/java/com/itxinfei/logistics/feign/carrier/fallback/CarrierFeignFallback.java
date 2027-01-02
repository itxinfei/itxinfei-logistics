package com.itxinfei.logistics.feign.carrier.fallback;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.carrier.CarrierFeign;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

/**
 * 承运商 Feign 熔断降级（DSP-2 第一期）
 */
@Slf4j
@Component
public class CarrierFeignFallback implements CarrierFeign {

    @Override
    public Result save(java.util.Map<String, Object> body) {
        log.warn("远程调用 itxinfei-logistics-base 失败: carrier save({}), 返回降级结果", body);
        return Result.error("服务降级，承运商保存失败");
    }

    @Override
    public Result page(Integer page, Integer pageSize, String code, String name, Integer status) {
        log.warn("远程调用 itxinfei-logistics-base 失败: carrier page(page={}, pageSize={}, code={}, name={}, status={}), 返回降级结果",
                page, pageSize, code, name, status);
        return Result.error("服务降级，承运商分页查询失败");
    }

    @Override
    public Result detail(Long id) {
        log.warn("远程调用 itxinfei-logistics-base 失败: carrier detail({}), 返回降级结果", id);
        return Result.error("服务降级，承运商详情查询失败");
    }

    @Override
    public Result changeStatus(Long id, Integer status) {
        log.warn("远程调用 itxinfei-logistics-base 失败: carrier changeStatus({}, {}), 返回降级结果", id, status);
        return Result.error("服务降级，承运商状态变更失败");
    }

    @Override
    public Result saveTruck(java.util.Map<String, Object> body) {
        log.warn("远程调用 itxinfei-logistics-base 失败: carrier saveTruck({}), 返回降级结果", body);
        return Result.error("服务降级，挂靠车辆保存失败");
    }

    @Override
    public Result saveDriver(java.util.Map<String, Object> body) {
        log.warn("远程调用 itxinfei-logistics-base 失败: carrier saveDriver({}), 返回降级结果", body);
        return Result.error("服务降级，挂靠司机保存失败");
    }

    @Override
    public Result capacity(String keyword, Long truckTypeId, BigDecimal minLoad) {
        log.warn("远程调用 itxinfei-logistics-base 失败: carrier capacity(keyword={}, truckTypeId={}, minLoad={}), 返回降级结果",
                keyword, truckTypeId, minLoad);
        return Result.error("服务降级，运力池查询失败");
    }

    @Override
    public Result bidSave(java.util.Map<String, Object> body) {
        log.warn("远程调用 itxinfei-logistics-base 失败: carrier bidSave({}), 返回降级结果", body);
        return Result.error("服务降级，竞价报价保存失败");
    }

    @Override
    public Result bidPage(Integer page, Integer pageSize, Long lineId, Long carrierId,
                          Integer priceUnit, Integer status) {
        log.warn("远程调用 itxinfei-logistics-base 失败: carrier bidPage(page={}, pageSize={}, lineId={}, carrierId={}, priceUnit={}, status={}), 返回降级结果",
                page, pageSize, lineId, carrierId, priceUnit, status);
        return Result.error("服务降级，竞价报价分页查询失败");
    }

    @Override
    public Result bidStatus(Long id, Integer status) {
        log.warn("远程调用 itxinfei-logistics-base 失败: carrier bidStatus({}, {}), 返回降级结果", id, status);
        return Result.error("服务降级，竞价报价状态变更失败");
    }

    @Override
    public Result bidCompare(Long lineId, Integer priceUnit, BigDecimal maxHours) {
        log.warn("远程调用 itxinfei-logistics-base 失败: carrier bidCompare(lineId={}, priceUnit={}, maxHours={}), 返回降级结果",
                lineId, priceUnit, maxHours);
        return Result.error("服务降级，择优比价查询失败");
    }

    @Override
    public Result bidAward(Long id) {
        log.warn("远程调用 itxinfei-logistics-base 失败: carrier bidAward({}), 返回降级结果", id);
        return Result.error("服务降级，中标操作失败");
    }

    @Override
    public Result contractSave(java.util.Map<String, Object> body) {
        log.warn("远程调用 itxinfei-logistics-base 失败: carrier contractSave({}), 返回降级结果", body);
        return Result.error("服务降级，合同保存失败");
    }

    @Override
    public Result contractList(Long carrierId) {
        log.warn("远程调用 itxinfei-logistics-base 失败: carrier contractList(carrierId={}), 返回降级结果", carrierId);
        return Result.error("服务降级，合同列表查询失败");
    }

    @Override
    public Result contractTerminate(Long id, String reason) {
        log.warn("远程调用 itxinfei-logistics-base 失败: carrier contractTerminate(id={}, reason={}), 返回降级结果",
                id, reason);
        return Result.error("服务降级，合同终止失败");
    }

    @Override
    public Long carrierIdByPlate(String licensePlate) {
        // 降级返回 null 等价于"该车不归属外协承运商"，应付归集会被跳过；此处必须留警告便于事后补生成
        log.warn("远程调用 itxinfei-logistics-base 失败: carrierIdByPlate({})，承运商应付归集将跳过该趟", licensePlate);
        return null;
    }
}

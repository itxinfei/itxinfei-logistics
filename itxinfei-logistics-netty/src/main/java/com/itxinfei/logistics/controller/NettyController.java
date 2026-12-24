package com.itxinfei.logistics.controller;

import com.alibaba.fastjson2.JSON;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.entity.LocationEntity;
import com.itxinfei.logistics.enums.CoordSystem;
import com.itxinfei.logistics.enums.LocationSource;
import com.itxinfei.logistics.service.RabbitSender;
import com.itxinfei.logistics.utils.GpsLocationValidator;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 提供Http接口方式接受司机端上报的位置信息
 */
@RestController
@RequestMapping("/netty")
@Tag(name = "车辆轨迹服务")
@Slf4j
public class NettyController {
    @Autowired
    private RabbitSender rabbitSender;

    /**
     * 将车辆定位信息发送到 RabbitMQ（P0-4 北斗字段最小改造 · D-13）
     *
     * <p>校验与兜底逻辑：
     * <ul>
     *   <li>坐标系 coordSystem 缺失时默认 BD09（与后端百度地理编码 GeoClient 口径一致，批3 收敛）</li>
     *   <li>坐标系不合法时拒绝上报（400）</li>
     *   <li>来源 source 缺失时默认 MOBILE（HTTP 入口默认移动端推送）</li>
     *   <li>来源不合法时拒绝上报（400）</li>
     * </ul>
     * 消费端 RabbitGpsTraceConsumer 会再做一次兜底，防御上游漏传。
     */
    @PostMapping("/push")
    public Result push(@RequestBody LocationEntity locationEntity,
                       @RequestHeader(value = "tenantId", required = false) String tenantId){
        if (locationEntity == null) {
            return Result.error(400, "上报数据不能为空");
        }
        // 租户由网关注入请求头，塞入消息体随 MQ 透传给消费端（不信任前端上报的 tenantId，一律以头为准）
        if (StringUtils.isNotBlank(tenantId)) {
            locationEntity.setTenantId(tenantId.trim());
        }
        // 必填字段与经纬度校验（与 TCP 入口完全一致）：businessId/type/currentTime/lng/lat
        String invalidMsg = GpsLocationValidator.validateRequired(locationEntity);
        if (invalidMsg != null) {
            log.warn("[GPS上报] 上报数据校验未通过被拒: msg={}", invalidMsg);
            return Result.error(400, invalidMsg);
        }
        // 坐标系校验：缺失补默认 BD09，非法值拒绝
        String coordSystem = locationEntity.getCoordSystem();
        if (StringUtils.isBlank(coordSystem)) {
            locationEntity.setCoordSystem(CoordSystem.BD09.getCode());
            log.debug("[GPS上报] coordSystem 缺失，兜底为 BD09: businessId={}", locationEntity.getBusinessId());
        } else if (!CoordSystem.isValid(coordSystem)) {
            log.warn("[GPS上报] 坐标系非法被拒: businessId={}, coordSystem={}", locationEntity.getBusinessId(), coordSystem);
            return Result.error(400, "坐标系 coordSystem 非法，可选值: WGS84/GCJ02/BD09/CGCS2000");
        }
        // 来源校验：HTTP 入口缺失默认 MOBILE，非法值拒绝
        String source = locationEntity.getSource();
        if (StringUtils.isBlank(source)) {
            locationEntity.setSource(LocationSource.MOBILE.getCode());
        } else if (!LocationSource.isValid(source)) {
            log.warn("[GPS上报] 来源非法被拒: businessId={}, source={}", locationEntity.getBusinessId(), source);
            return Result.error(400, "数据来源 source 非法，可选值: MOBILE/PDA/JT808/NETTY_TCP/HTTP");
        }
        String message = JSON.toJSONString(locationEntity);
        // 异步投递：不在 Tomcat 线程上同步等 MQ（最长 5s），MQ 抖动不拖慢上报接口（R-netty-007）；
        // 投递失败只记日志，由消费侧 DLQ/重投链路兜底，不再向调用方返回 500
        rabbitSender.sendGpsTraceAsync(locationEntity.getBusinessId(), message)
                .whenComplete((sent, ex) -> {
                    if (ex != null || !Boolean.TRUE.equals(sent)) {
                        log.error("HTTP接口方式推送位置信息到RabbitMQ失败: businessId={}",
                                locationEntity.getBusinessId(), ex);
                    }
                });
        // 报文含经纬度/手机号，不整包打日志，只留投递线索（R-netty-007）
        log.info("HTTP接口方式已接收轨迹并提交异步投递: businessId={}, bytes={}",
                locationEntity.getBusinessId(), message.length());
        return Result.ok();
    }
}

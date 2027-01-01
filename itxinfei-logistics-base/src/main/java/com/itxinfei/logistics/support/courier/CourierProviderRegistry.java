package com.itxinfei.logistics.support.courier;

import com.itxinfei.logistics.config.CourierProviderProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 渠道注册表（111《111》§SPEC-2.1 / §SPEC-4「渠道切换可配置」）。
 *
 * <p>Spring 自动收集所有 {@link CourierProvider} 实现，按 code 建索引；业务侧只调
 * {@link #resolve(String)} 拿渠道，不认具体实现类。换渠道 = 改 {@code xinfei.courier.routing}，不改代码。</p>
 *
 * <p>两个兜底：承运商没配映射 → 走默认渠道；映射的渠道没注册 → 打 warn 走本地渲染。
 * 后者是刻意设计：渠道漏注册时面单必须照出，不能因为配置写错让签收方拿不到单子。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-30
 */
@Slf4j
@Component
public class CourierProviderRegistry {

    private final Map<String, CourierProvider> providers;
    private final CourierProviderProperties properties;

    public CourierProviderRegistry(List<CourierProvider> providerBeans, CourierProviderProperties properties) {
        Map<String, CourierProvider> map = new LinkedHashMap<>();
        for (CourierProvider p : providerBeans) {
            String key = normalize(p.code());
            if (map.put(key, p) != null) {
                throw new IllegalStateException("CourierProvider code 重复: " + p.code());
            }
        }
        if (!map.containsKey(LocalRenderCourierProvider.CODE)) {
            throw new IllegalStateException("缺少本地渲染渠道 " + LocalRenderCourierProvider.CODE + "，面单无法兜底");
        }
        this.providers = Map.copyOf(map);
        this.properties = properties;
        log.info("[快递渠道] 已注册 {} 个适配器: {}，默认渠道 {}", providers.size(), providers.keySet(),
                properties.getDefaultCode());
    }

    /** 按承运商 code 解析应使用的渠道；永远返回可用实例（最少是本地渲染） */
    public CourierProvider resolve(String carrierCode) {
        String desired = normalize(properties.resolveCode(carrierCode));
        CourierProvider hit = providers.get(desired);
        if (hit != null) {
            return hit;
        }
        log.warn("[快递渠道] 配置指向未注册渠道 {}（承运商 {}），回落本地渲染", desired, carrierCode);
        return providers.get(LocalRenderCourierProvider.CODE);
    }

    /** 按渠道 code 精确取；不存在返回空 */
    public Optional<CourierProvider> find(String code) {
        return Optional.ofNullable(providers.get(normalize(code)));
    }

    /** 已注册的渠道 code（诊断/管理端展示用） */
    public Set<String> codes() {
        return providers.keySet();
    }

    private String normalize(String code) {
        return code == null ? "" : code.trim().toUpperCase(Locale.ROOT);
    }
}

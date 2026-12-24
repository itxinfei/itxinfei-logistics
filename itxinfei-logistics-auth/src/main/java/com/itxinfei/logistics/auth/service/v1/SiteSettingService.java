package com.itxinfei.logistics.auth.service.v1;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.itxinfei.logistics.auth.common.BizException;
import com.itxinfei.logistics.auth.entity.SysConfig;
import com.itxinfei.logistics.auth.mapper.SysConfigMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 站点品牌设置（SITE-01）：把原先写死在代码里的品牌信息（系统名、logo、版权、主题色等）
 * 收口到 {@code sys_config}，后台改完前端重新拉取即生效，无需改代码重新构建。
 *
 * <p>存储口径与参数配置一致：平台全局 {@code tenant_id=0}，键固定为 {@code site.brand.*} 白名单，
 * 值全部非敏感明文（logo 存附件 URL，不存二进制）。白名单外的键一律不接受写入，
 * 避免站点设置页面越权改动其他业务参数。</p>
 *
 * <p>匿名读取（{@link #getPublicProfile()}）只返回启用且非空的项，供登录页/未登录场景使用；
 * 未配置时前端回落内置默认值，接口异常也不阻断页面。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SiteSettingService {

    /** 平台全局租户 ID（与参数配置一致） */
    private static final long PLATFORM_TENANT_ID = 0L;

    /** 单个值最大长度，与 sys_config.config_value 列宽保持同量级 */
    private static final int MAX_VALUE_LENGTH = 500;

    /** 可配置键 → 中文名（顺序即后台表单展示顺序，也是参数表里的 config_name） */
    private static final Map<String, String> KEY_NAMES = buildKeyNames();

    /**
     * 运行期功能开关键：由「参数配置」页维护（本服务只读不写，避免站点设置页越权），
     * 随品牌信息一起由匿名接口下发，前端启动即生效、无需重新构建。
     */
    private static final List<String> FEATURE_KEYS = List.of("feature.ai-enabled", "feature.tenant-enabled");

    /**
     * 首页面板开关键：控制仪表盘各区块是否渲染，缺省全部展示（与改造前一致）。
     */
    private static final List<String> DASHBOARD_KEYS = List.of(
            "dashboard.panel.kpi",
            "dashboard.panel.trend",
            "dashboard.panel.task-pie",
            "dashboard.panel.status",
            "dashboard.panel.line-rank",
            "dashboard.panel.todo",
            "dashboard.panel.alarm");

    private final SysConfigMapper configMapper;

    private static Map<String, String> buildKeyNames() {
        Map<String, String> names = new LinkedHashMap<>();
        names.put("site.brand.name", "系统名称");
        names.put("site.brand.nameEn", "英文名称");
        names.put("site.brand.slogan", "品牌标语");
        names.put("site.brand.title", "浏览器标题");
        names.put("site.brand.desc", "登录页说明");
        names.put("site.brand.sceneTitle", "登录页场景标题");
        names.put("site.brand.copyright", "版权信息");
        names.put("site.brand.footer", "页脚版权");
        names.put("site.brand.bigscreenTitle", "大屏标题");
        names.put("site.brand.themePrimary", "品牌主色");
        names.put("site.brand.logoFull", "横版 Logo");
        names.put("site.brand.logoMark", "方形 Logo");
        names.put("site.brand.favicon", "浏览器图标");
        return Collections.unmodifiableMap(names);
    }

    /** 可配置键集合（只读） */
    public static Map<String, String> keyNames() {
        return KEY_NAMES;
    }

    /**
     * 后台读取：返回全部已存在的站点配置项（含停用项，便于页面回显后重新启用）。
     */
    public Map<String, String> getSettings() {
        List<SysConfig> rows = configMapper.selectList(Wrappers.<SysConfig>lambdaQuery()
                .eq(SysConfig::getTenantId, PLATFORM_TENANT_ID)
                .in(SysConfig::getConfigKey, KEY_NAMES.keySet()));
        Map<String, String> result = new LinkedHashMap<>();
        for (SysConfig row : rows) {
            result.put(row.getConfigKey(), row.getConfigValue() == null ? "" : row.getConfigValue());
        }
        return result;
    }

    /**
     * 匿名读取：只返回启用且非空的项；未配置的键不出现，由前端回落默认值。
     * 除品牌键外，附带下发功能开关（{@code feature.*}）与首页面板开关（{@code dashboard.panel.*}），
     * 前端一次请求即可判定各模块与首页各区块是否展示。
     */
    public Map<String, String> getPublicProfile() {
        List<String> keys = new java.util.ArrayList<>(KEY_NAMES.keySet());
        keys.addAll(FEATURE_KEYS);
        keys.addAll(DASHBOARD_KEYS);
        List<SysConfig> rows = configMapper.selectList(Wrappers.<SysConfig>lambdaQuery()
                .eq(SysConfig::getTenantId, PLATFORM_TENANT_ID)
                .eq(SysConfig::getStatus, 1)
                .in(SysConfig::getConfigKey, keys));
        Map<String, String> result = new LinkedHashMap<>();
        for (SysConfig row : rows) {
            boolean sensitive = row.getIsSensitive() != null && row.getIsSensitive() == 1;
            if (!sensitive && StringUtils.hasText(row.getConfigValue())) {
                result.put(row.getConfigKey(), row.getConfigValue().trim());
            }
        }
        return result;
    }

    /**
     * 批量保存：白名单键逐项 upsert，未传或传空串的键保持原值不动（避免误清空）。
     * 传 {@code null} 表示不修改该项。
     */
    /** 批量 upsert 具事务：任一项失败整体回滚，避免「保存了一半」的脏配置 */
    @Transactional(rollbackFor = Exception.class)
    public void saveSettings(Map<String, String> values) {
        if (values == null || values.isEmpty()) {
            throw new BizException("没有需要保存的配置项");
        }
        int saved = 0;
        for (Map.Entry<String, String> entry : values.entrySet()) {
            String key = entry.getKey();
            if (!KEY_NAMES.containsKey(key)) {
                // 白名单外静默跳过，避免越权写入其他业务参数
                log.warn("站点设置忽略非白名单键: {}", key);
                continue;
            }
            String value = entry.getValue();
            if (value == null) {
                continue;
            }
            value = value.trim();
            if (value.length() > MAX_VALUE_LENGTH) {
                throw new BizException(KEY_NAMES.get(key) + "内容过长，最多 " + MAX_VALUE_LENGTH + " 个字符");
            }
            upsert(key, value);
            saved++;
        }
        if (saved == 0) {
            throw new BizException("没有需要保存的配置项");
        }
        log.info("站点设置已保存 {} 项", saved);
    }

    private void upsert(String key, String value) {
        SysConfig existing = configMapper.selectOne(Wrappers.<SysConfig>lambdaQuery()
                .eq(SysConfig::getTenantId, PLATFORM_TENANT_ID)
                .eq(SysConfig::getConfigKey, key)
                .last("LIMIT 1"));
        if (existing == null) {
            SysConfig row = new SysConfig();
            row.setTenantId(PLATFORM_TENANT_ID);
            row.setConfigName(KEY_NAMES.get(key));
            row.setConfigKey(key);
            row.setConfigValue(value);
            row.setValueType("string");
            row.setIsSensitive(0);
            row.setStatus(1);
            row.setRemark("站点设置（管理端「站点设置」页面维护）");
            row.setCreateTime(LocalDateTime.now());
            configMapper.insert(row);
            return;
        }
        existing.setConfigValue(value);
        existing.setStatus(1);
        existing.setIsSensitive(0);
        if (!StringUtils.hasText(existing.getConfigName())) {
            existing.setConfigName(KEY_NAMES.get(key));
        }
        existing.setUpdateTime(LocalDateTime.now());
        configMapper.updateById(existing);
    }
}
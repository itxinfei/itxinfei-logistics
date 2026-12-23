package com.itxinfei.logistics.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.itxinfei.logistics.entity.ChargeRule;
import com.itxinfei.logistics.mapper.ChargeRuleMapper;
import com.itxinfei.logistics.service.impl.ReloadDroolsRulesService;
import com.itxinfei.logistics.common.utils.PageQuery;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 计费规则维护（管理端）：CRUD + 保存即热重载 Drools 容器。
 *
 * <p>口径：{@code oms_charge_rule} 为平台级规则表（{@code tenant_id=0} 系统默认），
 * 查询显式带 {@code tenant_id = 0}；新增由表默认值落 0。规则脚本编译失败时
 * Drools 容器置空、自动计费降级，保存接口把编译结果原样返回给前端，避免"保存成功但计费不生效"的黑箱。</p>
 */
@Slf4j
@Service
public class ChargeRuleService {

    /** 平台级规则租户 ID */
    private static final long PLATFORM_TENANT_ID = 0L;

    /** 列表页脚本预览长度（mediumtext 全文只走详情接口，避免列表拉爆带宽） */
    private static final int PREVIEW_LENGTH = 120;

    @Autowired
    private ChargeRuleMapper chargeRuleMapper;

    @Autowired
    private ReloadDroolsRulesService reloadDroolsRulesService;

    /**
     * 分页查询（不含脚本全文，仅给预览与长度）
     */
    public Page<Map<String, Object>> page(Integer page, Integer pageSize, String ruleKey, String keyword) {
        int current = page == null || page < 1 ? 1 : page;
        int size = pageSize == null || pageSize < 1 ? 10 : Math.min(pageSize, 100);
        QueryWrapper<ChargeRule> wrapper = new QueryWrapper<>();
        wrapper.eq("tenant_id", PLATFORM_TENANT_ID);
        if (StringUtils.isNotBlank(ruleKey)) {
            wrapper.eq("rule_key", ruleKey.trim());
        }
        if (StringUtils.isNotBlank(keyword)) {
            String kw = keyword.trim();
            wrapper.and(w -> w.like("rule_key", kw).or().like("version", kw));
        }
        wrapper.orderByDesc("update_time").orderByDesc("id");
        Page<ChargeRule> p = chargeRuleMapper.selectPage(new Page<>(PageQuery.normalizePage(current, size), PageQuery.normalizeSize(current, size)), wrapper);

        List<Map<String, Object>> rows = p.getRecords().stream().map(this::toSummary).toList();
        Page<Map<String, Object>> out = new Page<>(p.getCurrent(), p.getSize(), p.getTotal());
        out.setRecords(rows);
        return out;
    }

    /** 详情（含脚本全文，供编辑） */
    public ChargeRule detail(Long id) {
        QueryWrapper<ChargeRule> wrapper = new QueryWrapper<>();
        wrapper.eq("tenant_id", PLATFORM_TENANT_ID).eq("id", id);
        return chargeRuleMapper.selectOne(wrapper);
    }

    /**
     * 新增 / 修改并热重载。
     *
     * @return {@code saved=true} 保存结果；{@code reloaded} Drools 容器是否重建成功；
     *         {@code message} 编译失败原因（reloaded=false 时非空）
     */
    public Map<String, Object> save(ChargeRule rule, Long operator) {
        if (rule == null || StringUtils.isBlank(rule.getRuleKey()) || StringUtils.isBlank(rule.getVersion())
                || StringUtils.isBlank(rule.getContent())) {
            throw new IllegalArgumentException("规则标识、版本、规则脚本均不能为空");
        }
        rule.setRuleKey(rule.getRuleKey().trim());
        rule.setVersion(rule.getVersion().trim());
        if (rule.getStatus() == null) {
            rule.setStatus(1);
        }
        rule.setUpdateBy(operator);
        rule.setUpdateTime(LocalDateTime.now());

        ChargeRule before = null;
        if (rule.getId() == null) {
            rule.setCreateBy(operator);
            rule.setCreateTime(LocalDateTime.now());
            try {
                chargeRuleMapper.insert(rule);
            } catch (DuplicateKeyException e) {
                // uk_tenant_key_version：并发新增同 ruleKey+version，转业务提示而不是 500
                log.info("计费规则并发保存触发唯一键: ruleKey={}, version={}", rule.getRuleKey(), rule.getVersion());
                throw new IllegalArgumentException("该规则标识+版本已存在：" + rule.getRuleKey() + " / " + rule.getVersion());
            }
        } else {
            before = detail(rule.getId());
            if (before == null) {
                throw new IllegalArgumentException("规则不存在或已删除");
            }
            try {
                chargeRuleMapper.updateById(rule);
            } catch (DuplicateKeyException e) {
                // 修改后 ruleKey/version 与另一条撞键，同样转业务提示
                log.info("计费规则修改撞已有唯一键: id={}, ruleKey={}, version={}",
                        rule.getId(), rule.getRuleKey(), rule.getVersion());
                throw new IllegalArgumentException("该规则标识+版本已被其他规则占用：" + rule.getRuleKey() + " / " + rule.getVersion());
            }
        }

        boolean reloaded = reloadDroolsRulesService.reload();

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", String.valueOf(rule.getId()));
        if (reloaded) {
            result.put("saved", true);
            result.put("reloaded", true);
            result.put("message", "已保存并生效");
            return result;
        }

        // 编译失败：回滚本次写入，避免坏脚本留在库里，导致下次服务重启时容器加载失败、自动计费降级
        if (before == null) {
            chargeRuleMapper.deleteById(rule.getId());
        } else {
            chargeRuleMapper.updateById(before);
        }
        reloadDroolsRulesService.reload();
        result.put("saved", false);
        result.put("reloaded", false);
        result.put("message", "规则脚本编译失败，已回滚为上一版，当前仍按原规则计价；请修正脚本后重新保存");
        return result;
    }

    /** 逻辑删除并热重载 */
    public boolean delete(Long id) {
        if (detail(id) == null) {
            return false;
        }
        chargeRuleMapper.deleteById(id);
        reloadDroolsRulesService.reload();
        return true;
    }

    /** 手动重载（改库后不重启服务生效） */
    public boolean reload() {
        return reloadDroolsRulesService.reload();
    }

    private Map<String, Object> toSummary(ChargeRule rule) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", String.valueOf(rule.getId()));
        row.put("ruleKey", rule.getRuleKey());
        row.put("version", rule.getVersion());
        row.put("status", rule.getStatus());
        row.put("contentPreview", preview(rule.getContent()));
        row.put("contentLength", rule.getContent() == null ? 0 : rule.getContent().length());
        row.put("updateTime", rule.getUpdateTime());
        return row;
    }

    private String preview(String content) {
        if (content == null) {
            return "";
        }
        String flat = content.replaceAll("\\s+", " ").trim();
        return flat.length() <= PREVIEW_LENGTH ? flat : flat.substring(0, PREVIEW_LENGTH) + "…";
    }
}
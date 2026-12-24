package com.itxinfei.logistics.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.itxinfei.logistics.DTO.OrderDTO;
import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.entity.MessageTemplate;
import com.itxinfei.logistics.mapper.MessageTemplateMapper;
import com.itxinfei.logistics.common.utils.PageQuery;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 消息/面单模板服务（P2-2）：后台维护 + 业务侧按编码渲染。
 *
 * <p>渲染约定：正文里的 {@code ${key}} 由调用方传入的变量表替换，缺失变量按空串处理并记 debug 日志。
 * 模板不存在、被停用或已删除时 {@link #render} 返回 {@code null}，调用方用
 * {@link #renderOrDefault} 回落代码内置文案——后台改错/停用不会让通知链路哑掉。</p>
 *
 * <p>热生效：模板表在本地缓存 {@value #CACHE_TTL_MILLIS} 毫秒，保存与删除会立即清缓存；
 * 多实例部署时最多滞后一个 TTL，不需要重启服务。</p>
 */
@Slf4j
@Service
public class MessageTemplateService {

    /** 模板缓存有效期（毫秒），多实例下配置生效的最大滞后时间 */
    private static final long CACHE_TTL_MILLIS = 15_000L;

    /** 变量占位：${name} */
    private static final Pattern PLACEHOLDER = Pattern.compile("\\$\\{\\s*([A-Za-z0-9_]+)\\s*}");

    /** 预计送达时间展示格式 */
    private static final java.time.format.DateTimeFormatter ETA_FORMATTER =
            java.time.format.DateTimeFormatter.ofPattern("MM-dd HH:mm");

    /** 单条正文长度上限，防误粘贴超长内容把短信网关打挂 */
    private static final int CONTENT_MAX_LENGTH = 2000;

    @Autowired
    private MessageTemplateMapper messageTemplateMapper;

    /** 启用模板快照（tpl_code -> content），只读缓存 */
    private volatile Map<String, String> contentCache = Collections.emptyMap();

    /** 缓存过期时间戳 */
    private volatile long cacheExpireAt = 0L;

    // ============================ 管理端 CRUD ============================

    /** 分页查询（列表不返回正文全文，只给摘要与长度，避免拉爆带宽） */
    public Page<Map<String, Object>> page(Integer page, Integer pageSize, String keyword, String scene) {
        int current = page == null || page < 1 ? 1 : page;
        int size = pageSize == null || pageSize < 1 ? 10 : Math.min(pageSize, 100);
        QueryWrapper<MessageTemplate> wrapper = new QueryWrapper<>();
        if (StringUtils.isNotBlank(scene)) {
            wrapper.eq("tpl_scene", scene.trim());
        }
        if (StringUtils.isNotBlank(keyword)) {
            String kw = keyword.trim();
            wrapper.and(w -> w.like("tpl_code", kw).or().like("tpl_name", kw).or().like("content", kw));
        }
        wrapper.orderByAsc("tpl_scene").orderByAsc("tpl_code");
        Page<MessageTemplate> p = messageTemplateMapper.selectPage(new Page<>(PageQuery.normalizePage(current, size), PageQuery.normalizeSize(current, size)), wrapper);

        List<Map<String, Object>> rows = p.getRecords().stream().map(this::toSummary).toList();
        Page<Map<String, Object>> out = new Page<>(p.getCurrent(), p.getSize(), p.getTotal());
        out.setRecords(rows);
        return out;
    }

    /** 详情（含正文全文，供编辑） */
    public MessageTemplate detail(Long id) {
        if (id == null) {
            throw new IllegalArgumentException("模板ID不能为空");
        }
        MessageTemplate tpl = messageTemplateMapper.selectById(id);
        if (tpl == null) {
            throw new IllegalArgumentException("模板不存在或已删除: " + id);
        }
        return tpl;
    }

    /**
     * 新增 / 修改。
     *
     * @return 保存后的模板
     */
    public MessageTemplate save(MessageTemplate tpl, Long operator) {
        if (tpl == null || StringUtils.isBlank(tpl.getTplCode()) || StringUtils.isBlank(tpl.getContent())) {
            throw new IllegalArgumentException("模板编码与模板正文不能为空");
        }
        tpl.setTplCode(tpl.getTplCode().trim());
        if (StringUtils.isBlank(tpl.getTplName())) {
            tpl.setTplName(tpl.getTplCode());
        } else {
            tpl.setTplName(tpl.getTplName().trim());
        }
        if (StringUtils.isBlank(tpl.getTplScene())) {
            tpl.setTplScene(MessageTemplate.SCENE_SMS);
        }
        if (tpl.getContent().length() > CONTENT_MAX_LENGTH) {
            throw new IllegalArgumentException("模板正文超过 " + CONTENT_MAX_LENGTH + " 字，请精简后保存");
        }
        if (tpl.getStatus() == null) {
            tpl.setStatus(1);
        }
        Long tenantId = currentTenantId();

        // 编码在租户内唯一：新增查重、修改排除自身
        QueryWrapper<MessageTemplate> dup = new QueryWrapper<>();
        dup.eq("tpl_code", tpl.getTplCode());
        if (tpl.getId() != null) {
            dup.ne("id", tpl.getId());
        }
        if (messageTemplateMapper.selectCount(dup) > 0) {
            throw new IllegalArgumentException("模板编码已存在: " + tpl.getTplCode());
        }

        tpl.setUpdateBy(operator);
        tpl.setUpdateTime(LocalDateTime.now());
        if (tpl.getId() == null) {
            tpl.setCreateBy(operator);
            tpl.setCreateTime(LocalDateTime.now());
            tpl.setTenantId(tenantId);
            try {
                messageTemplateMapper.insert(tpl);
            } catch (DuplicateKeyException e) {
                // 并发新增撞 uk_tpl_code：按「编码已存在」返回业务提示，不抛 500
                throw new IllegalArgumentException("模板编码已存在: " + tpl.getTplCode());
            }
        } else {
            MessageTemplate exist = messageTemplateMapper.selectById(tpl.getId());
            if (exist == null) {
                throw new IllegalArgumentException("模板不存在或已删除: " + tpl.getId());
            }
            try {
                messageTemplateMapper.updateById(tpl);
            } catch (DuplicateKeyException e) {
                // 并发改编码撞 uk_tpl_code：说明该编码已被其他模板占用
                throw new IllegalArgumentException("模板编码已存在: " + tpl.getTplCode());
            }
        }
        invalidateCache();
        log.info("[消息模板] 保存成功: code={}, id={}, operator={}", tpl.getTplCode(), tpl.getId(), operator);
        return tpl;
    }

    /** 逻辑删除（删除后业务侧回落内置文案） */
    public void delete(Long id, Long operator) {
        if (id == null) {
            throw new IllegalArgumentException("模板ID不能为空");
        }
        MessageTemplate exist = messageTemplateMapper.selectById(id);
        if (exist == null) {
            throw new IllegalArgumentException("模板不存在或已删除: " + id);
        }
        messageTemplateMapper.deleteById(id);
        invalidateCache();
        log.info("[消息模板] 删除: id={}, code={}, operator={}", id, exist.getTplCode(), operator);
    }

    // ============================ 业务侧渲染 ============================

    /**
     * 按模板编码渲染正文。
     *
     * @param code 模板编码（如 {@code order.signed}）
     * @param vars 变量表
     * @return 渲染结果；模板缺失/停用返回 {@code null}
     */
    public String render(String code, Map<String, String> vars) {
        if (StringUtils.isBlank(code)) {
            return null;
        }
        String tpl = loadContentCache().get(code.trim());
        if (StringUtils.isBlank(tpl)) {
            log.debug("[消息模板] 未配置启用模板，回落内置文案: code={}", code);
            return null;
        }
        return substitute(tpl, vars);
    }

    /**
     * 渲染并回落：模板不可用时用 {@code fallback} 原文发出去。
     */
    public String renderOrDefault(String code, Map<String, String> vars, String fallback) {
        String rendered = render(code, vars);
        return StringUtils.isNotBlank(rendered) ? rendered : fallback;
    }

    /**
     * 预览：把给定正文按变量表渲染，供后台编辑页实时看效果（不落库、不发送）。
     */
    public String preview(String content, Map<String, String> vars) {
        if (StringUtils.isBlank(content)) {
            return "";
        }
        return substitute(content, vars);
    }

    /** 变量占位替换：缺失变量按空串处理 */
    public String substitute(String content, Map<String, String> vars) {
        if (StringUtils.isBlank(content)) {
            return content;
        }
        Map<String, String> safe = vars == null ? Collections.emptyMap() : vars;
        Matcher m = PLACEHOLDER.matcher(content);
        StringBuilder sb = new StringBuilder(content.length());
        while (m.find()) {
            String key = m.group(1);
            String val = safe.get(key);
            if (val == null) {
                log.debug("[消息模板] 变量缺失，按空串处理: ${}", key);
                val = "";
            }
            m.appendReplacement(sb, Matcher.quoteReplacement(val));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    /**
     * 订单类模板变量：运单号/收件人/寄件人/预计送达，供短信监听器统一取用。
     */
    public Map<String, String> buildOrderVars(OrderDTO order) {
        Map<String, String> vars = new HashMap<>(8);
        if (order == null) {
            return vars;
        }
        vars.put("orderNo", nullToEmpty(order.getId()));
        vars.put("receiverName", nullToEmpty(order.getReceiverName()));
        vars.put("senderName", nullToEmpty(order.getSenderName()));
        vars.put("eta", order.getEstimatedArrivalTime() == null ? ""
                : order.getEstimatedArrivalTime().format(ETA_FORMATTER));
        return vars;
    }

    private static String nullToEmpty(String v) {
        return v == null ? "" : v;
    }

    // ============================ 内部 ============================

    /** 读取启用模板缓存（过期则回源） */
    private Map<String, String> loadContentCache() {
        long now = System.currentTimeMillis();
        if (now < cacheExpireAt && !contentCache.isEmpty()) {
            return contentCache;
        }
        QueryWrapper<MessageTemplate> wrapper = new QueryWrapper<>();
        wrapper.eq("status", 1).select("tpl_code", "content");
        List<MessageTemplate> list = messageTemplateMapper.selectList(wrapper);
        Map<String, String> map = new HashMap<>(Math.max(8, list.size() * 2));
        for (MessageTemplate tpl : list) {
            map.put(tpl.getTplCode(), tpl.getContent());
        }
        contentCache = Collections.unmodifiableMap(map);
        cacheExpireAt = now + CACHE_TTL_MILLIS;
        log.debug("[消息模板] 缓存刷新完成: {} 条启用模板", map.size());
        return contentCache;
    }

    /** 保存/删除后立刻失效，保证本实例改完即生效 */
    public void invalidateCache() {
        contentCache = Collections.emptyMap();
        cacheExpireAt = 0L;
    }

    /** 当前租户：管理端请求头优先，缺失按平台租户 1 落库 */
    private Long currentTenantId() {
        Long tid = TenantContextHolder.getTenantId();
        return tid == null ? 1L : tid;
    }

    /** 列表摘要：正文只留前 60 字与总长度 */
    private Map<String, Object> toSummary(MessageTemplate tpl) {
        Map<String, Object> row = new java.util.LinkedHashMap<>();
        row.put("id", tpl.getId());
        row.put("tplCode", tpl.getTplCode());
        row.put("tplName", tpl.getTplName());
        row.put("tplScene", tpl.getTplScene());
        row.put("title", tpl.getTitle());
        String content = tpl.getContent() == null ? "" : tpl.getContent();
        row.put("contentLength", content.length());
        row.put("preview", content.length() > 60 ? content.substring(0, 60) + "…" : content);
        row.put("variables", tpl.getVariables());
        row.put("status", tpl.getStatus());
        row.put("remark", tpl.getRemark());
        row.put("updateTime", tpl.getUpdateTime());
        return row;
    }
}
package com.itxinfei.logistics.auth.service.v1;

import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.itxinfei.logistics.auth.common.BizException;
import com.itxinfei.logistics.auth.common.v1.PageResult;
import com.itxinfei.logistics.auth.config.CacheConfig;
import com.itxinfei.logistics.common.config.dynamic.DynamicConfigService;
import com.itxinfei.logistics.auth.entity.RoleMenu;
import com.itxinfei.logistics.auth.entity.SysMenu;
import com.itxinfei.logistics.auth.entity.WfFormData;
import com.itxinfei.logistics.auth.entity.WfFormDefinition;
import com.itxinfei.logistics.auth.entity.WfDefinition;
import com.itxinfei.logistics.auth.mapper.RoleMenuMapper;
import com.itxinfei.logistics.auth.mapper.SysMenuMapper;
import com.itxinfei.logistics.auth.mapper.WfFormDataMapper;
import com.itxinfei.logistics.auth.mapper.WfFormDefinitionMapper;
import com.itxinfei.logistics.auth.mapper.WfDefinitionMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 动态表单服务（《113》）：定义 CRUD/发布、渲染（登录 + 匿名公开）、提交数据（版本快照）、
 * 发布向导菜单生成。契约唯一真源为前端 {@code api/form}，本类 18 端点一一对应。
 *
 * <p>业务决策不硬编码（《113》§5）：AI 生成开关、匿名提交限流阈值、payload 上限均走
 * {@link DynamicConfigService}（sys_config 热生效，安全侧默认值）。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FormsService {

    /** 平台级授权数据固定租户 0（sys_role_menu 在租户插件忽略名单内，insert 不会自动补列） */
    private static final long PLATFORM_TENANT_ID = 0L;

    private static final int STATUS_DRAFT = 0;
    private static final int STATUS_PUBLISHED = 1;
    private static final int STATUS_DISABLED = -1;

    private final WfFormDefinitionMapper definitionMapper;
    private final WfFormDataMapper dataMapper;
    private final WfDefinitionMapper wfDefinitionMapper;
    private final SysMenuMapper menuMapper;
    private final RoleMenuMapper roleMenuMapper;
    private final DynamicConfigService dynamicConfig;

    // ==================== 匿名提交限流（Q-X62：进程内计数改 Redis 共享计数） ====================

    /** 计数 key 前缀（与网关 xinfei:rl:* 分开命名空间，互不干扰） */
    private static final String PUBLIC_SUBMIT_KEY_PREFIX = "xinfei:forms:public-submit:";
    /** 计数窗口 TTL：60s 窗口 + 10s 冗余，避免计数 key 无 TTL 把某 IP 永久锁死 */
    private static final long PUBLIC_SUBMIT_TTL_SECONDS = 70L;
    /**
     * 原子自增并保证计数 key 必有 TTL（INCR 后 TTL&lt;0 则补设过期）：与网关
     * {@code RateLimitFilter#INCR_ENSURE_TTL} 同语义，杜绝计数只增不减导致永久 429。
     */
    private static final RedisScript<Long> INCR_ENSURE_TTL = new DefaultRedisScript<>(
            "local c = redis.call('INCR', KEYS[1]); "
          + "if redis.call('TTL', KEYS[1]) < 0 then redis.call('EXPIRE', KEYS[1], ARGV[1]) end; "
          + "return c;", Long.class);

    private final StringRedisTemplate redisTemplate;

    // ==================== 定义 ====================

    /** 分页列表（不含 form_json 大字段） */
    public PageResult<Map<String, Object>> page(long pageNum, long pageSize, String keywords,
                                                Integer status, String category) {
        long page = Math.max(pageNum, 1);
        long size = Math.min(Math.max(pageSize, 1), 100);
        Long total = definitionMapper.selectCount(Wrappers.<WfFormDefinition>lambdaQuery()
                .and(keywords != null && !keywords.isBlank(), w -> w
                        .like(WfFormDefinition::getFormName, keywords)
                        .or().like(WfFormDefinition::getFormKey, keywords))
                .eq(status != null, WfFormDefinition::getStatus, status)
                .eq(category != null && !category.isBlank(), WfFormDefinition::getCategory, category));
        List<WfFormDefinition> rows = definitionMapper.selectList(Wrappers.<WfFormDefinition>lambdaQuery()
                .select(WfFormDefinition::getId, WfFormDefinition::getFormKey, WfFormDefinition::getFormName,
                        WfFormDefinition::getDescription, WfFormDefinition::getStatus, WfFormDefinition::getVersion,
                        WfFormDefinition::getIsPublic, WfFormDefinition::getCategory, WfFormDefinition::getCreateTime)
                .and(keywords != null && !keywords.isBlank(), w -> w
                        .like(WfFormDefinition::getFormName, keywords)
                        .or().like(WfFormDefinition::getFormKey, keywords))
                .eq(status != null, WfFormDefinition::getStatus, status)
                .eq(category != null && !category.isBlank(), WfFormDefinition::getCategory, category)
                .orderByDesc(WfFormDefinition::getUpdateTime)
                .last("LIMIT " + (page - 1) * size + "," + size));
        List<Map<String, Object>> items = rows.stream().map(d -> Map.<String, Object>of(
                "id", String.valueOf(d.getId()),
                "formKey", d.getFormKey(),
                "formName", d.getFormName(),
                "description", d.getDescription() == null ? "" : d.getDescription(),
                "status", d.getStatus(),
                "version", d.getVersion(),
                "isPublic", d.getIsPublic(),
                "category", d.getCategory(),
                "createTime", d.getCreateTime() == null ? "" : d.getCreateTime().toString()
        )).toList();
        return new PageResult<>(items, total == null ? 0 : total);
    }

    /** 工作流设计器表单下拉：仅已发布 workflow 类 */
    public List<Map<String, Object>> workflowOptions() {
        return definitionMapper.selectList(Wrappers.<WfFormDefinition>lambdaQuery()
                        .select(WfFormDefinition::getId, WfFormDefinition::getFormKey, WfFormDefinition::getFormName)
                        .eq(WfFormDefinition::getStatus, STATUS_PUBLISHED)
                        .eq(WfFormDefinition::getCategory, "workflow"))
                .stream().map(d -> Map.<String, Object>of(
                        "value", d.getFormKey(),
                        "label", d.getFormName()
                )).toList();
    }

    /** 编辑回显（含 form_json/options_json 大字段） */
    public Map<String, Object> formData(Long id) {
        WfFormDefinition d = require(id);
        Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("id", String.valueOf(d.getId()));
        m.put("formKey", d.getFormKey());
        m.put("formName", d.getFormName());
        m.put("description", d.getDescription() == null ? "" : d.getDescription());
        m.put("formJson", d.getFormJson());
        m.put("optionsJson", d.getOptionsJson());
        m.put("isPublic", d.getIsPublic());
        m.put("category", d.getCategory());
        return m;
    }

    /** 新增（草稿，version=1） */
    public String create(Map<String, Object> body) {
        String formKey = str(body.get("formKey"));
        String formName = str(body.get("formName"));
        String formJson = str(body.get("formJson"));
        if (formName == null || formName.isBlank()) {
            throw new BizException("表单名称不能为空");
        }
        if (formKey == null || !formKey.matches("[A-Za-z][A-Za-z0-9_]{1,79}")) {
            throw new BizException("表单标识须以字母开头，仅含字母/数字/下划线，2~80 字符");
        }
        Long exists = definitionMapper.selectCount(Wrappers.<WfFormDefinition>lambdaQuery()
                .eq(WfFormDefinition::getFormKey, formKey));
        if (exists != null && exists > 0) {
            throw new BizException("表单标识已存在：" + formKey);
        }
        WfFormDefinition d = new WfFormDefinition();
        d.setFormKey(formKey);
        d.setFormName(formName.trim());
        d.setDescription(str(body.get("description")));
        d.setFormJson(formJson == null || formJson.isBlank() ? "[]" : formJson);
        d.setOptionsJson(str(body.get("optionsJson")));
        d.setStatus(STATUS_DRAFT);
        d.setVersion(1);
        d.setIsPublic(intVal(body.get("isPublic"), 0));
        String category = str(body.get("category"));
        d.setCategory(category == null || category.isBlank() ? "normal" : category);
        LocalDateTime now = LocalDateTime.now();
        d.setCreateBy(StpUtil.getLoginIdAsLong());
        d.setCreateTime(now);
        d.setUpdateBy(d.getCreateBy());
        d.setUpdateTime(now);
        try {
            definitionMapper.insert(d);
        } catch (DuplicateKeyException e) {
            // 并发新建撞 uk_form_key：按「标识已存在」返回业务提示，不抛 500
            throw new BizException("表单标识已存在：" + formKey);
        }
        return String.valueOf(d.getId());
    }

    /** 编辑（formKey 不可改；每次保存 version+1） */
    public void update(Long id, Map<String, Object> body) {
        WfFormDefinition d = require(id);
        String formName = str(body.get("formName"));
        if (formName != null && !formName.isBlank()) {
            d.setFormName(formName.trim());
        }
        d.setDescription(str(body.get("description")));
        String formJson = str(body.get("formJson"));
        if (formJson != null && !formJson.isBlank()) {
            d.setFormJson(formJson);
            d.setVersion(d.getVersion() + 1);
        }
        String optionsJson = str(body.get("optionsJson"));
        if (optionsJson != null) {
            d.setOptionsJson(optionsJson);
        }
        Integer isPublic = intVal(body.get("isPublic"), null);
        if (isPublic != null) {
            d.setIsPublic(isPublic);
        }
        d.setUpdateBy(StpUtil.getLoginIdAsLong());
        d.setUpdateTime(LocalDateTime.now());
        definitionMapper.updateById(d);
    }

    /** 批量删除：被流程定义引用的已发布表单拒绝（409 语义） */
    public void deleteByIds(String ids) {
        for (String s : ids.split(",")) {
            Long id = Long.valueOf(s.trim());
            WfFormDefinition d = require(id);
            Long bound = wfDefinitionMapper.selectCount(Wrappers.<WfDefinition>lambdaQuery()
                    .eq(WfDefinition::getFormKey, d.getFormKey()));
            if (bound != null && bound > 0) {
                throw new BizException(409, "表单「" + d.getFormName() + "」已被 "
                        + bound + " 个流程定义绑定，请先解绑再删除");
            }
            definitionMapper.deleteById(id);
        }
    }

    /** 发布：草稿→已发布；规则为空拒绝 */
    public void publish(Long id) {
        WfFormDefinition d = require(id);
        if (d.getFormJson() == null || d.getFormJson().isBlank() || "[]".equals(d.getFormJson().trim())) {
            throw new BizException("表单规则为空，不能发布");
        }
        d.setStatus(STATUS_PUBLISHED);
        d.setUpdateBy(StpUtil.getLoginIdAsLong());
        d.setUpdateTime(LocalDateTime.now());
        definitionMapper.updateById(d);
    }

    /** 停用：已发布→-1 */
    public void disable(Long id) {
        WfFormDefinition d = require(id);
        d.setStatus(STATUS_DISABLED);
        d.setUpdateBy(StpUtil.getLoginIdAsLong());
        d.setUpdateTime(LocalDateTime.now());
        definitionMapper.updateById(d);
    }

    // ==================== 渲染 ====================

    /** 登录渲染：仅已发布 */
    public Map<String, Object> render(String formKey) {
        WfFormDefinition d = definitionMapper.selectOne(Wrappers.<WfFormDefinition>lambdaQuery()
                .eq(WfFormDefinition::getFormKey, formKey));
        if (d == null || d.getStatus() != STATUS_PUBLISHED) {
            throw new BizException(404, "表单不存在或未发布：" + formKey);
        }
        return renderData(d);
    }

    /** 匿名公开渲染：isPublic 总开关 + 已发布 */
    public Map<String, Object> publicRender(String formKey) {
        WfFormDefinition d = definitionMapper.selectOne(Wrappers.<WfFormDefinition>lambdaQuery()
                .eq(WfFormDefinition::getFormKey, formKey));
        if (d == null || d.getStatus() != STATUS_PUBLISHED || d.getIsPublic() == null || d.getIsPublic() != 1) {
            throw new BizException(404, "表单不存在或未开放公开访问");
        }
        return renderData(d);
    }

    private Map<String, Object> renderData(WfFormDefinition d) {
        return Map.of(
                "formKey", d.getFormKey(),
                "formName", d.getFormName(),
                "version", d.getVersion(),
                "formJson", d.getFormJson(),
                "optionsJson", d.getOptionsJson() == null ? "{}" : d.getOptionsJson()
        );
    }

    // ==================== 数据（版本快照） ====================

    /** 登录提交：快照 form_version/form_json/options_json */
    public void submit(String formKey, Map<String, Object> data) {
        WfFormDefinition d = requirePublished(formKey);
        insertData(d, data, null);
    }

    /** 匿名提交：isPublic 开关 + IP 限流（阈值走 sys_config，默认 10 次/分钟） */
    public void submitPublic(String formKey, String clientIp, Map<String, Object> data) {
        WfFormDefinition d = definitionMapper.selectOne(Wrappers.<WfFormDefinition>lambdaQuery()
                .eq(WfFormDefinition::getFormKey, formKey));
        if (d == null || d.getStatus() != STATUS_PUBLISHED || d.getIsPublic() == null || d.getIsPublic() != 1) {
            throw new BizException(404, "表单不存在或未开放公开提交");
        }
        int limit = dynamicConfig.getInt("form.publicSubmit.rateLimitPerMinute", 10);
        if (hitPublicSubmitLimit(clientIp, limit)) {
            throw new BizException(429, "提交过于频繁，请稍后再试");
        }
        int maxBytes = dynamicConfig.getInt("form.data.maxPayloadBytes", 65_536);
        if (data != null && data.toString().length() > maxBytes) {
            throw new BizException("表单数据超过大小限制");
        }
        insertData(d, data, null);
    }

    /**
     * 匿名提交限流判定：Redis 固定分钟桶 INCR，key={xinfei:forms:public-submit:}{ip}:{epochMinute}。
     *
     * <p>Q-X62：原实现为进程内 {@code ConcurrentHashMap} 计数，多实例各算各的（集群下实际阈值 = limit×实例数），
     * 且随窗口清空抖动；改 Redis 后全实例共享同一份计数。TTL 由 Lua 保证，杜绝计数 key 永不过期把 IP 锁死。</p>
     *
     * <p>Redis 异常时 **fail-closed**：拒绝本次匿名提交并告警（与《116》§5 Q-X62 注「防刷优先、不放行」口径一致）。
     * 与网关 {@code RateLimitFilter} 的 fail-open 不冲突：网关 fail-open 保的是整站可用性（Redis 抖动不拖垮其它接口），
     * 而匿名表单是唯一允许未登录写入的入口，源头从严，宁可 Redis 抖动时短暂拒提交，也不给灌库留窗口。</p>
     */
    private boolean hitPublicSubmitLimit(String clientIp, int limit) {
        String ip = (clientIp == null || clientIp.isBlank()) ? "unknown" : clientIp.trim();
        String bucket = PUBLIC_SUBMIT_KEY_PREFIX + ip + ":" + (System.currentTimeMillis() / 60000L);
        long hits;
        try {
            Long v = redisTemplate.execute(INCR_ENSURE_TTL, List.of(bucket),
                    String.valueOf(PUBLIC_SUBMIT_TTL_SECONDS));
            hits = v == null ? 1L : v;
        } catch (Exception e) {
            // fail-closed：计数不可信时按「可能超限」处理，拒绝本次提交
            log.error("[匿名表单] 限流计数异常，拒绝本次提交（fail-closed）: key={}, reason={}", bucket, e.getMessage());
            throw new BizException(503, "系统繁忙，请稍后再试");
        }
        return hits > limit;
    }

    /** 数据分页（不含快照大字段；formKey 可空=全量分页，《08》§二·A-2 /data/page 契约） */
    public PageResult<Map<String, Object>> dataPage(String formKey, long pageNum, long pageSize) {
        boolean filtered = formKey != null && !formKey.isBlank();
        long page = Math.max(pageNum, 1);
        long size = Math.min(Math.max(pageSize, 1), 100);
        Long total = dataMapper.selectCount(Wrappers.<WfFormData>lambdaQuery()
                .eq(filtered, WfFormData::getFormKey, formKey));
        List<WfFormData> rows = dataMapper.selectList(Wrappers.<WfFormData>lambdaQuery()
                .select(WfFormData::getId, WfFormData::getFormVersion, WfFormData::getDataJson,
                        WfFormData::getCreateBy, WfFormData::getCreateTime)
                .eq(filtered, WfFormData::getFormKey, formKey)
                .orderByDesc(WfFormData::getCreateTime)
                .last("LIMIT " + (page - 1) * size + "," + size));
        List<Map<String, Object>> items = rows.stream().map(r -> {
            Map<String, Object> m = Map.of(
                    "id", String.valueOf(r.getId()),
                    "formVersion", r.getFormVersion(),
                    "dataJson", r.getDataJson(),
                    "createTime", r.getCreateTime() == null ? "" : r.getCreateTime().toString()
            );
            return m;
        }).toList();
        return new PageResult<>(items, total == null ? 0 : total);
    }

    /** 数据详情：含提交时版本快照（回显只读） */
    public Map<String, Object> dataDetail(String formKey, Long dataId) {
        WfFormData r = dataMapper.selectById(dataId);
        if (r == null || !r.getFormKey().equals(formKey)) {
            throw new BizException(404, "表单数据不存在");
        }
        Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("id", String.valueOf(r.getId()));
        m.put("formVersion", r.getFormVersion());
        m.put("dataJson", r.getDataJson());
        m.put("formJson", r.getFormJson());
        m.put("optionsJson", r.getOptionsJson());
        m.put("createBy", r.getCreateBy() == null ? null : String.valueOf(r.getCreateBy()));
        m.put("createTime", r.getCreateTime() == null ? "" : r.getCreateTime().toString());
        return m;
    }

    /** 批量删除数据 */
    public void deleteData(String formKey, String ids) {
        for (String s : ids.split(",")) {
            Long id = Long.valueOf(s.trim());
            WfFormData r = dataMapper.selectById(id);
            if (r != null && r.getFormKey().equals(formKey)) {
                dataMapper.deleteById(id);
            }
        }
    }

    // ==================== 发布向导菜单 ====================

    /** 回显已生成的入口菜单（无则 null） */
    public Map<String, Object> getMenu(Long formId) {
        WfFormDefinition d = require(formId);
        SysMenu menu = menuMapper.selectOne(Wrappers.<SysMenu>lambdaQuery()
                .eq(SysMenu::getComponent, "dynamic-form/render/" + d.getFormKey())
                .last("LIMIT 1"));
        if (menu == null) {
            return null;
        }
        List<Long> roleIds = roleMenuMapper.selectList(Wrappers.<RoleMenu>lambdaQuery()
                        .eq(RoleMenu::getMenuId, menu.getId()))
                .stream().map(RoleMenu::getRoleId).toList();
        Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("menuId", String.valueOf(menu.getId()));
        m.put("menuName", menu.getName());
        m.put("parentId", String.valueOf(menu.getParentId()));
        m.put("roleIds", roleIds.stream().map(String::valueOf).toList());
        return m;
    }

    /** 生成/更新入口菜单（事务：建目录「表单中心」→ 建/更 M 菜单 → 角色授权） */
    /** 保存表单菜单：会改写 sys_menu / sys_role_menu，权限链缓存必须全清 */
    @CacheEvict(value = {CacheConfig.CACHE_PERMS, CacheConfig.CACHE_ROLES,
            CacheConfig.CACHE_AUTH_MENU_IDS, CacheConfig.CACHE_SUPER_ADMIN}, allEntries = true)
    @Transactional(rollbackFor = Exception.class)
    public void saveMenu(Long formId, Map<String, Object> body) {
        WfFormDefinition d = require(formId);
        String menuName = str(body.get("menuName"));
        if (menuName == null || menuName.isBlank()) {
            throw new BizException("菜单名称不能为空");
        }
        Long parentId = parseLong(body.get("parentId"));
        if (parentId == null || parentId <= 0) {
            parentId = ensureFormCenterDir();
        }
        String component = "dynamic-form/render/" + d.getFormKey();
        SysMenu menu = menuMapper.selectOne(Wrappers.<SysMenu>lambdaQuery()
                .eq(SysMenu::getComponent, component).last("LIMIT 1"));
        LocalDateTime now = LocalDateTime.now();
        if (menu == null) {
            menu = new SysMenu();
            menu.setParentId(parentId);
            menu.setType("M");
            menu.setComponent(component);
            menu.setPath("/form/" + d.getFormKey());
            menu.setRouteName("FormRender_" + d.getFormKey());
            menu.setPerm("");
            menu.setVisible(1);
            menu.setStatus(1);
            menu.setKeepAlive(0);
            menu.setDeleted(0);
            menu.setName(menuName.trim());
            menu.setCreateBy(StpUtil.getLoginIdAsLong());
            menu.setCreateTime(now);
            menuMapper.insert(menu);
        } else {
            menu.setName(menuName.trim());
            menu.setParentId(parentId);
            menu.setUpdateBy(StpUtil.getLoginIdAsLong());
            menu.setUpdateTime(now);
            menuMapper.updateById(menu);
        }
        // 角色授权：roleIds 空则仅超管可见（超管隐式全权，无需插 sys_role_menu）
        Object roleIdsObj = body.get("roleIds");
        if (roleIdsObj instanceof List<?> roleList) {
            roleMenuMapper.delete(Wrappers.<RoleMenu>lambdaQuery().eq(RoleMenu::getMenuId, menu.getId()));
            for (Object r : roleList) {
                Long roleId = parseLong(r);
                if (roleId == null || roleId <= 0) {
                    continue;
                }
                RoleMenu rm = new RoleMenu();
                rm.setTenantId(PLATFORM_TENANT_ID);
                rm.setRoleId(roleId);
                rm.setMenuId(menu.getId());
                try {
                    roleMenuMapper.insert(rm);
                } catch (DuplicateKeyException e) {
                    // uk_role_menu：roleIds 重复或并发授权时对方已写入，重复即幂等成功
                    log.info("表单菜单角色关联并发写入触发唯一键（已存在，跳过）: menuId={}, roleId={}", menu.getId(), roleId);
                }
            }
        }
    }

    /** 默认目录「表单中心」：无则挂在根（parent_id=0）下创建 */
    private Long ensureFormCenterDir() {
        SysMenu dir = menuMapper.selectOne(Wrappers.<SysMenu>lambdaQuery()
                .eq(SysMenu::getName, "表单中心").eq(SysMenu::getType, "C").last("LIMIT 1"));
        if (dir != null) {
            return dir.getId();
        }
        SysMenu dir2 = new SysMenu();
        dir2.setParentId(0L);
        dir2.setType("C");
        dir2.setName("表单中心");
        dir2.setRouteName("FormCenter");
        dir2.setPath("/form-center");
        dir2.setPerm("");
        dir2.setIcon("el-icon-Document");
        dir2.setSortValue(95);
        dir2.setVisible(1);
        dir2.setStatus(1);
        dir2.setDeleted(0);
        LocalDateTime now = LocalDateTime.now();
        dir2.setCreateBy(StpUtil.getLoginIdAsLong());
        dir2.setCreateTime(now);
        menuMapper.insert(dir2);
        return dir2.getId();
    }

    // ==================== AI 生成 ====================

    /** AI 生成表单规则：开关走 sys_config（默认关），开启后由实现方注入生成逻辑 */
    public String aiGenerate(String description) {
        boolean enabled = Boolean.parseBoolean(dynamicConfig.get("form.aiGenerate.enabled", "false"));
        if (!enabled) {
            throw new BizException(404, "AI 表单生成未开启");
        }
        throw new BizException(501, "AI 生成服务未配置实现，请联系管理员");
    }

    // ==================== 内部 ====================

    private void insertData(WfFormDefinition d, Map<String, Object> data, Long userId) {
        int maxBytes = dynamicConfig.getInt("form.data.maxPayloadBytes", 65_536);
        String json = data == null ? "{}" : data.toString();
        if (json.length() > maxBytes) {
            throw new BizException("表单数据超过大小限制");
        }
        WfFormData r = new WfFormData();
        r.setFormKey(d.getFormKey());
        r.setFormVersion(d.getVersion());
        r.setFormJson(d.getFormJson());
        r.setOptionsJson(d.getOptionsJson());
        r.setDataJson(json);
        r.setCreateBy(userId);
        r.setCreateTime(LocalDateTime.now());
        dataMapper.insert(r);
    }

    private WfFormDefinition require(Long id) {
        WfFormDefinition d = definitionMapper.selectById(id);
        if (d == null) {
            throw new BizException(404, "表单不存在");
        }
        return d;
    }

    private WfFormDefinition requirePublished(String formKey) {
        WfFormDefinition d = definitionMapper.selectOne(Wrappers.<WfFormDefinition>lambdaQuery()
                .eq(WfFormDefinition::getFormKey, formKey));
        if (d == null || d.getStatus() != STATUS_PUBLISHED) {
            throw new BizException(404, "表单不存在或未发布：" + formKey);
        }
        return d;
    }

    private static String str(Object o) {
        return o == null ? null : o.toString();
    }

    private static Integer intVal(Object o, Integer def) {
        if (o == null) return def;
        try {
            return Integer.valueOf(o.toString());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static Long parseLong(Object o) {
        if (o == null) return null;
        try {
            return Long.valueOf(o.toString());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}

package com.itxinfei.logistics.service.waybill.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.itxinfei.logistics.DTO.waybill.WaybillTemplateDto;
import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.entity.waybill.WaybillRecord;
import com.itxinfei.logistics.entity.waybill.WaybillTemplate;
import com.itxinfei.logistics.mapper.waybill.WaybillRecordMapper;
import com.itxinfei.logistics.mapper.waybill.WaybillTemplateMapper;
import com.itxinfei.logistics.service.waybill.IWaybillTemplateService;
import com.itxinfei.logistics.support.waybill.WaybillHtmlRenderer;
import com.itxinfei.logistics.support.waybill.WaybillSampleModel;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.Map;

/**
 * 电子面单模板服务实现（WD-05 /《104》§4.3）。
 *
 * <p>三条硬口径：租户隔离（tenant_id 一律取上下文）、默认模板唯一、被面单记录引用的模板不可删。
 * 保存前用 {@link WaybillHtmlRenderer#validate} 拦语法错，避免「能保存、出 PDF 才炸」。</p>
 */
@Slf4j
@Service
public class WaybillTemplateServiceImpl implements IWaybillTemplateService {

    /** 名称最大长度与 waybill_template.name VARCHAR(64) 对齐 */
    private static final int NAME_MAX_LENGTH = 64;

    private final WaybillTemplateMapper templateMapper;
    private final WaybillRecordMapper recordMapper;
    private final WaybillHtmlRenderer htmlRenderer;
    private final WaybillSampleModel sampleModel;

    public WaybillTemplateServiceImpl(WaybillTemplateMapper templateMapper,
                                      WaybillRecordMapper recordMapper,
                                      WaybillHtmlRenderer htmlRenderer,
                                      WaybillSampleModel sampleModel) {
        this.templateMapper = templateMapper;
        this.recordMapper = recordMapper;
        this.htmlRenderer = htmlRenderer;
        this.sampleModel = sampleModel;
    }

    @Override
    public IPage<WaybillTemplate> page(int page, int pageSize, String name) {
        Long tenantId = requireTenant();
        Page<WaybillTemplate> pageReq = new Page<>(Math.max(1, page), Math.max(1, pageSize));
        LambdaQueryWrapper<WaybillTemplate> wrapper = new LambdaQueryWrapper<WaybillTemplate>()
                .eq(WaybillTemplate::getTenantId, tenantId)
                .like(StringUtils.hasText(name), WaybillTemplate::getName, name)
                .orderByDesc(WaybillTemplate::getIsDefault)
                .orderByAsc(WaybillTemplate::getId);
        return templateMapper.selectPage(pageReq, wrapper);
    }

    @Override
    public WaybillTemplate getById(Long id) {
        return requireTemplate(id);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public WaybillTemplate save(WaybillTemplateDto template) {
        if (template == null) {
            throw new IllegalArgumentException("模板参数不能为空");
        }
        Long tenantId = requireTenant();
        String name = template.getName() == null ? "" : template.getName().trim();
        if (!StringUtils.hasText(name)) {
            throw new IllegalArgumentException("模板名不能为空");
        }
        if (name.length() > NAME_MAX_LENGTH) {
            throw new IllegalArgumentException("模板名最长 " + NAME_MAX_LENGTH + " 字");
        }
        if (!StringUtils.hasText(template.getHtmlContent())) {
            throw new IllegalArgumentException("模板内容不能为空");
        }
        // 纸张类型目前只有热敏 100x150（表注释口径），出现未定义值直接拒绝而不是静默改默认
        Integer paperType = template.getPaperType() == null ? WaybillTemplate.PAPER_THERMAL_100X150 : template.getPaperType();
        if (paperType != WaybillTemplate.PAPER_THERMAL_100X150) {
            throw new IllegalArgumentException("不支持的纸张类型: " + paperType);
        }
        // 语法门禁：Freemarker 结构性错误在这里就报给操作人，别等出 PDF 时才炸
        htmlRenderer.validate(template.getHtmlContent());
        assertNameUnique(tenantId, name, template.getId());

        WaybillTemplate entity = new WaybillTemplate();
        entity.setId(template.getId());
        entity.setTenantId(tenantId);
        entity.setName(name);
        entity.setPaperType(paperType);
        entity.setHtmlContent(template.getHtmlContent());
        entity.setIsDefault(Integer.valueOf(1).equals(template.getIsDefault()) ? 1 : 0);

        if (entity.getId() == null) {
            templateMapper.insert(entity);
            log.info("[面单] 新增模板: templateId={}, tenantId={}, name={}", entity.getId(), tenantId, name);
        } else {
            // 只更新可变字段；created_at/创建语义不在此变更
            templateMapper.update(entity, new LambdaUpdateWrapper<WaybillTemplate>()
                    .eq(WaybillTemplate::getId, entity.getId())
                    .eq(WaybillTemplate::getTenantId, tenantId));
            log.info("[面单] 更新模板: templateId={}, tenantId={}, name={}", entity.getId(), tenantId, name);
        }
        if (entity.getIsDefault() == 1) {
            clearOtherDefaults(tenantId, entity.getId());
        }
        return requireTemplate(entity.getId());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void remove(Long id) {
        WaybillTemplate template = requireTemplate(id);
        Long count = recordMapper.selectCount(new LambdaQueryWrapper<WaybillRecord>()
                .eq(WaybillRecord::getTenantId, template.getTenantId())
                .eq(WaybillRecord::getTemplateId, id));
        if (count != null && count > 0) {
            throw new IllegalStateException("该模板已被 " + count + " 条面单使用，请先改为其它模板再删除");
        }
        // @TableLogic：实际执行 UPDATE ... SET deleted=1
        templateMapper.deleteById(id);
        log.info("[面单] 删除模板: templateId={}, tenantId={}", id, template.getTenantId());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public WaybillTemplate setDefault(Long id) {
        WaybillTemplate template = requireTemplate(id);
        if (template.getIsDefault() != null && template.getIsDefault() == 1) {
            return template;
        }
        clearOtherDefaults(template.getTenantId(), id);
        templateMapper.update(null, new LambdaUpdateWrapper<WaybillTemplate>()
                .eq(WaybillTemplate::getId, id)
                .eq(WaybillTemplate::getTenantId, template.getTenantId())
                .set(WaybillTemplate::getIsDefault, 1));
        log.info("[面单] 设为默认模板: templateId={}, tenantId={}", id, template.getTenantId());
        return requireTemplate(id);
    }

    @Override
    public Map<String, Object> preview(String htmlContent) {
        // 预览同样过语法门禁：编辑框里没保存的模板也要先能编译
        htmlRenderer.validate(htmlContent);
        String html = htmlRenderer.render(htmlContent, sampleModel.build());
        return Map.of("html", html, "sample", Boolean.TRUE);
    }

    // ==================== 内部方法 ====================

    private WaybillTemplate requireTemplate(Long id) {
        WaybillTemplate template = templateMapper.selectById(id);
        if (template == null) {
            throw new IllegalArgumentException("面单模板不存在: id=" + id);
        }
        Long tenantId = TenantContextHolder.getTenantId();
        if (tenantId != null && !tenantId.equals(template.getTenantId())) {
            // 越权：有租户上下文但不匹配，明确失败而不是返回空让调用方误判"没有该模板"
            throw new IllegalStateException("无权访问该面单模板");
        }
        return template;
    }

    /** 同租户同名模板只允许一条（排除自身，用于保存时校验） */
    private void assertNameUnique(Long tenantId, String name, Long selfId) {
        long count = templateMapper.selectCount(new LambdaQueryWrapper<WaybillTemplate>()
                .eq(WaybillTemplate::getTenantId, tenantId)
                .eq(WaybillTemplate::getName, name)
                .ne(selfId != null, WaybillTemplate::getId, selfId));
        if (count > 0) {
            throw new IllegalArgumentException("同名模板已存在: " + name);
        }
    }

    /** 默认模板唯一：把同租户其它模板的 is_default 置 0 */
    private void clearOtherDefaults(Long tenantId, Long keepId) {
        templateMapper.update(null, new LambdaUpdateWrapper<WaybillTemplate>()
                .eq(WaybillTemplate::getTenantId, tenantId)
                .ne(WaybillTemplate::getId, keepId)
                .eq(WaybillTemplate::getIsDefault, 1)
                .set(WaybillTemplate::getIsDefault, 0));
    }

    private Long requireTenant() {
        Long tenantId = TenantContextHolder.getTenantId();
        if (tenantId == null) {
            throw new IllegalStateException("未获取到租户上下文，无法维护面单模板");
        }
        return tenantId;
    }
}

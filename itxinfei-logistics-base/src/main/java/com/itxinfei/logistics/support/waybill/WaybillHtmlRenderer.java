package com.itxinfei.logistics.support.waybill;

import freemarker.template.Configuration;
import freemarker.template.Template;
import freemarker.template.TemplateExceptionHandler;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.StringReader;
import java.io.StringWriter;
import java.util.Map;
import java.util.Set;

/**
 * 面单 HTML 渲染（Freemarker，A-5 /《104》§3.2）。
 *
 * <p>模板存于 {@code waybill_template.html_content}，模型由 {@code WaybillServiceImpl} 组装。
 * 模板里的展示值<b>已全部脱敏</b>（PI-01），这里再统一做 HTML 转义，防止地址/备注里的
 * {@code <script>} 之类内容把面单变成注入载体；白名单键（二维码 data URI、图片 URL）不转义。</p>
 */
@Slf4j
@Component
public class WaybillHtmlRenderer {

    /** 允许原样输出的键：值为 data URI / URL，不含用户可控文本 */
    private static final Set<String> RAW_KEYS = Set.of("qrCode", "signImage");

    private final Configuration configuration;

    public WaybillHtmlRenderer() {
        this.configuration = new Configuration(Configuration.VERSION_2_3_34);
        // 模板由调用方以字符串传入，不加载文件系统模板目录（避免模板文件被误当资源缺失处理）
        this.configuration.setTemplateLoader(new freemarker.cache.StringTemplateLoader());
        this.configuration.setDefaultEncoding("UTF-8");
        this.configuration.setTemplateExceptionHandler(TemplateExceptionHandler.RETHROW_HANDLER);
        this.configuration.setLogTemplateExceptions(false);
        this.configuration.setWrapUncheckedExceptions(true);
    }

    /**
     * 渲染模板。
     *
     * @param templateHtml Freemarker 模板原文
     * @param model        渲染模型（明文姓名/电话/地址必须由调用方先经 SensitiveMasker 脱敏）
     * @return 可直接打印/出 PDF 的 HTML
     */
    public String render(String templateHtml, Map<String, Object> model) {
        if (templateHtml == null || templateHtml.isEmpty()) {
            throw new IllegalArgumentException("面单模板内容为空");
        }
        try {
            Template template = new Template("waybill", new StringReader(templateHtml), configuration);
            StringWriter out = new StringWriter(4096);
            template.process(escapeModel(model), out);
            return out.toString();
        } catch (Exception e) {
            log.error("[面单] HTML 渲染失败", e);
            throw new IllegalStateException("面单 HTML 渲染失败: " + e.getMessage(), e);
        }
    }

    /**
     * 仅编译不渲染：保存模板前的语法门禁（WD-05）。
     *
     * <p>能拦住 {@code <#if>} 未闭合、{@code <#list>} 缺 {@code as} 这类结构性语法错——这类错要到真正出 PDF 时才炸，
     * 且报错点在 PDF 链路末尾，定位成本高。变量缺失/拼错拦不住（Freemarker 对未定义变量默认容忍），
     * 所以预览仍必不可少。</p>
     *
     * @param templateHtml 待校验的模板原文
     * @throws IllegalArgumentException 模板为空或语法错误（消息含 Freemarker 位置信息）
     */
    public void validate(String templateHtml) {
        if (templateHtml == null || templateHtml.isEmpty()) {
            throw new IllegalArgumentException("面单模板内容不能为空");
        }
        try {
            // 只为触发编译期解析；不 process（没有模型，process 会因缺变量报无关的错）
            new Template("waybill-validate", new StringReader(templateHtml), configuration);
        } catch (Exception e) {
            log.warn("[面单] 模板语法校验未通过: {}", e.getMessage());
            throw new IllegalArgumentException("面单模板语法错误: " + e.getMessage(), e);
        }
    }

    /**
     * 模型值 HTML 转义（白名单键除外）。数字/布尔等非字符串原样保留。
     */
    private Map<String, Object> escapeModel(Map<String, Object> model) {
        Map<String, Object> safe = new java.util.HashMap<>(model.size() * 2);
        for (Map.Entry<String, Object> entry : model.entrySet()) {
            Object value = entry.getValue();
            if (value instanceof String text && !RAW_KEYS.contains(entry.getKey())
                    && !(entry.getKey() != null && entry.getKey().endsWith("Url"))) {
                safe.put(entry.getKey(), escapeHtml(text));
            } else {
                safe.put(entry.getKey(), value);
            }
        }
        return safe;
    }

    /** 最小必要转义：& < > " '（面单是给浏览器打印/出 PDF 的可信度较低的边界，按最严处理） */
    static String escapeHtml(String text) {
        StringBuilder out = new StringBuilder(text.length() + 16);
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '&' -> out.append("&amp;");
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                case '"' -> out.append("&quot;");
                case '\'' -> out.append("&#39;");
                default -> out.append(c);
            }
        }
        return out.toString();
    }
}

package com.itxinfei.logistics.support.waybill;

import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import com.itxinfei.logistics.config.WaybillProperties;
import lombok.extern.slf4j.Slf4j;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Entities;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * 面单 HTML → PDF（openhtmltopdf + PDFBox，A-5 /《104》§3.2）。
 *
 * <p>纸张尺寸由模板 CSS 的 {@code @page} 决定（默认模板为 100mm×150mm 热敏）。</p>
 *
 * <p><b>中文字体</b>：PDFBox 不读系统字体，必须显式注入，否则中文全是方块。
 * 查找顺序：{@code xinfei.waybill.font-path} → Windows 字体目录 → Linux 常见 Noto CJK 路径。
 * 找不到时抛错说明缺什么，<b>不静默降级</b>（宁可打不出面单，也不出方块面单）。</p>
 *
 * <p><b>HTML 规整</b>：模板存在 {@code waybill_template.html_content}，是租户可改的 HTML 片段
 * （无 {@code html/head/body} 包裹、{@code <img>} 未自闭合）。openhtmltopdf 默认按 XHTML
 * 严格解析，直接喂会报「根元素后面的标记格式必须正确」，所以先用 jsoup 规范成 well-formed
 * 再渲染——避免运营改一版模板就整条 PDF 链路 503。</p>
 */
@Slf4j
@Component
public class WaybillPdfRenderer {

    /** 候选字体文件名（按优先级） */
    private static final List<String> FONT_FILE_NAMES = List.of(
            "NotoSansSC-Regular.ttf",
            "NotoSansSC-Regular.otf",
            "NotoSansSC-Medium.otf",
            "NotoSansCJK-Regular.ttc",
            "NotoSansCJKsc-Regular.otf",
            "SourceHanSansSC-Regular.otf");

    /** 候选字体目录（Windows / Linux 常见安装位置） */
    private static final List<String> FONT_DIRS = List.of(
            "C:/Windows/Fonts",
            "/usr/share/fonts/opentype/noto",
            "/usr/share/fonts/truetype/noto",
            "/usr/share/fonts/noto-cjk",
            "/usr/share/fonts/google-noto-cjk",
            "/usr/local/share/fonts",
            "/root/.fonts",
            System.getProperty("user.home") + "/.fonts");

    private final WaybillProperties properties;
    private volatile File resolvedFont;

    public WaybillPdfRenderer(WaybillProperties properties) {
        this.properties = properties;
    }

    /**
     * HTML → PDF 字节。
     */
    public byte[] render(String html) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            File font = resolveFont();
            PdfRendererBuilder builder = new PdfRendererBuilder();
            builder.withHtmlContent(toWellFormedXhtml(html), null);
            // 字体：FSSupplier 每次渲染提供独立流（openhtmltopdf 内部会关闭）
            builder.useFont(() -> openStream(font), properties.getFontFamily());
            // 纸张默认值（模板 CSS 未写 @page 时兜底）：热敏 100mm × 150mm
            builder.useDefaultPageSize(100f, 150f, PdfRendererBuilder.PageSizeUnits.MM);
            builder.toStream(out);
            builder.run();
            return out.toByteArray();
        } catch (Exception e) {
            log.error("[面单] PDF 渲染失败", e);
            throw new IllegalStateException("面单 PDF 渲染失败: " + e.getMessage(), e);
        }
    }

    /**
     * 把任意 HTML 片段规范成 openhtmltopdf 能解析的 well-formed XHTML：
     * jsoup 补齐 html/head/body、把 img/br/meta 等空标签改为自闭合，并按 xhtml 实体转义。
     */
    private static String toWellFormedXhtml(String html) {
        Document doc = Jsoup.parse(html == null ? "" : html);
        doc.outputSettings()
                .syntax(Document.OutputSettings.Syntax.xml)
                .escapeMode(Entities.EscapeMode.xhtml)
                .prettyPrint(false);
        return doc.outerHtml();
    }

    private static java.io.InputStream openStream(File font) {
        try {
            return new java.io.FileInputStream(font);
        } catch (java.io.FileNotFoundException e) {
            throw new IllegalStateException("中文字体读取失败: " + font.getAbsolutePath(), e);
        }
    }

    /**
     * 解析中文字体文件；结果缓存（启动后字体不会变）。
     */
    private File resolveFont() {
        File cached = resolvedFont;
        if (cached != null) {
            return cached;
        }
        synchronized (this) {
            if (resolvedFont != null) {
                return resolvedFont;
            }
            List<String> tried = new ArrayList<>();
            String configured = properties.getFontPath();
            if (configured != null && !configured.isBlank()) {
                File file = new File(configured);
                if (file.isFile()) {
                    resolvedFont = file;
                    log.info("[面单] 使用配置的中文字体: {}", file.getAbsolutePath());
                    return resolvedFont;
                }
                tried.add(configured + "（配置路径不存在）");
            }
            for (String dir : FONT_DIRS) {
                for (String name : FONT_FILE_NAMES) {
                    File candidate = new File(dir, name);
                    if (candidate.isFile()) {
                        resolvedFont = candidate;
                        log.info("[面单] 自动探测到中文字体: {}（如需固定可在 xinfei.waybill.font-path 指定）",
                                candidate.getAbsolutePath());
                        return resolvedFont;
                    }
                    tried.add(candidate.getAbsolutePath());
                }
            }
            throw new IllegalStateException(
                    "未找到可用的中文字体（Noto Sans SC / Noto Sans CJK），PDF 面单会渲染成方块。"
                            + "请安装免费可商用的 Noto Sans SC（OFL），或配置 xinfei.waybill.font-path。已尝试：" + tried);
        }
    }
}

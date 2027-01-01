package com.itxinfei.logistics.support.waybill;

import com.itxinfei.logistics.config.WaybillProperties;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 面单 HTML → PDF 渲染单测（A-5）。
 *
 * <p>PDFBox 必须显式注入中文字体，开发机未装 Noto Sans SC 时该用例自动跳过——
 * 不静默产出方块面单（缺字体时渲染器会直接抛错）。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-26
 */
@DisplayName("面单 PDF 渲染")
class WaybillPdfRendererTest {

    private final WaybillPdfRenderer renderer = new WaybillPdfRenderer(new WaybillProperties());

    @Test
    @DisplayName("中文面单渲染出合法 PDF（%PDF 头 + 非空）")
    void rendersChineseHtmlToPdf() {
        // 与 waybill_template 默认模板同构：无 html/head/body、img 未自闭合。
        // 这类片段直接喂 openhtmltopdf 会报「根元素后面的标记格式必须正确」，
        // 渲染器必须先经 jsoup 规范成 well-formed XHTML（本用例即守这条路径）。
        String html = """
                <style>@page { size: 100mm 150mm; margin: 4mm; }</style>
                <div class="waybill">
                  <div class="title">心飞物流 · 电子面单</div>
                  <div class="row"><span class="k">运单号</span><span class="v">WL20261226000123</span></div>
                  <div class="row"><span class="k">收件人</span><span class="v">张三丰 138****1234</span></div>
                  <div class="qr"><img src="%s" alt="orderNo"></div>
                </div>
                """.formatted(new WaybillQrCodeGenerator().dataUri("WL20261226000123"));
        byte[] pdf;
        try {
            pdf = renderer.render(html);
        } catch (IllegalStateException e) {
            // 只把「本机缺中文字体」当环境缺失；其余渲染异常必须让用例失败，不静默跳过
            if (e.getMessage() != null && e.getMessage().contains("未找到可用的中文字体")) {
                Assumptions.abort("本机未找到 Noto Sans SC 字体，跳过 PDF 渲染用例: " + e.getMessage());
                return;
            }
            throw e;
        }
        String head = new String(pdf, 0, Math.min(8, pdf.length), StandardCharsets.US_ASCII);
        assertTrue(head.startsWith("%PDF"), "必须是合法 PDF 文件头: " + head);
        assertTrue(pdf.length > 100, "PDF 内容不应为空");
    }
}

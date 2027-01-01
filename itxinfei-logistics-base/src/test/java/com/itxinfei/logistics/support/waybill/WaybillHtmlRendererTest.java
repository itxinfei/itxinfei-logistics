package com.itxinfei.logistics.support.waybill;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 面单 HTML 渲染单测（A-5 / PI-01）：模板注入防护 + 白名单键不转义 + 缺参兜底。
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-26
 */
@DisplayName("面单 HTML 渲染：转义与白名单")
class WaybillHtmlRendererTest {

    private final WaybillHtmlRenderer renderer = new WaybillHtmlRenderer();

    @Test
    @DisplayName("展示值一律 HTML 转义，杜绝地址/备注注入")
    void escapesUserControlledValues() {
        Map<String, Object> model = new HashMap<>();
        model.put("receiverName", "<script>alert(1)</script>");
        String html = renderer.render("<div>${receiverName}</div>", model);
        assertTrue(html.contains("&lt;script&gt;"), "脚本标签必须被转义: " + html);
        assertTrue(!html.contains("<script>"), "不得出现原始 script 标签: " + html);
    }

    @Test
    @DisplayName("二维码/签名图白名单键原样输出（data URI 不被转义）")
    void keepsWhitelistKeysRaw() {
        String dataUri = "data:image/png;base64,iVBORw0KGgo=";
        Map<String, Object> model = new HashMap<>();
        model.put("qrCode", dataUri);
        String html = renderer.render("<img src=\"${qrCode}\">", model);
        assertEquals("<img src=\"" + dataUri + "\">", html);
    }

    @Test
    @DisplayName("缺省占位符按 !\"\" 兜底为空，不抛异常")
    void missingPlaceholderFallsBackToEmpty() {
        String html = renderer.render("<span>${receiverAddress!\"\"}</span>", new HashMap<>());
        assertEquals("<span></span>", html);
    }

    @Test
    @DisplayName("空模板直接拒绝，不出无模板面单")
    void rejectsEmptyTemplate() {
        assertThrows(IllegalArgumentException.class, () -> renderer.render("", Map.of()));
    }
}

package com.itxinfei.logistics.util;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.common.utils.SensitiveMasker;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * BFF 结果字段脱敏工具（CMP-01③/CMP-03④：证件号展示须脱敏）。
 *
 * <p>针对「BFF 直接透传下游 Result、字段为弱类型 JSON」的列表/详情接口
 * （如承运商 page/detail 实体直出），在返回前递归把指定字段打成脱敏形态。
 * 强类型响应（如会员 MemberDTO）请直接在对象上赋值，不必走本工具。</p>
 *
 * <p>明文查看走独立 reveal 端点（单独权限码 + 审计留痕），不在本工具职责内。</p>
 *
 * <p><b>口径</b>：Jackson 统一用 3.x（{@code tools.jackson.*}），与全局序列化栈一致；
 * 此处的 mapper 只做「对象↔树」的结构搬运，不依赖任何服务的定制模块，故用独立 {@link JsonMapper}，
 * 避免与业务反序列化配置互相污染。字段名集合做去重与空白过滤，防止调用方传 null/重复项时抛 IAE。</p>
 */
public final class ResultFieldMasker {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private ResultFieldMasker() {
    }

    /**
     * 对 {@code result.data} 内递归出现的指定文本字段做证件号脱敏（原地修改 result）。
     *
     * @param result     待处理结果，data 为 null 时无操作
     * @param fieldNames 需脱敏的字段名（精确匹配 JSON key）；null/空白项被忽略
     */
    public static void maskFields(Result result, String... fieldNames) {
        if (result == null || fieldNames == null || fieldNames.length == 0) {
            return;
        }
        Object data = result.get("data");
        if (data == null) {
            return;
        }
        Set<String> fields = new HashSet<>();
        for (String name : fieldNames) {
            if (name != null && !name.isBlank()) {
                fields.add(name.trim());
            }
        }
        if (fields.isEmpty()) {
            return;
        }
        JsonNode root = MAPPER.valueToTree(data);
        walk(root, fields);
        result.put("data", MAPPER.convertValue(root, Object.class));
    }

    /** 用 Jackson 3 的 {@code properties()} 遍历（2.x 的 {@code fields()} 已不存在），只读写文本字段。 */
    private static void walk(JsonNode node, Set<String> fields) {
        if (node == null) {
            return;
        }
        if (node.isObject()) {
            ObjectNode obj = (ObjectNode) node;
            for (Map.Entry<String, JsonNode> entry : obj.properties()) {
                String name = entry.getKey();
                JsonNode value = entry.getValue();
                if (fields.contains(name) && value != null && value.isString()) {
                    obj.put(name, SensitiveMasker.maskCertNo(value.asString()));
                } else {
                    walk(value, fields);
                }
            }
        } else if (node.isArray()) {
            for (JsonNode child : node) {
                walk(child, fields);
            }
        }
    }
}

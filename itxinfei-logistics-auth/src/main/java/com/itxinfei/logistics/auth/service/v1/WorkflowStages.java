package com.itxinfei.logistics.auth.service.v1;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Data;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 审批流程「环节」工具：JSON 编解码、从 BPMN XML 提取环节、按环节生成带图形信息的 BPMN XML。
 *
 * <p>本引擎只支持线性审批（userTask 串行 + 起止事件 + 顺序流），这是业务侧真实需要的形态；
 * 分支网关/并行会签不在支持范围，遇到网关节点直接跳过（只要挂在主链上仍能串起来）。
 * BPMN 在本系统里是「给人看的图」+「环节来源」，执行完全走 {@code wf_instance.stage_index} 游标，
 * 不引入 Flowable 之类的引擎依赖。</p>
 */
public final class WorkflowStages {

    /** 流程变量：发起人（环节 assignee 可写 ${initiator} 表示回到发起人办理） */
    public static final String INITIATOR_PLACEHOLDER = "${initiator}";

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** 任意前缀的 userTask 开标签（bpmn:userTask / userTask） */
    private static final Pattern USER_TASK = Pattern.compile("<(?:\\w+:)?userTask\\b([^>]*)>", Pattern.CASE_INSENSITIVE);

    private static final Pattern ATTR_ID = Pattern.compile("\\bid\\s*=\\s*\"([^\"]*)\"");
    private static final Pattern ATTR_NAME = Pattern.compile("\\bname\\s*=\\s*\"([^\"]*)\"");
    private static final Pattern ATTR_GROUPS = Pattern.compile("\\b\\w*:?candidateGroups\\s*=\\s*\"([^\"]*)\"");
    private static final Pattern ATTR_ASSIGNEE = Pattern.compile("\\b\\w*:?assignee\\s*=\\s*\"([^\"]*)\"");

    private WorkflowStages() {
    }

    /**
     * 环节定义。
     */
    @Data
    public static class Stage {
        /** 环节 ID（BPMN 节点 ID，流程图高亮与驳回目标都用它） */
        private String nodeId;
        /** 环节名称 */
        private String nodeName;
        /** 候选角色编码列表（空 = 由发起人本人办理） */
        private List<String> roleCodes = new ArrayList<>();
        /** 是否发起人本人办理 */
        private boolean initiator;

        public Stage() {
        }

        public Stage(String nodeId, String nodeName, List<String> roleCodes, boolean initiator) {
            this.nodeId = nodeId;
            this.nodeName = nodeName;
            this.roleCodes = roleCodes == null ? new ArrayList<>() : roleCodes;
            this.initiator = initiator;
        }
    }

    /**
     * JSON 字符串 → 环节列表（空/非法一律返回空表，调用方按「未配置环节」处理）。
     */
    public static List<Stage> fromJson(String json) {
        if (json == null || json.isBlank()) {
            return new ArrayList<>();
        }
        try {
            List<Stage> list = MAPPER.readValue(json, new TypeReference<List<Stage>>() {
            });
            return list == null ? new ArrayList<>() : list;
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    /**
     * 环节列表 → JSON 字符串。
     */
    public static String toJson(List<Stage> stages) {
        try {
            return MAPPER.writeValueAsString(stages == null ? List.of() : stages);
        } catch (Exception e) {
            throw new IllegalStateException("环节定义序列化失败", e);
        }
    }

    /**
     * 从 BPMN XML 提取环节（按文档顺序 = 审批顺序）。
     *
     * <p>candidateGroups 逗号分隔为角色编码；assignee=${initiator} 视为「发起人本人办理」。</p>
     */
    public static List<Stage> fromBpmn(String xml) {
        List<Stage> stages = new ArrayList<>();
        if (xml == null || xml.isBlank()) {
            return stages;
        }
        Matcher m = USER_TASK.matcher(xml);
        int seq = 0;
        while (m.find()) {
            String attrs = m.group(1);
            String id = attr(ATTR_ID, attrs);
            if (id.isBlank()) {
                id = "usertask_" + (++seq);
            }
            String name = attr(ATTR_NAME, attrs);
            String groups = attr(ATTR_GROUPS, attrs);
            String assignee = attr(ATTR_ASSIGNEE, attrs);
            List<String> roles = new ArrayList<>();
            if (!groups.isBlank()) {
                for (String g : groups.split(",")) {
                    String s = g.trim();
                    if (!s.isEmpty()) {
                        roles.add(s);
                    }
                }
            }
            boolean initiator = INITIATOR_PLACEHOLDER.equals(assignee.trim()) || "initiator".equals(assignee.trim());
            stages.add(new Stage(id, name.isBlank() ? "审批" : name, roles, initiator));
        }
        return stages;
    }

    /**
     * 按环节生成可渲染的 BPMN 2.0 XML（含 BPMNDiagram 图形信息，bpmn-js NavigatedViewer 直接可用）。
     *
     * <p>布局：起止事件 36×36、审批节点 100×80，横向间隔 160，全部排在同一水平线。</p>
     */
    public static String buildBpmn(String processName, String processKey, List<Stage> stages) {
        StringBuilder bpmn = new StringBuilder();
        StringBuilder di = new StringBuilder();
        int startX = 152;
        int y = 178;
        int gap = 160;

        bpmn.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        bpmn.append("<bpmn:definitions xmlns:bpmn=\"http://www.omg.org/spec/BPMN/20100524/MODEL\"")
                .append(" xmlns:bpmndi=\"http://www.omg.org/spec/BPMN/20100524/DI\"")
                .append(" xmlns:dc=\"http://www.omg.org/spec/DD/20100524/DC\"")
                .append(" xmlns:di=\"http://www.omg.org/spec/DD/20100524/DI\"")
                .append(" xmlns:flowable=\"http://flowable.org/bpmn\"")
                .append(" id=\"Definitions_").append(escape(processKey)).append("\"")
                .append(" targetNamespace=\"http://itxinfei.com/logistics/workflow\">\n");
        bpmn.append("  <bpmn:process id=\"").append(escape(processKey)).append("\" name=\"")
                .append(escape(processName)).append("\" isExecutable=\"true\">\n");
        bpmn.append("    <bpmn:startEvent id=\"start\" name=\"发起\">\n")
                .append("      <bpmn:outgoing>flow_start</bpmn:outgoing>\n")
                .append("    </bpmn:startEvent>\n");

        di.append("  <bpmndi:BPMNDiagram id=\"BPMNDiagram_1\">\n")
                .append("    <bpmndi:BPMNPlane id=\"BPMNPlane_1\" bpmnElement=\"").append(escape(processKey)).append("\">\n");
        di.append("      <bpmndi:BPMNShape id=\"start_di\" bpmnElement=\"start\">\n")
                .append("        <dc:Bounds x=\"").append(startX - 18).append("\" y=\"").append(y + 22)
                .append("\" width=\"36\" height=\"36\" />\n")
                .append("      </bpmndi:BPMNShape>\n");

        int prevX = startX;
        String prevId = "start";
        int index = 0;
        for (Stage stage : stages == null ? List.<Stage>of() : stages) {
            index++;
            String id = escape(stage.getNodeId() == null || stage.getNodeId().isBlank()
                    ? "usertask_" + index : stage.getNodeId());
            int x = startX + index * gap;

            bpmn.append("    <bpmn:userTask id=\"").append(id).append("\" name=\"")
                    .append(escape(stage.getNodeName())).append("\"");
            if (stage.isInitiator()) {
                bpmn.append(" flowable:assignee=\"").append(INITIATOR_PLACEHOLDER).append("\"");
            } else if (stage.getRoleCodes() != null && !stage.getRoleCodes().isEmpty()) {
                bpmn.append(" flowable:candidateGroups=\"")
                        .append(escape(String.join(",", stage.getRoleCodes()))).append("\"");
            }
            bpmn.append(">\n")
                    .append("      <bpmn:incoming>flow_").append(prevId).append("</bpmn:incoming>\n")
                    .append("      <bpmn:outgoing>flow_").append(id).append("</bpmn:outgoing>\n")
                    .append("    </bpmn:userTask>\n");

            bpmn.append("    <bpmn:sequenceFlow id=\"flow_").append(prevId).append("\" sourceRef=\"")
                    .append(prevId).append("\" targetRef=\"").append(id).append("\" />\n");

            di.append("      <bpmndi:BPMNShape id=\"").append(id).append("_di\" bpmnElement=\"")
                    .append(id).append("\">\n")
                    .append("        <dc:Bounds x=\"").append(x).append("\" y=\"").append(y)
                    .append("\" width=\"100\" height=\"80\" />\n")
                    .append("      </bpmndi:BPMNShape>\n");
            di.append("      <bpmndi:BPMNEdge id=\"flow_").append(prevId).append("_di\" bpmnElement=\"flow_")
                    .append(prevId).append("\">\n")
                    .append("        <di:waypoint x=\"").append(prevX).append("\" y=\"").append(y + 40).append("\" />\n")
                    .append("        <di:waypoint x=\"").append(x).append("\" y=\"").append(y + 40).append("\" />\n")
                    .append("      </bpmndi:BPMNEdge>\n");

            prevX = x + 100;
            prevId = id;
        }

        String endId = "end";
        bpmn.append("    <bpmn:endEvent id=\"").append(endId).append("\" name=\"结束\">\n")
                .append("      <bpmn:incoming>flow_").append(prevId).append("</bpmn:incoming>\n")
                .append("    </bpmn:endEvent>\n");
        bpmn.append("    <bpmn:sequenceFlow id=\"flow_").append(prevId).append("\" sourceRef=\"")
                .append(prevId).append("\" targetRef=\"").append(endId).append("\" />\n");
        bpmn.append("  </bpmn:process>\n");

        int endX = startX + (index + 1) * gap;
        di.append("      <bpmndi:BPMNShape id=\"end_di\" bpmnElement=\"end\">\n")
                .append("        <dc:Bounds x=\"").append(endX - 18).append("\" y=\"").append(y + 22)
                .append("\" width=\"36\" height=\"36\" />\n")
                .append("      </bpmndi:BPMNShape>\n");
        di.append("      <bpmndi:BPMNEdge id=\"flow_").append(prevId).append("_di\" bpmnElement=\"flow_")
                .append(prevId).append("\">\n")
                .append("        <di:waypoint x=\"").append(prevX).append("\" y=\"").append(y + 40).append("\" />\n")
                .append("        <di:waypoint x=\"").append(endX).append("\" y=\"").append(y + 40).append("\" />\n")
                .append("      </bpmndi:BPMNEdge>\n");
        di.append("    </bpmndi:BPMNPlane>\n")
                .append("  </bpmndi:BPMNDiagram>\n");
        bpmn.append(di);
        bpmn.append("</bpmn:definitions>\n");
        return bpmn.toString();
    }

    /**
     * 环节列表 → 前端 ProcessStageItem 的基础结构（roleNames/userNames 由服务层补全）。
     */
    public static List<Map<String, Object>> toStageItems(List<Stage> stages) {
        List<Map<String, Object>> items = new ArrayList<>();
        if (stages == null) {
            return items;
        }
        for (Stage stage : stages) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("nodeId", stage.getNodeId());
            item.put("nodeName", stage.getNodeName());
            item.put("roleNames", new ArrayList<String>());
            item.put("userNames", new ArrayList<String>());
            item.put("initiator", stage.isInitiator());
            items.add(item);
        }
        return items;
    }

    private static String attr(Pattern p, String attrs) {
        Matcher m = p.matcher(attrs);
        return m.find() ? m.group(1) : "";
    }

    private static String escape(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }
}

package com.itxinfei.logistics.auth.controller.v1;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.itxinfei.logistics.auth.common.v1.ApiResult;
import com.itxinfei.logistics.auth.common.v1.PageResult;
import com.itxinfei.logistics.auth.service.v1.WorkflowService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 审批流程（工作流）接口，契约与前端 {@code src/api/workflow} 一一对应。
 *
 * <p>对外路径 {@code /api/v1/workflow/**}，经网关 StripPrefix=2 后落在本类
 * {@code /workflow} 前缀下。流程管理类接口（模型/定义）挂 workflow:model:* 权限码，
 * 发起/审批类接口只要登录（办理范围由任务归属与候选角色决定）。</p>
 */
@RestController
@RequestMapping("/workflow")
@RequiredArgsConstructor
public class WorkflowController {

    private final WorkflowService workflowService;

    // ==================== 流程模型 ====================

    /** 模型分页 */
    @GetMapping("/models")
    @SaCheckPermission("workflow:model:list")
    public ApiResult<PageResult<Map<String, Object>>> models(
            @RequestParam(value = "pageNum", defaultValue = "1") long pageNum,
            @RequestParam(value = "pageSize", defaultValue = "10") long pageSize,
            @RequestParam(value = "keywords", required = false) String keywords) {
        return ApiResult.success(workflowService.modelPage(pageNum, pageSize, keywords));
    }

    /** 新建模型 */
    @PostMapping("/models")
    @SaCheckPermission("workflow:model:create")
    public ApiResult<String> createModel(@RequestBody Map<String, Object> body) {
        return ApiResult.success(workflowService.modelCreate(body));
    }

    /** 修改模型 */
    @PutMapping("/models/{id}")
    @SaCheckPermission("workflow:model:update")
    public ApiResult<Void> updateModel(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        workflowService.modelUpdate(id, body);
        return ApiResult.success();
    }

    /** 删除模型（批量，逗号分隔） */
    @DeleteMapping("/models/{ids}")
    @SaCheckPermission("workflow:model:delete")
    public ApiResult<Void> deleteModels(@PathVariable String ids) {
        workflowService.modelDelete(ids);
        return ApiResult.success();
    }

    /** 读取模型 XML */
    @GetMapping("/models/{id}/xml")
    @SaCheckPermission("workflow:model:list")
    public ApiResult<Map<String, String>> modelXml(@PathVariable Long id) {
        return ApiResult.success(Map.of("xml", workflowService.modelXml(id)));
    }

    /** 保存模型 XML（环节按 userTask 重新提取） */
    @PutMapping("/models/{id}/xml")
    @SaCheckPermission("workflow:model:update")
    public ApiResult<Void> saveModelXml(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        Object xml = body == null ? null : body.get("xml");
        workflowService.modelXmlSave(id, xml == null ? null : String.valueOf(xml));
        return ApiResult.success();
    }

    /** 发布模型 */
    @PostMapping("/models/{id}/deploy")
    @SaCheckPermission("workflow:model:deploy")
    public ApiResult<String> deployModel(@PathVariable Long id) {
        return ApiResult.success(workflowService.modelDeploy(id));
    }

    /** 重置演示流程（清空并重建内置演示流程及其数据） */
    @PostMapping("/models/demo/reset")
    @SaCheckPermission("workflow:model:update")
    public ApiResult<Void> resetDemo() {
        workflowService.demoReset();
        return ApiResult.success();
    }

    // ==================== 流程定义 ====================

    /** 可发起流程列表 */
    @GetMapping("/definitions/startable")
    public ApiResult<List<Map<String, Object>>> startable() {
        return ApiResult.success(workflowService.startable());
    }

    /** 定义环节走向 */
    @GetMapping("/definitions/{id}/stages")
    public ApiResult<List<Map<String, Object>>> definitionStages(@PathVariable Long id) {
        return ApiResult.success(workflowService.definitionStages(id));
    }

    /** 定义 XML */
    @GetMapping("/definitions/{id}/xml")
    public ApiResult<Map<String, String>> definitionXml(@PathVariable Long id) {
        return ApiResult.success(Map.of("xml", workflowService.definitionXml(id)));
    }

    /** 启用/停用定义 */
    @PutMapping("/definitions/{id}/state")
    @SaCheckPermission("workflow:model:deploy")
    public ApiResult<Void> definitionState(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        Object suspend = body == null ? null : body.get("suspend");
        workflowService.definitionState(id, suspend != null && Boolean.parseBoolean(String.valueOf(suspend)));
        return ApiResult.success();
    }

    // ==================== 流程实例 ====================

    /** 发起流程，返回实例 ID */
    @PostMapping("/instances")
    public ApiResult<String> startInstance(@RequestBody Map<String, Object> body) {
        return ApiResult.success(workflowService.instanceStart(body));
    }

    /** 我发起的实例分页 */
    @GetMapping("/instances")
    public ApiResult<PageResult<Map<String, Object>>> instances(
            @RequestParam(value = "pageNum", defaultValue = "1") long pageNum,
            @RequestParam(value = "pageSize", defaultValue = "10") long pageSize,
            @RequestParam(value = "keywords", required = false) String keywords) {
        return ApiResult.success(workflowService.instancePage(pageNum, pageSize, keywords));
    }

    /** 实例详情 */
    @GetMapping("/instances/{id}")
    public ApiResult<Map<String, Object>> instanceDetail(@PathVariable Long id) {
        return ApiResult.success(workflowService.instanceDetail(id));
    }

    /** 流程图（XML + 已办/进行中高亮） */
    @GetMapping("/instances/{id}/diagram")
    public ApiResult<Map<String, Object>> instanceDiagram(@PathVariable Long id) {
        return ApiResult.success(workflowService.instanceDiagram(id));
    }

    /** 撤销流程（发起人） */
    @PutMapping("/instances/{id}/cancel")
    public ApiResult<Void> cancelInstance(@PathVariable Long id) {
        workflowService.instanceCancel(id);
        return ApiResult.success();
    }

    /** 终止流程（管理岗） */
    @PutMapping("/instances/{id}/terminate")
    @SaCheckPermission("workflow:instance:terminate")
    public ApiResult<Void> terminateInstance(@PathVariable Long id,
                                             @RequestParam(value = "reason", required = false) String reason) {
        workflowService.instanceTerminate(id, reason);
        return ApiResult.success();
    }

    // ==================== 审批任务 ====================

    /** 待办分页 */
    @GetMapping("/tasks/todo")
    public ApiResult<PageResult<Map<String, Object>>> todoTasks(
            @RequestParam(value = "pageNum", defaultValue = "1") long pageNum,
            @RequestParam(value = "pageSize", defaultValue = "10") long pageSize,
            @RequestParam(value = "keywords", required = false) String keywords) {
        return ApiResult.success(workflowService.todoPage(pageNum, pageSize, keywords));
    }

    /** 已办分页 */
    @GetMapping("/tasks/done")
    public ApiResult<PageResult<Map<String, Object>>> doneTasks(
            @RequestParam(value = "pageNum", defaultValue = "1") long pageNum,
            @RequestParam(value = "pageSize", defaultValue = "10") long pageSize,
            @RequestParam(value = "keywords", required = false) String keywords) {
        return ApiResult.success(workflowService.donePage(pageNum, pageSize, keywords));
    }

    /** 任务详情 */
    @GetMapping("/tasks/{id}")
    public ApiResult<Map<String, Object>> taskDetail(@PathVariable Long id) {
        return ApiResult.success(workflowService.taskDetail(id));
    }

    /** 待办摘要（本地按审批记录生成） */
    @PostMapping("/tasks/{id}/ai-summary")
    public ApiResult<String> aiSummary(@PathVariable Long id) {
        return ApiResult.success(workflowService.aiSummary(id));
    }

    /** 可驳回节点 */
    @GetMapping("/tasks/{id}/reject-targets")
    public ApiResult<List<Map<String, Object>>> rejectTargets(@PathVariable Long id) {
        return ApiResult.success(workflowService.rejectTargets(id));
    }

    /** 通过 */
    @PutMapping("/tasks/{id}/complete")
    public ApiResult<Void> completeTask(@PathVariable Long id, @RequestBody(required = false) Map<String, Object> body) {
        workflowService.complete(id, body == null ? Map.of() : body);
        return ApiResult.success();
    }

    /** 驳回 */
    @PutMapping("/tasks/{id}/reject")
    public ApiResult<Void> rejectTask(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        workflowService.reject(id, body == null ? Map.of() : body);
        return ApiResult.success();
    }
}

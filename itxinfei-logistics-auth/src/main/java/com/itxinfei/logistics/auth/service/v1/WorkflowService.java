package com.itxinfei.logistics.auth.service.v1;

import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.itxinfei.logistics.auth.common.BizException;
import com.itxinfei.logistics.auth.common.v1.PageResult;
import com.itxinfei.logistics.auth.config.StpInterfaceImpl;
import com.itxinfei.logistics.auth.entity.AuthUser;
import com.itxinfei.logistics.auth.entity.AuthUserRole;
import com.itxinfei.logistics.auth.entity.Role;
import com.itxinfei.logistics.auth.entity.WfDefinition;
import com.itxinfei.logistics.auth.entity.WfInstance;
import com.itxinfei.logistics.auth.entity.WfModel;
import com.itxinfei.logistics.auth.entity.WfTask;
import com.itxinfei.logistics.auth.mapper.AuthUserMapper;
import com.itxinfei.logistics.auth.mapper.AuthUserRoleMapper;
import com.itxinfei.logistics.auth.mapper.RoleMapper;
import com.itxinfei.logistics.auth.mapper.WfDefinitionMapper;
import com.itxinfei.logistics.auth.mapper.WfInstanceMapper;
import com.itxinfei.logistics.auth.mapper.WfModelMapper;
import com.itxinfei.logistics.auth.mapper.WfTaskMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 审批流程引擎（轻量线性版）。
 *
 * <p>为什么在 auth 服务：网关 {@code /api/v1/**} 固定路由到 itxinfei-logistics-auth
 * （StripPrefix=2），管理端 {@code src/api/workflow} 的全部契约都挂在该前缀下，
 * 放在 auth 内不需要新增服务、改网关、改 Nacos 配置。</p>
 *
 * <p>执行模型：流程 = 有序环节数组（{@code stages_json}），实例用 {@code stage_index}
 * 指向当前环节；通过 = 游标 +1 并建下一环节任务，驳回 = 游标回拨到目标环节并重建任务，
 * 末环节通过即结束。不做并行会签、条件网关——业务侧审批流都是单线串行，保持可解释。</p>
 *
 * <p>办理人归属：环节要么指定「发起人本人」（initiator），要么挂候选角色（roleCodes），
 * 拥有任一候选角色的用户都能看到待办，任一人办理后同环节其余待办自动作废（抢办）。
 * 超级管理员（ADMIN）可代为办理任意待办，用于演示与救场。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WorkflowService {

    /** 实例状态 */
    private static final String STATUS_RUNNING = "running";
    private static final String STATUS_FINISHED = "finished";
    private static final String STATUS_TERMINATED = "terminated";

    /** 任务状态 */
    private static final String TASK_PENDING = "pending";
    private static final String TASK_COMPLETED = "completed";
    private static final String TASK_CANCELLED = "cancelled";

    /** 内置演示流程标识（reset 只动这两条，不碰用户自建流程） */
    private static final List<String> DEMO_KEYS = List.of("freight_bill_approval", "expense_apply");

    private static final ObjectMapper JSON = new ObjectMapper();

    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter MONTH_DAY = DateTimeFormatter.ofPattern("MM月dd日");

    private final WfModelMapper modelMapper;
    private final WfDefinitionMapper definitionMapper;
    private final WfInstanceMapper instanceMapper;
    private final WfTaskMapper taskMapper;
    private final AuthUserRoleMapper userRoleMapper;
    private final AuthUserMapper userMapper;
    private final RoleMapper roleMapper;

    // ==================== 流程模型 ====================

    /** 模型分页 */
    public PageResult<Map<String, Object>> modelPage(long pageNum, long pageSize, String keywords) {
        LambdaQueryWrapper<WfModel> w = Wrappers.lambdaQuery(WfModel.class);
        if (keywords != null && !keywords.isBlank()) {
            w.like(WfModel::getName, keywords.trim());
        }
        w.orderByDesc(WfModel::getUpdateTime).orderByDesc(WfModel::getId);
        IPage<WfModel> page = modelMapper.selectPage(new Page<>(normalizePage(pageNum), normalizeSize(pageSize)), w);
        List<Map<String, Object>> list = page.getRecords().stream().map(this::modelVO).collect(Collectors.toList());
        return new PageResult<>(list, page.getTotal());
    }

    /** 新建模型（未配置环节时给一个「审批确认」占位环节，发布前可在流程设计里改成真实环节） */
    @Transactional(rollbackFor = Exception.class)
    public String modelCreate(Map<String, Object> body) {
        String name = str(body.get("name"));
        String key = str(body.get("key"));
        if (name.isBlank()) {
            throw new BizException("流程名称不能为空");
        }
        if (!key.matches("[a-zA-Z][a-zA-Z0-9_]{1,79}")) {
            throw new BizException("流程标识须以字母开头，仅含字母/数字/下划线，2~80 字符");
        }
        Long exists = modelMapper.selectCount(Wrappers.lambdaQuery(WfModel.class).eq(WfModel::getModelKey, key));
        if (exists != null && exists > 0) {
            throw new BizException("流程标识已存在：" + key);
        }
        List<WorkflowStages.Stage> stages = new ArrayList<>();
        stages.add(new WorkflowStages.Stage("usertask_1", "审批确认", new ArrayList<>(List.of("ADMIN")), false));

        WfModel model = new WfModel();
        model.setName(name.trim());
        model.setModelKey(key);
        model.setDescription(str(body.get("description")));
        model.setVersion(1);
        model.setStagesJson(WorkflowStages.toJson(stages));
        model.setBpmnXml(WorkflowStages.buildBpmn(model.getName(), key, stages));
        model.setSuspended(0);
        LocalDateTime now = LocalDateTime.now();
        model.setCreateTime(now);
        model.setUpdateTime(now);
        try {
            modelMapper.insert(model);
        } catch (DuplicateKeyException e) {
            // 并发新建撞 uk_wf_model_key：按「标识已存在」返回业务提示，不抛 500
            throw new BizException("流程标识已存在：" + key);
        }
        return String.valueOf(model.getId());
    }

    /** 修改模型基础信息（不含环节，环节改 XML 走 PUT /models/{id}/xml） */
    public void modelUpdate(Long id, Map<String, Object> body) {
        WfModel model = requireModel(id);
        String name = str(body.get("name"));
        if (name.isBlank()) {
            throw new BizException("流程名称不能为空");
        }
        model.setName(name.trim());
        model.setDescription(str(body.get("description")));
        model.setUpdateTime(LocalDateTime.now());
        modelMapper.updateById(model);
    }

    /** 删除模型（批量，逗号分隔；已发布的定义与在途实例保留） */
    public void modelDelete(String ids) {
        for (Long id : parseIds(ids)) {
            modelMapper.deleteById(id);
        }
    }

    /** 模型 XML（未配置时按环节即时生成，保证前端总有图画） */
    public String modelXml(Long id) {
        WfModel model = requireModel(id);
        String xml = model.getBpmnXml();
        if (xml == null || xml.isBlank()) {
            xml = WorkflowStages.buildBpmn(model.getName(), model.getModelKey(),
                    WorkflowStages.fromJson(model.getStagesJson()));
        }
        return xml;
    }

    /** 保存模型 XML：环节从 XML 的 userTask 重新提取（设计器是环节的唯一入口） */
    public void modelXmlSave(Long id, String xml) {
        if (xml == null || xml.isBlank()) {
            throw new BizException("BPMN XML 不能为空");
        }
        List<WorkflowStages.Stage> stages = WorkflowStages.fromBpmn(xml);
        if (stages.isEmpty()) {
            throw new BizException("XML 中没有审批节点（userTask），无法保存");
        }
        WfModel model = requireModel(id);
        model.setBpmnXml(xml);
        model.setStagesJson(WorkflowStages.toJson(stages));
        model.setVersion((model.getVersion() == null ? 0 : model.getVersion()) + 1);
        model.setUpdateTime(LocalDateTime.now());
        modelMapper.updateById(model);
    }

    /** 发布模型：把当前环节 + XML 快照成新版本定义 */
    @Transactional(rollbackFor = Exception.class)
    public String modelDeploy(Long id) {
        WfModel model = requireModel(id);
        List<WorkflowStages.Stage> stages = WorkflowStages.fromJson(model.getStagesJson());
        if (stages.isEmpty()) {
            stages = WorkflowStages.fromBpmn(model.getBpmnXml());
        }
        if (stages.isEmpty()) {
            throw new BizException("模型还没有配置审批环节，无法发布");
        }
        Long used = definitionMapper.selectCount(Wrappers.lambdaQuery(WfDefinition.class)
                .eq(WfDefinition::getModelId, model.getId()));
        int version = (used == null ? 0 : used.intValue()) + 1;

        WfDefinition def = new WfDefinition();
        def.setModelId(model.getId());
        def.setName(model.getName());
        def.setDefinitionKey(model.getModelKey());
        def.setVersion(version);
        def.setStagesJson(WorkflowStages.toJson(stages));
        def.setBpmnXml(model.getBpmnXml() == null || model.getBpmnXml().isBlank()
                ? WorkflowStages.buildBpmn(model.getName(), model.getModelKey(), stages)
                : model.getBpmnXml());
        def.setFormKey(null);
        def.setSuspended(0);
        def.setDeployTime(LocalDateTime.now());
        def.setCreateTime(def.getDeployTime());
        def.setUpdateTime(def.getDeployTime());
        definitionMapper.insert(def);

        model.setDefinitionId(def.getId());
        model.setPublishedVersion(version);
        model.setSuspended(0);
        model.setDeploymentTime(def.getDeployTime());
        model.setUpdateTime(LocalDateTime.now());
        modelMapper.updateById(model);
        return String.valueOf(def.getId());
    }

    /**
     * 重置演示流程：清掉内置两条演示流程的模型/定义/实例/任务后重建并发布。
     * 只影响 {@link #DEMO_KEYS}，自建流程不动。
     */
    @Transactional(rollbackFor = Exception.class)
    public void demoReset() {
        for (String key : DEMO_KEYS) {
            modelMapper.deleteByKey(key);
            definitionMapper.deleteByDefinitionKey(key);
            taskMapper.deleteByDefinitionKey(key);
            instanceMapper.deleteByDefinitionKey(key);
        }
        // 1) 客户运费账单审批：财务复核 → 运营调度审批
        WfModel bill = newModel("客户运费账单审批", "freight_bill_approval", "客户运费账单减免/调整金额的审批流程");
        List<WorkflowStages.Stage> billStages = List.of(
                new WorkflowStages.Stage("finance_review", "财务复核", new ArrayList<>(List.of("FINANCE")), false),
                new WorkflowStages.Stage("ops_approve", "运营调度审批", new ArrayList<>(List.of("OPS_DISPATCHER")), false)
        );
        saveAndDeploy(bill, billStages);

        // 2) 运输费用报销审批：车队长审核 → 财务审核 → 运营调度审批
        WfModel expense = newModel("运输费用报销审批", "expense_apply", "司机/车队的路桥费、油费等运输费用报销审批");
        List<WorkflowStages.Stage> expenseStages = List.of(
                new WorkflowStages.Stage("fleet_check", "车队长审核", new ArrayList<>(List.of("FLEET_MANAGER")), false),
                new WorkflowStages.Stage("finance_check", "财务审核", new ArrayList<>(List.of("FINANCE")), false),
                new WorkflowStages.Stage("ops_final", "运营调度审批", new ArrayList<>(List.of("OPS_DISPATCHER")), false)
        );
        saveAndDeploy(expense, expenseStages);
        log.info("[workflow] 演示流程已重置：{}", DEMO_KEYS);
    }

    // ==================== 流程定义 ====================

    /** 可发起流程：每个标识取已发布的最高版本，停用的不返回 */
    public List<Map<String, Object>> startable() {
        List<WfDefinition> all = definitionMapper.selectList(Wrappers.lambdaQuery(WfDefinition.class)
                .eq(WfDefinition::getSuspended, 0));
        Map<String, WfDefinition> latest = new LinkedHashMap<>();
        for (WfDefinition d : all) {
            WfDefinition cur = latest.get(d.getDefinitionKey());
            if (cur == null || d.getVersion() > cur.getVersion()) {
                latest.put(d.getDefinitionKey(), d);
            }
        }
        List<Map<String, Object>> list = new ArrayList<>();
        for (WfDefinition d : latest.values()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", String.valueOf(d.getId()));
            item.put("key", d.getDefinitionKey());
            item.put("name", d.getName());
            item.put("version", d.getVersion());
            item.put("formKey", d.getFormKey());
            list.add(item);
        }
        return list;
    }

    /** 定义环节走向（含候选角色名称与成员账号） */
    public List<Map<String, Object>> definitionStages(Long id) {
        WfDefinition def = requireDefinition(id);
        return resolveStageItems(WorkflowStages.fromJson(def.getStagesJson()));
    }

    /** 定义 XML */
    public String definitionXml(Long id) {
        WfDefinition def = requireDefinition(id);
        String xml = def.getBpmnXml();
        if (xml == null || xml.isBlank()) {
            xml = WorkflowStages.buildBpmn(def.getName(), def.getDefinitionKey(),
                    WorkflowStages.fromJson(def.getStagesJson()));
        }
        return xml;
    }

    /** 启用/停用定义：停用后不能再发起，在途实例照常流转 */
    public void definitionState(Long id, Boolean suspend) {
        WfDefinition def = requireDefinition(id);
        def.setSuspended(Boolean.TRUE.equals(suspend) ? 1 : 0);
        def.setUpdateTime(LocalDateTime.now());
        definitionMapper.updateById(def);
        Long modelId = def.getModelId();
        if (modelId != null) {
            WfModel model = modelMapper.selectById(modelId);
            if (model != null && Objects.equals(model.getDefinitionId(), def.getId())) {
                model.setSuspended(def.getSuspended());
                model.setUpdateTime(LocalDateTime.now());
                modelMapper.updateById(model);
            }
        }
    }

    // ==================== 流程实例 ====================

    /** 发起流程，返回实例 ID */
    @Transactional(rollbackFor = Exception.class)
    public String instanceStart(Map<String, Object> body) {
        Long defId = parseLong(body.get("processDefinitionId"), "流程定义 ID 无效");
        WfDefinition def = requireDefinition(defId);
        if (def.getSuspended() != null && def.getSuspended() == 1) {
            throw new BizException("流程已停用，不能发起");
        }
        List<WorkflowStages.Stage> stages = WorkflowStages.fromJson(def.getStagesJson());
        if (stages.isEmpty()) {
            throw new BizException("流程没有配置审批环节，不能发起");
        }

        Long uid = currentUserId();
        String account = currentAccount(uid);
        String name = str(body.get("name"));
        if (name.isBlank()) {
            name = def.getName() + "-" + account + "-" + LocalDateTime.now().format(MONTH_DAY);
        }

        LocalDateTime now = LocalDateTime.now();
        WfInstance ins = new WfInstance();
        ins.setDefinitionId(def.getId());
        ins.setDefinitionKey(def.getDefinitionKey());
        ins.setProcessName(name);
        ins.setFormKey(def.getFormKey());
        ins.setStartUserId(uid);
        ins.setStartUserName(account);
        ins.setStatus(STATUS_RUNNING);
        ins.setStageIndex(0);
        ins.setDataJson(writeJson(body));
        ins.setStartTime(now);
        ins.setCreateTime(now);
        ins.setUpdateTime(now);
        instanceMapper.insert(ins);

        createTask(ins, stages.get(0), 0);
        return String.valueOf(ins.getId());
    }

    /** 实例分页：我发起的 */
    public PageResult<Map<String, Object>> instancePage(long pageNum, long pageSize, String keywords) {
        LambdaQueryWrapper<WfInstance> w = Wrappers.lambdaQuery(WfInstance.class)
                .eq(WfInstance::getStartUserId, currentUserId());
        if (keywords != null && !keywords.isBlank()) {
            w.like(WfInstance::getProcessName, keywords.trim());
        }
        w.orderByDesc(WfInstance::getStartTime).orderByDesc(WfInstance::getId);
        IPage<WfInstance> page = instanceMapper.selectPage(new Page<>(normalizePage(pageNum), normalizeSize(pageSize)), w);
        List<Map<String, Object>> list = page.getRecords().stream().map(this::instanceVO).collect(Collectors.toList());
        return new PageResult<>(list, page.getTotal());
    }

    /** 实例详情（含审批记录与环节走向） */
    public Map<String, Object> instanceDetail(Long id) {
        WfInstance ins = requireInstance(id);
        WfDefinition def = requireDefinition(ins.getDefinitionId());
        List<WorkflowStages.Stage> stages = WorkflowStages.fromJson(def.getStagesJson());

        Map<String, Object> vo = new LinkedHashMap<>();
        vo.put("id", String.valueOf(ins.getId()));
        vo.put("processName", ins.getProcessName());
        vo.put("startUser", ins.getStartUserName());
        vo.put("formKey", ins.getFormKey());
        vo.put("formJson", null);
        vo.put("optionsJson", null);
        vo.put("dataJson", ins.getDataJson());
        vo.put("status", ins.getStatus());
        vo.put("deleteReason", ins.getDeleteReason());
        vo.put("startTime", fmt(ins.getStartTime()));
        vo.put("endTime", fmt(ins.getEndTime()));
        vo.put("history", history(ins.getId()));
        vo.put("stages", resolveStageItems(stages));
        vo.put("activeStageIndex", activeStageIndex(ins, stages));
        return vo;
    }

    /** 流程图（BPMN XML + 已办/进行中节点高亮） */
    public Map<String, Object> instanceDiagram(Long id) {
        WfInstance ins = requireInstance(id);
        WfDefinition def = requireDefinition(ins.getDefinitionId());
        List<WfTask> tasks = tasksOf(ins.getId());
        List<String> executed = tasks.stream()
                .filter(t -> TASK_COMPLETED.equals(t.getStatus()))
                .sorted(Comparator.comparing(WfTask::getStageIndex))
                .map(WfTask::getNodeId).distinct().collect(Collectors.toList());
        List<String> active = tasks.stream()
                .filter(t -> TASK_PENDING.equals(t.getStatus()))
                .map(WfTask::getNodeId).distinct().collect(Collectors.toList());
        Map<String, Object> vo = new LinkedHashMap<>();
        vo.put("bpmnXml", def.getBpmnXml() == null || def.getBpmnXml().isBlank()
                ? WorkflowStages.buildBpmn(def.getName(), def.getDefinitionKey(),
                WorkflowStages.fromJson(def.getStagesJson()))
                : def.getBpmnXml());
        vo.put("executedActivityIds", executed);
        vo.put("activeActivityIds", active);
        return vo;
    }

    /** 撤销：发起人撤回自己在跑的流程 */
    @Transactional(rollbackFor = Exception.class)
    public void instanceCancel(Long id) {
        WfInstance ins = requireInstance(id);
        if (!STATUS_RUNNING.equals(ins.getStatus())) {
            throw new BizException("流程已结束，不能撤销");
        }
        if (!Objects.equals(ins.getStartUserId(), currentUserId()) && !isAdmin()) {
            throw new BizException("只有发起人可以撤销该流程");
        }
        terminate(ins, "发起人撤销");
    }

    /** 终止：管理岗强制结束流程 */
    @Transactional(rollbackFor = Exception.class)
    public void instanceTerminate(Long id, String reason) {
        WfInstance ins = requireInstance(id);
        if (!STATUS_RUNNING.equals(ins.getStatus())) {
            throw new BizException("流程已结束，无需终止");
        }
        terminate(ins, reason == null || reason.isBlank() ? "管理员终止" : reason.trim());
    }

    private void terminate(WfInstance ins, String reason) {
        LocalDateTime now = LocalDateTime.now();
        ins.setStatus(STATUS_TERMINATED);
        ins.setDeleteReason(reason);
        ins.setEndTime(now);
        ins.setUpdateTime(now);
        instanceMapper.updateById(ins);
        for (WfTask t : pendingTasks(ins.getId())) {
            t.setStatus(TASK_CANCELLED);
            t.setEndTime(now);
            t.setUpdateTime(now);
            taskMapper.updateById(t);
        }
    }

    // ==================== 审批任务 ====================

    /** 待办：指定给我 + 我拥有的候选角色（超管看全部待办） */
    public PageResult<Map<String, Object>> todoPage(long pageNum, long pageSize, String keywords) {
        LambdaQueryWrapper<WfTask> w = Wrappers.lambdaQuery(WfTask.class).eq(WfTask::getStatus, TASK_PENDING);
        if (!isAdmin()) {
            Long uid = currentUserId();
            Set<String> roles = myRoleCodes();
            w.and(q -> {
                q.eq(WfTask::getAssigneeId, uid);
                for (String r : roles) {
                    q.or().apply("FIND_IN_SET({0}, role_codes)", r);
                }
            });
        }
        if (keywords != null && !keywords.isBlank()) {
            w.like(WfTask::getName, keywords.trim());
        }
        w.orderByDesc(WfTask::getCreateTime).orderByDesc(WfTask::getId);
        IPage<WfTask> page = taskMapper.selectPage(new Page<>(normalizePage(pageNum), normalizeSize(pageSize)), w);
        List<Map<String, Object>> list = page.getRecords().stream().map(this::todoVO).collect(Collectors.toList());
        return new PageResult<>(list, page.getTotal());
    }

    /** 已办：我办理过的 */
    public PageResult<Map<String, Object>> donePage(long pageNum, long pageSize, String keywords) {
        LambdaQueryWrapper<WfTask> w = Wrappers.lambdaQuery(WfTask.class)
                .eq(WfTask::getStatus, TASK_COMPLETED)
                .eq(WfTask::getAssigneeId, currentUserId());
        if (keywords != null && !keywords.isBlank()) {
            w.like(WfTask::getName, keywords.trim());
        }
        w.orderByDesc(WfTask::getEndTime).orderByDesc(WfTask::getId);
        IPage<WfTask> page = taskMapper.selectPage(new Page<>(normalizePage(pageNum), normalizeSize(pageSize)), w);
        List<Map<String, Object>> list = page.getRecords().stream().map(this::doneVO).collect(Collectors.toList());
        return new PageResult<>(list, page.getTotal());
    }

    /** 待办详情：发起时提交的数据 + 审批记录 + 环节走向（审批页只读回显用） */
    public Map<String, Object> taskDetail(Long id) {
        WfTask task = requireTask(id);
        WfInstance ins = requireInstance(task.getInstanceId());
        WfDefinition def = requireDefinition(ins.getDefinitionId());
        Map<String, Object> vo = new LinkedHashMap<>();
        vo.put("taskId", String.valueOf(task.getId()));
        vo.put("taskName", task.getName());
        vo.put("taskDefinitionKey", task.getNodeId());
        vo.put("processInstanceId", String.valueOf(ins.getId()));
        vo.put("processName", ins.getProcessName());
        vo.put("formKey", ins.getFormKey());
        vo.put("formJson", null);
        vo.put("optionsJson", null);
        vo.put("dataJson", ins.getDataJson());
        vo.put("taskFormKey", null);
        vo.put("history", history(ins.getId()));
        vo.put("stages", resolveStageItems(WorkflowStages.fromJson(def.getStagesJson())));
        return vo;
    }

    /** 可驳回节点：当前环节之前、且确实办过的环节 */
    public List<Map<String, Object>> rejectTargets(Long taskId) {
        WfTask task = requireTask(taskId);
        WfInstance ins = requireInstance(task.getInstanceId());
        WfDefinition def = requireDefinition(ins.getDefinitionId());
        List<WorkflowStages.Stage> stages = WorkflowStages.fromJson(def.getStagesJson());
        Set<Integer> done = tasksOf(ins.getId()).stream()
                .filter(t -> TASK_COMPLETED.equals(t.getStatus()))
                .map(WfTask::getStageIndex).collect(Collectors.toSet());
        List<Map<String, Object>> list = new ArrayList<>();
        for (int i = 0; i < task.getStageIndex() && i < stages.size(); i++) {
            if (!done.contains(i)) {
                continue;
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("activityId", stages.get(i).getNodeId());
            item.put("activityName", stages.get(i).getNodeName());
            list.add(item);
        }
        return list;
    }

    /** 通过：当前环节办结，游标前进；末环节通过则流程结束 */
    @Transactional(rollbackFor = Exception.class)
    public void complete(Long taskId, Map<String, Object> body) {
        WfTask task = requireTask(taskId);
        assertCanHandle(task);
        WfInstance ins = requireInstance(task.getInstanceId());
        if (!STATUS_RUNNING.equals(ins.getStatus())) {
            throw new BizException("流程已结束，任务不可办理");
        }
        WfDefinition def = requireDefinition(ins.getDefinitionId());
        List<WorkflowStages.Stage> stages = WorkflowStages.fromJson(def.getStagesJson());

        finishTask(task, "complete", str(body.get("comment")));
        cancelSiblings(ins.getId(), task.getStageIndex(), task.getId());

        int next = task.getStageIndex() + 1;
        LocalDateTime now = LocalDateTime.now();
        if (next < stages.size()) {
            ins.setStageIndex(next);
            ins.setUpdateTime(now);
            instanceMapper.updateById(ins);
            createTask(ins, stages.get(next), next);
        } else {
            ins.setStageIndex(stages.size());
            ins.setStatus(STATUS_FINISHED);
            ins.setEndTime(now);
            ins.setUpdateTime(now);
            instanceMapper.updateById(ins);
        }
    }

    /** 驳回：退回当前环节之前的某个已办环节，由该环节重新办理 */
    @Transactional(rollbackFor = Exception.class)
    public void reject(Long taskId, Map<String, Object> body) {
        WfTask task = requireTask(taskId);
        assertCanHandle(task);
        WfInstance ins = requireInstance(task.getInstanceId());
        if (!STATUS_RUNNING.equals(ins.getStatus())) {
            throw new BizException("流程已结束，任务不可办理");
        }
        WfDefinition def = requireDefinition(ins.getDefinitionId());
        List<WorkflowStages.Stage> stages = WorkflowStages.fromJson(def.getStagesJson());
        String targetNode = str(body.get("targetActivityId"));
        if (targetNode.isBlank()) {
            throw new BizException("请选择驳回目标环节");
        }
        int targetIndex = -1;
        for (int i = 0; i < stages.size(); i++) {
            if (targetNode.equals(stages.get(i).getNodeId())) {
                targetIndex = i;
                break;
            }
        }
        if (targetIndex < 0) {
            throw new BizException("驳回目标环节不存在：" + targetNode);
        }
        if (targetIndex >= task.getStageIndex()) {
            throw new BizException("只能驳回到当前环节之前的环节");
        }

        finishTask(task, "reject", str(body.get("comment")));
        cancelSiblings(ins.getId(), task.getStageIndex(), task.getId());

        LocalDateTime now = LocalDateTime.now();
        ins.setStageIndex(targetIndex);
        ins.setUpdateTime(now);
        instanceMapper.updateById(ins);
        createTask(ins, stages.get(targetIndex), targetIndex);
    }

    /**
     * 待办摘要：按审批记录生成一段可读概要（本地规则生成，不调用外部 AI）。
     */
    public String aiSummary(Long taskId) {
        WfTask task = requireTask(taskId);
        WfInstance ins = requireInstance(task.getInstanceId());
        WfDefinition def = requireDefinition(ins.getDefinitionId());
        List<WorkflowStages.Stage> stages = WorkflowStages.fromJson(def.getStagesJson());
        List<Map<String, Object>> history = history(ins.getId());

        StringBuilder sb = new StringBuilder();
        sb.append("流程「").append(def.getName()).append("」共 ").append(stages.size()).append(" 个环节，");
        sb.append("当前在第 ").append(task.getStageIndex() + 1).append(" 环节「").append(task.getName()).append("」。");
        if (history.isEmpty()) {
            sb.append("前面没有审批记录，本环节是第一个审批节点。");
        } else {
            sb.append("前面已办 ").append(history.size()).append(" 步：");
            for (int i = 0; i < history.size(); i++) {
                Map<String, Object> h = history.get(i);
                sb.append(i == 0 ? "" : "；")
                        .append(h.get("activityName")).append("（").append(h.get("assignee")).append("）")
                        .append(str(h.get("comment")).isBlank() ? "无意见" : "意见：" + h.get("comment"));
            }
            sb.append("。");
        }
        sb.append("发起人：").append(ins.getStartUserName()).append("，发起时间：").append(fmt(ins.getStartTime())).append("。");
        return sb.toString();
    }

    // ==================== 内部方法 ====================

    private WfModel newModel(String name, String key, String description) {
        WfModel m = new WfModel();
        m.setName(name);
        m.setModelKey(key);
        m.setDescription(description);
        m.setVersion(1);
        m.setSuspended(0);
        return m;
    }

    private void saveAndDeploy(WfModel model, List<WorkflowStages.Stage> stages) {
        model.setStagesJson(WorkflowStages.toJson(stages));
        model.setBpmnXml(WorkflowStages.buildBpmn(model.getName(), model.getModelKey(), stages));
        LocalDateTime now = LocalDateTime.now();
        model.setCreateTime(now);
        model.setUpdateTime(now);
        modelMapper.insert(model);
        modelDeploy(model.getId());
    }

    /** 建环节任务：initiator 环节派给发起人，其余挂候选角色 */
    private void createTask(WfInstance ins, WorkflowStages.Stage stage, int index) {
        LocalDateTime now = LocalDateTime.now();
        WfTask task = new WfTask();
        task.setInstanceId(ins.getId());
        task.setDefinitionKey(ins.getDefinitionKey());
        task.setName(stage.getNodeName());
        task.setStageIndex(index);
        task.setNodeId(stage.getNodeId());
        task.setStatus(TASK_PENDING);
        task.setCreateTime(now);
        task.setUpdateTime(now);
        if (stage.isInitiator() || (stage.getRoleCodes() == null || stage.getRoleCodes().isEmpty())) {
            task.setAssigneeId(ins.getStartUserId());
            task.setAssigneeName(ins.getStartUserName());
            task.setRoleCodes(null);
        } else {
            task.setRoleCodes(String.join(",", stage.getRoleCodes()));
        }
        taskMapper.insert(task);
    }

    private void finishTask(WfTask task, String action, String comment) {
        Long uid = currentUserId();
        LocalDateTime now = LocalDateTime.now();
        task.setStatus(TASK_COMPLETED);
        task.setAction(action);
        task.setComment(comment == null || comment.isBlank() ? null : comment.trim());
        task.setAssigneeId(uid);
        task.setAssigneeName(currentAccount(uid));
        task.setEndTime(now);
        task.setUpdateTime(now);
        taskMapper.updateById(task);
    }

    /** 同环节其他候选人的待办作废（抢办语义） */
    private void cancelSiblings(Long instanceId, int stageIndex, Long exceptId) {
        LocalDateTime now = LocalDateTime.now();
        for (WfTask t : pendingTasks(instanceId)) {
            if (Objects.equals(t.getId(), exceptId) || !Objects.equals(t.getStageIndex(), stageIndex)) {
                continue;
            }
            t.setStatus(TASK_CANCELLED);
            t.setEndTime(now);
            t.setUpdateTime(now);
            taskMapper.updateById(t);
        }
    }

    /** 办理权限：指定人本人、候选角色成员、或超管 */
    private void assertCanHandle(WfTask task) {
        if (!TASK_PENDING.equals(task.getStatus())) {
            throw new BizException("该任务已办理或已作废");
        }
        Long uid = currentUserId();
        if (Objects.equals(task.getAssigneeId(), uid) || isAdmin()) {
            return;
        }
        if (task.getRoleCodes() != null && !task.getRoleCodes().isBlank()) {
            Set<String> mine = myRoleCodes();
            for (String code : task.getRoleCodes().split(",")) {
                if (mine.contains(code.trim())) {
                    return;
                }
            }
        }
        throw new BizException("当前账号不是该环节的办理人");
    }

    private List<Map<String, Object>> history(Long instanceId) {
        List<Map<String, Object>> list = new ArrayList<>();
        List<WfTask> tasks = tasksOf(instanceId).stream()
                .filter(t -> TASK_COMPLETED.equals(t.getStatus()))
                .sorted(Comparator.comparing(WfTask::getStageIndex)
                        .thenComparing(WfTask::getEndTime, Comparator.nullsLast(Comparator.naturalOrder())))
                .collect(Collectors.toList());
        for (WfTask t : tasks) {
            Map<String, Object> h = new LinkedHashMap<>();
            h.put("activityId", t.getNodeId());
            h.put("activityName", t.getName());
            h.put("assignee", t.getAssigneeName());
            h.put("comment", t.getComment());
            h.put("startTime", fmt(t.getCreateTime()));
            h.put("endTime", fmt(t.getEndTime()));
            list.add(h);
        }
        return list;
    }

    private List<WfTask> tasksOf(Long instanceId) {
        return taskMapper.selectList(Wrappers.lambdaQuery(WfTask.class)
                .eq(WfTask::getInstanceId, instanceId)
                .orderByAsc(WfTask::getStageIndex)
                .orderByAsc(WfTask::getCreateTime));
    }

    private List<WfTask> pendingTasks(Long instanceId) {
        return taskMapper.selectList(Wrappers.lambdaQuery(WfTask.class)
                .eq(WfTask::getInstanceId, instanceId)
                .eq(WfTask::getStatus, TASK_PENDING));
    }

    private int activeStageIndex(WfInstance ins, List<WorkflowStages.Stage> stages) {
        if (STATUS_FINISHED.equals(ins.getStatus())) {
            return stages.size();
        }
        Integer idx = ins.getStageIndex();
        return idx == null ? 0 : Math.min(idx, stages.size());
    }

    /** 环节 → 前端结构：roleNames 用角色中文名，userNames 用该角色下的账号（每环节最多 10 个） */
    private List<Map<String, Object>> resolveStageItems(List<WorkflowStages.Stage> stages) {
        List<Map<String, Object>> items = WorkflowStages.toStageItems(stages);
        Map<String, String> roleNames = new HashMap<>();
        for (Role r : roleMapper.selectList(Wrappers.lambdaQuery(Role.class))) {
            roleNames.put(r.getCode(), r.getName());
        }
        Map<String, List<String>> usersByRole = new HashMap<>();
        Set<String> allCodes = new HashSet<>();
        for (WorkflowStages.Stage s : stages) {
            allCodes.addAll(s.getRoleCodes());
        }
        if (!allCodes.isEmpty()) {
            List<Role> roles = roleMapper.selectList(Wrappers.lambdaQuery(Role.class).in(Role::getCode, allCodes));
            Map<Long, String> codeById = new HashMap<>();
            for (Role r : roles) {
                codeById.put(r.getId(), r.getCode());
            }
            if (!codeById.isEmpty()) {
                List<AuthUserRole> links = userRoleMapper.selectList(
                        Wrappers.lambdaQuery(AuthUserRole.class).in(AuthUserRole::getRoleId, codeById.keySet()));
                Set<Long> userIds = links.stream().map(AuthUserRole::getUserId).collect(Collectors.toSet());
                Map<Long, String> accountById = new HashMap<>();
                if (!userIds.isEmpty()) {
                    for (AuthUser u : userMapper.selectBatchIds(userIds)) {
                        accountById.put(u.getId(), u.getAccount());
                    }
                }
                for (AuthUserRole link : links) {
                    String code = codeById.get(link.getRoleId());
                    String account = accountById.get(link.getUserId());
                    if (code == null || account == null) {
                        continue;
                    }
                    usersByRole.computeIfAbsent(code, k -> new ArrayList<>()).add(account);
                }
            }
        }
        for (int i = 0; i < stages.size() && i < items.size(); i++) {
            WorkflowStages.Stage stage = stages.get(i);
            Map<String, Object> item = items.get(i);
            List<String> names = new ArrayList<>();
            LinkedHashSet<String> users = new LinkedHashSet<>();
            for (String code : stage.getRoleCodes()) {
                names.add(roleNames.getOrDefault(code, code));
                List<String> us = usersByRole.getOrDefault(code, List.of());
                users.addAll(us.size() > 10 ? us.subList(0, 10) : us);
            }
            item.put("roleNames", names);
            item.put("userNames", new ArrayList<>(users));
        }
        return items;
    }

    private Map<String, Object> modelVO(WfModel m) {
        Map<String, Object> vo = new LinkedHashMap<>();
        vo.put("id", String.valueOf(m.getId()));
        vo.put("name", m.getName());
        vo.put("key", m.getModelKey());
        vo.put("description", m.getDescription());
        vo.put("version", m.getVersion());
        vo.put("definitionId", m.getDefinitionId() == null ? null : String.valueOf(m.getDefinitionId()));
        vo.put("publishedVersion", m.getPublishedVersion());
        vo.put("suspended", m.getSuspended() != null && m.getSuspended() == 1);
        vo.put("deploymentTime", fmt(m.getDeploymentTime()));
        vo.put("createTime", fmt(m.getCreateTime()));
        vo.put("updateTime", fmt(m.getUpdateTime()));
        return vo;
    }

    private Map<String, Object> instanceVO(WfInstance ins) {
        Map<String, Object> vo = new LinkedHashMap<>();
        vo.put("id", String.valueOf(ins.getId()));
        vo.put("processDefinitionKey", ins.getDefinitionKey());
        vo.put("processName", ins.getProcessName());
        vo.put("businessKey", ins.getBusinessKey());
        vo.put("formKey", ins.getFormKey());
        vo.put("status", ins.getStatus());
        vo.put("deleteReason", ins.getDeleteReason());
        vo.put("startTime", fmt(ins.getStartTime()));
        vo.put("endTime", fmt(ins.getEndTime()));
        return vo;
    }

    private Map<String, Object> todoVO(WfTask t) {
        WfInstance ins = instanceMapper.selectById(t.getInstanceId());
        Map<String, Object> vo = new LinkedHashMap<>();
        vo.put("id", String.valueOf(t.getId()));
        vo.put("name", t.getName());
        vo.put("processInstanceId", String.valueOf(t.getInstanceId()));
        vo.put("processName", ins == null ? "" : ins.getProcessName());
        vo.put("businessKey", ins == null ? null : ins.getBusinessKey());
        vo.put("formKey", ins == null ? null : ins.getFormKey());
        vo.put("createTime", fmt(t.getCreateTime()));
        return vo;
    }

    private Map<String, Object> doneVO(WfTask t) {
        WfInstance ins = instanceMapper.selectById(t.getInstanceId());
        Map<String, Object> vo = new LinkedHashMap<>();
        vo.put("id", String.valueOf(t.getId()));
        vo.put("name", t.getName());
        vo.put("processInstanceId", String.valueOf(t.getInstanceId()));
        vo.put("processName", ins == null ? "" : ins.getProcessName());
        vo.put("endTime", fmt(t.getEndTime()));
        vo.put("comment", t.getComment());
        return vo;
    }

    private WfModel requireModel(Long id) {
        WfModel m = modelMapper.selectById(id);
        if (m == null) {
            throw new BizException("流程模型不存在或已删除");
        }
        return m;
    }

    private WfDefinition requireDefinition(Long id) {
        WfDefinition d = definitionMapper.selectById(id);
        if (d == null) {
            throw new BizException("流程定义不存在或已删除");
        }
        return d;
    }

    private WfInstance requireInstance(Long id) {
        WfInstance ins = instanceMapper.selectById(id);
        if (ins == null) {
            throw new BizException("流程实例不存在");
        }
        return ins;
    }

    private WfTask requireTask(Long id) {
        WfTask t = taskMapper.selectById(id);
        if (t == null) {
            throw new BizException("任务不存在或已删除");
        }
        return t;
    }

    private Long currentUserId() {
        return StpUtil.getLoginIdAsLong();
    }

    private String currentAccount(Long uid) {
        AuthUser u = userMapper.selectById(uid);
        return u == null ? String.valueOf(uid) : u.getAccount();
    }

    /** 我的角色编码集合 */
    private Set<String> myRoleCodes() {
        Long uid = currentUserId();
        List<AuthUserRole> links = userRoleMapper.selectList(
                Wrappers.lambdaQuery(AuthUserRole.class).eq(AuthUserRole::getUserId, uid));
        if (links.isEmpty()) {
            return Set.of();
        }
        Set<Long> ids = links.stream().map(AuthUserRole::getRoleId).collect(Collectors.toSet());
        return roleMapper.selectBatchIds(ids).stream().map(Role::getCode).collect(Collectors.toSet());
    }

    private boolean isAdmin() {
        return myRoleCodes().contains(StpInterfaceImpl.SUPER_ROLE);
    }

    private String writeJson(Map<String, Object> body) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("formData", body.get("formData"));
        data.put("variables", body.get("variables"));
        try {
            return JSON.writeValueAsString(data);
        } catch (Exception e) {
            throw new BizException("流程数据序列化失败");
        }
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o).trim();
    }

    private static String fmt(LocalDateTime t) {
        return t == null ? null : t.format(DATE_TIME);
    }

    private static long normalizePage(long pageNum) {
        return pageNum < 1 ? 1 : pageNum;
    }

    private static long normalizeSize(long pageSize) {
        if (pageSize < 1) {
            return 10;
        }
        return Math.min(pageSize, 200);
    }

    private static Long parseLong(Object v, String msg) {
        if (v == null || String.valueOf(v).isBlank()) {
            throw new BizException(msg);
        }
        try {
            return Long.valueOf(String.valueOf(v).trim());
        } catch (NumberFormatException e) {
            throw new BizException(msg);
        }
    }

    private static List<Long> parseIds(String ids) {
        if (ids == null || ids.isBlank()) {
            throw new BizException("请选择要删除的记录");
        }
        return Arrays.stream(ids.split(",")).map(String::trim).filter(s -> !s.isEmpty())
                .map(Long::valueOf).collect(Collectors.toList());
    }
}

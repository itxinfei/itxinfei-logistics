package com.itxinfei.logistics.auth.controller.v1;

import cn.dev33.satoken.annotation.SaCheckPermission;
import com.itxinfei.logistics.auth.common.BizException;
import com.itxinfei.logistics.auth.common.v1.ApiResult;
import com.itxinfei.logistics.auth.common.v1.PageResult;
import com.itxinfei.logistics.auth.entity.SysNotifyRecord;
import com.itxinfei.logistics.auth.service.v1.NotifyService;
import com.itxinfei.logistics.event.DriverRouteChangeNotice;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import com.itxinfei.logistics.common.utils.IdUtils;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 用户站内信（《79》卡 C / MSG-01、MSG-03）。
 *
 * <p>契约：{@code /api/auth/notify/**}（网关按 /api/auth 前缀转发，前端 api/notify 封装）。</p>
 * <p>权限：除推送接口外全部只操作"登录人自己"的数据，不加权限码；推送接口限超管，用于联调与系统补投。</p>
 */
@RestController
@RequestMapping("/notify")
@RequiredArgsConstructor
public class NotifyController {

    private final NotifyService notifyService;

    /** 未读数（顶栏铃铛红点） */
    @GetMapping("/unread-count")
    public ApiResult<Long> unreadCount() {
        return ApiResult.success(notifyService.unreadCount());
    }

    /**
     * 最后一次改道待推箱（M3《113》§SPEC-3.2.1）：司机端断线重连/再进 App 时拉一次，
     * 用于补发「路线已自动优化」弹窗；无待推内容返回 null。
     */
    @GetMapping("/last-route-update")
    public ApiResult<DriverRouteChangeNotice> lastRouteUpdate() {
        return ApiResult.success(notifyService.lastRouteUpdate());
    }

    /** 我的消息分页：readFlag 0未读/1已读，type 1订单节点/2调度指令/3系统，均可不传 */
    @GetMapping("/page")
    public ApiResult<PageResult<SysNotifyRecord>> page(
            @RequestParam(value = "pageNum", defaultValue = "1") long pageNum,
            @RequestParam(value = "pageSize", defaultValue = "10") long pageSize,
            @RequestParam(value = "readFlag", required = false) Integer readFlag,
            @RequestParam(value = "type", required = false) Integer type) {
        return ApiResult.success(notifyService.page(pageNum, pageSize, readFlag, type));
    }

    /** 单条已读 */
    @PutMapping("/{id}/read")
    public ApiResult<Void> read(@PathVariable Long id) {
        notifyService.read(id);
        return ApiResult.success();
    }

    /** 全部已读 */
    @PutMapping("/read-all")
    public ApiResult<Integer> readAll() {
        return ApiResult.success(notifyService.readAll());
    }

    /** 调度指令"确认收到"（MSG-03 回执） */
    @PutMapping("/{id}/ack")
    public ApiResult<Void> ack(@PathVariable Long id) {
        notifyService.ack(id);
        return ApiResult.success();
    }

    /**
     * 业务对象的通知状态（调度工作台任务卡用，MSG-03）。
     *
     * <p>只返回回执状态，不返回正文——正文可能含手机号等敏感信息，调度只需知道"送没送到、读没读"。</p>
     *
     * @param businessType 业务类型，如 DRIVER_JOB
     * @param businessId   业务主键，如司机作业 ID
     * @param node         节点，可空
     */
    @GetMapping("/business-status")
    public ApiResult<List<Map<String, Object>>> businessStatus(
            @RequestParam("businessType") String businessType,
            @RequestParam("businessId") Long businessId,
            @RequestParam(value = "node", required = false) String node) {
        return ApiResult.success(notifyService.listByBusiness(businessType, businessId, node)
                .stream().map(this::toStatusRow).toList());
    }

    /**
     * 批量版业务通知状态（列表页一次查一页，避免逐行 N+1）。
     * body: {businessType, businessIds:[], node?}
     */
    @PostMapping("/business-status-batch")
    public ApiResult<List<Map<String, Object>>> businessStatusBatch(@RequestBody Map<String, Object> body) {
        String businessType = body.get("businessType") == null ? "" : String.valueOf(body.get("businessType"));
        String node = body.get("node") == null ? null : String.valueOf(body.get("node"));
        if (!(body.get("businessIds") instanceof List<?> raw) || raw.isEmpty()) {
            return ApiResult.success(List.of());
        }
        List<Long> ids = raw.stream().map(String::valueOf).map(Long::valueOf).toList();
        return ApiResult.success(notifyService.listByBusinesses(businessType, ids, node)
                .stream().map(this::toStatusRow).toList());
    }

    /** 回执状态行：只暴露状态字段，不带正文（正文可能含手机号等敏感信息） */
    private Map<String, Object> toStatusRow(SysNotifyRecord r) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", r.getId());
        row.put("businessId", r.getBusinessId());
        row.put("receiverType", r.getReceiverType());
        row.put("receiverId", r.getUserId());
        row.put("node", r.getNode());
        row.put("readFlag", r.getReadFlag());
        row.put("readTime", r.getReadTime());
        row.put("ackRequired", r.getAckRequired());
        row.put("ackedFlag", r.getAckedFlag());
        row.put("ackTime", r.getAckTime());
        row.put("createTime", r.getCreateTime());
        return row;
    }

    /**
     * 推送站内信（联调/系统补投用，限超管）。
     * body: {userId | userIds:[], type, businessType, businessId, node, title, content, ackRequired}
     *
     * @return 实际新增条数（重复投递按幂等跳过，不报错）
     */
    @PostMapping("/push")
    @SaCheckPermission("sys:notify:push")
    public ApiResult<Integer> push(@RequestBody Map<String, Object> body) {
        Integer type = body.get("type") == null ? NotifyService.TYPE_SYSTEM : Integer.valueOf(String.valueOf(body.get("type")));
        String businessType = body.get("businessType") == null ? "SYSTEM" : String.valueOf(body.get("businessType"));
        Long businessId = body.get("businessId") == null ? 0L : IdUtils.parseOrNull(body.get("businessId"));
        if (businessId == null) {
            throw new BizException("businessId 格式错误");
        }
        String node = body.get("node") == null ? "" : String.valueOf(body.get("node"));
        String title = body.get("title") == null ? "" : String.valueOf(body.get("title"));
        String content = body.get("content") == null ? null : String.valueOf(body.get("content"));
        boolean ackRequired = Boolean.parseBoolean(String.valueOf(body.getOrDefault("ackRequired", false)));

        if (body.get("userIds") instanceof List<?> ids) {
            List<Long> userIds = IdUtils.parseList(ids);
            if (userIds.isEmpty()) {
                throw new BizException("userIds 为空或格式错误");
            }
            return ApiResult.success(notifyService.pushBatch(userIds, type, businessType, businessId,
                    node, title, content, ackRequired));
        }
        Long userId = IdUtils.parseOrNull(body.get("userId"));
        if (userId == null) {
            throw new BizException("userId 格式错误");
        }
        return ApiResult.success(notifyService.push(userId, type, businessType, businessId,
                node, title, content, ackRequired) ? 1 : 0);
    }
}

package com.itxinfei.logistics.auth.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.itxinfei.logistics.auth.common.BizException;
import com.itxinfei.logistics.auth.dto.StaffOfflineSyncDTO;
import com.itxinfei.logistics.auth.dto.StaffOfflineSyncVO;
import com.itxinfei.logistics.auth.entity.StaffOfflineSyncRecord;
import com.itxinfei.logistics.auth.mapper.StaffOfflineSyncRecordMapper;
import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.OmsOrderInternalFeign;
import com.itxinfei.logistics.feign.WorkPickupDispatchInternalFeign;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.ibatis.session.ExecutorType;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 网点离线队列同步（《110》§2.4 / §2.5，后端落点 auth）。
 *
 * <p>链路：前端 uni-app 本地 SQLite {@code offline_queue} → 恢复网络后批量提交
 * {@code POST /api/staff/outlet/offline-sync}（网关 {@code /api/staff/**} → auth，StripPrefix=2）
 * → 本服务按 {@code (op_type, order_no)} 幂等 → 转 oms 内部端点落库。</p>
 *
 * <p>实现范围：<b>PICKUP_VERIFY（自提核销）与 INBOUND_ARRIVE（网点入库/入自提点）真实落库</b>；
 * DISPATCH_DRAG / PHOTO_UPLOAD / GPS_REPORT 已在契约里预留，本批不计入成功、不落记录，
 * 响应标记 pending，避免「假成功」导致前端误清本地队列。</p>
 *
 * <p>{@code INBOUND_ARRIVE}（《110》§2.2 Q-V18 缺口补齐，2026-12-31）：在线「入自提点」是两步编排
 * ——① oms 写 {@code pickup_arrive_time}（{@code PUT /order/internal/{id}/pickup/arrive}）
 * ② work 把派件任务置 {@code COMPLETED} + {@code sign_status=已入自提点}
 * （{@code PUT /courier/pickup-arrive/{tranOrderId}}，见 {@code CourierController#pickupArrive}）。
 * 离线分支必须<b>两步都做</b>，只做第①步会留下「订单已入库、任务还挂在进行中」的假成功。
 * 两步都由下游保证幂等，重试安全；第二步遇「任务已完成但签收状态不是已入自提点」直接记失败，
 * 绝不覆盖已有妥投/拒收/部分签收结果。</p>
 *
 * <p>幂等键是 {@code (op_type, order_no)}：{@link #preloadExisting(List)} 按两类一起查、
 * 用 {@code opType + "|" + orderNo} 建索引，同一订单号在两类操作下互不干扰。</p>
 *
 * <p>事务口径（2026-12-31 改，依据《110》§3.3 场景 3 实测）：<b>新增记录改为「攒批 + BATCH 执行器一次落库」</b>
 * ——一批 50 条从「50 次独立事务 + 50 次网络往返」变成「1 次连接 + 1 次提交」，实测 3,206ms → 见
 * {@code docs/压测/} 场景 3 记录。库里已有记录的 {@code update} 仍逐条走（只在重试场景出现，条数少）。
 * 核销顺序不变：「先调 oms，成功再回写本地记录」，oms 核销本身幂等，最坏情况是本地记录没写上、
 * 下次重复提交被 oms 挡掉，不会重复核销。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StaffOfflineSyncService {

    /** 单批上限（《110》§2.5：≤100 条/批） */
    public static final int MAX_BATCH_SIZE = 100;

    /** 已实现的离线操作类型：自提核销 */
    public static final String OP_PICKUP_VERIFY = "PICKUP_VERIFY";

    /** 已实现的离线操作类型：网点入库（入自提点） */
    public static final String OP_INBOUND_ARRIVE = "INBOUND_ARRIVE";

    /** 派件任务类型（work {@code PickupDispatchTaskType.DISPATCH}）——auth 不依赖 work domain，写字面量 */
    private static final int TASK_TYPE_DISPATCH = 2;

    /** 同步状态：成功 */
    private static final int STATUS_SUCCESS = 1;
    /** 同步状态：失败 */
    private static final int STATUS_FAILED = 2;

    private final StaffOfflineSyncRecordMapper recordMapper;
    private final OmsOrderInternalFeign omsOrderInternalFeign;
    private final WorkPickupDispatchInternalFeign workPickupDispatchInternalFeign;
    private final SqlSessionFactory sqlSessionFactory;

    /**
     * 批量同步。
     *
     * @throws BizException 批次为空或超过 100 条（整批拒绝，前端应拆分重试）
     */
    public StaffOfflineSyncVO sync(StaffOfflineSyncDTO dto) {
        List<StaffOfflineSyncDTO.Item> items = dto == null ? null : dto.getItems();
        if (items == null || items.isEmpty()) {
            throw BizException.validFail("同步列表不能为空");
        }
        if (items.size() > MAX_BATCH_SIZE) {
            throw BizException.validFail("单批最多提交 " + MAX_BATCH_SIZE + " 条，请拆分后重试");
        }

        StaffOfflineSyncVO vo = new StaffOfflineSyncVO();
        vo.setTotal(items.size());

        // 一次批量预查本批已存在的同步记录，替代逐条 selectOne（《110》§3.2「离线队列批量」）。
        // 100 条一批时原本要打 100 次 selectOne，现在只打 1 次 IN 查询。
        Map<String, StaffOfflineSyncRecord> existing = preloadExisting(items);

        // 本批待新增的记录攒在这里，最后一次性落库；登录态也只取一次，避免每条都翻上下文
        List<StaffOfflineSyncRecord> pending = new ArrayList<>(items.size());
        String verifierId = currentUserId();
        Long operatorId = toLong(verifierId);

        for (StaffOfflineSyncDTO.Item item : items) {
            String opType = StringUtils.hasText(item.getOpType()) ? item.getOpType().trim() : null;
            String orderNo = StringUtils.hasText(item.getOrderNo()) ? item.getOrderNo().trim() : null;
            if (opType == null) {
                vo.setFailed(vo.getFailed() + 1);
                vo.getFailures().add(new StaffOfflineSyncVO.Failure(orderNo, null, "操作类型不能为空"));
                continue;
            }
            if (OP_PICKUP_VERIFY.equals(opType)) {
                handlePickupVerify(item, orderNo, vo, existing, pending, verifierId, operatorId);
                continue;
            }
            if (OP_INBOUND_ARRIVE.equals(opType)) {
                handleInboundArrive(item, orderNo, vo, existing, pending, operatorId);
                continue;
            }
            // 契约已定义、后端未落地：明确回 pending，前端本地保留条目
            vo.setPending(vo.getPending() + 1);
        }

        flushInserts(pending);
        return vo;
    }

    /**
     * 批量预查本批 {@code PICKUP_VERIFY} / {@code INBOUND_ARRIVE} 已存在的记录，
     * 按 {@code opType|orderNo} 建索引。
     *
     * <p>幂等键是 {@code (op_type, order_no)}，同一订单号可能既有核销又有入库两种记录，
     * 故索引键必须带 opType，不能只用 order_no。
     * 查不到即视为新记录；并发下仍可能撞唯一键，{@link #flushInserts(List)} 的兜底会处理。
     * 租户条件由租户插件自动追加。
     */
    private Map<String, StaffOfflineSyncRecord> preloadExisting(List<StaffOfflineSyncDTO.Item> items) {
        Set<String> orderNos = new LinkedHashSet<>();
        Set<String> opTypes = new LinkedHashSet<>();
        for (StaffOfflineSyncDTO.Item item : items) {
            String opType = item.getOpType() == null ? null : item.getOpType().trim();
            if (!OP_PICKUP_VERIFY.equals(opType) && !OP_INBOUND_ARRIVE.equals(opType)) {
                continue;
            }
            String orderNo = item.getOrderNo();
            if (StringUtils.hasText(orderNo)) {
                orderNos.add(orderNo.trim());
                opTypes.add(opType);
            }
        }
        if (orderNos.isEmpty()) {
            return new HashMap<>();
        }
        List<StaffOfflineSyncRecord> rows = recordMapper.selectList(
                Wrappers.<StaffOfflineSyncRecord>lambdaQuery()
                        .in(StaffOfflineSyncRecord::getOpType, opTypes)
                        .in(StaffOfflineSyncRecord::getOrderNo, orderNos));
        Map<String, StaffOfflineSyncRecord> indexed = new HashMap<>(Math.max(4, rows.size() * 2));
        for (StaffOfflineSyncRecord row : rows) {
            indexed.put(existingKey(row.getOpType(), row.getOrderNo()), row);
        }
        return indexed;
    }

    /**
     * 已存在记录的索引键：{@code opType|orderNo}（对应唯一键 {@code (op_type, order_no)}）。
     */
    private static String existingKey(String opType, String orderNo) {
        return opType + "|" + orderNo;
    }

    /**
     * 处理一条取件核销：幂等检查 → 调 oms → 回写同步记录。
     */
    private void handlePickupVerify(StaffOfflineSyncDTO.Item item, String orderNo, StaffOfflineSyncVO vo,
                                    Map<String, StaffOfflineSyncRecord> existing,
                                    List<StaffOfflineSyncRecord> pending,
                                    String verifierId, Long operatorId) {
        if (orderNo == null) {
            vo.setFailed(vo.getFailed() + 1);
            vo.getFailures().add(new StaffOfflineSyncVO.Failure(null, OP_PICKUP_VERIFY, "业务单号不能为空"));
            return;
        }

        StaffOfflineSyncRecord exist = existing.get(existingKey(OP_PICKUP_VERIFY, orderNo));
        if (exist != null && Objects.equals(exist.getSyncStatus(), STATUS_SUCCESS)) {
            vo.setSkipped(vo.getSkipped() + 1);
            return;
        }

        Map<String, Object> payload = item.getPayload();
        String orderId = payload == null ? null : asString(payload.get("orderId"));
        String pickupCode = payload == null ? null : asString(payload.get("pickupCode"));
        if (!StringUtils.hasText(orderId) || !orderId.chars().allMatch(Character::isDigit)) {
            saveFailure(exist, OP_PICKUP_VERIFY, orderNo, orderId, "缺少有效的订单ID（payload.orderId）",
                    existing, pending, operatorId);
            vo.setFailed(vo.getFailed() + 1);
            vo.getFailures().add(new StaffOfflineSyncVO.Failure(orderNo, OP_PICKUP_VERIFY, "缺少有效的订单ID（payload.orderId）"));
            return;
        }
        if (!StringUtils.hasText(pickupCode)) {
            saveFailure(exist, OP_PICKUP_VERIFY, orderNo, orderId, "缺少取件码（payload.pickupCode）",
                    existing, pending, operatorId);
            vo.setFailed(vo.getFailed() + 1);
            vo.getFailures().add(new StaffOfflineSyncVO.Failure(orderNo, OP_PICKUP_VERIFY, "缺少取件码（payload.pickupCode）"));
            return;
        }

        Map<String, String> body = new HashMap<>(4);
        body.put("verifierId", verifierId == null ? "" : verifierId);
        body.put("pickupCode", pickupCode);

        try {
            Result result = omsOrderInternalFeign.pickupVerify(orderId, body);
            boolean ok = result != null && result.get("code") instanceof Number n && n.intValue() == 0;
            if (ok) {
                saveSuccess(exist, OP_PICKUP_VERIFY, orderNo, orderId, existing, pending, operatorId);
                vo.setSucceeded(vo.getSucceeded() + 1);
            } else {
                String msg = result == null ? "订单服务无响应" : String.valueOf(result.get("msg"));
                saveFailure(exist, OP_PICKUP_VERIFY, orderNo, orderId, msg, existing, pending, operatorId);
                vo.setFailed(vo.getFailed() + 1);
                vo.getFailures().add(new StaffOfflineSyncVO.Failure(orderNo, OP_PICKUP_VERIFY, msg));
            }
        } catch (Exception e) {
            log.warn("[离线同步] 核销调用 OMS 失败 orderNo={}, orderId={}, err={}", orderNo, orderId, e.getMessage());
            saveFailure(exist, OP_PICKUP_VERIFY, orderNo, orderId, "订单服务不可用，请稍后重试",
                    existing, pending, operatorId);
            vo.setFailed(vo.getFailed() + 1);
            vo.getFailures().add(new StaffOfflineSyncVO.Failure(orderNo, OP_PICKUP_VERIFY, "订单服务不可用，请稍后重试"));
        }
    }

    /**
     * 处理一条网点入库（入自提点）：幂等检查 → ① oms 到件标记 → ② work 派件任务置完成 → 回写记录。
     *
     * <p>与在线同口径：在线 {@code CourierController#pickupArrive} 就是这两步串行；
     * 任一步失败都记失败（前端按退避重试），不做「半成功」——因为下游两步都幂等，重试安全。
     * 明确不做在线的守卫：{@code delivery_mode=2}、{@code pickupOrgId} 归属、任务认领人、PAY-005 支付闸门
     * 全部由 oms/work 内部端点自己校验（oms 校验派件模式与状态、work 校验任务状态与签收状态），
     * auth 不重复实现，避免两套口径打架。</p>
     *
     * @param item      单条离线记录
     * @param orderNo   业务单号（前端约定为订单号，仅用于幂等键与审计）
     * @param operatorId 操作人（登录用户ID）
     */
    private void handleInboundArrive(StaffOfflineSyncDTO.Item item, String orderNo, StaffOfflineSyncVO vo,
                                     Map<String, StaffOfflineSyncRecord> existing,
                                     List<StaffOfflineSyncRecord> pending, Long operatorId) {
        if (orderNo == null) {
            vo.setFailed(vo.getFailed() + 1);
            vo.getFailures().add(new StaffOfflineSyncVO.Failure(null, OP_INBOUND_ARRIVE, "业务单号不能为空"));
            return;
        }

        StaffOfflineSyncRecord exist = existing.get(existingKey(OP_INBOUND_ARRIVE, orderNo));
        if (exist != null && Objects.equals(exist.getSyncStatus(), STATUS_SUCCESS)) {
            vo.setSkipped(vo.getSkipped() + 1);
            return;
        }

        Map<String, Object> payload = item.getPayload();
        String orderId = payload == null ? null : asString(payload.get("orderId"));
        if (!StringUtils.hasText(orderId) || !orderId.chars().allMatch(Character::isDigit)) {
            failInbound(exist, orderNo, orderId, "缺少有效的订单ID（payload.orderId）", vo, existing, pending, operatorId);
            return;
        }

        // ① oms：入自提点标记（写 pickup_arrive_time / pickup_operator_id，不推进订单状态，幂等）
        Map<String, String> body = new HashMap<>(2);
        body.put("operatorId", operatorId == null ? "" : String.valueOf(operatorId));
        try {
            Result result = omsOrderInternalFeign.pickupArrive(orderId, body);
            boolean ok = result != null && result.get("code") instanceof Number n && n.intValue() == 0;
            if (!ok) {
                String msg = result == null ? "订单服务无响应" : String.valueOf(result.get("msg"));
                failInbound(exist, orderNo, orderId, msg, vo, existing, pending, operatorId);
                return;
            }
        } catch (Exception e) {
            log.warn("[离线同步] 入自提点调用 OMS 失败 orderNo={}, orderId={}, err={}", orderNo, orderId, e.getMessage());
            failInbound(exist, orderNo, orderId, "订单服务不可用，请稍后重试", vo, existing, pending, operatorId);
            return;
        }

        // ② work：派件任务置 COMPLETED + 已入自提点（幂等；已完成的非「已入自提点」会被拒，见 work 端点）
        Long orderIdNum = toLong(orderId);
        if (orderIdNum == null) {
            failInbound(exist, orderNo, orderId, "订单ID超出范围（payload.orderId）", vo, existing, pending, operatorId);
            return;
        }
        try {
            Map<String, Object> task = workPickupDispatchInternalFeign.findByOrderId(orderIdNum, TASK_TYPE_DISPATCH);
            Object taskId = task == null ? null : task.get("id");
            Long taskIdNum = taskId == null ? null : toLong(asString(taskId));
            if (taskIdNum == null) {
                failInbound(exist, orderNo, orderId, "派件任务不存在", vo, existing, pending, operatorId);
                return;
            }
            Result taskResult = workPickupDispatchInternalFeign.pickupArrived(taskIdNum);
            boolean ok = taskResult != null && taskResult.get("code") instanceof Number n && n.intValue() == 0;
            if (!ok) {
                String msg = taskResult == null ? "任务服务无响应" : String.valueOf(taskResult.get("msg"));
                failInbound(exist, orderNo, orderId, msg, vo, existing, pending, operatorId);
                return;
            }
        } catch (Exception e) {
            log.warn("[离线同步] 入自提点调用 work 失败 orderNo={}, orderId={}, err={}", orderNo, orderId, e.getMessage());
            failInbound(exist, orderNo, orderId, "任务服务不可用，请稍后重试", vo, existing, pending, operatorId);
            return;
        }

        saveSuccess(exist, OP_INBOUND_ARRIVE, orderNo, orderId, existing, pending, operatorId);
        vo.setSucceeded(vo.getSucceeded() + 1);
    }

    /**
     * 入自提点失败的统一出口：写失败记录 + 计入响应。
     */
    private void failInbound(StaffOfflineSyncRecord exist, String orderNo, String bizId, String reason,
                             StaffOfflineSyncVO vo, Map<String, StaffOfflineSyncRecord> existing,
                             List<StaffOfflineSyncRecord> pending, Long operatorId) {
        saveFailure(exist, OP_INBOUND_ARRIVE, orderNo, bizId, reason, existing, pending, operatorId);
        vo.setFailed(vo.getFailed() + 1);
        vo.getFailures().add(new StaffOfflineSyncVO.Failure(orderNo, OP_INBOUND_ARRIVE, reason));
    }

    /**
     * 写成功状态：已有记录（此前失败过）则更新，否则攒入待插入列表。
     */    private void saveSuccess(StaffOfflineSyncRecord exist, String opType, String orderNo, String bizId,
                             Map<String, StaffOfflineSyncRecord> existing,
                             List<StaffOfflineSyncRecord> pending, Long operatorId) {
        if (exist == null) {
            StaffOfflineSyncRecord record = new StaffOfflineSyncRecord();
            record.setOpType(opType);
            record.setOrderNo(orderNo);
            record.setBizId(bizId);
            record.setSyncStatus(STATUS_SUCCESS);
            record.setRetryCount(0);
            record.setOperatorId(operatorId);
            pending.add(record);
            // 回填索引：同一批里若还有相同 (opType, orderNo)，后续条目直接按已存在记录处理（改内存属性，不重复插入）
            existing.put(existingKey(opType, orderNo), record);
            return;
        }
        if (exist.getId() == null) {
            // 同批内尚未落库的待插入对象：改属性即可，落库由 flushInserts 统一完成
            exist.setSyncStatus(STATUS_SUCCESS);
            exist.setFailReason(null);
            exist.setBizId(bizId);
            exist.setOperatorId(operatorId);
            return;
        }
        recordMapper.update(null, Wrappers.<StaffOfflineSyncRecord>lambdaUpdate()
                .set(StaffOfflineSyncRecord::getSyncStatus, STATUS_SUCCESS)
                .set(StaffOfflineSyncRecord::getFailReason, null)
                .set(StaffOfflineSyncRecord::getBizId, bizId)
                .set(StaffOfflineSyncRecord::getOperatorId, operatorId)
                .eq(StaffOfflineSyncRecord::getId, exist.getId()));
        exist.setSyncStatus(STATUS_SUCCESS);
        exist.setFailReason(null);
        exist.setBizId(bizId);
    }

    /**
     * 写失败状态并累加 retry_count（对应前端退避重试的计数口径，第 4 次由前端推站内信）。
     */
    private void saveFailure(StaffOfflineSyncRecord exist, String opType, String orderNo,
                             String bizId, String reason, Map<String, StaffOfflineSyncRecord> existing,
                             List<StaffOfflineSyncRecord> pending, Long operatorId) {
        String trimmed = reason == null ? null : (reason.length() > 250 ? reason.substring(0, 250) : reason);
        if (exist == null) {
            StaffOfflineSyncRecord record = new StaffOfflineSyncRecord();
            record.setOpType(opType);
            record.setOrderNo(orderNo);
            record.setBizId(bizId);
            record.setSyncStatus(STATUS_FAILED);
            record.setFailReason(trimmed);
            record.setRetryCount(1);
            record.setOperatorId(operatorId);
            pending.add(record);
            existing.put(existingKey(opType, orderNo), record);
            return;
        }
        Integer retry = exist.getRetryCount() == null ? 0 : exist.getRetryCount();
        if (exist.getId() == null) {
            exist.setSyncStatus(STATUS_FAILED);
            exist.setFailReason(trimmed);
            exist.setRetryCount(retry + 1);
            exist.setBizId(bizId);
            exist.setOperatorId(operatorId);
            return;
        }
        recordMapper.update(null, Wrappers.<StaffOfflineSyncRecord>lambdaUpdate()
                .set(StaffOfflineSyncRecord::getSyncStatus, STATUS_FAILED)
                .set(StaffOfflineSyncRecord::getFailReason, trimmed)
                .set(StaffOfflineSyncRecord::getRetryCount, retry + 1)
                .set(StaffOfflineSyncRecord::getBizId, bizId)
                .set(StaffOfflineSyncRecord::getOperatorId, operatorId)
                .eq(StaffOfflineSyncRecord::getId, exist.getId()));
        exist.setSyncStatus(STATUS_FAILED);
        exist.setFailReason(trimmed);
        exist.setRetryCount(retry + 1);
        exist.setBizId(bizId);
    }

    /**
     * 把本批待新增记录一次落库。
     *
     * <p>用 MyBatis 的 {@code ExecutorType.BATCH} 开一个独立 session：SQL 仍是同一条 {@code insert}
     * （租户插件、{@code create_by/create_time} 自动填充全部照旧生效），但 50 条走「一次连接 + 一次提交」，
     * 配合 JDBC url 的 {@code rewriteBatchedStatements=true} 合并成一次网络往返。</p>
     *
     * <p>失败兜底：BATCH 提交抛错（多半是并发撞 {@code (op_type, order_no)} 唯一键）时整批回滚，
     * 再逐条补写——撞键的那条按「已存在，跳过」处理，其余照写，保证一条都不丢。</p>
     */
    private void flushInserts(List<StaffOfflineSyncRecord> pending) {
        if (pending.isEmpty()) {
            return;
        }
        SqlSession session = null;
        try {
            session = sqlSessionFactory.openSession(ExecutorType.BATCH, false);
            StaffOfflineSyncRecordMapper batchMapper = session.getMapper(StaffOfflineSyncRecordMapper.class);
            for (StaffOfflineSyncRecord record : pending) {
                batchMapper.insert(record);
            }
            session.commit();
            log.debug("[离线同步] 批量写入 {} 条同步记录（BATCH 执行器）", pending.size());
        } catch (Exception e) {
            log.warn("[离线同步] 批量写入 {} 条失败，回退逐条写入: {}", pending.size(), e.getMessage());
            if (session != null) {
                try {
                    session.rollback();
                } catch (Exception ignore) {
                    // 回滚本身失败无需再处理，下面逐条补写会兜住
                }
            }
            for (StaffOfflineSyncRecord record : pending) {
                try {
                    recordMapper.insert(record);
                } catch (DuplicateKeyException ignore) {
                    // 并发同步撞唯一键（同 opType+orderNo）：已有记录，跳过不重复建
                    log.info("离线同步记录并发写入触发唯一键（已存在，跳过）: opType={}, orderNo={}",
                            record.getOpType(), record.getOrderNo());
                }
            }
        } finally {
            if (session != null) {
                try {
                    session.close();
                } catch (Exception ignore) {
                    // 关闭失败不影响结果
                }
            }
        }
    }

    /**
     * 当前登录用户ID（字符串，直接透给 oms）；非 Web 上下文返回 null。
     */
    private String currentUserId() {
        String userId = RequestContext.getUserId();
        return StringUtils.hasText(userId) ? userId.trim() : null;
    }

    /**
     * 用户ID 字符串转数值（落 operator_id 列）；解析失败返回 null。
     */
    private static Long toLong(String userId) {
        if (userId == null) {
            return null;
        }
        try {
            return Long.valueOf(userId);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * 载荷字段转字符串；数字/布尔统一 toString，空白归一为 null。
     */
    private static String asString(Object value) {
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? null : text;
    }
}

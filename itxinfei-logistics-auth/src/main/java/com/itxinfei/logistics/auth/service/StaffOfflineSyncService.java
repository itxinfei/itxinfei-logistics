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
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 网点离线队列同步（《110》§2.4 / §2.5，后端落点 auth）。
 *
 * <p>链路：前端 uni-app 本地 SQLite {@code offline_queue} → 恢复网络后批量提交
 * {@code POST /api/staff/outlet/offline-sync}（网关 {@code /api/staff/**} → auth，StripPrefix=1）
 * → 本服务按 {@code (op_type, order_no)} 幂等 → 转 oms 内部端点落库。</p>
 *
 * <p>实现范围（用户 2026-12-21 拍板）：<b>仅 PICKUP_VERIFY 真实落库</b>；
 * DISPATCH_DRAG / PHOTO_UPLOAD / GPS_REPORT 已在契约里预留，本批不计入成功、不落记录，
 * 响应标记 pending，避免「假成功」导致前端误清本地队列。</p>
 *
 * <p>事务口径：<b>不加跨条目事务</b>——一批里混着有效与无效单，逐条独立落记录、失败不拖累整批；
 * 每条也只有单表写入，由 Mapper 自身事务保证。核销顺序为「先调 oms，成功再回写本地记录」，
 * oms 核销本身幂等，最坏情况是本地记录没写上、下次重复提交被 oms 挡掉，不会重复核销。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StaffOfflineSyncService {

    /** 单批上限（《110》§2.5：≤100 条/批） */
    public static final int MAX_BATCH_SIZE = 100;

    /** 已实现的离线操作类型 */
    public static final String OP_PICKUP_VERIFY = "PICKUP_VERIFY";

    /** 同步状态：成功 */
    private static final int STATUS_SUCCESS = 1;
    /** 同步状态：失败 */
    private static final int STATUS_FAILED = 2;

    private final StaffOfflineSyncRecordMapper recordMapper;
    private final OmsOrderInternalFeign omsOrderInternalFeign;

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

        for (StaffOfflineSyncDTO.Item item : items) {
            String opType = StringUtils.hasText(item.getOpType()) ? item.getOpType().trim() : null;
            String orderNo = StringUtils.hasText(item.getOrderNo()) ? item.getOrderNo().trim() : null;
            if (opType == null) {
                vo.setFailed(vo.getFailed() + 1);
                vo.getFailures().add(new StaffOfflineSyncVO.Failure(orderNo, null, "操作类型不能为空"));
                continue;
            }
            if (!OP_PICKUP_VERIFY.equals(opType)) {
                // 契约已定义、后端未落地：明确回 pending，前端本地保留条目
                vo.setPending(vo.getPending() + 1);
                continue;
            }
            handlePickupVerify(item, orderNo, vo);
        }
        return vo;
    }

    /**
     * 处理一条取件核销：幂等检查 → 调 oms → 回写同步记录。
     */
    private void handlePickupVerify(StaffOfflineSyncDTO.Item item, String orderNo, StaffOfflineSyncVO vo) {
        if (orderNo == null) {
            vo.setFailed(vo.getFailed() + 1);
            vo.getFailures().add(new StaffOfflineSyncVO.Failure(null, OP_PICKUP_VERIFY, "业务单号不能为空"));
            return;
        }

        StaffOfflineSyncRecord exist = findRecord(OP_PICKUP_VERIFY, orderNo);
        if (exist != null && Objects.equals(exist.getSyncStatus(), STATUS_SUCCESS)) {
            vo.setSkipped(vo.getSkipped() + 1);
            return;
        }

        Map<String, Object> payload = item.getPayload();
        String orderId = payload == null ? null : asString(payload.get("orderId"));
        String pickupCode = payload == null ? null : asString(payload.get("pickupCode"));
        if (!StringUtils.hasText(orderId) || !orderId.chars().allMatch(Character::isDigit)) {
            saveFailure(exist, OP_PICKUP_VERIFY, orderNo, orderId, "缺少有效的订单ID（payload.orderId）");
            vo.setFailed(vo.getFailed() + 1);
            vo.getFailures().add(new StaffOfflineSyncVO.Failure(orderNo, OP_PICKUP_VERIFY, "缺少有效的订单ID（payload.orderId）"));
            return;
        }
        if (!StringUtils.hasText(pickupCode)) {
            saveFailure(exist, OP_PICKUP_VERIFY, orderNo, orderId, "缺少取件码（payload.pickupCode）");
            vo.setFailed(vo.getFailed() + 1);
            vo.getFailures().add(new StaffOfflineSyncVO.Failure(orderNo, OP_PICKUP_VERIFY, "缺少取件码（payload.pickupCode）"));
            return;
        }

        // 核销人取登录态，不接受客户端传入（防越权代核销）
        String verifierId = currentUserId();
        Map<String, String> body = new HashMap<>(4);
        body.put("verifierId", verifierId == null ? "" : verifierId);
        body.put("pickupCode", pickupCode);

        try {
            Result result = omsOrderInternalFeign.pickupVerify(orderId, body);
            boolean ok = result != null && result.get("code") instanceof Number n && n.intValue() == 0;
            if (ok) {
                saveSuccess(exist, OP_PICKUP_VERIFY, orderNo, orderId);
                vo.setSucceeded(vo.getSucceeded() + 1);
            } else {
                String msg = result == null ? "订单服务无响应" : String.valueOf(result.get("msg"));
                saveFailure(exist, OP_PICKUP_VERIFY, orderNo, orderId, msg);
                vo.setFailed(vo.getFailed() + 1);
                vo.getFailures().add(new StaffOfflineSyncVO.Failure(orderNo, OP_PICKUP_VERIFY, msg));
            }
        } catch (Exception e) {
            log.warn("[离线同步] 核销调用 OMS 失败 orderNo={}, orderId={}, err={}", orderNo, orderId, e.getMessage());
            saveFailure(exist, OP_PICKUP_VERIFY, orderNo, orderId, "订单服务不可用，请稍后重试");
            vo.setFailed(vo.getFailed() + 1);
            vo.getFailures().add(new StaffOfflineSyncVO.Failure(orderNo, OP_PICKUP_VERIFY, "订单服务不可用，请稍后重试"));
        }
    }

    /**
     * 按幂等键查记录（同键唯一，正常至多一条）。
     */
    private StaffOfflineSyncRecord findRecord(String opType, String orderNo) {
        return recordMapper.selectOne(Wrappers.<StaffOfflineSyncRecord>lambdaQuery()
                .eq(StaffOfflineSyncRecord::getOpType, opType)
                .eq(StaffOfflineSyncRecord::getOrderNo, orderNo)
                .last("limit 1"));
    }

    /**
     * 写成功状态：已有记录（此前失败过）则更新，否则新增。
     */
    private void saveSuccess(StaffOfflineSyncRecord exist, String opType, String orderNo, String bizId) {
        if (exist == null) {
            StaffOfflineSyncRecord record = new StaffOfflineSyncRecord();
            record.setOpType(opType);
            record.setOrderNo(orderNo);
            record.setBizId(bizId);
            record.setSyncStatus(STATUS_SUCCESS);
            record.setRetryCount(0);
            record.setOperatorId(currentUserIdLong());
            try {
                recordMapper.insert(record);
            } catch (DuplicateKeyException e) {
                // 并发同步撞唯一键（同 opType+orderNo）：已有记录，跳过不重复建
                log.info("离线同步记录并发写入触发唯一键（已存在，跳过）: opType={}, orderNo={}", opType, orderNo);
                return;
            }
            return;
        }
        recordMapper.update(null, Wrappers.<StaffOfflineSyncRecord>lambdaUpdate()
                .set(StaffOfflineSyncRecord::getSyncStatus, STATUS_SUCCESS)
                .set(StaffOfflineSyncRecord::getFailReason, null)
                .set(StaffOfflineSyncRecord::getBizId, bizId)
                .set(StaffOfflineSyncRecord::getOperatorId, currentUserIdLong())
                .eq(StaffOfflineSyncRecord::getId, exist.getId()));
    }

    /**
     * 写失败状态并累加 retry_count（对应前端退避重试的计数口径，第 4 次由前端推站内信）。
     */
    private void saveFailure(StaffOfflineSyncRecord exist, String opType, String orderNo,
                             String bizId, String reason) {
        String trimmed = reason == null ? null : (reason.length() > 250 ? reason.substring(0, 250) : reason);
        if (exist == null) {
            StaffOfflineSyncRecord record = new StaffOfflineSyncRecord();
            record.setOpType(opType);
            record.setOrderNo(orderNo);
            record.setBizId(bizId);
            record.setSyncStatus(STATUS_FAILED);
            record.setFailReason(trimmed);
            record.setRetryCount(1);
            record.setOperatorId(currentUserIdLong());
            try {
                recordMapper.insert(record);
            } catch (DuplicateKeyException e) {
                // 并发同步撞唯一键（同 opType+orderNo）：已有记录，跳过不重复建
                log.info("离线同步记录并发写入触发唯一键（已存在，跳过）: opType={}, orderNo={}", opType, orderNo);
                return;
            }
            return;
        }
        Integer retry = exist.getRetryCount() == null ? 0 : exist.getRetryCount();
        recordMapper.update(null, Wrappers.<StaffOfflineSyncRecord>lambdaUpdate()
                .set(StaffOfflineSyncRecord::getSyncStatus, STATUS_FAILED)
                .set(StaffOfflineSyncRecord::getFailReason, trimmed)
                .set(StaffOfflineSyncRecord::getRetryCount, retry + 1)
                .set(StaffOfflineSyncRecord::getBizId, bizId)
                .set(StaffOfflineSyncRecord::getOperatorId, currentUserIdLong())
                .eq(StaffOfflineSyncRecord::getId, exist.getId()));
    }

    /**
     * 当前登录用户ID（字符串，直接透给 oms）；非 Web 上下文返回 null。
     */
    private String currentUserId() {
        String userId = RequestContext.getUserId();
        return StringUtils.hasText(userId) ? userId.trim() : null;
    }

    /**
     * 当前登录用户ID（数值，落 operator_id 列）；解析失败返回 null。
     */
    private Long currentUserIdLong() {
        String userId = currentUserId();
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

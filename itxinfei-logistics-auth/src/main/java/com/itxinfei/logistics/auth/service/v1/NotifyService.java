package com.itxinfei.logistics.auth.service.v1;

import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.itxinfei.logistics.auth.common.BizException;
import com.itxinfei.logistics.auth.common.v1.PageResult;
import com.itxinfei.logistics.auth.entity.AuthUserRole;
import com.itxinfei.logistics.auth.entity.Role;
import com.itxinfei.logistics.auth.entity.SysNotifyRecord;
import com.itxinfei.logistics.auth.mapper.AuthUserRoleMapper;
import com.itxinfei.logistics.auth.mapper.RoleMapper;
import com.itxinfei.logistics.auth.mapper.SysNotifyRecordMapper;
import com.itxinfei.logistics.common.utils.PageQuery;
import com.itxinfei.logistics.event.DriverRouteChangeNotice;
import com.itxinfei.logistics.event.RouteRecalcKeys;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

/**
 * 用户站内信（《79》卡 C：MSG-01 收件箱 / MSG-03 调度指令回执）。
 *
 * <p>设计要点：</p>
 * <ul>
 *   <li><b>只读本人</b>：分页/已读/回执全部以登录态 userId 为条件，不接受前端传 userId，避免越权读他人消息。</li>
 *   <li><b>投递幂等</b>：同租户 + 业务类型 + 业务主键 + 节点 + 接收人 只允许一条，
 *       先查后插，并发下由唯一键 {@code uk_biz_node} 兜底，捕获 {@link DuplicateKeyException} 视为已投递（返回 false）。</li>
 *   <li><b>不发短信</b>：本期唯一渠道是站内（channel=IN_SITE）；短信属外部通道，已按 2026-12-15 口径改为后台打印。</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NotifyService {

    private final SysNotifyRecordMapper notifyMapper;
    private final RoleMapper roleMapper;
    private final AuthUserRoleMapper userRoleMapper;
    private final StringRedisTemplate redisTemplate;

    /** 待推箱 JSON 读写（与 dispatch 侧同款 Jackson 3 mapper） */
    private static final tools.jackson.databind.ObjectMapper NOTICE_MAPPER = JsonMapper.builder().build();

    /** 财务角色缺失时的兜底角色（超级管理员），避免通知静默丢失 */
    public static final String ADMIN_ROLE_CODE = "ADMIN";

    /** 接收人类型：用户（sys_user） */
    public static final int RT_USER = 1;
    /** 接收人类型：会员（member_info，客户 H5 的登录身份） */
    public static final int RT_MEMBER = 2;

    /** 消息类别：订单节点 */
    public static final int TYPE_ORDER_NODE = 1;
    /** 消息类别：调度指令 */
    public static final int TYPE_DISPATCH_CMD = 2;
    /** 消息类别：系统 */
    public static final int TYPE_SYSTEM = 3;

    /** 我的消息分页（readFlag 不传=全部；type 不传=全部类别）。仅限 sys_user 域 */
    public PageResult<SysNotifyRecord> page(long pageNum, long pageSize, Integer readFlag, Integer type) {
        Long me = me();
        return doPage(me, RT_USER, pageNum, pageSize, readFlag, type);
    }

    /** 会员消息分页（客户 H5 通过内部端点调用，identity 由 BFF 解析后传入） */
    public PageResult<SysNotifyRecord> memberPage(Long memberId, long pageNum, long pageSize,
                                                  Integer readFlag, Integer type) {
        return doPage(requireReceiver(memberId), RT_MEMBER, pageNum, pageSize, readFlag, type);
    }

    private PageResult<SysNotifyRecord> doPage(Long receiverId, int receiverType, long pageNum, long pageSize,
                                               Integer readFlag, Integer type) {
        IPage<SysNotifyRecord> res = notifyMapper.selectPage(
                new Page<>(PageQuery.normalizePage(pageNum, pageSize), PageQuery.normalizeSize(pageNum, pageSize)),
                Wrappers.<SysNotifyRecord>lambdaQuery()
                        .eq(SysNotifyRecord::getReceiverType, receiverType)
                        .eq(SysNotifyRecord::getUserId, receiverId)
                        .eq(readFlag != null, SysNotifyRecord::getReadFlag, readFlag)
                        .eq(type != null, SysNotifyRecord::getType, type)
                        .orderByDesc(SysNotifyRecord::getCreateTime));
        return new PageResult<>(res.getRecords(), res.getTotal());
    }

    /** 未读数（顶栏铃铛红点，前端默认 60s 轮询） */
    public long unreadCount() {
        return doUnreadCount(me(), RT_USER);
    }

    /**
     * 司机端「最后一次改道」待推箱（M3《113》§SPEC-3.2.1）。
     *
     * <p>dispatch 在路线生效时写 {@code lastRouteUpdate:{userId}}（TTL 7 天）；
     * 司机端断线重连或再次进 App 时拉一次，用于补发「新的调度指令」弹窗。
     * 没有待推内容、Redis 不可用或 JSON 损坏都返回 null——调用方按「无需补发」处理。</p>
     */
    public DriverRouteChangeNotice lastRouteUpdate() {
        Long me = me();
        String key = RouteRecalcKeys.LAST_ROUTE_UPDATE_KEY_PREFIX + me;
        try {
            String json = redisTemplate.opsForValue().get(key);
            if (!StringUtils.hasText(json)) {
                return null;
            }
            return NOTICE_MAPPER.readValue(json, DriverRouteChangeNotice.class);
        } catch (Exception e) {
            log.warn("[站内信] 读取改道待推箱失败（按无待推处理）: userId={}", me, e);
            return null;
        }
    }

    /** 会员未读数（客户 H5） */
    public long memberUnreadCount(Long memberId) {
        return doUnreadCount(requireReceiver(memberId), RT_MEMBER);
    }

    private long doUnreadCount(Long receiverId, int receiverType) {
        Long c = notifyMapper.selectCount(Wrappers.<SysNotifyRecord>lambdaQuery()
                .eq(SysNotifyRecord::getReceiverType, receiverType)
                .eq(SysNotifyRecord::getUserId, receiverId)
                .eq(SysNotifyRecord::getReadFlag, 0));
        return c == null ? 0L : c;
    }

    /** 单条已读：只能操作本人的消息，重复已读幂等返回 */
    @Transactional(rollbackFor = Exception.class)
    public void read(Long id) {
        doRead(id, me(), RT_USER);
    }

    /** 会员单条已读（客户 H5） */
    @Transactional(rollbackFor = Exception.class)
    public void memberRead(Long id, Long memberId) {
        doRead(id, requireReceiver(memberId), RT_MEMBER);
    }

    private void doRead(Long id, Long receiverId, int receiverType) {
        SysNotifyRecord rec = mustGetMine(id, receiverId, receiverType);
        if (rec.getReadFlag() != null && rec.getReadFlag() == 1) {
            return;
        }
        SysNotifyRecord upd = new SysNotifyRecord();
        upd.setId(rec.getId());
        upd.setReadFlag(1);
        upd.setReadTime(LocalDateTime.now());
        notifyMapper.updateById(upd);
    }

    /** 全部已读，返回影响条数（前端提示"已全部标记为已读"用） */
    @Transactional(rollbackFor = Exception.class)
    public int readAll() {
        return doReadAll(me(), RT_USER);
    }

    /** 会员全部已读（客户 H5） */
    @Transactional(rollbackFor = Exception.class)
    public int memberReadAll(Long memberId) {
        return doReadAll(requireReceiver(memberId), RT_MEMBER);
    }

    private int doReadAll(Long receiverId, int receiverType) {
        List<SysNotifyRecord> unread = notifyMapper.selectList(Wrappers.<SysNotifyRecord>lambdaQuery()
                .eq(SysNotifyRecord::getReceiverType, receiverType)
                .eq(SysNotifyRecord::getUserId, receiverId)
                .eq(SysNotifyRecord::getReadFlag, 0));
        if (unread.isEmpty()) {
            return 0;
        }
        LocalDateTime now = LocalDateTime.now();
        for (SysNotifyRecord r : unread) {
            SysNotifyRecord upd = new SysNotifyRecord();
            upd.setId(r.getId());
            upd.setReadFlag(1);
            upd.setReadTime(now);
            notifyMapper.updateById(upd);
        }
        return unread.size();
    }

    /** 调度指令回执（MSG-03）：只有"需要回执"的消息可确认，重复确认幂等 */
    @Transactional(rollbackFor = Exception.class)
    public void ack(Long id) {
        doAck(id, me(), RT_USER);
    }

    /** 会员回执（客户 H5，用于"确认收到派送通知"类场景） */
    @Transactional(rollbackFor = Exception.class)
    public void memberAck(Long id, Long memberId) {
        doAck(id, requireReceiver(memberId), RT_MEMBER);
    }

    private void doAck(Long id, Long receiverId, int receiverType) {
        SysNotifyRecord rec = mustGetMine(id, receiverId, receiverType);
        if (rec.getAckRequired() == null || rec.getAckRequired() != 1) {
            throw BizException.validFail("该消息不需要回执");
        }
        if (rec.getAckedFlag() != null && rec.getAckedFlag() == 1) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        SysNotifyRecord upd = new SysNotifyRecord();
        upd.setId(rec.getId());
        upd.setAckedFlag(1);
        upd.setAckTime(now);
        // 点"确认收到"同时视为已读，省一次请求
        upd.setReadFlag(1);
        upd.setReadTime(now);
        notifyMapper.updateById(upd);
    }

    /**
     * 投递一条站内信（供业务侧/系统调用，默认投给 sys_user）。
     *
     * @return true=新投递；false=幂等命中已投递过（或参数不全被跳过），调用方不需要报错
     */
    public boolean push(Long userId, int type, String businessType, Long businessId,
                        String node, String title, String content, boolean ackRequired) {
        return push(RT_USER, userId, type, businessType, businessId, node, title, content, ackRequired);
    }

    /**
     * 投递一条站内信（显式指定接收人域）。
     *
     * @param receiverType {@link #RT_USER} 用户 / {@link #RT_MEMBER} 会员
     * @param receiverId   对应域的主键（sys_user.id 或 member_info.id）
     */
    public boolean push(int receiverType, Long receiverId, int type, String businessType, Long businessId,
                        String node, String title, String content, boolean ackRequired) {
        if (receiverId == null || !StringUtils.hasText(businessType) || !StringUtils.hasText(title)) {
            log.warn("[站内信] 参数不全已跳过: receiverType={}, receiverId={}, businessType={}, title={}",
                    receiverType, receiverId, businessType, title);
            return false;
        }
        String safeNode = node == null ? "" : node;
        long bizId = businessId == null ? 0L : businessId;
        Long exists = notifyMapper.selectCount(Wrappers.<SysNotifyRecord>lambdaQuery()
                .eq(SysNotifyRecord::getReceiverType, receiverType)
                .eq(SysNotifyRecord::getUserId, receiverId)
                .eq(SysNotifyRecord::getBusinessType, businessType)
                .eq(SysNotifyRecord::getBusinessId, bizId)
                .eq(SysNotifyRecord::getNode, safeNode));
        if (exists != null && exists > 0) {
            return false;
        }
        SysNotifyRecord rec = new SysNotifyRecord();
        rec.setReceiverType(receiverType);
        rec.setUserId(receiverId);
        rec.setType(type);
        rec.setBusinessType(businessType);
        rec.setBusinessId(bizId);
        rec.setNode(safeNode);
        rec.setTitle(title);
        rec.setContent(content);
        rec.setChannel("IN_SITE");
        rec.setReadFlag(0);
        rec.setAckRequired(ackRequired ? 1 : 0);
        rec.setAckedFlag(0);
        try {
            notifyMapper.insert(rec);
            return true;
        } catch (DuplicateKeyException e) {
            // 并发下由唯一键兜底：说明同单同节点已被别的线程投过，按幂等成功处理
            return false;
        }
    }

    /** 群发（如"派单给 N 个司机"），返回实际新增条数，逐条幂等 */
    public int pushBatch(Collection<Long> userIds, int type, String businessType, Long businessId,
                         String node, String title, String content, boolean ackRequired) {
        if (userIds == null || userIds.isEmpty()) {
            return 0;
        }
        int n = 0;
        for (Long uid : new ArrayList<>(userIds)) {
            if (push(uid, type, businessType, businessId, node, title, content, ackRequired)) {
                n++;
            }
        }
        return n;
    }

    /**
     * 按角色广播站内信（111《111》§SPEC-3.2：补贴月结完成通知）。
     *
     * <p>角色解析留在 auth 内部，业务侧只给角色 code（如 {@code FINANCE}），不需要知道有哪些人。
     * 角色下没有用户时回退 {@link #ADMIN_ROLE_CODE} 成员——"财务还没配人"是常见状态，
     * 通知不能因此静默丢失；两者都空才返回 0，由调用方记 warn。</p>
     *
     * @return 实际新投递条数（幂等命中不计）
     */
    public int pushToRoleCode(String roleCode, int type, String businessType, Long businessId,
                              String node, String title, String content, boolean ackRequired) {
        List<Long> userIds = resolveRoleUserIds(roleCode);
        int n = pushBatch(userIds, type, businessType, businessId, node, title, content, ackRequired);
        log.info("[站内信] 按角色广播 roleCode={} 命中用户 {} 人，实际投递 {} 条（businessType={}, businessId={}, node={}）",
                roleCode, userIds.size(), n, businessType, businessId, node);
        return n;
    }

    /** 角色 code → 用户 id；查不到人回退 ADMIN，仍为空返回空列表 */
    private List<Long> resolveRoleUserIds(String roleCode) {
        List<Long> ids = userIdsOfRole(roleCode);
        if (!ids.isEmpty()) {
            return ids;
        }
        log.warn("[站内信] 角色 {} 下无可用用户，回退 {}", roleCode, ADMIN_ROLE_CODE);
        return userIdsOfRole(ADMIN_ROLE_CODE);
    }

    /** 单个角色 code 的直接成员（不含继承/子角色），已按启用与未删除过滤 */
    private List<Long> userIdsOfRole(String roleCode) {
        if (!StringUtils.hasText(roleCode)) {
            return List.of();
        }
        List<Role> roles = roleMapper.selectList(Wrappers.<Role>lambdaQuery()
                .eq(Role::getCode, roleCode.trim())
                .eq(Role::getStatus, 1)
                .eq(Role::getDeleted, 0));
        if (roles == null || roles.isEmpty()) {
            return List.of();
        }
        List<Long> roleIds = roles.stream().map(Role::getId).filter(Objects::nonNull).toList();
        if (roleIds.isEmpty()) {
            return List.of();
        }
        List<AuthUserRole> links = userRoleMapper.selectList(Wrappers.<AuthUserRole>lambdaQuery()
                .in(AuthUserRole::getRoleId, roleIds));
        if (links == null || links.isEmpty()) {
            return List.of();
        }
        return links.stream().map(AuthUserRole::getUserId).filter(Objects::nonNull).distinct().toList();
    }

    // ============ 内部 ============

    private Long me() {
        try {
            return StpUtil.getLoginIdAsLong();
        } catch (Exception e) {
            throw BizException.validFail("登录已失效，请重新登录");
        }
    }

    /** 取本人的消息：不存在或不属于当前登录人一律按"消息不存在"处理，不泄露他人消息是否存在 */
    private SysNotifyRecord mustGetMine(Long id, Long receiverId, int receiverType) {
        SysNotifyRecord rec = notifyMapper.selectById(id);
        boolean mine = rec != null
                && rec.getUserId() != null && rec.getUserId().equals(receiverId)
                && rec.getReceiverType() != null && rec.getReceiverType() == receiverType;
        if (!mine) {
            throw BizException.validFail("消息不存在");
        }
        return rec;
    }

    /**
     * 按业务对象查投递与回执状态（《79》卡 C / MSG-03：调度工作台显示"已送达/未读"）。
     *
     * <p>返回整条记录但调用方只该展示状态字段；正文可能含手机号等敏感信息，接口层负责裁剪。</p>
     *
     * @param businessType 业务类型（如 DRIVER_JOB）
     * @param businessId   业务主键
     * @param node         节点（可空，空则不过滤）
     */
    public List<SysNotifyRecord> listByBusiness(String businessType, Long businessId, String node) {
        if (!StringUtils.hasText(businessType) || businessId == null) {
            return List.of();
        }
        return notifyMapper.selectList(Wrappers.<SysNotifyRecord>lambdaQuery()
                .eq(SysNotifyRecord::getBusinessType, businessType)
                .eq(SysNotifyRecord::getBusinessId, businessId)
                .eq(StringUtils.hasText(node), SysNotifyRecord::getNode, node)
                .orderByAsc(SysNotifyRecord::getCreateTime));
    }

    /** 批量版：一页列表只打一次库（避免逐行查回执状态造成 N+1） */
    public List<SysNotifyRecord> listByBusinesses(String businessType, List<Long> businessIds, String node) {
        if (!StringUtils.hasText(businessType) || businessIds == null || businessIds.isEmpty()) {
            return List.of();
        }
        return notifyMapper.selectList(Wrappers.<SysNotifyRecord>lambdaQuery()
                .eq(SysNotifyRecord::getBusinessType, businessType)
                .in(SysNotifyRecord::getBusinessId, businessIds)
                .eq(StringUtils.hasText(node), SysNotifyRecord::getNode, node)
                .orderByAsc(SysNotifyRecord::getCreateTime));
    }

    /** 内部端点传入的接收人不能为空，空即参数错误（防"投给 0 号用户"这类脏写入） */
    private Long requireReceiver(Long receiverId) {
        if (receiverId == null) {
            throw BizException.validFail("接收人不能为空");
        }
        return receiverId;
    }
}

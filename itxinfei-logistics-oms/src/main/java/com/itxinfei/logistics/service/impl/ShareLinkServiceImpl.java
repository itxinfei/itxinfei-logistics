package com.itxinfei.logistics.service.impl;

import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.entity.OmsShareLink;
import com.itxinfei.logistics.entity.Order;
import com.itxinfei.logistics.enums.OrderStatus;
import com.itxinfei.logistics.mapper.OmsShareLinkMapper;
import com.itxinfei.logistics.mapper.OrderMapper;
import com.itxinfei.logistics.service.IShareLinkService;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 运单只读分享链接实现（《79》卡 H-5 / FR-109）
 *
 * <p>三个必须守住的口径：</p>
 * <ol>
 *   <li><b>不可猜测</b>：token 用 {@link UUID#randomUUID()} 去横线（32 位十六进制），
 *       token 走唯一索引；不做自增 ID/订单号取模那类可枚举方案。</li>
 *   <li><b>固定脱敏</b>：姓名留首字、电话留前三后二、地址只留到区县一级字符数（不做地理反查），
 *       金额、机构、操作人、会员 ID 一律不出现在视图里。分享视图是"给陌生人看的运单"，
 *       少给字段比事后补权限便宜。</li>
 *   <li><b>免登录但要穿越租户</b>：匿名请求没有登录态，查链接必须跳过租户插件，
 *       查到后按记录里的 tenantId 绑定上下文再读订单（否则订单也读不到）。</li>
 * </ol>
 */
@Slf4j
@Service
public class ShareLinkServiceImpl implements IShareLinkService {

    /** 链接状态：1 有效 */
    private static final int STATUS_VALID = 1;

    /** 链接状态：0 已撤销 */
    private static final int STATUS_REVOKED = 0;

    /**
     * 订单状态中文文案（OrderStatus 的 value 是英文枚举名，直接展示给收件人会看不懂）。
     * 与 OrderDashboardServiceImpl 的 STATUS_TEXT 同口径；两处都改才算改全。
     */
    private static final Map<OrderStatus, String> STATUS_TEXT = new EnumMap<>(OrderStatus.class);

    static {
        STATUS_TEXT.put(OrderStatus.PENDING, "待取件");
        STATUS_TEXT.put(OrderStatus.PICKED_UP, "已取件");
        STATUS_TEXT.put(OrderStatus.OUTLETS_SINCE_SENT, "网点自寄");
        STATUS_TEXT.put(OrderStatus.OUTLETS_WAREHOUSE, "网点入库");
        STATUS_TEXT.put(OrderStatus.FOR_LOADING, "待装车");
        STATUS_TEXT.put(OrderStatus.IN_TRANSIT, "运输中");
        STATUS_TEXT.put(OrderStatus.OUTLETS_EX_WAREHOUSE, "网点出库");
        STATUS_TEXT.put(OrderStatus.TO_BE_DISPATCHED, "待派送");
        STATUS_TEXT.put(OrderStatus.DISPATCHING, "派送中");
        STATUS_TEXT.put(OrderStatus.RECEIVED, "已签收");
        STATUS_TEXT.put(OrderStatus.REJECTION, "拒收");
        STATUS_TEXT.put(OrderStatus.CANCELLED, "已取消");
    }

    /** 默认有效期（小时）：7 天，够收货人看完；外部化便于按业务调整 */
    @Value("${itxinfei-logistics.share-link.default-expire-hours:168}")
    private int defaultExpireHours;

    /** 有效期上限（小时）：30 天，防止有人生成"永久链接" */
    @Value("${itxinfei-logistics.share-link.max-expire-hours:720}")
    private int maxExpireHours;

    private final OmsShareLinkMapper shareLinkMapper;

    private final OrderMapper orderMapper;

    public ShareLinkServiceImpl(OmsShareLinkMapper shareLinkMapper, OrderMapper orderMapper) {
        this.shareLinkMapper = shareLinkMapper;
        this.orderMapper = orderMapper;
    }

    @Override
    public Map<String, Object> createLink(Long orderId, Integer expireHours, Integer maxViews, Long operatorId) {
        if (orderId == null) {
            throw new IllegalArgumentException("订单ID不能为空");
        }
        Order order = orderMapper.selectById(orderId);
        if (order == null) {
            throw new IllegalArgumentException("订单不存在");
        }
        // 已取消的订单不生成分享链接：给出链接却查不到有效轨迹，只会制造客服工单
        if (order.getStatus() != null && OrderStatus.lookup(order.getStatus()) == OrderStatus.CANCELLED) {
            throw new IllegalArgumentException("已取消的订单不能生成分享链接");
        }

        // 复用同订单未过期的有效链接：一人一链会让撤销变成"要撤很多条"，实际运营会漏撤
        OmsShareLink exists = findReusable(orderId);
        if (exists != null) {
            return toLinkInfo(exists, true);
        }

        int hours = normalizeExpireHours(expireHours);
        OmsShareLink link = new OmsShareLink();
        link.setOrderId(orderId);
        link.setOrderNo(order.getOrderNo());
        link.setToken(UUID.randomUUID().toString().replace("-", ""));
        link.setExpireTime(LocalDateTime.now().plusHours(hours));
        link.setMaxViews(maxViews != null && maxViews > 0 ? maxViews : null);
        link.setViewCount(0);
        link.setStatus(STATUS_VALID);
        link.setCreateBy(operatorId);
        link.setCreateTime(LocalDateTime.now());
        link.setUpdateTime(LocalDateTime.now());
        shareLinkMapper.insert(link);
        log.info("[分享链接] 订单[{}]生成分享链接 id={} 有效期{}小时 上限{}次",
                orderId, link.getId(), hours, link.getMaxViews());
        return toLinkInfo(link, false);
    }

    @Override
    public void revoke(Long id) {
        if (id == null) {
            throw new IllegalArgumentException("链接ID不能为空");
        }
        OmsShareLink link = shareLinkMapper.selectById(id);
        if (link == null) {
            throw new IllegalArgumentException("分享链接不存在");
        }
        if (Integer.valueOf(STATUS_REVOKED).equals(link.getStatus())) {
            return;
        }
        OmsShareLink update = new OmsShareLink();
        update.setId(id);
        update.setStatus(STATUS_REVOKED);
        update.setUpdateTime(LocalDateTime.now());
        shareLinkMapper.updateById(update);
        log.info("[分享链接] 撤销分享链接 id={} orderId={}", id, link.getOrderId());
    }

    @Override
    public List<OmsShareLink> listByOrder(Long orderId) {
        if (orderId == null) {
            throw new IllegalArgumentException("订单ID不能为空");
        }
        return shareLinkMapper.selectList(new com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<OmsShareLink>()
                .eq("order_id", orderId)
                .orderByDesc("create_time"));
    }

    @Override
    public Map<String, Object> viewByToken(String token) {
        if (StringUtils.isBlank(token)) {
            throw new IllegalArgumentException("分享链接无效");
        }
        OmsShareLink link = shareLinkMapper.selectByTokenIgnoreTenant(token.trim());
        if (link == null) {
            throw new IllegalArgumentException("分享链接无效或已被删除");
        }
        if (!Integer.valueOf(STATUS_VALID).equals(link.getStatus())) {
            throw new IllegalArgumentException("分享链接已被撤销");
        }
        if (link.getExpireTime() == null || link.getExpireTime().isBefore(LocalDateTime.now())) {
            throw new IllegalArgumentException("分享链接已过期");
        }
        if (link.getMaxViews() != null && link.getViewCount() != null
                && link.getViewCount() >= link.getMaxViews()) {
            throw new IllegalArgumentException("分享链接查看次数已用完");
        }

        Map<String, Object> view;
        try {
            // 绑定链接所属租户后，订单查询才被多租户插件正确过滤
            TenantContextHolder.setTenantId(link.getTenantId() == null ? 0L : link.getTenantId());
            Order order = orderMapper.selectById(link.getOrderId());
            if (order == null) {
                throw new IllegalArgumentException("分享链接对应的运单不存在");
            }
            view = buildMaskedView(order, link);
        } finally {
            TenantContextHolder.clear();
        }

        // 计数在返回后异步与否都行，这里同步 +1：次数是风控口径，宁可多加一次也不能漏
        OmsShareLink update = new OmsShareLink();
        update.setId(link.getId());
        update.setViewCount((link.getViewCount() == null ? 0 : link.getViewCount()) + 1);
        update.setUpdateTime(LocalDateTime.now());
        shareLinkMapper.updateById(update);
        return view;
    }

    /**
     * 脱敏只读视图：只给"收件人需要知道的"，不给"内部才知道的"。
     * 字段增减请同步 customer H5 分享页与《08》契约，避免前后端漂移。
     */
    private Map<String, Object> buildMaskedView(Order order, OmsShareLink link) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("orderNo", order.getOrderNo() != null ? order.getOrderNo() : String.valueOf(order.getId()));
        OrderStatus status = order.getStatus() == null ? null : OrderStatus.lookup(order.getStatus());
        view.put("status", order.getStatus());
        view.put("statusText", status == null ? "未知状态" : STATUS_TEXT.getOrDefault(status, status.getValue()));
        view.put("senderName", maskName(order.getSenderName()));
        view.put("senderPhone", maskPhone(order.getSenderPhone()));
        view.put("senderAddress", maskAddress(order.getSenderAddress()));
        view.put("receiverName", maskName(order.getReceiverName()));
        view.put("receiverPhone", maskPhone(order.getReceiverPhone()));
        view.put("receiverAddress", maskAddress(order.getReceiverAddress()));
        view.put("estimatedArrivalTime", order.getEstimatedArrivalTime());
        view.put("startTime", order.getStartTime());
        view.put("endTime", order.getEndTime());
        view.put("expireTime", link.getExpireTime());
        return view;
    }

    /**
     * 姓名脱敏：张三 → 张*；李小明 → 李**；单字保留首字
     */
    private String maskName(String name) {
        if (StringUtils.isBlank(name)) {
            return "";
        }
        String trimmed = name.trim();
        if (trimmed.length() == 1) {
            return trimmed;
        }
        return trimmed.charAt(0) + "*".repeat(trimmed.length() - 1);
    }

    /**
     * 电话脱敏：13812345678 → 138****5678；非 11 位按"留 3 头 2 尾"兜底
     */
    private String maskPhone(String phone) {
        if (StringUtils.isBlank(phone)) {
            return "";
        }
        String trimmed = phone.trim();
        if (trimmed.length() <= 5) {
            return "****";
        }
        int keep = Math.min(3, trimmed.length() - 2);
        return trimmed.substring(0, keep) + "****" + trimmed.substring(trimmed.length() - 2);
    }

    /**
     * 地址脱敏：保留省市区一级的粗粒度（按字符截断到 6 字），余下以 **** 结尾。
     * 不给门牌号，避免分享链接被当成"爬收件人地址"的入口。
     */
    private String maskAddress(String address) {
        if (StringUtils.isBlank(address)) {
            return "";
        }
        String trimmed = address.trim();
        if (trimmed.length() <= 6) {
            return trimmed;
        }
        return trimmed.substring(0, 6) + "****";
    }

    private OmsShareLink findReusable(Long orderId) {
        List<OmsShareLink> list = shareLinkMapper.selectList(
                new com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<OmsShareLink>()
                        .eq("order_id", orderId)
                        .eq("status", STATUS_VALID)
                        .gt("expire_time", LocalDateTime.now())
                        .orderByDesc("create_time"));
        return list == null || list.isEmpty() ? null : list.get(0);
    }

    private int normalizeExpireHours(Integer expireHours) {
        int hours = expireHours == null || expireHours <= 0 ? defaultExpireHours : expireHours;
        return Math.min(hours, maxExpireHours);
    }

    private Map<String, Object> toLinkInfo(OmsShareLink link, boolean reused) {
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("id", link.getId());
        info.put("orderId", link.getOrderId());
        info.put("orderNo", link.getOrderNo());
        info.put("token", link.getToken());
        info.put("expireTime", link.getExpireTime());
        info.put("maxViews", link.getMaxViews());
        info.put("viewCount", link.getViewCount());
        info.put("status", link.getStatus());
        info.put("reused", reused);
        // 前端拼分享地址用相对路径：H5 侧为 /pages/common/share/index?token=xxx，管理端只复制 token
        info.put("sharePath", "/pages/common/share/index?token=" + link.getToken());
        return info;
    }
}

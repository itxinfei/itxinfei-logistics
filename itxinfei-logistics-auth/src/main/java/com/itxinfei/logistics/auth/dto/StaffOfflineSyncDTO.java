package com.itxinfei.logistics.auth.dto;

import lombok.Data;

import java.io.Serializable;
import java.util.List;
import java.util.Map;

/**
 * 网点离线队列批量提交入参（《110》§2.4 / §2.5）。
 *
 * <p>对应前端 uni-app 本地 SQLite {@code offline_queue} 表：每次取 {@code synced IN (0,2)} 的前 100 条提交。
 * 单批上限 100 条（服务端强校验，超出直接拒绝，防止弱网恢复瞬间打爆服务）。</p>
 */
@Data
public class StaffOfflineSyncDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 待同步条目，最多 100 条 */
    private List<Item> items;

    /**
     * 单条离线操作。
     */
    @Data
    public static class Item implements Serializable {

        private static final long serialVersionUID = 1L;

        /** 业务单号（PICKUP_VERIFY 的幂等键，必填） */
        private String orderNo;

        /** 操作类型：PICKUP_VERIFY / DISPATCH_DRAG / PHOTO_UPLOAD / GPS_REPORT */
        private String opType;

        /**
         * 操作载荷。PICKUP_VERIFY 当前要求字段：
         * <ul>
         *   <li>{@code orderId}：订单主键（数字字符串，必填；oms 核销端点按主键定位订单）</li>
         *   <li>{@code pickupCode}：取件码（必填，oms 侧强校验，与入库时生成的码一致）</li>
         * </ul>
         * 核销人不由客户端传，服务端取登录态，避免越权代核销。
         */
        private Map<String, Object> payload;

        /** 证据照片的本地路径（逗号分隔或数组），PICKUP_VERIFY 当前不消费，仅随队列留痕 */
        private List<String> photoPaths;
    }
}

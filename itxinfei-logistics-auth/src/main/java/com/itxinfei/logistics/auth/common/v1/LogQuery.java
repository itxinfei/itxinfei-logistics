package com.itxinfei.logistics.auth.common.v1;

/**
 * 操作日志筛选条件（FEAT-023 增加 module/actionType/objectType/objectId 维度）。
 *
 * <p>全部为可选；空串与 null 等价，表示不过滤。</p>
 */
public record LogQuery(String keywords, String startTime, String endTime, String logType,
                       String module, String actionType, String objectType, String objectId) {

    public static LogQuery empty() {
        return new LogQuery(null, null, null, null, null, null, null, null);
    }
}

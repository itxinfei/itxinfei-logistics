package com.itxinfei.logistics.vo.dispatch;

import lombok.Data;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * 车辆/司机状态联动预览（CAP-02 / C14b 第 10 步管理端透出）。
 *
 * <p>把派车准入门禁的两个源头状态（车辆故障、司机离岗）聚合给调度看板，
 * 与既有「改派联动」面板的挂起任务清单形成「状态 → 事件 → 挂起 → 改派」可视闭环。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@Data
public class StatusLinkageVO implements Serializable {

    /** 故障中的车辆（base_truck.fault = 1） */
    private List<StatusItem> faultTrucks = new ArrayList<>();

    /** 离岗中的司机（base_truck_driver.duty_status = 0） */
    private List<StatusItem> offDutyDrivers = new ArrayList<>();

    @Data
    public static class StatusItem implements Serializable {
        /** 档案主键 id（车辆 base_truck.id / 司机 base_truck_driver.id） */
        private String id;
        /** 展示名（车辆车牌 / 司机姓名） */
        private String name;
        /** 关联账号 id（司机 userId，车辆为 null） */
        private String userId;

        public StatusItem() {
        }

        public StatusItem(String id, String name, String userId) {
            this.id = id;
            this.name = name;
            this.userId = userId;
        }
    }
}

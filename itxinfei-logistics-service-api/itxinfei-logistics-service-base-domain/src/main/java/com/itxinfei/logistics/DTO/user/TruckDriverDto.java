package com.itxinfei.logistics.DTO.user;

import java.io.Serializable;

import lombok.Data;

/**
 * TruckDriverDto
 */
@Data
public class TruckDriverDto implements Serializable {
    private static final long serialVersionUID = 4960262265247824283L;
    /**
     * id
     */
    private String id;
    /**
     * 用户Id
     */
    private String userId;
    /**
     * 所属车队id
     */
    private String fleetId;
    /**
     * 年龄
     */
    private Integer age;
    /**
     * 照片
     */
    private String picture;
    /**
     * 驾龄
     */
    private Integer drivingAge;

    /**
     * 在岗状态（CAP-02 / C14b）：1 在岗 0 离岗；null 表示未登记（不拦截）
     */
    private Integer dutyStatus;
}
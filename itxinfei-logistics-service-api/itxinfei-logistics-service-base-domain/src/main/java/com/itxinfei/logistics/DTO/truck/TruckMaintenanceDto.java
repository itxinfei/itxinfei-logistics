package com.itxinfei.logistics.DTO.truck;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDate;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

/**
 * 车辆维保/保险/违章登记 DTO（CMP，见《07》§11.9 /《81》T3）。
 *
 * <p>type：1 维保 / 2 保险 / 3 违章。</p>
 */
@Data
public class TruckMaintenanceDto implements Serializable {
    private static final long serialVersionUID = 1L;

    /** id */
    private String id;

    /** 车辆 base_truck.id */
    private String truckId;

    /** 车牌号（列表展示冗余，由 base 查询时批量补齐） */
    private String truckPlate;

    /** 记录类型：1 维保 / 2 保险 / 3 违章 */
    private Integer type;

    /** 项目（如 二级保养 / 交强险 / 超速违章） */
    private String item;

    /** 记录日期 */
    @JsonFormat(pattern = "yyyy-MM-dd")
    private LocalDate recordDate;

    /** 下次到期日 */
    @JsonFormat(pattern = "yyyy-MM-dd")
    private LocalDate nextDate;

    /**
     * 保险单号（type=2 保险时登记）。
     *
     * <p>CMP-03④：保险单号属敏感信息，列表/详情返回前统一经
     * {@link com.itxinfei.logistics.common.utils.SensitiveMasker#maskCertNo} 展示脱敏，
     * 库内保留明文；写入接口不做脱敏（录入端需要完整值）。</p>
     */
    private String policyNo;

    /** 金额 */
    private BigDecimal amount;

    /** 备注 */
    private String remark;
}

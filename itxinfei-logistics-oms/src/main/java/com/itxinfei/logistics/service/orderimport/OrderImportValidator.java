/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：订单导入校验器
 */
package com.itxinfei.logistics.service.orderimport;

import com.itxinfei.logistics.DTO.OrderCargoDto;
import com.itxinfei.logistics.DTO.OrderDTO;
import com.itxinfei.logistics.DTO.OrderImportErrorItemDTO;
import com.itxinfei.logistics.DTO.OrderImportRowDTO;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * 批量导入行校验器（FEAT-002）。
 *
 * <p>导入要求「哪一行的哪个字段因为什么失败」，因此这里不走 Bean Validation 的全局 {@code @Valid}，
 * 而是逐字段手工校验并累积所有错误：一行可能同时多个字段不合法，一次导完让操作者一次改完。</p>
 *
 * <p>字段名固定使用模板列名（中文），与导入模板的表头一一对应，便于定位回原文件。
 * 校验只做「格式与必填」，地址能否解析、金额能否算出属于业务校验，在预检/提交时由计费链路给出。</p>
 */
@Component
public class OrderImportValidator {

    /** 模板列名常量：避免各处硬编码中文导致对不上模板 */
    public static final String COL_EXTERNAL_NO = "外部单号";
    public static final String COL_MEMBER_ID = "货主会员ID";
    public static final String COL_ORDER_TYPE = "订单类型";
    public static final String COL_PICKUP_TYPE = "取件类型";
    public static final String COL_PAYMENT_METHOD = "付款方式";
    public static final String COL_DELIVERY_MODE = "投递方式";
    public static final String COL_PICKUP_ORG = "自提点";
    public static final String COL_SENDER_NAME = "寄件人";
    public static final String COL_SENDER_PHONE = "寄件电话";
    public static final String COL_SENDER_ADDRESS = "寄件详细地址";
    public static final String COL_RECEIVER_NAME = "收件人";
    public static final String COL_RECEIVER_PHONE = "收件电话";
    public static final String COL_RECEIVER_ADDRESS = "收件详细地址";
    public static final String COL_CARGO_NAME = "货物名称";
    public static final String COL_QUANTITY = "数量";
    public static final String COL_WEIGHT = "单件重量";
    public static final String COL_TOTAL_WEIGHT = "总重量";
    public static final String COL_VOLUME = "单件体积";

    /** 地址簿ID列：BFF 侧解析后可能为空，oms 不再强校验（解析结果已由文本地址承载） */
    private static final int MAX_NAME_LENGTH = 50;
    private static final int MAX_PHONE_LENGTH = 32;
    private static final int MAX_ADDRESS_LENGTH = 200;
    private static final int MAX_CARGO_NAME_LENGTH = 100;

    /**
     * 校验一行（含 BFF 预置错误的优先判定）。
     *
     * @param row 导入行
     * @return 错误列表；空列表表示通过
     */
    public List<OrderImportErrorItemDTO> validate(OrderImportRowDTO row) {
        if (row == null) {
            return new ArrayList<>(List.of(new OrderImportErrorItemDTO("整行", "行数据为空")));
        }
        // BFF 侧（会员存在性 / 地址簿归属）已判定的错误优先，保证失败原因精确到来源
        if (StringUtils.isNotBlank(row.getPresetError())) {
            List<OrderImportErrorItemDTO> preset = new ArrayList<>();
            preset.add(new OrderImportErrorItemDTO("整行", StringUtils.trim(row.getPresetError())));
            return preset;
        }
        return validate(row.getOrder());
    }

    /**
     * 校验一行订单数据。
     *
     * @param order 该行映射出的订单（不可为 null，调用方已保证）
     * @return 错误列表；空列表表示通过
     */
    public List<OrderImportErrorItemDTO> validate(OrderDTO order) {
        List<OrderImportErrorItemDTO> errors = new ArrayList<>();
        if (order == null) {
            errors.add(new OrderImportErrorItemDTO("整行", "订单数据为空"));
            return errors;
        }

        // 外部单号：必填、去空格后 ≤64（uk_tenant_external_no 的列宽）
        String externalNo = StringUtils.trimToEmpty(order.getExternalNo());
        if (StringUtils.isBlank(externalNo)) {
            errors.add(new OrderImportErrorItemDTO(COL_EXTERNAL_NO, "不能为空"));
        } else if (externalNo.length() > 64) {
            errors.add(new OrderImportErrorItemDTO(COL_EXTERNAL_NO,
                    "超长：最多 64 个字符，当前 " + externalNo.length()));
        }

        // 货主会员ID：必填（是否存在由 BFF 调 user 服务校验）
        if (StringUtils.isBlank(order.getMemberId())) {
            errors.add(new OrderImportErrorItemDTO(COL_MEMBER_ID, "不能为空"));
        }

        // 订单类型：1 同城 / 2 城际
        checkEnum(errors, COL_ORDER_TYPE, order.getOrderType(), 1, 2);
        // 取件类型：1 网点自寄 / 2 上门取件
        checkEnum(errors, COL_PICKUP_TYPE, order.getPickupType(), 1, 2);
        // 付款方式：1 预结 / 2 到付
        checkEnum(errors, COL_PAYMENT_METHOD, order.getPaymentMethod(), 1, 2);

        // 投递方式：可空（NULL 视为送上门）；填了必须是 1/2，且自提点自取必须给自提点
        Integer deliveryMode = order.getDeliveryMode();
        if (deliveryMode != null && deliveryMode != 1 && deliveryMode != 2) {
            errors.add(new OrderImportErrorItemDTO(COL_DELIVERY_MODE, "只能填 1（送上门）或 2（自提点自取）"));
        }
        if (Integer.valueOf(2).equals(deliveryMode) && StringUtils.isBlank(order.getPickupOrgId())) {
            errors.add(new OrderImportErrorItemDTO(COL_PICKUP_ORG, "投递方式为「自提点自取」时必须填写"));
        }

        // 收发双方：姓名/电话/详细地址必填
        checkText(errors, COL_SENDER_NAME, order.getSenderName(), true, MAX_NAME_LENGTH);
        checkPhone(errors, COL_SENDER_PHONE, order.getSenderPhone());
        checkText(errors, COL_SENDER_ADDRESS, order.getSenderAddress(), true, MAX_ADDRESS_LENGTH);
        checkText(errors, COL_RECEIVER_NAME, order.getReceiverName(), true, MAX_NAME_LENGTH);
        checkPhone(errors, COL_RECEIVER_PHONE, order.getReceiverPhone());
        checkText(errors, COL_RECEIVER_ADDRESS, order.getReceiverAddress(), true, MAX_ADDRESS_LENGTH);

        // 货物明细：一行一货，必须有货
        OrderCargoDto cargo = order.getOrderCargoDto();
        if (cargo == null) {
            errors.add(new OrderImportErrorItemDTO(COL_CARGO_NAME, "缺少货物明细"));
        } else {
            checkText(errors, COL_CARGO_NAME, cargo.getName(), false, MAX_CARGO_NAME_LENGTH);
            Integer quantity = cargo.getQuantity();
            if (quantity == null || quantity < 1) {
                errors.add(new OrderImportErrorItemDTO(COL_QUANTITY, "必须是不小于 1 的整数"));
            }
            BigDecimal weight = cargo.getWeight();
            BigDecimal totalWeight = cargo.getTotalWeight();
            boolean weightOk = (weight != null && weight.compareTo(BigDecimal.ZERO) > 0)
                    || (totalWeight != null && totalWeight.compareTo(BigDecimal.ZERO) > 0);
            if (!weightOk) {
                errors.add(new OrderImportErrorItemDTO(COL_WEIGHT,
                        "「单件重量」与「总重量」至少要有一个大于 0"));
            }
            checkPositiveIfPresent(errors, COL_VOLUME, cargo.getVolume());
        }
        return errors;
    }

    private void checkEnum(List<OrderImportErrorItemDTO> errors, String field, Integer value, int... allowed) {
        if (value == null) {
            errors.add(new OrderImportErrorItemDTO(field, "不能为空"));
            return;
        }
        for (int a : allowed) {
            if (a == value) {
                return;
            }
        }
        StringBuilder sb = new StringBuilder("取值非法，只支持：");
        for (int i = 0; i < allowed.length; i++) {
            if (i > 0) {
                sb.append(" / ");
            }
            sb.append(allowed[i]);
        }
        errors.add(new OrderImportErrorItemDTO(field, sb.toString()));
    }

    private void checkText(List<OrderImportErrorItemDTO> errors, String field, String value,
                           boolean required, int maxLength) {
        String text = StringUtils.trimToEmpty(value);
        if (required && text.isEmpty()) {
            errors.add(new OrderImportErrorItemDTO(field, "不能为空"));
            return;
        }
        if (!text.isEmpty() && text.length() > maxLength) {
            errors.add(new OrderImportErrorItemDTO(field,
                    "超长：最多 " + maxLength + " 个字符，当前 " + text.length()));
        }
    }

    /**
     * 电话：必填，宽松格式（去掉空格/横线后 5~20 位数字，容忍分机与区号写法）。
     */
    private void checkPhone(List<OrderImportErrorItemDTO> errors, String field, String value) {
        String phone = StringUtils.trimToEmpty(value);
        if (phone.isEmpty()) {
            errors.add(new OrderImportErrorItemDTO(field, "不能为空"));
            return;
        }
        String digits = phone.replaceAll("[\\s\\-]", "");
        if (!digits.matches("\\d{5,20}")) {
            errors.add(new OrderImportErrorItemDTO(field, "格式非法：应为 5~20 位数字（可含空格或短横线）"));
        }
    }

    private void checkPositiveIfPresent(List<OrderImportErrorItemDTO> errors, String field, BigDecimal value) {
        if (value != null && value.compareTo(BigDecimal.ZERO) <= 0) {
            errors.add(new OrderImportErrorItemDTO(field, "必须大于 0"));
        }
    }
}

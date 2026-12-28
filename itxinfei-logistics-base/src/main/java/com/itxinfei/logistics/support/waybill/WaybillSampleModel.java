package com.itxinfei.logistics.support.waybill;

import com.itxinfei.logistics.common.utils.SensitiveMasker;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;

/**
 * 面单模板「示例数据」模型（WD-05 模板编辑预览用）。
 *
 * <p><b>只用于预览示意版式</b>：值全部是虚构的演示串，响应里带 {@code sample=true}，
 * 管理端预览区固定提示「示例数据」。禁止把这里的值当成真实订单数据展示，也禁止写回任何表。</p>
 *
 * <p>示例值仍走 {@link SensitiveMasker}，保证预览看到的脱敏形态与真实面单一致
 * （否则租户会按「明文」预期去排版，实际打印出来是隐位的，版式对不上）。</p>
 */
@Component
public class WaybillSampleModel {

    /** 演示单号：明显的前缀，避免与真实单号混淆 */
    public static final String SAMPLE_ORDER_NO = "DEMO20261228001";

    private static final DateTimeFormatter PRINT_TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final WaybillQrCodeGenerator qrCodeGenerator;

    public WaybillSampleModel(WaybillQrCodeGenerator qrCodeGenerator) {
        this.qrCodeGenerator = qrCodeGenerator;
    }

    /**
     * 组装与 {@code WaybillServiceImpl#buildModel} 同键集的示例模型。
     * 键集必须与真实渲染模型保持一致，否则预览看不到某些字段的效果。
     */
    public Map<String, Object> build() {
        Map<String, Object> model = new HashMap<>(16);
        model.put("orderNo", SAMPLE_ORDER_NO);
        model.put("senderName", SensitiveMasker.maskName("张建国"));
        model.put("senderPhone", SensitiveMasker.maskPhone("13800001111"));
        model.put("senderAddress", SensitiveMasker.maskAddress("XX路1号3单元502室"));
        model.put("receiverName", SensitiveMasker.maskName("李秀兰"));
        model.put("receiverPhone", SensitiveMasker.maskPhone("13900002222"));
        model.put("receiverAddress", SensitiveMasker.maskAddress("YY路8号2单元301室"));
        model.put("cargoDesc", "演示货物×2件；总重5kg；总体积0.02m³");
        model.put("freight", "12.50");
        model.put("driverName", "李师傅");
        model.put("signTime", "2026-12-28 10:30");
        model.put("printTime", LocalDateTime.now().format(PRINT_TIME_FORMAT));
        // 二维码内容即演示单号：不含任何个人信息
        model.put("qrCode", qrCodeGenerator.dataUri(SAMPLE_ORDER_NO));
        // 无签名图：留空可验证租户写了 ${signImage} 时版面是否仍然成立
        model.put("signImage", "");
        return model;
    }
}

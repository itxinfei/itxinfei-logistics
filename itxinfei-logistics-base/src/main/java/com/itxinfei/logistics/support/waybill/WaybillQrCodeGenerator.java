package com.itxinfei.logistics.support.waybill;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.util.EnumMap;
import java.util.Map;

/**
 * 面单二维码（A-5）。
 *
 * <p><b>只允许编码 orderNo</b>（《104》§3.2：扫码直达订单详情，禁止放手机号等个人信息）。
 * 输出 PNG 的 data URI，直接给模板 {@code <img src="${qrCode}">} 用。</p>
 */
@Component
public class WaybillQrCodeGenerator {

    /** 边长（px），热敏 100mm 宽度下 96px ≈ 24mm */
    private static final int SIZE = 96;

    public String dataUri(String orderNo) {
        if (orderNo == null || orderNo.isEmpty()) {
            return "";
        }
        try {
            QRCodeWriter writer = new QRCodeWriter();
            Map<EncodeHintType, Object> hints = new EnumMap<>(EncodeHintType.class);
            hints.put(EncodeHintType.CHARACTER_SET, "UTF-8");
            hints.put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M);
            hints.put(EncodeHintType.MARGIN, 1);
            BitMatrix matrix = writer.encode(orderNo, BarcodeFormat.QR_CODE, SIZE, SIZE, hints);
            try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                MatrixToImageWriter.writeToStream(matrix, "PNG", out);
                return "data:image/png;base64,"
                        + java.util.Base64.getEncoder().encodeToString(out.toByteArray());
            }
        } catch (Exception e) {
            throw new IllegalStateException("面单二维码生成失败: orderNo=" + orderNo, e);
        }
    }
}

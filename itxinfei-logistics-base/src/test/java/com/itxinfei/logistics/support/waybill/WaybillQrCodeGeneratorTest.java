package com.itxinfei.logistics.support.waybill;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.client.j2se.BufferedImageLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 面单二维码单测（A-5 /《104》§3.2）：只编码 orderNo，可解码回读校验。
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-26
 */
@DisplayName("面单二维码：只编码订单号")
class WaybillQrCodeGeneratorTest {

    private final WaybillQrCodeGenerator generator = new WaybillQrCodeGenerator();

    @Test
    @DisplayName("输出 PNG data URI，且解码内容等于入参订单号")
    void encodesOrderNoOnly() throws Exception {
        String orderNo = "WL20261226000123";
        String uri = generator.dataUri(orderNo);
        assertTrue(uri.startsWith("data:image/png;base64,"), "必须是 PNG data URI");

        byte[] png = Base64.getDecoder().decode(uri.substring("data:image/png;base64,".length()));
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(png));
        assertEquals(96, image.getWidth(), "边长固定 96px");
        assertEquals(96, image.getHeight());

        BinaryBitmap bitmap = new BinaryBitmap(
                new HybridBinarizer(new BufferedImageLuminanceSource(image)));
        String decoded = new MultiFormatReader().decode(bitmap).getText();
        assertEquals(orderNo, decoded, "二维码内容必须与订单号一致");
    }

    @Test
    @DisplayName("空订单号返回空串，不生成无意义二维码")
    void blankOrderNoYieldsEmpty() {
        assertEquals("", generator.dataUri(null));
        assertEquals("", generator.dataUri(""));
    }
}

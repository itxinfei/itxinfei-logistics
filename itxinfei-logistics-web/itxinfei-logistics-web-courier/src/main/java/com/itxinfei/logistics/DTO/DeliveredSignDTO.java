package com.itxinfei.logistics.DTO;

import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * 妥投（签收/拒收）凭证入参（快递员端 App）
 *
 * <p>对应接口 PUT /courier/delivered/{tranOrderId}/{status} 的请求体；
 * 条件必填规则在 CourierController.delivered 方法开头手写校验（web-courier 模块无 bean validation 触发先例，
 * 故本类不声明校验注解，约束以控制器手写为准）：</p>
 * <ul>
 *     <li>status=1 签收 / 2 部分签收（映射 status=1 + partial）：默认要求 {@link #signSignature} 必填（非空白）；配置
 *         {@code pod.sign.required-mode=ANY_OF_PHOTO_SIGNATURE} 时放宽为「签名或现场照片至少其一」</li>
 *     <li>status=2 部分签收：{@link #receivedCount} 与 {@link #partialReason} 必填，且实收必须小于后端计划件数</li>
 *     <li>status=0 拒收：{@link #signRemark} 必填（非空白，即拒收原因）</li>
 *     <li>{@link #signPictures} 过滤空白元素后最多 3 个；签名图/备注最长 500 字符</li>
 *     <li>{@link #signLng}/{@link #signLat}/{@link #signTime} 选填，由移动端上报，落库供结构化追溯</li>
 * </ul>
 * <p>请求体声明为 {@code @RequestBody(required = false)}：完全不带 body 不会触发消息解析异常，
 * 但缺失条件必填凭证时仍返回 400——不存在无凭证妥投的兼容口子，旧版 App 须随本批升级。</p>
 */
@Data
public class DeliveredSignDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 签收照片URL列表，最多3张；选填，拒收时也可不传
     */
    private List<String> signPictures;

    /**
     * 手写签名图片URL，签收时必填（非空白）
     */
    private String signSignature;

    /**
     * 签收备注/拒收原因，拒收时必填（非空白）
     */
    private String signRemark;

    /**
     * 签收经度（GCJ-02，移动端上报；选填，用于结构化追溯，与图片水印同源）
     */
    private String signLng;

    /**
     * 签收纬度（GCJ-02，移动端上报；选填）
     */
    private String signLat;

    /**
     * 签收采集时间（移动端上报时刻 yyyy-MM-dd HH:mm:ss；选填，区别于服务端 confirm_time）
     */
    private String signTime;

    /**
     * 计划件数（C20；选填，仅用于差异告警留痕，不参与判定与结算比例；
     * 权威基准为后端 SUM(oms_order_cargo.quantity)）
     */
    private Integer planQuantity;

    /**
     * 实收件数（C20；0 &lt; receivedCount &lt; 后端 planQuantity 判为部分签收；
     * 传 0/负数、大于后端计划、或 status=2 未传均返回 400）
     */
    private Integer receivedCount;

    /**
     * 部分签收原因（C20；实收少于计划时必填，一期自由文本）
     */
    private String partialReason;
}

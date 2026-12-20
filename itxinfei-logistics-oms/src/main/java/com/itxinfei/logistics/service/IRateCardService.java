package com.itxinfei.logistics.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.IService;
import com.itxinfei.logistics.DTO.OrderDTO;
import com.itxinfei.logistics.entity.RateCard;
import com.itxinfei.logistics.entity.RateCardItem;
import com.itxinfei.logistics.service.dto.RateCardPriceResult;

import java.util.List;

/**
 * 费率卡服务（FEAT-004）
 */
public interface IRateCardService extends IService<RateCard> {

    /**
     * 新增/修改费率卡（含明细整体覆盖：先删后插）。
     * 草稿态可反复保存；发布校验不通过抛 IllegalArgumentException。
     *
     * @param card     卡头（id 空=新增）
     * @param items    明细列表（可空；发布时至少一条基础运费）
     * @param operator 操作人
     * @return 落库后的卡头
     */
    RateCard saveCard(RateCard card, List<RateCardItem> items, Long operator);

    /** 发布（仅草稿/停用可发布，发布前做完整校验）；返回 false=不存在 */
    boolean publish(Long id, Long operator);

    /** 停用（不再参与计费）；返回 false=不存在 */
    boolean disable(Long id, Long operator);

    /** 启用（回到已发布态，参与计费）；返回 false=不存在 */
    boolean enable(Long id, Long operator);

    /** 分页查询（keyword 匹配 card_no/card_name；status/cityId 过滤） */
    Page<RateCard> page(Integer page, Integer pageSize, String keyword, Integer status, String receiverCityId);

    /** 详情：卡头 + 明细（按 item_type、seq 升序） */
    List<RateCardItem> listItems(Long cardId);

    /**
     * 计费衔接：按「目的城市/区县 + 业务日期」匹配已发布费率卡并算价。
     * 匹配顺序＝区县精确 &gt; 仅城市 &gt; 不限区域，同级取最新 id；
     * 命中卡内重量段取「下限最小」的一条（两端都含，1kg 落「1kg 以内」段、1.01kg 落下一段）。
     *
     * @return 计费结果（含基础运费与附加费分项）；未命中/参数不足返回 null
     */
    RateCardPriceResult matchAndCalc(OrderDTO orderDTO);
}

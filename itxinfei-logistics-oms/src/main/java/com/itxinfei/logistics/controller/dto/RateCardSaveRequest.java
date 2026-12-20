package com.itxinfei.logistics.controller.dto;

import com.itxinfei.logistics.entity.RateCard;
import com.itxinfei.logistics.entity.RateCardItem;
import lombok.Data;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * 费率卡保存请求体（FEAT-004）：卡头 + 明细整体提交，服务端按「覆盖」语义处理明细。
 */
@Data
public class RateCardSaveRequest implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 卡头（id 空=新增） */
    private RateCard card;

    /** 明细列表（基础运费重量段 + 附加费项）；空/null 表示不保留任何明细 */
    private List<RateCardItem> items = new ArrayList<>();
}

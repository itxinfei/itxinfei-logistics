/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：管理端订单导入服务
 */
package com.itxinfei.logistics.service;

import com.itxinfei.logistics.DTO.AddressBookDTO;
import com.itxinfei.logistics.DTO.MemberDTO;
import com.itxinfei.logistics.DTO.OrderDTO;
import com.itxinfei.logistics.DTO.OrderImportRequestDTO;
import com.itxinfei.logistics.DTO.OrderImportResultDTO;
import com.itxinfei.logistics.DTO.OrderImportRowDTO;
import com.itxinfei.logistics.DTO.OrderImportSubmitResultDTO;
import com.itxinfei.logistics.feign.AddressBookFeign;
import com.itxinfei.logistics.feign.MemberFeign;
import com.itxinfei.logistics.feign.OrderFeign;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 管理端批量导入聚合服务（FEAT-002 / ORD-01）。
 *
 * <p>分工：oms 只做「字段校验 + 计费 + 落库」，不认识会员与地址簿；
 * 本服务在下发前完成两类跨域校验与数据补全：</p>
 * <ol>
 *   <li>货主会员存在性（MemberFeign.detail）；</li>
 *   <li>地址簿解析（hybrid：填了地址簿 id 就用 id 覆盖收发姓名/电话/详址/区划，归属由 user 服务校验；
 *       留空则保留模板里的文本地址）。</li>
 * </ol>
 *
 * <p>这两类错误发生在 oms 之前，因此写入 {@code presetError} 随请求下发，
 * 由 oms 校验器优先返回——保证失败行同样计入批次统计并带回统一结构（行号+字段+原因）。</p>
 */
@Slf4j
@Service
public class OrderImportService {

    @Autowired
    private OrderFeign orderFeign;
    @Autowired
    private AddressBookFeign addressBookFeign;
    @Autowired
    private MemberFeign memberFeign;

    /**
     * 预检：聚合后透传 oms，不落库。
     */
    public List<OrderImportResultDTO> preview(OrderImportRequestDTO request) {
        prepare(request);
        return orderFeign.importPreview(request);
    }

    /**
     * 提交：聚合后透传 oms，落批次并逐行建单。
     */
    public OrderImportSubmitResultDTO submit(OrderImportRequestDTO request) {
        prepare(request);
        return orderFeign.importSubmit(request);
    }

    /**
     * 逐行做会员校验与地址簿解析，把跨域错误写进 presetError。
     */
    private void prepare(OrderImportRequestDTO request) {
        if (request.getRows() == null) {
            return;
        }
        for (OrderImportRowDTO row : request.getRows()) {
            OrderDTO order = row.getOrder();
            if (order == null) {
                row.setPresetError("订单数据为空");
                continue;
            }
            String memberId = StringUtils.trimToNull(order.getMemberId());
            order.setMemberId(memberId);
            if (memberId == null) {
                row.setPresetError("货主会员ID不能为空");
                continue;
            }
            MemberDTO member = memberFeign.detail(memberId);
            if (member == null) {
                row.setPresetError("货主会员不存在：" + memberId);
                continue;
            }
            List<String> errors = new ArrayList<>();
            applyAddressBook(order, true, memberId, errors);
            applyAddressBook(order, false, memberId, errors);
            if (!errors.isEmpty()) {
                row.setPresetError(String.join("；", errors));
            }
        }
    }

    /**
     * 用地址簿覆盖一方的收发信息；地址簿 id 留空时保持文本地址不变（hybrid 口径）。
     */
    private void applyAddressBook(OrderDTO order, boolean sender, String memberId, List<String> errors) {
        String addressId = sender
                ? StringUtils.trimToNull(order.getSenderAddressId())
                : StringUtils.trimToNull(order.getReceiverAddressId());
        if (addressId == null) {
            return;
        }
        // 归属校验：不属于该会员或已删除一律返回 null（AddressBookInternalController 口径）
        AddressBookDTO book = addressBookFeign.detail(addressId, memberId);
        if (book == null) {
            errors.add((sender ? "寄件" : "收件") + "地址簿[" + addressId + "]不存在或不属于该货主");
            return;
        }
        if (sender) {
            order.setSenderName(book.getName());
            order.setSenderPhone(book.getPhoneNumber());
            order.setSenderProvinceId(toIdString(book.getProvinceId()));
            order.setSenderCityId(toIdString(book.getCityId()));
            order.setSenderCountyId(toIdString(book.getCountyId()));
            order.setSenderTownId(toIdString(book.getTownId()));
            order.setSenderVillageId(toIdString(book.getVillageId()));
            order.setSenderAddress(book.getAddress());
        } else {
            order.setReceiverName(book.getName());
            order.setReceiverPhone(book.getPhoneNumber());
            order.setReceiverProvinceId(toIdString(book.getProvinceId()));
            order.setReceiverCityId(toIdString(book.getCityId()));
            order.setReceiverCountyId(toIdString(book.getCountyId()));
            order.setReceiverTownId(toIdString(book.getTownId()));
            order.setReceiverVillageId(toIdString(book.getVillageId()));
            order.setReceiverAddress(book.getAddress());
        }
    }

    private String toIdString(Long id) {
        return id == null ? null : String.valueOf(id);
    }
}

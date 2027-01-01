/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/logistics
 * 描述：EMS 快递管理服务（收件→分拣→发运，派件复用 DIS）
 */
package com.itxinfei.logistics.service;

import com.itxinfei.logistics.DTO.EmsBatchIntakeDTO;
import com.itxinfei.logistics.DTO.EmsRuleDTO;
import com.itxinfei.logistics.entity.EmsHandoverRecord;
import com.itxinfei.logistics.entity.EmsIntakeRecord;
import com.itxinfei.logistics.entity.EmsSortResult;
import com.itxinfei.logistics.entity.EmsSortRule;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;

import java.util.List;

/**
 * EMS 快递管理域服务（EMS-01~03）。
 *
 * <p>口径：收件登记与订单一一对应（收件即建单，复用既有订单状态机，不新建状态机）；
 * 分拣按启用的路由规则（目的地前缀 startsWith 匹配、priority 小者先）生成装车清单；
 * 发运交接按线路汇总留痕；派件流转复用既有 DIS 取派件链路。</p>
 */
public interface IEmsService {

    /** EMS-01 批量收件登记：逐单建运单（订单）+ 收件清单留痕 */
    List<EmsIntakeRecord> batchIntake(EmsBatchIntakeDTO dto);

    /** EMS-01 收件清单分页（可按运单号/分拣状态过滤） */
    Page<EmsIntakeRecord> intakePage(int page, int pageSize, String waybillNo, Integer sortStatus);

    /** EMS-02 路由规则分页 */
    Page<EmsSortRule> rulePage(int page, int pageSize, String ruleName, Integer status);

    /** EMS-02 新增/修改路由规则 */
    EmsSortRule saveRule(EmsRuleDTO dto);

    /** EMS-02 停用/启用路由规则 */
    boolean toggleRuleStatus(Long id, Integer status);

    /** EMS-02 按规则全量分拣（幂等：同运单重跑覆盖装车序号） */
    int sortAll();

    /** EMS-02 装车清单分页（可按线路过滤） */
    Page<EmsSortResult> sortResultPage(int page, int pageSize, Long lineId);

    /** EMS-03 发运交接：按线路汇总已分拣未交接运单，落交接单并回写交接状态 */
    EmsHandoverRecord handover(Long lineId, Long fromStationId, Long toStationId,
                              Long handoverBy, String remark);

    /** EMS-03 交接记录分页（按线路可选过滤，交接时间倒序） */
    Page<EmsHandoverRecord> handoverPage(int page, int pageSize, Long lineId);
}

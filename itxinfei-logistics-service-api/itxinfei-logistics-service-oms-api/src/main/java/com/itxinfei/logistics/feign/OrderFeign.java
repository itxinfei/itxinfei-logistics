package com.itxinfei.logistics.feign;

import com.itxinfei.logistics.DTO.OrderCancelDTO;
import com.itxinfei.logistics.DTO.OrderDTO;
import com.itxinfei.logistics.DTO.OrderImportRequestDTO;
import com.itxinfei.logistics.DTO.OrderImportResultDTO;
import com.itxinfei.logistics.DTO.OrderImportSubmitResultDTO;
import com.itxinfei.logistics.DTO.OrderLocationDto;
import com.itxinfei.logistics.DTO.OrderSearchDTO;
import com.itxinfei.logistics.DTO.OrderStatusHistoryDTO;
import com.itxinfei.logistics.DTO.PickupReminderDTO;
import com.itxinfei.logistics.DTO.dashboard.OrderOverviewDTO;
import com.itxinfei.logistics.DTO.dashboard.OrderTrendDTO;
import com.itxinfei.logistics.DTO.dashboard.PendingOrderDTO;
import com.itxinfei.logistics.common.utils.PageResponse;
import com.itxinfei.logistics.common.utils.Result;
// R2④：list 返回类型已改为 OrderDTO，不再依赖 entity 包
import com.itxinfei.logistics.feign.fallback.OrderFeignFallback;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.*;
import io.swagger.v3.oas.annotations.Hidden;

import java.util.List;
import java.util.Map;

/**
 * 订单 Feign 契约
 *
 * <p>⚠️ 过渡契约：订单主键为 String（itxinfei-logistics-oms 尚未切库），全部 {@code String id}
 * 入参/OrderDTO.id 均属遗留口径。String → Long 的统一收敛跟随
 * 《53-全量重构总体规划》执行，禁止单独改动类型（会造成跨服务反序列化不兼容）。</p>
 */
@FeignClient(value = "itxinfei-logistics-oms", fallback = OrderFeignFallback.class, path = "/order")
@Hidden
public interface OrderFeign {
    /**
     * 新增订单
     *
     * @param orderDTO 订单信息
     * @return 订单信息
     */
    @PostMapping("")
    OrderDTO save(@RequestBody OrderDTO orderDTO);

    /**
     * 修改订单信息
     *
     * @param id       订单id
     * @param orderDTO 订单信息
     * @return 订单信息
     */
    @PutMapping("/{id}")
    OrderDTO updateById(@PathVariable(name = "id") String id, @RequestBody OrderDTO orderDTO);

    /**
     * 订单支付确认（专用端点，服务端校验后置为已支付）
     *
     * @param id 订单id
     * @return 支付结果
     */
    @PutMapping("/{id}/pay")
    Result pay(@PathVariable(name = "id") String id);

    /**
     * 订单改价（专用端点，服务端重算运费）
     *
     * @param id       订单id
     * @param orderDTO 订单信息（用于重算运费）
     * @return 改价结果
     */
    @PutMapping("/{id}/reprice")
    Result reprice(@PathVariable(name = "id") String id, @RequestBody OrderDTO orderDTO,
                   @RequestParam(value = "reasonEnum", required = false) String reasonEnum);

    /**
     * 入自提点标记（内部端点，courier BFF 专用；VLG-03 批2）
     *
     * @param id  订单id
     * @param body 含 operatorId（sys_user.id）
     * @return 处理结果（code=0 成功）
     */
    @PutMapping("/internal/{id}/pickup/arrive")
    Result markPickupArrive(@PathVariable(name = "id") String id, @RequestBody Map<String, String> body);

    /**
     * 自取核销（内部端点，customer BFF 专用；VLG-03 批3）
     *
     * @param id  订单id
     * @param body 含 verifierId（sys_user.id）
     * @return 处理结果（code=0 成功）
     */
    @PutMapping("/internal/{id}/pickup/verify")
    Result verifyPickupArrive(@PathVariable(name = "id") String id, @RequestBody Map<String, String> body);

    /**
     * 妥投状态写入（内部端点，work 签收编排专用；C2/SIG-006）
     *
     * <p>把订单推进到 已签收(10)/拒收(11)，幂等；终态冲突返回业务码 409（不可重试）。</p>
     *
     * @param id  订单id
     * @param body 含 signed（true=签收 / false=拒收）
     * @return 处理结果（code=0 成功；409=终态冲突不可重试）
     */
    @PutMapping("/internal/{id}/sign")
    Result signForDelivery(@PathVariable(name = "id") String id, @RequestBody Map<String, Object> body);

    /**
     * 部分签收核减（C20 二期 PRORATE，内部端点；courier 妥投收尾调用）。
     *
     * <p>body 含 planQuantity/receivedCount/operatorId。落一条负向附加费，不改 settle 全额；
     * 幂等，非少收返回 deducted=false。失败由调用方按需降级（不影响妥投主流程）。</p>
     */
    @PostMapping("/internal/{id}/partial-reduction")
    Result applyPartialReduction(@PathVariable(name = "id") String id, @RequestBody Map<String, Object> body);

    /**
     * 取订单货物总件数（C20 计划件数后端权威源，87 红线；GET /order/internal/{id}/cargo-quantity）。
     * courier 判定部分签收用，不信任客户端上报的 plan_quantity。返回 data=int。
     */
    @GetMapping("/internal/{id}/cargo-quantity")
    Result getCargoQuantity(@PathVariable(name = "id") String id);

    /**
     * 到件提醒扫描（内部端点，dispatch OutletReminderJob 专用；A-6 /《108》§3.1）。
     *
     * <p>oms 侧完成「扫描 + 原子置状态」，返回本轮真正跃迁的订单；调用方只发短信。</p>
     *
     * @param overdueDays 已滞留天数阈值（7 / 14 / 大于 14）
     * @param limit       单轮上限（默认 200）
     * @return 本轮成功跃迁的订单（含通知字段）；无则空列表
     */
    @GetMapping("/internal/pickup/remind-scan")
    List<PickupReminderDTO> remindScan(@RequestParam("overdueDays") Integer overdueDays,
                                        @RequestParam(value = "limit", defaultValue = "200") Integer limit);

    /**
     * 订单取消（专用端点，原因必填，状态矩阵由 itxinfei-logistics-oms 校验）
     *
     * @param id        订单id
     * @param cancelDTO 取消入参
     * @return 取消结果（code=0 成功）
     */
    @PutMapping("/{id}/cancel")
    Result cancel(@PathVariable(name = "id") String id, @RequestBody OrderCancelDTO cancelDTO);

    /**
     * 获取订单分页数据
     *
     * @param orderDTO 查询条件
     * @return 订单分页数据
     */
    @PostMapping("/page")
    PageResponse<OrderDTO> findByPage(@RequestBody OrderDTO orderDTO);

    /**
     * 根据id获取订单详情
     *
     * @param id 订单Id
     * @return 订单详情
     */
    @GetMapping("/{id}")
    OrderDTO findById(@PathVariable(name = "id") String id);

    /**
     * 客户端订单模糊搜索
     *
     * @param orderSearchDTO
     * @return
     */
    @RequestMapping(value = "pageLikeForCustomer", method = RequestMethod.POST)
    PageResponse<OrderDTO> pageLikeForCustomer(@RequestBody OrderSearchDTO orderSearchDTO);

    /**
     * 获取id集合
     *
     * @param ids
     * @return
     */
    @GetMapping("ids")
    List<OrderDTO> findByIds(@RequestParam("ids") List<String> ids);

    @PostMapping("list")
    List<OrderDTO> list(@RequestBody OrderSearchDTO orderSearchDTO);

    @PostMapping("orderMsg")
    Map getOrderMsg(@RequestBody OrderDTO orderAddDto);

    /**
     * 批量导入预检（FEAT-002 / ORD-01）：只校验+试算，不落库。
     *
     * @param request 导入请求（文件名 + 操作人 + 行数据）
     * @return 逐行结果（行号 + 字段级错误 + 试算金额）
     */
    @PostMapping("/import/preview")
    List<OrderImportResultDTO> importPreview(@RequestBody OrderImportRequestDTO request);

    /**
     * 批量导入提交（FEAT-002 / ORD-01）：落批次 + 逐行独立事务建单，允许部分成功。
     *
     * @param request 导入请求
     * @return 批次汇总 + 逐行结果
     */
    @PostMapping("/import/submit")
    OrderImportSubmitResultDTO importSubmit(@RequestBody OrderImportRequestDTO request);

    @PostMapping("location/saveOrUpdate")
    OrderLocationDto saveOrUpdateLoccation(@RequestBody OrderLocationDto orderLocationDto);

    @GetMapping("orderId")
    OrderLocationDto selectByOrderId(@RequestParam(name = "orderId") String orderId);

    @PostMapping("del")
    int deleteOrderLocation(@RequestBody OrderLocationDto orderLocationDto);

    /**
     * 工作台-订单总览（今日/待处理/运输中/已签收计数）
     *
     * @return 总览统计
     */
    @GetMapping("/dashboard/overview")
    OrderOverviewDTO dashboardOverview();

    /**
     * 工作台-近 N 日运输量趋势
     *
     * @param days 天数（服务端钳制 1~30，默认 7）
     * @return 每日趋势点（缺日补 0）
     */
    @GetMapping("/dashboard/trend")
    List<OrderTrendDTO> dashboardTrend(@RequestParam(name = "days", defaultValue = "7") Integer days);

    /**
     * 工作台-最新待处理运单
     *
     * @param limit 返回条数（服务端钳制 1~20，默认 5）
     * @return 待处理运单列表
     */
    @GetMapping("/dashboard/pending")
    List<PendingOrderDTO> dashboardPending(@RequestParam(name = "limit", defaultValue = "5") Integer limit);

    /**
     * 批量取订单状态流转历史（《112》§SPEC-3.2 末端节点数据源；M7 批次11）。
     *
     * <p>全链路轨迹用：BFF 取每单最后一次进入「网点入库(4)」的时间，生成 OUTLETS_WAREHOUSE
     * 轨迹节点。一次 {@code IN} 查询，批量场景不逐单调。</p>
     *
     * @param orderIds 逗号分隔订单ID（服务端去空、忽略非法项）
     * @return 命中的历史行（时间升序）；无命中返回空列表
     */
    @GetMapping("/internal/status-history")
    List<OrderStatusHistoryDTO> statusHistories(@RequestParam(name = "orderIds") String orderIds);

}
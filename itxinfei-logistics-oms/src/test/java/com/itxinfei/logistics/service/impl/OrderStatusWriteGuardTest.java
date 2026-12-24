package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.entity.Order;
import com.itxinfei.logistics.enums.OrderStatus;
import com.itxinfei.logistics.mapper.OrderMapper;
import com.itxinfei.logistics.service.ISettlementOutboxService;
import com.itxinfei.logistics.service.SettlementService;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 订单状态写入守卫（《07》§七.2 + §十三 口径陷阱 #4 的自动化落地）。
 *
 * <p>守住三条规则，任何一条被破坏都会在这里红：</p>
 * <ol>
 *   <li><b>条件写（CAS）</b>：订单状态变更必须走 {@code baseMapper.update(entity, wrapper)}，
 *       且 wrapper 的条件里带<b>旧状态值</b>（{@code where id=? and status=旧值}）。
 *       项目全仓无 {@code @Version} 乐观锁，一旦有人改回裸 {@code updateById}，
 *       "读旧态→校验→写入"窗口内的状态倒退（签收与取消互踩、6 倒回 5）就会复现。</li>
 *   <li><b>并发冲突必须抛错</b>：条件更新影响行数为 0（状态已被并发改动）时抛
 *       {@link XfException}，不得静默返回 false 让上游以为写入成功。</li>
 *   <li><b>写入入口唯一</b>：{@code OrderMapper} 只允许出现在 oms 模块内；
 *       oms 模块内对 {@code Order} 实体的写只能经 {@link OrderServiceImpl}，
 *       跨模块一律走 Feign（{@code orderFeign.updateById}）由 oms 统一校验。</li>
 * </ol>
 *
 * <p>纯 Mockito，不启容器：mapper 走 mock，状态流转图用真实枚举常量
 * （{@code OrderStatusTransitions} 静态真源），与生产判定一致。</p>
 */
public class OrderStatusWriteGuardTest {

    private static final Long ORDER_ID = 1001L;

    private OrderMapper mapper;
    private SettlementService settlementService;
    private OrderServiceImpl service;

    @BeforeAll
    static void initTableMeta() {
        // MyBatis-Plus lambda 列缓存：无 Spring 容器时需手动初始化，
        // 否则 wrapper.eq(Order::getStatus, ...) 报 "can not find lambda cache for this entity"
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, Order.class);
    }

    @BeforeEach
    void setUp() {
        mapper = mock(OrderMapper.class);
        settlementService = mock(SettlementService.class);
        service = new OrderServiceImpl();
        ReflectionTestUtils.setField(service, "baseMapper", mapper);
        // 签收后 settle 会被触发；本测试不覆盖签收路径，仍注入 mock 避免 NPE。
        // settle 返回 false 时会登记结算待发箱，同样用 mock 兜住（B-1）。
        when(settlementService.settle(any(), any())).thenReturn(true);
        ReflectionTestUtils.setField(service, "settlementService", settlementService);
        ReflectionTestUtils.setField(service, "settlementOutboxService", mock(ISettlementOutboxService.class));
    }

    // ==================== 规则 1：条件写（CAS） ====================

    @Test
    @DisplayName("状态变更必须条件写：where id=? and status=旧值")
    public void testStatusChangeUsesConditionalUpdate() {
        Order existing = order(OrderStatus.OUTLETS_WAREHOUSE.getCode());
        when(mapper.selectById(ORDER_ID)).thenReturn(existing);
        when(mapper.update(any(Order.class), any())).thenReturn(1);

        Order update = new Order();
        update.setId(ORDER_ID);
        update.setStatus(OrderStatus.FOR_LOADING.getCode());

        assertTrue(service.updateById(update), "合法流转应更新成功");

        ArgumentCaptor<LambdaUpdateWrapper> captor = ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(mapper).update(any(Order.class), captor.capture());
        verify(mapper, never()).updateById(any(Order.class));

        LambdaUpdateWrapper<Order> wrapper = captor.getValue();
        // MyBatis-Plus 的条件参数是惰性渲染的：必须先触发 getSqlSegment()，
        // formatParam 才会把 where 条件的值写进 paramNameValuePairs
        String sqlSegment = wrapper.getSqlSegment();
        Map<String, Object> conditions = wrapper.getParamNameValuePairs();
        assertTrue(conditions.containsValue(OrderStatus.OUTLETS_WAREHOUSE.getCode()),
                "条件写必须带旧状态值作为 where 条件，实际条件参数：" + conditions);
        assertFalse(conditions.containsValue(OrderStatus.FOR_LOADING.getCode()),
                "目标状态不应出现在 where 条件里（它只应是 set 值），实际条件参数：" + conditions);

        assertTrue(sqlSegment.contains("status"), "条件 SQL 应含 status 列，实际：" + sqlSegment);
        assertTrue(sqlSegment.contains("id"), "条件 SQL 应含 id 列，实际：" + sqlSegment);
    }

    @Test
    @DisplayName("非法流转必须被状态机拦截且不落库")
    public void testIllegalTransitionIsRejectedWithoutWrite() {
        Order existing = order(OrderStatus.RECEIVED.getCode());
        when(mapper.selectById(ORDER_ID)).thenReturn(existing);

        Order update = new Order();
        update.setId(ORDER_ID);
        update.setStatus(OrderStatus.IN_TRANSIT.getCode());

        assertFalse(service.updateById(update), "已签收(10)是终态，不允许回退到运输中(6)");
        verify(mapper, never()).update(any(Order.class), any());
        verify(mapper, never()).updateById(any(Order.class));
    }

    @Test
    @DisplayName("状态未变的普通字段更新走普通 update，不误触状态机")
    public void testNonStatusUpdateUsesPlainUpdate() {
        Order existing = order(OrderStatus.OUTLETS_WAREHOUSE.getCode());
        when(mapper.selectById(ORDER_ID)).thenReturn(existing);
        when(mapper.updateById(any(Order.class))).thenReturn(1);

        Order update = new Order();
        update.setId(ORDER_ID);
        update.setStatus(OrderStatus.OUTLETS_WAREHOUSE.getCode());
        update.setRemark("客户备注");

        assertTrue(service.updateById(update), "普通字段更新应成功");
        verify(mapper).updateById(any(Order.class));
        verify(mapper, never()).update(any(Order.class), any());
    }

    // ==================== 规则 2：并发冲突必须抛错 ====================

    @Test
    @DisplayName("并发冲突（条件更新影响 0 行）必须抛 XfException")
    public void testConcurrentModificationThrows() {
        Order existing = order(OrderStatus.OUTLETS_WAREHOUSE.getCode());
        when(mapper.selectById(ORDER_ID)).thenReturn(existing);
        // 库中状态已被并发改动，条件更新命中 0 行
        when(mapper.update(any(Order.class), any())).thenReturn(0);

        Order update = new Order();
        update.setId(ORDER_ID);
        update.setStatus(OrderStatus.FOR_LOADING.getCode());

        XfException ex = assertThrows(XfException.class, () -> service.updateById(update),
                "并发冲突必须抛错，不得静默返回 false");
        assertTrue(ex.getMessage().contains("并发"), "异常信息应说明是并发修改，实际：" + ex.getMessage());
    }

    // ==================== 规则 3：写入入口唯一 ====================

    @Test
    @DisplayName("OrderMapper 只允许出现在 oms 模块内（禁止跨模块直写订单）")
    public void testOrderMapperIsConfinedToOmsModule() throws IOException {
        List<String> violations = new ArrayList<>();
        for (Path module : moduleDirs(repoRoot())) {
            if ("itxinfei-logistics-oms".equals(module.getFileName().toString())) {
                continue;
            }
            Path src = module.resolve("src/main/java");
            if (!Files.exists(src)) {
                continue;
            }
            try (Stream<Path> files = Files.walk(src)) {
                files.filter(Files::isRegularFile)
                        .filter(p -> p.getFileName().toString().endsWith(".java"))
                        .forEach(p -> {
                            String content = readQuietly(p);
                            if (content.contains("import com.itxinfei.logistics.mapper.OrderMapper;")) {
                                violations.add(p.toString());
                            }
                        });
            }
        }
        assertTrue(violations.isEmpty(),
                "跨模块直写订单（直接引用 OrderMapper）违反模块边界红线，应改走 Feign：\n"
                        + String.join("\n", violations));
    }

    @Test
    @DisplayName("oms 模块内 Order 实体写入只能经 OrderServiceImpl")
    public void testOrderEntityWriteIsConfinedToOrderServiceImpl() throws IOException {
        Path omsSrc = repoRoot().resolve("itxinfei-logistics-oms/src/main/java");
        assertTrue(Files.exists(omsSrc), "未找到 oms 模块源码目录：" + omsSrc);

        List<String> violations = new ArrayList<>();
        try (Stream<Path> files = Files.walk(omsSrc)) {
            files.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(".java"))
                    .forEach(p -> {
                        String content = readQuietly(p);
                        // 只看把 Order 当主表的 ServiceImpl（OrderDashboardServiceImpl 也继承它，但只读）
                        if (!content.contains("extends ServiceImpl<OrderMapper, Order>")) {
                            return;
                        }
                        if (p.getFileName().toString().equals("OrderServiceImpl.java")) {
                            return;
                        }
                        if (content.contains("baseMapper.update(") || content.contains("baseMapper.updateById(")) {
                            violations.add(p.toString());
                        }
                    });
        }
        assertTrue(violations.isEmpty(),
                "订单实体写入必须统一经 OrderServiceImpl#updateById（状态机 + 条件写唯一入口）：\n"
                        + String.join("\n", violations));
    }

    // ==================== helpers ====================

    private Order order(Integer status) {
        Order order = new Order();
        order.setId(ORDER_ID);
        order.setStatus(status);
        return order;
    }

    private static List<Path> moduleDirs(Path root) throws IOException {
        List<Path> dirs = new ArrayList<>();
        try (Stream<Path> children = Files.list(root)) {
            children.filter(Files::isDirectory)
                    .filter(p -> Files.exists(p.resolve("pom.xml")))
                    .forEach(dirs::add);
        }
        return dirs;
    }

    private static String readQuietly(Path file) {
        try {
            return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }

    /** 仓库根定位：从当前工作目录向上找，同时含聚合根 pom 与 oms 子模块的目录 */
    private static Path repoRoot() {
        Path dir = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        while (dir != null && !(Files.exists(dir.resolve("pom.xml"))
                && Files.exists(dir.resolve("itxinfei-logistics-oms/pom.xml")))) {
            dir = dir.getParent();
        }
        assertNotNull(dir, "未能从 user.dir 定位仓库根：" + System.getProperty("user.dir"));
        return dir;
    }
}

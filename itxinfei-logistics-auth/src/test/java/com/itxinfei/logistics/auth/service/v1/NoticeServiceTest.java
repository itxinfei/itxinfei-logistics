package com.itxinfei.logistics.auth.service.v1;

import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.itxinfei.logistics.auth.common.BizException;
import com.itxinfei.logistics.auth.common.v1.NoticeDetail;
import com.itxinfei.logistics.auth.common.v1.NoticeForm;
import com.itxinfei.logistics.auth.common.v1.NoticeItemVO;
import com.itxinfei.logistics.auth.common.v1.PageResult;
import com.itxinfei.logistics.auth.entity.SysNotice;
import com.itxinfei.logistics.auth.entity.SysNoticeRead;
import com.itxinfei.logistics.auth.mapper.NoticeReadMapper;
import com.itxinfei.logistics.auth.mapper.SysNoticeMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 通知公告服务单测：状态机（草稿/发布/撤回）、已读标记、我的通知可见性与内存分页。
 *
 * <p>未显式 mock Sa-Token 时，{@code currentUserId()} 内部吞异常返回 null，天然覆盖「未登录」路径。</p>
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("通知公告服务")
class NoticeServiceTest {

    @Mock
    private SysNoticeMapper noticeMapper;
    @Mock
    private NoticeReadMapper readMapper;
    @Mock
    private IPage<SysNotice> page;

    private NoticeService service;

    @BeforeAll
    static void initTableMeta() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, SysNotice.class);
        TableInfoHelper.initTableInfo(assistant, SysNoticeRead.class);
    }

    @BeforeEach
    void setUp() {
        service = new NoticeService(noticeMapper, readMapper);
    }

    // ---------- 样本 ----------

    private SysNotice notice(Long id, int status, Integer targetType, String targetUsers) {
        SysNotice n = new SysNotice();
        n.setId(id);
        n.setTitle("通知" + id);
        n.setContent("正文");
        n.setType(1);
        n.setLevel("info");
        n.setStatus(status);
        n.setTargetType(targetType);
        n.setTargetUsers(targetUsers);
        return n;
    }

    private NoticeForm form(String title) {
        NoticeForm f = new NoticeForm();
        f.setTitle(title);
        f.setContent("正文");
        f.setType(1);
        f.setLevel("warn");
        f.setTargetType(1);
        return f;
    }

    // ---------- 分页 ----------

    @Test
    @DisplayName("page：未登录时全部标记未读")
    void testPageNoLoginAllUnread() {
        doReturn(page).when(noticeMapper).selectPage(any(), any());
        when(page.getRecords()).thenReturn(List.of(notice(1L, 1, 1, null)));
        when(page.getTotal()).thenReturn(1L);

        PageResult<NoticeItemVO> result = service.page(1L, 10L, null, 1);

        assertEquals(0, result.getList().get(0).getIsRead());
    }

    @Test
    @DisplayName("page：登录用户命中的已读记录标记 isRead=1")
    void testPageMarksReadForLoginUser() {
        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class)) {
            stp.when(StpUtil::getLoginIdAsLong).thenReturn(100L);
            doReturn(page).when(noticeMapper).selectPage(any(), any());
            when(page.getRecords()).thenReturn(List.of(notice(1L, 1, 1, null), notice(2L, 1, 1, null)));
            when(page.getTotal()).thenReturn(2L);

            SysNoticeRead read = new SysNoticeRead();
            read.setNoticeId(2L);
            read.setUserId(100L);
            when(readMapper.selectList(any())).thenReturn(List.of(read));

            List<NoticeItemVO> list = service.page(1L, 10L, null, 1).getList();
            assertEquals(0, list.get(0).getIsRead());
            assertEquals(1, list.get(1).getIsRead());
        }
    }

    // ---------- 表单 ----------

    @Test
    @DisplayName("form：不存在拒绝；存在映射且跳过非法定向用户")
    void testForm() {
        when(noticeMapper.selectById(9L)).thenReturn(null);
        assertTrue(assertThrows(BizException.class, () -> service.form(9L)).getMessage()
                .contains("通知不存在"));

        SysNotice n = notice(1L, 0, 2, "1, 2 ,abc,");
        when(noticeMapper.selectById(1L)).thenReturn(n);
        NoticeForm f = service.form(1L);
        assertEquals("1", f.getId());
        assertEquals(List.of(1L, 2L), f.getTargetUsers(), "空白段与非法段应跳过");
    }

    // ---------- 新增 / 修改 ----------

    @Test
    @DisplayName("create：标题为空拒绝；缺省类型/级别/状态并拼接定向用户")
    void testCreate() {
        assertTrue(assertThrows(BizException.class, () -> service.create(form("  "))).getMessage()
                .contains("通知标题不能为空"));

        doAnswer(inv -> {
            ((SysNotice) inv.getArgument(0)).setId(1L);
            return 1;
        }).when(noticeMapper).insert(any(SysNotice.class));
        NoticeForm f = form("新通知");
        f.setTargetUsers(List.of(3L, 4L));

        Long id = service.create(f);

        assertEquals(1L, id);
        ArgumentCaptor<SysNotice> captor = ArgumentCaptor.forClass(SysNotice.class);
        verify(noticeMapper).insert(captor.capture());
        SysNotice saved = captor.getValue();
        assertEquals(0, saved.getStatus(), "新建固定为草稿");
        assertEquals(1, saved.getType());
        assertEquals("warn", saved.getLevel());
        assertEquals(1, saved.getTargetType());
        assertEquals("3,4", saved.getTargetUsers());
    }

    @Test
    @DisplayName("update：已发布不可编辑；草稿允许更新")
    void testUpdate() {
        SysNotice published = notice(1L, 1, 1, null);
        when(noticeMapper.selectById(1L)).thenReturn(published);
        assertTrue(assertThrows(BizException.class, () -> service.update(1L, form("改名"))).getMessage()
                .contains("已发布的通知不可编辑"));
        verify(noticeMapper, never()).updateById(any(SysNotice.class));

        SysNotice draft = notice(2L, 0, 1, null);
        when(noticeMapper.selectById(2L)).thenReturn(draft);
        NoticeForm f = form("改名");
        f.setTargetUsers(List.of(9L));
        service.update(2L, f);
        assertEquals("改名", draft.getTitle());
        assertEquals("warn", draft.getLevel());
        assertEquals("9", draft.getTargetUsers());
    }

    // ---------- 发布 / 撤回 ----------

    @Test
    @DisplayName("publish：重复发布拒绝；首次发布写入发布时间与发布人的ID")
    void testPublish() {
        SysNotice published = notice(1L, 1, 1, null);
        when(noticeMapper.selectById(1L)).thenReturn(published);
        assertTrue(assertThrows(BizException.class, () -> service.publish(1L)).getMessage()
                .contains("通知已发布"));

        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class)) {
            stp.when(StpUtil::getLoginIdAsLong).thenReturn(77L);
            SysNotice draft = notice(2L, 0, 1, null);
            when(noticeMapper.selectById(2L)).thenReturn(draft);
            service.publish(2L);
            assertEquals(1, draft.getStatus());
            assertNotNull(draft.getPublishTime());
            assertEquals(77L, draft.getPublisherId());
        }
    }

    @Test
    @DisplayName("revoke：仅已发布可撤回，写入撤回时间")
    void testRevoke() {
        SysNotice draft = notice(1L, 0, 1, null);
        when(noticeMapper.selectById(1L)).thenReturn(draft);
        assertTrue(assertThrows(BizException.class, () -> service.revoke(1L)).getMessage()
                .contains("仅已发布的通知可撤回"));

        SysNotice published = notice(2L, 1, 1, null);
        when(noticeMapper.selectById(2L)).thenReturn(published);
        service.revoke(2L);
        assertEquals(2, published.getStatus());
        assertNotNull(published.getRevokeTime());
    }

    // ---------- 详情 / 我的通知 ----------

    @Test
    @DisplayName("detail：查看详情并标记当前用户已读")
    void testDetailMarksRead() {
        SysNotice n = notice(1L, 1, 1, null);
        n.setPublisherName("张三");
        n.setPublishTime(LocalDateTime.of(2026, 12, 1, 9, 0, 0));
        when(noticeMapper.selectById(1L)).thenReturn(n);

        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class)) {
            stp.when(StpUtil::getLoginIdAsLong).thenReturn(100L);
            when(readMapper.selectCount(any())).thenReturn(0L);
            NoticeDetail d = service.detail(1L);
            assertEquals("1", d.getId());
            assertEquals("张三", d.getPublisherName());
            assertEquals("2026-12-01 09:00:00", d.getPublishTime());
            ArgumentCaptor<SysNoticeRead> captor = ArgumentCaptor.forClass(SysNoticeRead.class);
            verify(readMapper).insert(captor.capture());
            assertEquals(100L, captor.getValue().getUserId());
        }
    }

    @Test
    @DisplayName("myPage：仅已发布且定向可见，内存分页 total=可见数")
    void testMyPageFiltersAndPages() {
        // mock 返回值即「SQL 已过滤出已发布」的结果集，故此处只放已发布记录
        SysNotice all = notice(1L, 1, 1, null);                 // 全员可见
        SysNotice mine = notice(2L, 1, 2, "100,200");          // 定向含我
        SysNotice others = notice(3L, 1, 2, "300");            // 定向不含我
        when(noticeMapper.selectList(any())).thenReturn(List.of(all, mine, others));

        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class)) {
            stp.when(StpUtil::getLoginIdAsLong).thenReturn(100L);
            when(readMapper.selectList(any())).thenReturn(List.of());

            PageResult<NoticeItemVO> r1 = service.myPage(1L, 10L, null, 1);
            assertEquals(2L, r1.getTotal(), "可见=全员+定向含我");
            assertEquals(2, r1.getList().size());

            PageResult<NoticeItemVO> r2 = service.myPage(2L, 1L, null, 1);
            assertEquals(2L, r2.getTotal());
            assertEquals(1, r2.getList().size(), "第二页只剩 1 条");
        }
    }

    // ---------- 已读 ----------

    @Test
    @DisplayName("readAll：未登录直接返回；登录后仅为可见且未读的补插")
    void testReadAll() {
        service.readAll();
        verify(readMapper, never()).insert(any(SysNoticeRead.class));

        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class)) {
            stp.when(StpUtil::getLoginIdAsLong).thenReturn(100L);
            SysNotice all = notice(1L, 1, 1, null);
            SysNotice mine = notice(2L, 1, 2, "100");
            SysNotice others = notice(3L, 1, 2, "300");
            when(noticeMapper.selectList(any())).thenReturn(List.of(all, mine, others));
            when(readMapper.selectList(any())).thenReturn(List.of());

            service.readAll();

            ArgumentCaptor<SysNoticeRead> captor = ArgumentCaptor.forClass(SysNoticeRead.class);
            verify(readMapper, times(2)).insert(captor.capture());
            assertEquals(1L, captor.getAllValues().get(0).getNoticeId());
            assertEquals(2L, captor.getAllValues().get(1).getNoticeId());
            assertEquals(100L, captor.getAllValues().get(0).getUserId());
            assertNotNull(captor.getAllValues().get(0).getReadTime());
        }
    }

    @Test
    @DisplayName("markRead：已存在则不重复插入")
    void testMarkReadIdempotent() {
        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class)) {
            stp.when(StpUtil::getLoginIdAsLong).thenReturn(100L);
            when(readMapper.selectCount(any())).thenReturn(1L);
            service.markRead(1L);
            verify(readMapper, never()).insert(any(SysNoticeRead.class));
        }
    }
}

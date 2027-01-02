package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.utils.PageResponse;
import com.itxinfei.logistics.feign.NoticeFeign;
import com.itxinfei.logistics.feign.NotifyFeign;
import com.itxinfei.logistics.feign.dto.AuthPageResult;
import com.itxinfei.logistics.feign.dto.NoticeItemDTO;
import com.itxinfei.logistics.feign.dto.NotifyRecordDTO;
import com.itxinfei.logistics.vo.base.userCenter.MessageVo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * MSG-01 消息中心合并单测（纯 Mockito，不启容器、不连库）。
 *
 * <p>覆盖的不变量：①公告与站内信按时间倒序归并、跨段分页切片正确；
 * ②messageType=notice 只返回公告段且 total 只算公告；③站内信已读按 notify- 前缀分发；
 * ④公告段无单条已读语义，直抛 400；⑤单段 Feign 降级不影响另一段展示。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
class UserCenterMessageMergeTest {

    private NoticeFeign noticeFeign;
    private NotifyFeign notifyFeign;
    private UserCenterController controller;

    @BeforeEach
    void setUp() {
        noticeFeign = mock(NoticeFeign.class);
        notifyFeign = mock(NotifyFeign.class);
        controller = new UserCenterController();
        org.springframework.test.util.ReflectionTestUtils.setField(controller, "noticeFeign", noticeFeign);
        org.springframework.test.util.ReflectionTestUtils.setField(controller, "notifyFeign", notifyFeign);
    }

    private AuthPageResult<NoticeItemDTO> noticePage(long total, NoticeItemDTO... items) {
        AuthPageResult<NoticeItemDTO> p = new AuthPageResult<>();
        p.setList(List.of(items));
        p.setTotal(total);
        return p;
    }

    private AuthPageResult<NotifyRecordDTO> notifyPage(long total, NotifyRecordDTO... items) {
        AuthPageResult<NotifyRecordDTO> p = new AuthPageResult<>();
        p.setList(List.of(items));
        p.setTotal(total);
        return p;
    }

    private NoticeItemDTO notice(String id, String title, String time, int isRead) {
        NoticeItemDTO n = new NoticeItemDTO();
        n.setId(id);
        n.setTitle(title);
        n.setPublishTime(time);
        n.setIsRead(isRead);
        return n;
    }

    private NotifyRecordDTO notify(Long id, String title, String time, int readFlag) {
        NotifyRecordDTO n = new NotifyRecordDTO();
        n.setId(id);
        n.setTitle(title);
        n.setCreateTime(time);
        n.setReadFlag(readFlag);
        n.setBusinessType("ORDER");
        return n;
    }

    @Test
    @DisplayName("公告与站内信时间倒序归并，第 1 页取最新 2 条")
    void mergeSortedByTimeDesc() {
        when(noticeFeign.myPage(anyLong(), anyLong(), isNull()))
                .thenReturn(noticePage(1, notice("1", "公告A", "2027-01-01 09:00:00", 1)));
        when(notifyFeign.page(anyLong(), anyLong(), isNull(), isNull()))
                .thenReturn(notifyPage(2,
                        notify(11L, "订单已发出", "2027-01-01 10:00:00", 0),
                        notify(12L, "调度指令", "2027-01-01 08:00:00", 1)));

        PageResponse<MessageVo> resp = controller.info(1, 2, null);

        assertEquals(3L, resp.getCounts());
        assertEquals(2, resp.getItems().size());
        assertEquals("notify-11", resp.getItems().get(0).getId());
        assertEquals("notice-1", resp.getItems().get(1).getId());
        // readFlag 0(未读) → status 1；isRead 1(已读) → status 0
        assertEquals(1, resp.getItems().get(0).getStatus());
        assertEquals(0, resp.getItems().get(1).getStatus());
    }

    @Test
    @DisplayName("跨段分页：第 2 页返回剩余 1 条")
    void secondPageSlicesRemainder() {
        when(noticeFeign.myPage(anyLong(), anyLong(), isNull()))
                .thenReturn(noticePage(1, notice("1", "公告A", "2027-01-01 09:00:00", 0)));
        when(notifyFeign.page(anyLong(), anyLong(), isNull(), isNull()))
                .thenReturn(notifyPage(2,
                        notify(11L, "订单已发出", "2027-01-01 10:00:00", 0),
                        notify(12L, "调度指令", "2027-01-01 08:00:00", 1)));

        PageResponse<MessageVo> resp = controller.info(2, 2, null);

        assertEquals(1, resp.getItems().size());
        assertEquals("notify-12", resp.getItems().get(0).getId());
    }

    @Test
    @DisplayName("messageType=notice 只查公告段，不调站内信")
    void noticeOnlySkipsNotify() {
        when(noticeFeign.myPage(anyLong(), anyLong(), isNull()))
                .thenReturn(noticePage(1, notice("1", "公告A", "2027-01-01 09:00:00", 1)));

        PageResponse<MessageVo> resp = controller.info(1, 10, "notice");

        assertEquals(1L, resp.getCounts());
        assertEquals(1, resp.getItems().size());
        assertEquals("notice", resp.getItems().get(0).getSource());
        verify(notifyFeign, never()).page(anyLong(), anyLong(), any(), any());
    }

    @Test
    @DisplayName("公告段降级（fallback null）不影响站内信段展示")
    void noticeDegradedStillShowsNotify() {
        when(noticeFeign.myPage(anyLong(), anyLong(), isNull())).thenReturn(null);
        when(notifyFeign.page(anyLong(), anyLong(), isNull(), isNull()))
                .thenReturn(notifyPage(1, notify(11L, "订单已发出", "2027-01-01 10:00:00", 0)));

        PageResponse<MessageVo> resp = controller.info(1, 10, null);

        assertEquals(1L, resp.getCounts());
        assertEquals(1, resp.getItems().size());
        assertEquals("notify-11", resp.getItems().get(0).getId());
    }

    @Test
    @DisplayName("notify- 前缀已读分发到 NotifyFeign.read")
    void notifyReadRouted() {
        MessageVo vo = controller.read("notify-11");

        verify(notifyFeign).read(11L);
        assertEquals("notify-11", vo.getId());
        assertEquals(0, vo.getStatus());
    }

    @Test
    @DisplayName("公告段单条已读无端点，抛业务提示")
    void noticeReadRejected() {
        XfException e = assertThrows(XfException.class, () -> controller.read("notice-1"));
        assertTrue(e.getMessage().contains("全部已读"));
        verify(notifyFeign, never()).read(any());
    }
}

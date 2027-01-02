package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.DTO.UserDTO;
import com.itxinfei.logistics.common.utils.IdUtils;
import com.itxinfei.logistics.common.utils.PageResponse;
import com.itxinfei.logistics.common.context.RequestContext;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.feign.NoticeFeign;
import com.itxinfei.logistics.feign.NotifyFeign;
import com.itxinfei.logistics.feign.OrgFeign;
import com.itxinfei.logistics.feign.RoleFeign;
import com.itxinfei.logistics.feign.UserFeign;
import com.itxinfei.logistics.feign.dto.AuthPageResult;
import com.itxinfei.logistics.feign.dto.NoticeItemDTO;
import com.itxinfei.logistics.feign.dto.NotifyRecordDTO;
import com.itxinfei.logistics.util.ManagerBeanUtil;
import com.itxinfei.logistics.vo.base.userCenter.MessageVo;
import com.itxinfei.logistics.vo.base.userCenter.SysUserVo;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

@RestController
@RequestMapping("userCenter")
@Tag(name = "个人中心")
@Slf4j
public class UserCenterController {
    @Autowired
    private OrgFeign orgFeign;
    @Autowired
    private UserFeign userFeign;
    @Autowired
    private RoleFeign roleFeign;
    @Autowired
    private NoticeFeign noticeFeign;
    @Autowired
    private NotifyFeign notifyFeign;

    /**
     * 获取个人信息
     *
     * @return 用户信息
     */
    @Operation(summary = "获取个人信息")
    @GetMapping("/info")
    public SysUserVo info() {
        // 从 token 上下文获取用户ID（网关透传 userid 头）；统一走 IdUtils，非法值按未登录处理
        Long userId = IdUtils.parseOrNull(RequestContext.getUserId());
        if (userId == null) {
            throw new XfException("用户未登录");
        }
        UserDTO user = userFeign.get(userId);
        SysUserVo vo = new SysUserVo();
        if (user != null) {
            vo = ManagerBeanUtil.parseUser2Vo(user, roleFeign, orgFeign);
        }
        return vo;
    }

    /** 消息来源前缀：公告段 id 加 notice-、站内信段 id 加 notify-，已读分发按前缀路由 */
    private static final String SOURCE_NOTICE = "notice";
    private static final String SOURCE_NOTIFY = "notify";
    private static final String NOTICE_PREFIX = SOURCE_NOTICE + "-";
    private static final String NOTIFY_PREFIX = SOURCE_NOTIFY + "-";

    @Operation(summary = "消息中心（公告 + 站内信合并，MSG-01）")
    @GetMapping("/message")
    public PageResponse<MessageVo> info(@RequestParam(name = "page") Integer page,
                                        @RequestParam(name = "pageSize") Integer pageSize,
                                        @RequestParam(value = "messageType", required = false) String messageType) {
        if (page == null || page < 1 || pageSize == null || pageSize < 1) {
            throw new XfException("分页参数不合法", 400);
        }
        // messageType 兼容占位期口径：notice=只看公告、notify=只看站内信、不传=两段合并
        boolean noticeOnly = SOURCE_NOTICE.equals(messageType);
        boolean notifyOnly = SOURCE_NOTIFY.equals(messageType);

        List<MessageVo> merged = new ArrayList<>();
        long noticeTotal = 0;
        long notifyTotal = 0;
        // 每段按当前页游标取足「page * pageSize」条再内存归并切片；数据量级为个人消息，够用且免深分页
        int fetch = page * pageSize;
        if (!notifyOnly) {
            AuthPageResult<NoticeItemDTO> r = noticeFeign.myPage(1, fetch, null);
            if (r != null && r.getList() != null) {
                noticeTotal = r.getTotal();
                for (NoticeItemDTO n : r.getList()) {
                    MessageVo vo = new MessageVo();
                    vo.setId(NOTICE_PREFIX + n.getId());
                    vo.setTitle(n.getTitle());
                    vo.setContent(n.getContent());
                    vo.setCreateTime(n.getPublishTime() != null ? n.getPublishTime() : n.getCreateTime());
                    // MessageVo.status：0 已读 / 1 未读；公告 isRead：1 已读 / 0 未读
                    vo.setStatus(Integer.valueOf(1).equals(n.getIsRead()) ? 0 : 1);
                    vo.setMessageType(SOURCE_NOTICE);
                    vo.setSource(SOURCE_NOTICE);
                    merged.add(vo);
                }
            }
        }
        if (!noticeOnly) {
            AuthPageResult<NotifyRecordDTO> r = notifyFeign.page(1, fetch, null, null);
            if (r != null && r.getList() != null) {
                notifyTotal = r.getTotal();
                for (NotifyRecordDTO n : r.getList()) {
                    MessageVo vo = new MessageVo();
                    vo.setId(NOTIFY_PREFIX + n.getId());
                    vo.setTitle(n.getTitle());
                    vo.setContent(n.getContent());
                    vo.setCreateTime(n.getCreateTime());
                    // NotifyRecordDTO.readFlag：0 未读 / 1 已读 → MessageVo.status：0 已读 / 1 未读（语义取反）
                    vo.setStatus(n.getReadFlag() == null || !Integer.valueOf(1).equals(n.getReadFlag()) ? 1 : 0);
                    vo.setMessageType(SOURCE_NOTIFY);
                    vo.setSource(SOURCE_NOTIFY);
                    vo.setBusinessType(n.getBusinessType());
                    merged.add(vo);
                }
            }
        }

        // 时间倒序归并（字符串 yyyy-MM-dd HH:mm:ss 同格式可比；null 时间排最后）
        Comparator<MessageVo> byTimeDesc = Comparator.comparing(
                MessageVo::getCreateTime, Comparator.nullsLast(Comparator.naturalOrder())).reversed();
        merged.sort(byTimeDesc);
        // 归并后再按页切片
        int from = Math.min((page - 1) * pageSize, merged.size());
        int to = Math.min(from + pageSize, merged.size());
        List<MessageVo> items = merged.subList(from, to);

        long total = noticeOnly ? noticeTotal : notifyOnly ? notifyTotal : noticeTotal + notifyTotal;
        return PageResponse.<MessageVo>builder()
                .pages((total + pageSize - 1) / pageSize)
                .counts(total)
                .page(page)
                .pagesize(pageSize)
                .items(items)
                .build();
    }

    @Operation(summary = "打开消息（站内信标记已读；公告已读走公告中心全部已读）")
    @PutMapping("/message/{id}")
    public MessageVo read(@PathVariable(value = "id") String id) {
        if (id != null && id.startsWith(NOTIFY_PREFIX)) {
            Long notifyId = IdUtils.parseOrNull(id.substring(NOTIFY_PREFIX.length()));
            if (notifyId == null) {
                throw new XfException("消息 id 不合法", 400);
            }
            // Feign 内 read 失败（auth 不可用）由 fallback 上抛 RuntimeException，全局异常处理器转 500
            notifyFeign.read(notifyId);
            MessageVo vo = new MessageVo();
            vo.setId(id);
            vo.setMessageType(SOURCE_NOTIFY);
            vo.setSource(SOURCE_NOTIFY);
            vo.setStatus(0);
            return vo;
        }
        // 公告段无单条已读端点（sys_notice_read 只有全部已读），原样返回当前状态
        throw new XfException("公告暂不支持单条已读，请使用「全部已读」", 400);
    }

}

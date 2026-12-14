package cn.callfans.mobile.api.service.notice;

import cn.callfans.mobile.api.service.notice.param.NoticePageParam;
import cn.callfans.mobile.api.service.notice.param.NoticeReportParam;
import cn.callfans.mobile.api.service.notice.vo.NoticeItemVO;
import cn.callfans.mobile.api.service.notice.vo.NoticePageVO;

import java.util.Map;

public interface INoticeCenterService {

    /** 业务模块上报 open / resolve。 */
    void report(NoticeReportParam param);

    /** 巡检更新当前状态，同一对象的状态没变化时不重复写事件。 */
    void reconcile(NoticeReportParam param);

    /** 当前用户的通知分页。 */
    NoticePageVO page(String userId, NoticePageParam param);

    /** 当前用户角标数量；只统计需要处理的通知。 */
    long count(String userId);

    /** 当前用户全部/已读/未读数量，用于前端 tab 计数。 */
    Map<String, Long> tabCounts(String userId);

    /** 当前用户视角的详情。 */
    NoticeItemVO detail(String userId, Long noticeId);

    /** 当前用户标记单条已读；找不到当前用户的通知时返回 false。 */
    boolean markRead(String userId, Long noticeId);

    /** 当前用户全部已读。 */
    void markAllRead(String userId);

    /** 当前用户忽略一条通知；找不到当前用户的通知时返回 false。 */
    boolean ignore(String userId, Long noticeId);
}

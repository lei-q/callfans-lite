package cn.callfans.mobile.api.service.notice;

import cn.callfans.mobile.api.entities.NoticeDO;
import cn.callfans.mobile.api.service.notice.param.NoticePageReqVO;
import cn.callfans.mobile.api.service.notice.param.NoticeSaveReqVO;
import cn.callfans.mobile.api.service.notice.param.NotifySystemRespVo;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import cn.callfans.commons.core.domain.AjaxResult;

/**
 * 通知公告 Service 接口
 */
public interface NoticeService {

    /**
     * 创建通知公告
     *
     * @param createReqVO 通知公告
     * @return 编号
     */
    Long createNotice(NoticeSaveReqVO createReqVO);

    /**
     * 更新通知公告
     *
     * @param reqVO 通知公告
     */
    void updateNotice(NoticeSaveReqVO reqVO);

    /**
     * 删除通知公告
     *
     * @param id 编号
     */
    void deleteNotice(Long id);

    /**
     * 获得通知公告分页列表
     *
     * @param reqVO 分页条件
     * @return 部门分页列表
     */
    Page<NoticeDO> getNoticePage(NoticePageReqVO reqVO);

    /**
     * 获得通知公告
     *
     * @param id 编号
     * @return 通知公告
     */
    NoticeDO getNotice(Long id);

    /**
     * 获取系统信息
     * @param nodeId
     * @return
     */
    NotifySystemRespVo getSystemInfoNotice(String nodeId);
}

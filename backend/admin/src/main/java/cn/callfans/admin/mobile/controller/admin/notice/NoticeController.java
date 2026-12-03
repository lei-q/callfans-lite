package cn.callfans.admin.mobile.controller.admin.notice;

import cn.callfans.commons.utils.bean.PropertyUtils;
import cn.callfans.mobile.api.service.notice.param.NotifySystemRespVo;
//import cn.callfans.skeleton.framework.base.enums.UserTypeEnum;
import cn.callfans.mobile.server.impl.forest.websocket.WebSocketSenderApi;
import cn.hutool.core.lang.Assert;
import cn.callfans.mobile.api.entities.NoticeDO;
import cn.callfans.mobile.api.service.notice.NoticeService;
import cn.callfans.mobile.api.service.notice.param.NoticePageReqVO;
import cn.callfans.mobile.api.service.notice.param.NoticeRespVO;
import cn.callfans.mobile.api.service.notice.param.NoticeSaveReqVO;
import cn.callfans.commons.core.domain.AjaxResult;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import static cn.callfans.commons.core.domain.AjaxResult.success;


/**
 * 通知公告
 *
 * @author leiqiang
 */
@RestController
@RequestMapping("/mcc/api/system/notice")
@Validated
public class NoticeController {

    @Resource
    private NoticeService noticeService;

//    @Resource
    private WebSocketSenderApi webSocketSenderApi;

    /**
     * 创建通知公告
     *
     * @param createReqVO 公告创建参数
     * @return 新公告 ID
     */
    @PostMapping("/create")
    @PreAuthorize("@ss.hasPermission('system:notice:create')")
    public AjaxResult<Long> createNotice(@Valid @RequestBody NoticeSaveReqVO createReqVO) {
        Long noticeId = noticeService.createNotice(createReqVO);
        return success(noticeId);
    }

    /**
     * 更新通知公告
     *
     * @param updateReqVO 公告更新参数
     * @return 是否成功
     */
    @PutMapping("/update")
    @PreAuthorize("@ss.hasPermission('system:notice:update')")
    public AjaxResult<Boolean> updateNotice(@Valid @RequestBody NoticeSaveReqVO updateReqVO) {
        noticeService.updateNotice(updateReqVO);
        return success(true);
    }

    /**
     * 删除通知公告
     *
     * @param id 公告 ID
     * @return 是否成功
     */
    @DeleteMapping("/delete")
    @PreAuthorize("@ss.hasPermission('system:notice:delete')")
    public AjaxResult<Boolean> deleteNotice(@RequestParam("id") Long id) {
        noticeService.deleteNotice(id);
        return success(true);
    }

    /**
     * 分页查询通知公告
     *
     * @param pageReqVO 分页查询参数
     * @return 公告分页数据
     */
    @GetMapping("/page")
    @PreAuthorize("@ss.hasPermission('system:notice:query')")
    public AjaxResult<Page<NoticeRespVO>> getNoticePage(@Validated NoticePageReqVO pageReqVO) {
        Page<NoticeDO> pageResult = noticeService.getNoticePage(pageReqVO);
        return success(PropertyUtils.toBean(pageResult, NoticeRespVO.class));
    }

    /**
     * 查询通知公告详情
     *
     * @param id 公告 ID
     * @return 公告详情
     */
    @GetMapping("/get")
    @PreAuthorize("@ss.hasPermission('system:notice:query')")
    public AjaxResult<NoticeRespVO> getNotice(@RequestParam("id") Long id) {
        NoticeDO notice = noticeService.getNotice(id);
        return success(PropertyUtils.toBean(notice, NoticeRespVO.class));
    }

    /**
     * 通过 WebSocket 推送公告给在线用户
     *
     * @param id 公告 ID
     * @return 是否成功
     */
    @PostMapping("/push")
    @PreAuthorize("@ss.hasPermission('system:notice:update')")
    public AjaxResult<Boolean> push(@RequestParam("id") Long id) {
        NoticeDO notice = noticeService.getNotice(id);
        Assert.notNull(notice, "公告不能为空");
        // 通过 websocket 推送给在线的用户
//        webSocketSenderApi.sendObject(UserTypeEnum.ADMIN.getValue(), "notice-push", notice);
        return success(true);
    }

    /**
     * 获取实时节点系统运行信息
     *
     * @param nodeId 节点 ID
     * @return 节点系统信息
     */
    @GetMapping("/info/{nodeId}")
    // TODO nodeId必填
    public AjaxResult<NotifySystemRespVo> getSystemInfo(@PathVariable("nodeId")  String nodeId) {
        return success(noticeService.getSystemInfoNotice(nodeId));
    }
}

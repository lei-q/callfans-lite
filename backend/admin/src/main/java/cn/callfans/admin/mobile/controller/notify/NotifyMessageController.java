package cn.callfans.admin.mobile.controller.notify;

import cn.callfans.admin.mobile.controller.notify.req.NotifyMessageMyPageReqVO;
import cn.callfans.admin.mobile.controller.notify.resp.NotifyMessageRespVO;
import cn.callfans.commons.utils.bean.PropertyUtils;
import cn.callfans.mobile.api.entities.NotifyMessageDO;
import cn.callfans.mobile.api.service.notify.NotifyMessageService;
import cn.callfans.mobile.api.service.notify.param.message.NotifyMessageMyPageParam;
import cn.callfans.mobile.api.service.notify.param.message.NotifyMessagePageParam;
//import cn.callfans.skeleton.framework.base.enums.UserTypeEnum;
import cn.callfans.commons.core.domain.AjaxResult;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import cn.hutool.core.bean.BeanUtil;
import cn.callfans.admin.mobile.controller.notify.req.NotifyMessageMyPageReqVO;
import cn.callfans.admin.mobile.controller.notify.req.NotifyMessagePageReqVO;
import cn.callfans.admin.mobile.controller.notify.resp.NotifyMessageRespVO;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

import static cn.callfans.commons.core.domain.AjaxResult.success;
import static cn.callfans.commons.utils.SecurityUtils.getLoginUser;


/**
 * 系统通知消息前端控制器
 *
 * @author callfans
 */
@RestController
@RequestMapping("/mcc/api/system/notify-message")
@Validated
public class NotifyMessageController {

    /*@Resource
    private NotifyMessageService notifyMessageService;

    // ========== 管理所有的站内信 ==========

    @GetMapping("/get")
    @PreAuthorize("@ss.hasPermission('system:notify-message:query')")
    public AjaxResult<NotifyMessageRespVO> getNotifyMessage(@RequestParam("id") Long id) {
        NotifyMessageDO message = notifyMessageService.getNotifyMessage(id);
        return success(PropertyUtils.toBean(message, NotifyMessageRespVO.class));
    }

    @GetMapping("/page")
    @PreAuthorize("@ss.hasPermission('system:notify-message:query')")
    public AjaxResult<Page<NotifyMessageRespVO>> getNotifyMessagePage(@Valid NotifyMessagePageReqVO pageVO) {
        Page<NotifyMessageDO> pageResult = notifyMessageService.getNotifyMessagePage(BeanUtil.copyProperties(pageVO, NotifyMessagePageParam.class));
        return success(PropertyUtils.toBean(pageResult, NotifyMessageRespVO.class));
    }

    // ========== 查看自己的站内信 ==========

    @GetMapping("/my-page")
    public AjaxResult<Page<NotifyMessageRespVO>> getMyMyNotifyMessagePage(@Valid NotifyMessageMyPageReqVO pageVO) {
        Page<NotifyMessageDO> pageResult = notifyMessageService.getMyMyNotifyMessagePage(BeanUtil.copyProperties(pageVO, NotifyMessageMyPageParam.class),
                getLoginUser().getUserId(), UserTypeEnum.ADMIN.getValue());
        return success(PropertyUtils.toBean(pageResult, NotifyMessageRespVO.class));
    }

    @PutMapping("/update-read")
    public AjaxResult<Boolean> updateNotifyMessageRead(@RequestParam("ids") List<Long> ids) {
        notifyMessageService.updateNotifyMessageRead(ids, getLoginUser().getUserId(), UserTypeEnum.ADMIN.getValue());
        return success(Boolean.TRUE);
    }

    @PutMapping("/update-all-read")
    public AjaxResult<Boolean> updateAllNotifyMessageRead() {
        notifyMessageService.updateAllNotifyMessageRead(getLoginUser().getUserId(), UserTypeEnum.ADMIN.getValue());
        return success(Boolean.TRUE);
    }

    @GetMapping("/get-unread-list")
    public AjaxResult<List<NotifyMessageRespVO>> getUnreadNotifyMessageList(
            @RequestParam(name = "size", defaultValue = "10") Integer size) {
        List<NotifyMessageDO> list = notifyMessageService.getUnreadNotifyMessageList(
                getLoginUser().getUserId(), UserTypeEnum.ADMIN.getValue(), size);
        return success(PropertyUtils.toBean(list, NotifyMessageRespVO.class));
    }

    @GetMapping("/get-unread-count")
//    @ApiAccessLog(enable = false) // 由于前端会不断轮询该接口，记录日志没有意义
    public AjaxResult<Long> getUnreadNotifyMessageCount() {
        return success(notifyMessageService.getUnreadNotifyMessageCount(
                getLoginUser().getUserId(), UserTypeEnum.ADMIN.getValue()));
    }*/

}

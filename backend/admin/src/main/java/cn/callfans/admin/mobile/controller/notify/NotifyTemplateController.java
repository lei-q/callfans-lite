package cn.callfans.admin.mobile.controller.notify;

import cn.callfans.admin.mobile.controller.notify.resp.NotifyTemplateRespVO;
import cn.callfans.mobile.api.entities.NotifyTemplateDO;
import cn.callfans.mobile.api.service.notify.NotifySendService;
import cn.callfans.mobile.api.service.notify.NotifyTemplateService;
import cn.callfans.mobile.api.service.notify.param.template.NotifyTemplatePageParam;
import cn.callfans.mobile.api.service.notify.param.template.NotifyTemplateSaveParam;
//import cn.callfans.skeleton.framework.base.enums.UserTypeEnum;
import cn.callfans.commons.core.domain.AjaxResult;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import cn.hutool.core.bean.BeanUtil;
import cn.callfans.admin.mobile.controller.notify.req.template.NotifyTemplatePageReqVO;
import cn.callfans.admin.mobile.controller.notify.req.template.NotifyTemplateSaveReqVO;
import cn.callfans.admin.mobile.controller.notify.req.template.NotifyTemplateSendReqVO;
import cn.callfans.admin.mobile.controller.notify.resp.NotifyTemplateRespVO;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import static cn.callfans.commons.core.domain.AjaxResult.success;


/**
 * 通知模板管理前端控制器
 *
 * @author callfans
 */
@RestController
@RequestMapping("/mcc/apimcc/api/system/notify-template")
@Validated
public class NotifyTemplateController {

   /* @Resource
    private NotifyTemplateService notifyTemplateService;

    @Resource
    private NotifySendService notifySendService;

    @PostMapping("/create")
    @PreAuthorize("@ss.hasPermission('system:notify-template:create')")
    public AjaxResult<Long> createNotifyTemplate(@Valid @RequestBody NotifyTemplateSaveReqVO createReqVO) {
        return success(notifyTemplateService.createNotifyTemplate(BeanUtil.copyProperties(createReqVO, NotifyTemplateSaveParam.class)));
    }

    @PutMapping("/update")
    @PreAuthorize("@ss.hasPermission('system:notify-template:update')")
    public AjaxResult<Boolean> updateNotifyTemplate(@Valid @RequestBody NotifyTemplateSaveReqVO updateReqVO) {
        notifyTemplateService.updateNotifyTemplate(BeanUtil.copyProperties(updateReqVO, NotifyTemplateSaveParam.class));
        return success(true);
    }

    @DeleteMapping("/delete")
    @PreAuthorize("@ss.hasPermission('system:notify-template:delete')")
    public AjaxResult<Boolean> deleteNotifyTemplate(@RequestParam("id") Long id) {
        notifyTemplateService.deleteNotifyTemplate(id);
        return success(true);
    }

    @GetMapping("/get")
    @PreAuthorize("@ss.hasPermission('system:notify-template:query')")
    public AjaxResult<NotifyTemplateRespVO> getNotifyTemplate(@RequestParam("id") Long id) {
        NotifyTemplateDO template = notifyTemplateService.getNotifyTemplate(id);
        return success(PropertyUtils.toBean(template, NotifyTemplateRespVO.class));
    }

    @GetMapping("/page")
    @PreAuthorize("@ss.hasPermission('system:notify-template:query')")
    public AjaxResult<Page<NotifyTemplateRespVO>> getNotifyTemplatePage(@Valid NotifyTemplatePageReqVO pageVO) {
        Page<NotifyTemplateDO> pageResult = notifyTemplateService.getNotifyTemplatePage(BeanUtil.copyProperties(pageVO, NotifyTemplatePageParam.class));
        return success(PropertyUtils.toBean(pageResult, NotifyTemplateRespVO.class));
    }

    @PostMapping("/send-notify")
    @PreAuthorize("@ss.hasPermission('system:notify-template:send-notify')")
    public AjaxResult<Long> sendNotify(@Valid @RequestBody NotifyTemplateSendReqVO sendReqVO) {
        if (UserTypeEnum.MEMBER.getValue().equals(sendReqVO.getUserType())) {
            return success(notifySendService.sendSingleNotifyToMember(sendReqVO.getUserId(),
                    sendReqVO.getTemplateCode(), sendReqVO.getTemplateParams()));
        } else {
            return success(notifySendService.sendSingleNotifyToAdmin(sendReqVO.getUserId(),
                    sendReqVO.getTemplateCode(), sendReqVO.getTemplateParams()));
        }
    }*/
}

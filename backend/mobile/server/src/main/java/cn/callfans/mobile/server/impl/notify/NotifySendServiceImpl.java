package cn.callfans.mobile.server.impl.notify;


import cn.callfans.commons.enums.UserTypeEnum;
import cn.callfans.mobile.api.service.notify.NotifyMessageService;
import cn.callfans.mobile.api.service.notify.NotifySendService;
import cn.callfans.mobile.api.service.notify.NotifyTemplateService;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.commons.utils.I18nUtils;

import com.google.common.annotations.VisibleForTesting;
import cn.callfans.mobile.api.entities.NotifyTemplateDO;
import cn.callfans.commons.enums.CommonStatusEnum;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

import java.util.Map;
import java.util.Objects;



/**
 * 站内信发送 Service 实现类
 *
 */
@Service
@DS(DB.CS)
@Validated
@Transactional(rollbackFor = Exception.class)
@Slf4j
public class NotifySendServiceImpl implements NotifySendService {

    @Resource
    private NotifyTemplateService notifyTemplateService;

    @Resource
    private NotifyMessageService notifyMessageService;

    @Override
    public Long sendSingleNotifyToAdmin(Long userId, String templateCode, Map<String, Object> templateParams) {
        return sendSingleNotify(userId, UserTypeEnum.ADMIN.getValue(), templateCode, templateParams);
    }

    @Override
    public Long sendSingleNotifyToMember(Long userId, String templateCode, Map<String, Object> templateParams) {
        return sendSingleNotify(userId, UserTypeEnum.MEMBER.getValue(), templateCode, templateParams);
    }

    @Override
    public Long sendSingleNotify(Long userId, Integer userType, String templateCode, Map<String, Object> templateParams) {
        // 校验模版
        NotifyTemplateDO template = validateNotifyTemplate(templateCode);
        if (Objects.equals(template.getStatus(), CommonStatusEnum.DISABLE.getStatus())) {
            log.info("[sendSingleNotify][模版({})已经关闭，无法给用户({}/{})发送]", templateCode, userId, userType);
            return null;
        }
        // 校验参数
        validateTemplateParams(template, templateParams);

        // 发送站内信
        String content = notifyTemplateService.formatNotifyTemplateContent(template.getContent(), templateParams);
        return notifyMessageService.createNotifyMessage(userId, userType, template, content, templateParams);
    }

    @VisibleForTesting
    public NotifyTemplateDO validateNotifyTemplate(String templateCode) {
        // 获得站内信模板。考虑到效率，从缓存中获取
        NotifyTemplateDO template = notifyTemplateService.getNotifyTemplateByCodeFromCache(templateCode);
        // 站内信模板不存在
        if (template == null) {
//            throw exception(NOTICE_NOT_FOUND);
            throw new BusinessException(I18nUtils.getMessage("error.notice.not.found"));
        }
        return template;
    }

    /**
     * 校验站内信模版参数是否确实
     *
     * @param template 邮箱模板
     * @param templateParams 参数列表
     */
    @VisibleForTesting
    public void validateTemplateParams(NotifyTemplateDO template, Map<String, Object> templateParams) {
        template.getParams().forEach(key -> {
            Object value = templateParams.get(key);
            if (value == null) {
//                throw exception(NOTIFY_SEND_TEMPLATE_PARAM_MISS, key);
                throw new BusinessException(I18nUtils.getMessage("error.notify.send.template.param.miss"));
            }
        });
    }
}

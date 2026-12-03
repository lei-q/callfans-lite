package cn.callfans.mobile.server.impl.notify;


import cn.callfans.mobile.api.entities.NotifyMessageDO;
import cn.callfans.mobile.api.entities.NotifyTemplateDO;
import cn.callfans.mobile.server.impl.notify.mapper.NotifyMessageMapper;
import cn.callfans.mobile.api.service.notify.NotifyMessageService;
import cn.callfans.mobile.api.service.notify.param.message.NotifyMessageMyPageParam;
import cn.callfans.mobile.api.service.notify.param.message.NotifyMessagePageParam;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * 站内信 Service 实现类
 */
@Service
@DS(DB.CS)
@Validated
@Transactional(rollbackFor = Exception.class)
public class NotifyMessageServiceImpl implements NotifyMessageService {

    @Resource
    private NotifyMessageMapper notifyMessageMapper;

    @Override
    public Long createNotifyMessage(Long userId, Integer userType,
                                    NotifyTemplateDO template, String templateContent, Map<String, Object> templateParams) {
        NotifyMessageDO message = new NotifyMessageDO().setUserId(userId).setUserType(userType)
                .setTemplateId(template.getId()).setTemplateCode(template.getCode())
                .setTemplateType(template.getType()).setTemplateNickname(template.getNickname())
                .setTemplateContent(templateContent).setTemplateParams(templateParams).setReadStatus(false);
        notifyMessageMapper.insert(message);
        return message.getId();
    }

    @Override
    public Page<NotifyMessageDO> getNotifyMessagePage(NotifyMessagePageParam pageReqVO) {
        return null/*notifyMessageMapper.selectPage(new Page<>(pageReqVO.getPageNum(), pageReqVO.getPageSize()), pageReqVO)*/;
    }

    @Override
    public Page<NotifyMessageDO> getMyMyNotifyMessagePage(NotifyMessageMyPageParam pageReqVO, Long userId, Integer userType) {
        return null /*notifyMessageMapper.selectPage(pageReqVO, userId, userType)*/;
    }

    @Override
    public NotifyMessageDO getNotifyMessage(Long id) {
        return notifyMessageMapper.selectById(id);
    }

    @Override
    public List<NotifyMessageDO> getUnreadNotifyMessageList(Long userId, Integer userType, Integer size) {
        return notifyMessageMapper.selectUnreadListByUserIdAndUserType(userId, userType, size);
    }

    @Override
    public Long getUnreadNotifyMessageCount(Long userId, Integer userType) {
        return notifyMessageMapper.selectUnreadCountByUserIdAndUserType(userId, userType);
    }

    @Override
    public int updateNotifyMessageRead(Collection<Long> ids, Long userId, Integer userType) {
        return notifyMessageMapper.updateListRead(ids, userId, userType);
    }

    @Override
    public int updateAllNotifyMessageRead(Long userId, Integer userType) {
        return notifyMessageMapper.updateListRead(userId, userType);
    }

}

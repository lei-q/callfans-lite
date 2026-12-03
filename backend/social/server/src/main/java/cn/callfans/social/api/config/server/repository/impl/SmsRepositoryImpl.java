package cn.callfans.social.api.config.server.repository.impl;




import cn.callfans.social.api.config.api.enums.MessageTypeEnum;
import cn.callfans.social.api.config.api.dto.sms.SmsQueryDTO;
import cn.callfans.social.api.config.api.repository.SmsRepository;
import cn.callfans.social.api.config.api.vo.sms.SmsVO;
import cn.callfans.social.api.config.api.entities.SystemNotify;
import cn.callfans.social.api.config.api.service.ISystemNotifyService;
import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.service.IService;
import com.baomidou.mybatisplus.extension.toolkit.ChainWrappers;
import jakarta.annotation.Resource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

import java.util.List;

/**
 * @描述：
 * @創建人： Harman/Kardon
 * @創建時間：2024年05月17日 11:01
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Service
@DS(DB.CS)

public class SmsRepositoryImpl extends BaseRepositoryImpl<SystemNotify> implements SmsRepository {

    private static final Logger logger = LoggerFactory.getLogger(SmsRepositoryImpl.class);

    @Resource(name = "socialSystemNotifyService")
    private ISystemNotifyService systemNotifyService;

    @Override
    public IPage<SmsVO> getSmsPageByNotifyUser(SmsQueryDTO dto) {
        return this.pageList(dto, sms -> JSONUtil.toBean(JSONUtil.parseObj(sms), SmsVO.class));
    }

    @Override
    public void readSms(String smsId) {
        logger.info("用户消息：{} 已读", smsId);
        SystemNotify notify = new SystemNotify();
        notify.setNotifyId(Long.valueOf(smsId));
        notify.setMessageState(MessageTypeEnum.READ);
        ChainWrappers.lambdaUpdateChain(this.getMapper()).eq(SystemNotify::getNotifyId, smsId).update(notify);
    }

    @Override
    public void readAllSms(String userId) {
        logger.info("变更用户：{} 所有消息", userId);
        List<SystemNotify> list = systemNotifyService.list(new LambdaQueryWrapper<SystemNotify>().eq(SystemNotify::getNotifyUser, userId)
                .eq(SystemNotify::getMessageState, MessageTypeEnum.UNREAD));
        if (null != list && !list.isEmpty()) {
            list.forEach(notify -> {notify.setMessageState(MessageTypeEnum.READ);});
            this.getService().updateBatchById(list);
        }
    }

    @Override
    public BaseMapper<SystemNotify> getMapper() {
        return buildMapper(SystemNotify.class);
    }

    @Override
    public IService<SystemNotify> getService() {
        return buildService(SystemNotify.class);
    }
}

package cn.callfans.social.api.config.api.repository;

import cn.callfans.social.api.config.api.enums.MessageTypeEnum;
import cn.callfans.social.api.config.api.dto.sms.SmsDTO;
import cn.callfans.social.api.config.api.dto.sms.SmsQueryDTO;
import cn.callfans.social.api.config.api.vo.sms.SmsVO;
import cn.callfans.social.api.config.api.entities.SystemNotify;
import com.baomidou.mybatisplus.core.metadata.IPage;

import java.time.LocalDateTime;

/**
 * @描述：消息组件
 * @創建人： Harman/Kardon
 * @創建時間：2024年05月17日 10:41
 * @Copyright (c) SH-GUYUAN-版權所有
 */
public interface SmsRepository extends BaseRepository<SystemNotify> {


    /**
     * 获取某用户未读消息列表
     *
     * @param dto
     * @return
     */
    IPage<SmsVO> getSmsPageByNotifyUser(SmsQueryDTO dto);

    void readSms(String smsId);

    /**
     * 读将目标用户下所有未读消息
     * @param userId
     */
    void readAllSms(String userId);

    default SmsDTO init(String notifyUser) {
        SmsDTO smsDto = new SmsDTO();
        smsDto.setNotifyUser(notifyUser);
        smsDto.setPushTime(LocalDateTime.now());
        smsDto.setMessageType("system");
        smsDto.setAuthor("admin");
        smsDto.setMessageState(MessageTypeEnum.UNREAD.name());
        smsDto.setNotifyType("LOCAL");
        return smsDto;
    }

}

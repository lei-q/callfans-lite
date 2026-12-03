package cn.callfans.social.api.config.server.impl;






import cn.callfans.social.api.config.api.entities.SystemNotify;
import cn.callfans.social.api.config.server.mapper.SocialSystemNotifyMapper;
import cn.callfans.social.api.config.api.service.ISystemNotifyService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

/**
 * <p>
 * 云手机消息通知表 服务实现类
 * </p>
 *
 * @author 哈曼卡顿
 * @since 2024-05-17
 */
@Service(value = "socialSystemNotifyService")
@DS(DB.CS)

public class SystemNotifyServiceImpl extends ServiceImpl<SocialSystemNotifyMapper, SystemNotify> implements ISystemNotifyService {

}

package cn.callfans.social.api.config.server.impl;




import cn.callfans.social.api.config.api.entities.MobileNetwork;
import cn.callfans.social.api.config.server.mapper.MobileNetworkMapper;
import cn.callfans.social.api.config.api.service.IMobileNetworkService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

@Service
@DS(DB.CS)

public class MobileNetworkServiceImpl extends ServiceImpl<MobileNetworkMapper, MobileNetwork> implements IMobileNetworkService {
}

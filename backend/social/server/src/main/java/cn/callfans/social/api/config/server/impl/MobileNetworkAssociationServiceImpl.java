package cn.callfans.social.api.config.server.impl;




import cn.callfans.social.api.config.api.entities.MobileNetworkAssociation;
import cn.callfans.social.api.config.server.mapper.MobileNetworkAssociationMapper;
import cn.callfans.social.api.config.api.service.IMobileNetworkAssociationService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

/**
 * <p>
 * 网络配置关联表 服务实现类
 * </p>
 *
 * @author Harman/Kardon
 * @since 2025-08-06
 */
@Service
@DS(DB.CS)

public class MobileNetworkAssociationServiceImpl extends ServiceImpl<MobileNetworkAssociationMapper, MobileNetworkAssociation> implements IMobileNetworkAssociationService {

}

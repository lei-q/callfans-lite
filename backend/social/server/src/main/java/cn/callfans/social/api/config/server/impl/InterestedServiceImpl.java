package cn.callfans.social.api.config.server.impl;




import cn.callfans.social.api.config.api.entities.Interested;
import cn.callfans.social.api.config.server.mapper.InterestedMapper;
import cn.callfans.social.api.config.api.service.IInterestedService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

/**
 * <p>
 * 兴趣表 服务实现类
 * </p>
 *
 * @author zhuyk
 * @since 2024-05-06
 */
@Service
@DS(DB.CS)

public class InterestedServiceImpl extends ServiceImpl<InterestedMapper, Interested> implements IInterestedService {

}

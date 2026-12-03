package cn.callfans.social.api.config.server.repository.impl;




import cn.callfans.social.api.config.api.repository.InterestedRepository;
import cn.callfans.social.api.config.api.entities.Interested;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

/**
 * @描述：
 * @創建人： Harman/Kardon
 * @創建時間：2024年05月11日 13:54
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Service
@DS(DB.CS)

public class InterestedRepositoryImpl extends BaseRepositoryImpl<Interested> implements InterestedRepository  {

    @Override
    public BaseMapper<Interested> getMapper() {
        return buildMapper(Interested.class);
    }

    @Override
    public IService<Interested> getService() {
        return buildService(Interested.class);
    }
}

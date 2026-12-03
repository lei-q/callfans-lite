package cn.callfans.social.api.config.server.repository.impl;




import cn.callfans.social.api.config.api.repository.MaterialLabelRepository;
import cn.callfans.social.api.config.api.entities.MaterialLabel;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

@Service
@DS(DB.CS)

public class MaterialLabelRepositoryImpl extends BaseRepositoryImpl<MaterialLabel> implements MaterialLabelRepository {
    @Override
    public BaseMapper<MaterialLabel> getMapper() {
        return buildMapper(MaterialLabel.class);
    }

    @Override
    public IService<MaterialLabel> getService() {
        return buildService(MaterialLabel.class);
    }
}

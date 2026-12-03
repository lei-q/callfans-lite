package cn.callfans.social.api.config.server.repository.impl;




import cn.callfans.social.api.config.api.repository.LabelGroupRepository;
import cn.callfans.social.api.config.api.entities.MaterialLabelGroup;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

@Service
@DS(DB.CS)

public class LabelGroupRepositoryImpl extends BaseRepositoryImpl<MaterialLabelGroup> implements LabelGroupRepository {
    @Override
    public BaseMapper<MaterialLabelGroup> getMapper() {
        return buildMapper(MaterialLabelGroup.class);
    }

    @Override
    public IService<MaterialLabelGroup> getService() {
        return buildService(MaterialLabelGroup.class);
    }
}

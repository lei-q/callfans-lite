package cn.callfans.social.api.config.server.repository.impl;




import cn.callfans.social.api.config.api.repository.MaterialLabelGroupOrgRepository;
import cn.callfans.social.api.config.api.entities.MaterialLabelGroupOrg;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

@Service
@DS(DB.CS)

public class MaterialLabelGroupOrgRepositoryImpl extends BaseRepositoryImpl<MaterialLabelGroupOrg> implements MaterialLabelGroupOrgRepository {
    @Override
    public BaseMapper<MaterialLabelGroupOrg> getMapper() {
        return buildMapper(MaterialLabelGroupOrg.class);
    }

    @Override
    public IService<MaterialLabelGroupOrg> getService() {
        return buildService(MaterialLabelGroupOrg.class);
    }
}

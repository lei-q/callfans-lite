package cn.callfans.social.api.config.server.repository.impl;




import cn.callfans.social.api.config.api.repository.MaterialLabelOrgRepository;
import cn.callfans.social.api.config.api.entities.MaterialLabelOrg;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

@Service
@DS(DB.CS)

public class MaterialLabelOrgRepositoryImpl extends BaseRepositoryImpl<MaterialLabelOrg> implements MaterialLabelOrgRepository {
    @Override
    public BaseMapper<MaterialLabelOrg> getMapper() {
        return buildMapper(MaterialLabelOrg.class);
    }

    @Override
    public IService<MaterialLabelOrg> getService() {
        return buildService(MaterialLabelOrg.class);
    }
}

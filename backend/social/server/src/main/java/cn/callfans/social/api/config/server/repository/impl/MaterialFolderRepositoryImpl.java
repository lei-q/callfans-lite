package cn.callfans.social.api.config.server.repository.impl;




import cn.callfans.social.api.config.api.repository.MaterialFolderRepository;
import cn.callfans.social.api.config.api.entities.MaterialFolder;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

@Service
@DS(DB.CS)

public class MaterialFolderRepositoryImpl extends BaseRepositoryImpl<MaterialFolder> implements MaterialFolderRepository {

    @Override
    public BaseMapper<MaterialFolder> getMapper() {
        return buildMapper(MaterialFolder.class);
    }

    @Override
    public IService<MaterialFolder> getService() {
        return buildService(MaterialFolder.class);
    }
}

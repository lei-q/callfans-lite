package cn.callfans.social.api.config.server.repository.impl;




import cn.callfans.social.api.config.api.repository.MaterialLibraryFolderOrgRepository;
import cn.callfans.social.api.config.api.entities.MaterialFolder;
import cn.callfans.social.api.config.api.entities.MaterialLibraryFolderOrg;
import cn.callfans.social.api.config.server.mapper.MaterialLibraryFolderOrgMapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

import java.util.List;

@Service
@DS(DB.CS)

public class MaterialLibraryFolderOrgRepositoryImpl extends BaseRepositoryImpl<MaterialLibraryFolderOrg> implements MaterialLibraryFolderOrgRepository {

    @Resource
    private MaterialLibraryFolderOrgMapper materialLibraryFolderOrgMapper;


    @Override
    public List<MaterialFolder> getFolderTotal() {
        return materialLibraryFolderOrgMapper.getFolderListAndNum();
    }

    @Override
    public BaseMapper<MaterialLibraryFolderOrg> getMapper() {
        return buildMapper(MaterialLibraryFolderOrg.class);
    }

    @Override
    public IService<MaterialLibraryFolderOrg> getService() {
        return buildService(MaterialLibraryFolderOrg.class);
    }
}

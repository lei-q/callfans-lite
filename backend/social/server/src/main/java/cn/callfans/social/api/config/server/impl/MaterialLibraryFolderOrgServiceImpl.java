package cn.callfans.social.api.config.server.impl;




import cn.callfans.social.api.config.api.entities.MaterialLibraryFolderOrg;
import cn.callfans.social.api.config.server.mapper.MaterialLibraryFolderOrgMapper;
import cn.callfans.social.api.config.api.service.IMaterialLibraryFolderOrgService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

@Service
@DS(DB.CS)

public class MaterialLibraryFolderOrgServiceImpl extends ServiceImpl<MaterialLibraryFolderOrgMapper, MaterialLibraryFolderOrg> implements IMaterialLibraryFolderOrgService {
}

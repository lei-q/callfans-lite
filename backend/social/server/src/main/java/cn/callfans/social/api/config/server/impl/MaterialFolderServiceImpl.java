package cn.callfans.social.api.config.server.impl;




import cn.callfans.social.api.config.api.entities.MaterialFolder;
import cn.callfans.social.api.config.server.mapper.MaterialFolderMapper;
import cn.callfans.social.api.config.api.service.IMaterialFolderService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

@Service
@DS(DB.CS)

public class MaterialFolderServiceImpl extends ServiceImpl<MaterialFolderMapper, MaterialFolder> implements IMaterialFolderService {

}

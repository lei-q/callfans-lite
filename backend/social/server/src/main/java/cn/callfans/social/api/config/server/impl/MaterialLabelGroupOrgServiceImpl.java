package cn.callfans.social.api.config.server.impl;




import cn.callfans.social.api.config.api.entities.MaterialLabelGroupOrg;
import cn.callfans.social.api.config.server.mapper.MaterialLabelGroupOrgMapper;
import cn.callfans.social.api.config.api.service.IMaterialLabelGroupOrgService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

@Service
@DS(DB.CS)

public class MaterialLabelGroupOrgServiceImpl extends ServiceImpl<MaterialLabelGroupOrgMapper, MaterialLabelGroupOrg> implements IMaterialLabelGroupOrgService {
}

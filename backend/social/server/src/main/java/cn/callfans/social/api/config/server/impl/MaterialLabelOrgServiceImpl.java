package cn.callfans.social.api.config.server.impl;




import cn.callfans.social.api.config.api.entities.MaterialLabelOrg;
import cn.callfans.social.api.config.server.mapper.MaterialLabelOrgMapper;
import cn.callfans.social.api.config.api.service.IMaterialLabelOrgService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

@Service
@DS(DB.CS)

public class MaterialLabelOrgServiceImpl extends ServiceImpl<MaterialLabelOrgMapper, MaterialLabelOrg> implements IMaterialLabelOrgService {
}

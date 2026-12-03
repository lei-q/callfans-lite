package cn.callfans.social.api.config.server.impl;




import cn.callfans.social.api.config.api.entities.MaterialLabelGroup;
import cn.callfans.social.api.config.server.mapper.MaterialLabelGroupMapper;
import cn.callfans.social.api.config.api.service.*;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

@Service
@DS(DB.CS)

public class MaterialLabelGroupServiceImpl extends ServiceImpl<MaterialLabelGroupMapper, MaterialLabelGroup> implements IMaterialLabelGroupService {
}

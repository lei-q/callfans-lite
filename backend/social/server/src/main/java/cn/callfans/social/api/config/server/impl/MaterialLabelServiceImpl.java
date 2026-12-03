package cn.callfans.social.api.config.server.impl;




import cn.callfans.social.api.config.api.entities.MaterialLabel;
import cn.callfans.social.api.config.server.mapper.MaterialLabelMapper;
import cn.callfans.social.api.config.api.service.IMaterialLabelService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;


@Service
@DS(DB.CS)

public class MaterialLabelServiceImpl extends ServiceImpl<MaterialLabelMapper, MaterialLabel> implements IMaterialLabelService {
}

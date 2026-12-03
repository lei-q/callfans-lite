package cn.callfans.social.api.config.server.impl;




import cn.callfans.social.api.config.api.entities.MaterialGroupLabel;
import cn.callfans.social.api.config.server.mapper.MaterialGroupLabelServiceMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

@Service
@DS(DB.CS)

public class MaterialGroupLabelServiceImpl extends ServiceImpl<MaterialGroupLabelServiceMapper, MaterialGroupLabel> implements IService<MaterialGroupLabel> {
}

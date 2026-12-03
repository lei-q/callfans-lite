package cn.callfans.social.api.config.server.impl;




import cn.callfans.social.api.config.api.entities.*;
import cn.callfans.social.api.config.server.mapper.MaterialLibraryMapper;
import cn.callfans.social.api.config.api.service.*;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

;


@Service
@DS(DB.CS)

@Slf4j
public class MaterialLibraryServiceImpl extends ServiceImpl<MaterialLibraryMapper, MaterialLibrary> implements IMaterialLibraryService {
}

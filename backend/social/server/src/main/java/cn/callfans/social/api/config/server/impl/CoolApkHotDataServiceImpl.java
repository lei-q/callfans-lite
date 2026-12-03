package cn.callfans.social.api.config.server.impl;




import cn.callfans.social.api.config.api.entities.CoolApkHotData;
import cn.callfans.social.api.config.server.mapper.CoolApkHotDataMapper;
import cn.callfans.social.api.config.api.service.ICoolApkHotDataService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

@Service
@DS(DB.CS)

public class CoolApkHotDataServiceImpl extends ServiceImpl<CoolApkHotDataMapper, CoolApkHotData> implements ICoolApkHotDataService {
}

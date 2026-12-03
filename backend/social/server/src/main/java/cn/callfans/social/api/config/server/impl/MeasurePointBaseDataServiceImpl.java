package cn.callfans.social.api.config.server.impl;




import cn.callfans.social.api.config.api.entities.MeasurePointBaseData;
import cn.callfans.social.api.config.server.mapper.MeasurePointBaseDataMapper;
import cn.callfans.social.api.config.api.service.IMeasurePointBaseDataService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

@Service
@DS(DB.CS)

public class MeasurePointBaseDataServiceImpl extends ServiceImpl<MeasurePointBaseDataMapper, MeasurePointBaseData> implements IMeasurePointBaseDataService {
}

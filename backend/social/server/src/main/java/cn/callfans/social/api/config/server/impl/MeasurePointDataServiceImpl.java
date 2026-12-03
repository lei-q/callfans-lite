package cn.callfans.social.api.config.server.impl;




import cn.callfans.social.api.config.api.entities.MeasurePointData;
import cn.callfans.social.api.config.server.mapper.MeasurePointDataMapper;
import cn.callfans.social.api.config.api.service.IMeasurePointDataService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

@Service
@DS(DB.CS)

public class MeasurePointDataServiceImpl extends ServiceImpl<MeasurePointDataMapper, MeasurePointData> implements IMeasurePointDataService {
}

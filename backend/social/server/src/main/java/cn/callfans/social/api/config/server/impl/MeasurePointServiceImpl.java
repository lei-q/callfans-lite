package cn.callfans.social.api.config.server.impl;




import cn.callfans.social.api.config.api.entities.MeasurePoint;
import cn.callfans.social.api.config.server.mapper.MeasurePointMapper;
import cn.callfans.social.api.config.api.service.IMeasurePointService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

@Service
@DS(DB.CS)

public class MeasurePointServiceImpl extends ServiceImpl<MeasurePointMapper, MeasurePoint> implements IMeasurePointService {
}

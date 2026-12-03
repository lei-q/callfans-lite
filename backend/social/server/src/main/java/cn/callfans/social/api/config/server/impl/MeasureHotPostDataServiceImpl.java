package cn.callfans.social.api.config.server.impl;




import cn.callfans.social.api.config.api.entities.MeasureHotPostData;
import cn.callfans.social.api.config.server.mapper.MeasureHotPostDataMapper;
import cn.callfans.social.api.config.api.service.IMeasureHotPostDataService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

@Service
@DS(DB.CS)

public class MeasureHotPostDataServiceImpl extends ServiceImpl<MeasureHotPostDataMapper, MeasureHotPostData> implements IMeasureHotPostDataService {
}

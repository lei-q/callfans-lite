package cn.callfans.social.api.config.server.impl.measure;

import cn.callfans.social.api.config.api.service.measure.PointDataService;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;


@Service
@DS(DB.CS)

public class PointDataServiceImpl implements PointDataService {
}

package cn.callfans.social.api.config.server.impl;




import cn.callfans.social.api.config.api.entities.DataCenterUserInfo;
import cn.callfans.social.api.config.server.mapper.DataCenterUserInfoMapper;
import cn.callfans.social.api.config.api.service.IDataCenterUserInfoService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

@Service
@DS(DB.CS)

public class DataCenterUserInfoServiceImpl extends ServiceImpl<DataCenterUserInfoMapper, DataCenterUserInfo> implements IDataCenterUserInfoService {
}

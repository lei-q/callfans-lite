package cn.callfans.social.api.config.server.repository.impl;




import cn.callfans.social.api.config.api.repository.MobileNetworkAssRepository;
import cn.callfans.social.api.config.api.entities.MobileNetworkAssociation;
import cn.callfans.social.api.config.server.mapper.MobileNetworkMapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

@Service
@DS(DB.CS)

public class MobileNetworkAssRepositoryImpl extends BaseRepositoryImpl<MobileNetworkAssociation> implements MobileNetworkAssRepository {

    @Resource
    private MobileNetworkMapper mobileNetworkMapper;

    @Override
    public BaseMapper<MobileNetworkAssociation> getMapper() {
        return buildMapper(MobileNetworkAssociation.class);
    }

    @Override
    public IService<MobileNetworkAssociation> getService() {
        return buildService(MobileNetworkAssociation.class);
    }

    @Override
    public String getChipCodeByDeviceId(String phoneId) {
        return mobileNetworkMapper.getChipCodeByDeviceId(phoneId);
    }

    /**
     * 删除手机的绑定数据
     *
     * @param deviceId 设备id
     */
    @Override
    public void deleteBindData(String deviceId) {
        mobileNetworkMapper.deleteBindData(deviceId);
    }

    /**
     * 根据手机ID获取手机的删除数量
     *
     * @param phoneId 设备id
     * @return 手机的删除数量
     */
    @Override
    public long countDeletedByPhoneId(String phoneId) {
        return mobileNetworkMapper.countDeletedByPhoneId(phoneId);
    }
}

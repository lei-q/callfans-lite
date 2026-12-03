package cn.callfans.social.api.config.api.service.realphone;

import cn.callfans.social.api.config.api.dto.realphone.RealPhoneDTO;

import java.util.List;

public interface RealPhoneService {
    /**
     * 新增真机设备
     * @param realPhoneDTOs 真机设备信息
     */
    void addRealPhone(List<RealPhoneDTO> realPhoneDTOs);
}

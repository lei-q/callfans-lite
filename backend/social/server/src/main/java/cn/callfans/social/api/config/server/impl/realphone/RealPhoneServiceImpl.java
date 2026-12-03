package cn.callfans.social.api.config.server.impl.realphone;


import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.mobile.api.service.device.param.AddMobileDeviceParam;
import cn.callfans.social.api.config.api.enums.MobileBrandEnum;
import cn.callfans.social.api.config.api.enums.SuiteTypeEnum;
import cn.callfans.social.api.config.api.dto.realphone.RealPhoneDTO;
import cn.callfans.social.api.config.api.repository.MobileSuiteOrgRepository;
import cn.callfans.social.api.config.api.repository.MobileSuiteRepository;
import cn.callfans.social.api.config.api.service.realphone.RealPhoneService;
import cn.callfans.social.api.config.api.entities.MobileSuite;
import cn.callfans.social.api.config.api.entities.MobileSuiteOrg;
import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.util.ObjectUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.annotation.Resource;

import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

@Service
@DS(DB.CS)

public class RealPhoneServiceImpl implements RealPhoneService {

    @Resource
    private IMobileDeviceService mobileDeviceService;

    @Resource
    private MobileSuiteRepository mobileSuiteRepository;

    @Resource
    private MobileSuiteOrgRepository mobileSuiteOrgRepository;

    /**
     * 新增真机设备
     *
     * @param realPhoneDTOs 真机设备信息
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void addRealPhone(List<RealPhoneDTO> realPhoneDTOs) {
        List<AddMobileDeviceParam> params = realPhoneDTOs.stream()
                .map(dto -> BeanUtil.copyProperties(dto, AddMobileDeviceParam.class))
                .toList();
        List<String> ids = mobileDeviceService.add(params);
        if (ids.isEmpty()) {
            return;
        }
        MobileSuite mobileSuite = null;
        // 查询分组
        MobileSuite realPhoneSuite = mobileSuiteRepository.getOne(new LambdaQueryWrapper<MobileSuite>().like(MobileSuite::getSuiteName, "真机"));
        if (ObjectUtil.isEmpty(realPhoneSuite)) {
            // 新增真机分组 并建立绑定关系
            mobileSuite = new MobileSuite();
            mobileSuite.setSuiteName("真机");
            mobileSuite.setSuiteType(SuiteTypeEnum.USER);
            mobileSuite.setSuiteDesc("真机分组");
            mobileSuiteRepository.save(mobileSuite);

            List<MobileSuiteOrg> mobileSuiteOrgs = new ArrayList<>();
            // 新增绑定关系
            for (int i = 0; i < realPhoneDTOs.size() && i < ids.size(); i++) {
                RealPhoneDTO realPhoneDTO = realPhoneDTOs.get(i);
                String id = ids.get(i);

                MobileSuiteOrg mobileSuiteOrg = new MobileSuiteOrg();
                mobileSuiteOrg.setSuiteId(mobileSuite.getId());
                mobileSuiteOrg.setDeviceId(Long.valueOf(id));
                mobileSuiteOrg.setDeviceState(realPhoneDTO.getDeviceStatus());
                mobileSuiteOrg.setBrand(MobileBrandEnum.convert(realPhoneDTO.getManufacturer()));
                mobileSuiteOrg.setDeviceIp(realPhoneDTO.getSerialNumber());
                mobileSuiteOrgs.add(mobileSuiteOrg);
            }
            mobileSuiteOrgRepository.saveBatch(mobileSuiteOrgs);
        } else {
            // 有真机分组 新增绑定关系
            List<MobileSuiteOrg> mobileSuiteOrgs = new ArrayList<>();
            // 新增绑定关系
            for (int i = 0; i < realPhoneDTOs.size() && i < ids.size(); i++) {
                RealPhoneDTO realPhoneDTO = realPhoneDTOs.get(i);
                String id = ids.get(i);

                MobileSuiteOrg mobileSuiteOrg = new MobileSuiteOrg();
                mobileSuiteOrg.setSuiteId(realPhoneSuite.getId());
                mobileSuiteOrg.setDeviceId(Long.valueOf(id));
                mobileSuiteOrg.setDeviceState(realPhoneDTO.getDeviceStatus());
                mobileSuiteOrg.setBrand(MobileBrandEnum.convert(realPhoneDTO.getManufacturer()));
                mobileSuiteOrg.setDeviceIp(realPhoneDTO.getSerialNumber());
                mobileSuiteOrgs.add(mobileSuiteOrg);
            }

            mobileSuiteOrgRepository.saveBatch(mobileSuiteOrgs);
        }

    }
}

package cn.callfans.social.api.config.server.impl;


import cn.callfans.social.api.config.api.dto.suite.DeviceSortDTO;
import cn.callfans.social.api.config.api.enums.DeviceStateEnum;
import cn.callfans.social.api.config.api.enums.MobileBrandEnum;
import cn.callfans.social.api.config.api.dto.suite.SuiteUpdDTO;
import cn.callfans.social.api.config.api.entities.MobileSuiteOrg;
import cn.callfans.social.api.config.server.mapper.MobileSuiteOrgMapper;
import cn.callfans.social.api.config.api.service.IMobileSuiteOrgService;
import cn.hutool.core.util.ObjectUtil;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import cn.hutool.core.util.StrUtil;
import com.baomidou.dynamic.datasource.annotation.DS;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * <p>
 * 设备组关联关系表 服务实现类
 * </p>
 *
 * @author author
 * @since 2024-07-11
 */
@Service
@DS(DB.CS)

public class MobileSuiteOrgServiceImpl extends ServiceImpl<MobileSuiteOrgMapper, MobileSuiteOrg> implements IMobileSuiteOrgService {

    @Override
    public void saveBatchMobilesOrgByDto(Long id, List<SuiteUpdDTO.SuiteMobile> mobiles) {

        if (!mobiles.isEmpty()) {
            List<MobileSuiteOrg> mobilesSuiteOrg = new ArrayList<>();
            for (SuiteUpdDTO.SuiteMobile mobile : mobiles) {
                MobileSuiteOrg entity = new MobileSuiteOrg();
//                entity.setId(StrUtil.isNotBlank(mobile.getId())?Long.valueOf(mobile.getId()):null);
                entity.setDeviceId(Long.valueOf(mobile.getDeviceId()));
                entity.setSuiteId(id);
                entity.setDeviceIp(ObjectUtil.defaultIfNull(mobile.getDeviceIp(), ""));
                entity.setBrand(MobileBrandEnum.convert(mobile.getDeviceCategory()));
                entity.setDeviceState(DeviceStateEnum.convert(mobile.getDeviceStatus()));
                entity.setDeviceAliases(mobile.getDeviceAliases());
                entity.setDeviceIdx(mobile.getDeviceIdx());
                mobilesSuiteOrg.add(entity);
            }
            this.saveOrUpdateBatch(mobilesSuiteOrg);
        }
    }

    @Override
    public void saveOrUpdateBatchMobilesOrgByDto(Long id, List<String> mobiles) {

        if (!mobiles.isEmpty()) {
            List<MobileSuiteOrg> mobilesSuiteOrg = new ArrayList<>();
            for (String mobileId : mobiles) {
                MobileSuiteOrg entity = new MobileSuiteOrg();
//                entity.setId(StrUtil.isNotBlank(mobile.getId())?Long.valueOf(mobile.getId()):null);
                entity.setDeviceId(Long.valueOf(mobileId));
                entity.setSuiteId(id);
//                entity.setDeviceIp(mobile.getDeviceIp());
//                entity.setBrand(MobileBrandEnum.convert(mobile.getDeviceCategory()));
//                entity.setDeviceState(DeviceStateEnum.convert(mobile.getDeviceStatus()));
//                entity.setDeviceIdx(mobile.getDeviceIdx());
                mobilesSuiteOrg.add(entity);
            }
            this.saveOrUpdateBatch(mobilesSuiteOrg);
        }
    }

    @Override
    // @Transactional(propagation = Propagation.REQUIRED, isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public void updateDeviceSort(DeviceSortDTO dto) {
        List<String> deviceIds = dto.getDeviceIds();
        if (deviceIds == null || deviceIds.isEmpty()) {
            return;
        }
        List<Long> ids = deviceIds.stream().map(Long::valueOf).toList();

        Long targetSuiteId = null;
        if (ObjectUtil.isNotEmpty(dto.getSuiteId())) {
            targetSuiteId = Long.valueOf(dto.getSuiteId());
        }

        if (StrUtil.isNotBlank(dto.getSourceSuiteId())) {
            Long sourceSuiteId = Long.valueOf(dto.getSourceSuiteId());
            if (targetSuiteId == null) {
                targetSuiteId = sourceSuiteId;
            }

            if (!sourceSuiteId.equals(targetSuiteId)) {
                List<Long> existInTargetIds = this.list(Wrappers.<MobileSuiteOrg>lambdaQuery()
                                .select(MobileSuiteOrg::getDeviceId)
                                .eq(MobileSuiteOrg::getSuiteId, targetSuiteId)
                                .in(MobileSuiteOrg::getDeviceId, ids))
                        .stream().map(MobileSuiteOrg::getDeviceId).toList();

                List<Long> needUpdateIds = ids.stream()
                        .filter(id -> !existInTargetIds.contains(id))
                        .toList();

                int sortIndex = 0;
                for (Long deviceId : needUpdateIds) {
                    baseMapper.update(null, Wrappers.<MobileSuiteOrg>lambdaUpdate()
                            .set(MobileSuiteOrg::getSuiteId, targetSuiteId)
                            .set(MobileSuiteOrg::getSortOrder, sortIndex++)
                            .eq(MobileSuiteOrg::getSuiteId, sourceSuiteId)
                            .eq(MobileSuiteOrg::getDeviceId, deviceId));
                }

                for (Long existId : existInTargetIds) {
                    baseMapper.update(null, Wrappers.<MobileSuiteOrg>lambdaUpdate()
                            .set(MobileSuiteOrg::getSortOrder, sortIndex++)
                            .eq(MobileSuiteOrg::getSuiteId, targetSuiteId)
                            .eq(MobileSuiteOrg::getDeviceId, existId));
                }
                return;
            }
        }

        for (int i = 0; i < deviceIds.size(); i++) {
            baseMapper.update(null, Wrappers.<MobileSuiteOrg>lambdaUpdate()
                    .set(MobileSuiteOrg::getSortOrder, i)
                    .eq(MobileSuiteOrg::getSuiteId, targetSuiteId)
                    .eq(MobileSuiteOrg::getDeviceId, ids.get(i)));
        }
    }
}
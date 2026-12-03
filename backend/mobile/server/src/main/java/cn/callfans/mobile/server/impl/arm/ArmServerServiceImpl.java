package cn.callfans.mobile.server.impl.arm;


import cn.callfans.commons.config.DB;
import cn.callfans.commons.constants.KeyValue;
import cn.callfans.commons.constants.TopicConstants;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.commons.enums.ArmChipEnum;
import cn.callfans.commons.utils.I18nUtils;
import cn.callfans.commons.utils.bean.PropertyUtils;
import cn.callfans.framework.cache.RedisUtil;
import cn.callfans.mobile.api.constants.CloudCacheJobKeyUtil;
import cn.callfans.mobile.api.entities.*;
import cn.callfans.mobile.api.enums.DeviceStateEnum;
import cn.callfans.mobile.api.service.app.IAppInstallRecordService;
import cn.callfans.mobile.api.service.arm.IArmNodesService;
import cn.callfans.mobile.api.service.arm.IArmServerService;
import cn.callfans.mobile.api.service.arm.dto.ArmListDTO;
import cn.callfans.mobile.api.service.arm.dto.PageSelectArmDTO;
import cn.callfans.mobile.api.service.arm.param.PageSelectArmParam;
import cn.callfans.mobile.api.service.arm.param.UpdateArmParam;
import cn.callfans.mobile.api.service.arm.template.ArmExcelModel;
import cn.callfans.mobile.api.service.device.IDeviceAccountService;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.mobile.server.config.mq.consumer.ExcelListener;
import cn.callfans.mobile.server.config.mq.product.ArmMQProducer;
import cn.callfans.mobile.server.config.mq.product.DeviceMQProducer;
import cn.callfans.mobile.server.impl.arm.mapper.ArmServerMapper;
import cn.callfans.mobile.server.impl.device.mapper.DeviceOrgMapper;
import cn.callfans.mobile.server.impl.device.mapper.MobileDeviceMapper;
import cn.callfans.social.api.config.api.entities.MobileSuiteOrg;
import cn.callfans.social.api.config.api.service.IMobileSuiteOrgService;
import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.net.NetUtil;
import cn.hutool.core.util.StrUtil;
import com.alibaba.excel.EasyExcel;
import com.alibaba.fastjson.JSON;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import jakarta.annotation.Resource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * <p>
 *  ARM服务及节点信息更新实现类
 * </p>
 *
 * @author everyBody
 * @since 2023-12-20
 */
@Service
@DS(DB.CS)
public class ArmServerServiceImpl extends ServiceImpl<ArmServerMapper, ArmServer> implements IArmServerService {

    private static final Logger log = LoggerFactory.getLogger(ArmServerServiceImpl.class);

    @Resource
    private IArmNodesService armNodesService;
    @Resource
    private IMobileDeviceService mobileDeviceService;
    @Resource
    private ArmMQProducer armMQProducer;
    @Resource
    private IAppInstallRecordService installRecordService;
    @Resource
    private IDeviceAccountService deviceAccountService;
    @Resource
    private RedisUtil redis;
    @Resource
    private ArmServerMapper armServerMapper;
    @Resource
    private MobileDeviceMapper deviceMapper;
    @Resource
    private DeviceOrgMapper deviceOrgMapper;
    @Resource
    private DeviceMQProducer deviceMQProducer;
    @Resource
    private IMobileSuiteOrgService mobileSuiteOrgService;

    @Override
    // @Transactional(propagation = Propagation.REQUIRED, isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Long addOrEditArmInfo(UpdateArmParam param) {
        ArmServer count = baseMapper.selectOne(Wrappers.lambdaQuery(ArmServer.class)
                .eq(ArmServer::getAddress, param.getAddress()));
        if (null != count && !count.getId().equals(param.getArmId())) {
            throw new BusinessException(I18nUtils.getMessage("error.arm.server.address.exists"));
        }
        Long armId;
        if (Objects.isNull(param.getArmId())) {
            log.info("starting------>开始新增ARM服务器信息，arm:[{}]", JSON.toJSONString(param));
            ArmServer armVo = BeanUtil.copyProperties(param, ArmServer.class);
            armVo.setChipCode(param.getChipCode());
            baseMapper.insert(armVo); armId = armVo.getId();
            armMQProducer.sendArmMessage(TopicConstants.ARM_TOPIC_ADD, armVo.getId(), armVo.getAddress(), armVo.getChipCode(),
                    armVo.getNodeUser(), armVo.getNodePasswd(), armVo.getArmPort());
        } else {
            log.info("starting------>开始更新ARM服务器信息，arm:[{}]", JSON.toJSONString(param));
            ArmServer armCon = baseMapper.selectById(param.getArmId());
            if (Objects.isNull(armCon)) {
                throw new BusinessException(I18nUtils.getMessage("error.arm.server.not.exists"));
            } else {
                BeanUtils.copyProperties(param, armCon);
                this.saveOrUpdate(armCon); armId = armCon.getId();
                // 云机节点与设备来自云平台，服务器信息变更后都要重新同步一次
                if (!armCon.getAddress().equals(param.getAddress())
                        || ArmChipEnum.CLOUD_PHONE == armCon.getChipCode()) {
                    log.info("服务器信息更新完成，开始更新服务器下节点及设备信息");
                    armMQProducer.sendArmMessage(TopicConstants.ARM_TOPIC_UPDATE, armCon.getId(), armCon.getAddress(), armCon.getChipCode(),
                            armCon.getNodeUser(), armCon.getNodePasswd(), armCon.getArmPort());
                }
                log.info("服务器Ip信息未发生变化，不更新节点及设备信息");
            }
        }
        log.info("------>end 更新ARM服务器信息结束");
        return armId;
    }

    @Override
    // @Transactional(propagation = Propagation.REQUIRED, isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Boolean delArmServerById(String armId) {
        log.info("服务开始执行删除操作：[{}]", armId);
        ArmServer byId = this.getById(armId);
        if (Objects.isNull(byId)) throw new BusinessException(I18nUtils.getMessage("error.arm.server.info.not.exists"));
        // 删除服务器信息
        if (this.removeById(armId)) {
            // 获取该服务下所有设备信息及节点信息并对其进行删除
            List<ArmNodes> nodes = armNodesService.list(new LambdaQueryWrapper<ArmNodes>().eq(ArmNodes::getArmId, armId));
            if (null != nodes && !nodes.isEmpty()) {
                // 删除节点信息
                List<Long> mobileParentNodeIds = nodes.stream().map(ArmNodes::getId).collect(Collectors.toList());
                if (!armNodesService.removeByIds(mobileParentNodeIds)) {
                    // 若删除失败则回滚记录
                    log.info("数据库操作失败");
                    throw new RuntimeException(I18nUtils.getMessage("error.database.operation.exception"));
                }
                // 删除节点下设备信息
                List<MobileDevice> mobilesByNodeIds = mobileDeviceService.list(new LambdaQueryWrapper<MobileDevice>().in(MobileDevice::getNodeId, mobileParentNodeIds));
                if (null != mobilesByNodeIds && !mobilesByNodeIds.isEmpty()) {
                    if (!mobileDeviceService.removeBatchByIds(mobilesByNodeIds)) {
                        // 若删除失败则回滚记录
                        throw new RuntimeException(I18nUtils.getMessage("error.database.operation.exception"));
                    }
                    log.info("arm服务器下设备信息已经删除完成");
                    List<Long> deviceIds = mobilesByNodeIds.stream().map(MobileDevice::getId).collect(Collectors.toList());
                    List<InstallRecord> installRecords = installRecordService.list(new LambdaQueryWrapper<InstallRecord>().in(InstallRecord::getDeviceId, deviceIds));
                    if (null != installRecords && !installRecords.isEmpty()) {
                        log.info("设备下安装记录信息已经删除完成");
                        installRecordService.remove(new LambdaQueryWrapper<InstallRecord>().in(InstallRecord::getDeviceId, deviceIds));
                    }

                    List<DeviceAccountOrg> list = deviceAccountService.list(new LambdaQueryWrapper<DeviceAccountOrg>().eq(DeviceAccountOrg::getArmId, armId));
                    if (null != list && !list.isEmpty()) {
                        log.info("设备下账号管理记录信息已经删除完成");
                        deviceAccountService.remove(new LambdaQueryWrapper<DeviceAccountOrg>().eq(DeviceAccountOrg::getArmId, armId));
                    }
                    deviceOrgMapper.delete(Wrappers.<DeviceOrg>lambdaQuery().in(DeviceOrg::getDeviceId, deviceIds));
                    // 修改mq执行逻辑
                    mobileSuiteOrgService.getBaseMapper().delete(Wrappers.lambdaUpdate(MobileSuiteOrg.class)
                            .in(MobileSuiteOrg::getDeviceId, deviceIds));
//                    deviceMQProducer.sendMessage(deviceIds, RocketmqTopicConstant.MOBILE_DELETE);
                }
            }
        }
        log.info("删除操作执行结束");
        return Boolean.TRUE;
    }

    @Override
    public Page<PageSelectArmDTO> selectPage(IPage<PageSelectArmDTO> page, PageSelectArmParam param) {
        Page<ArmServer> armServerPage = armServerMapper.selectPage(param);
        Page<PageSelectArmDTO> pageResult = PropertyUtils.toBean(armServerPage, PageSelectArmDTO.class);
        pageResult.setRecords(new ArrayList<>());
        armServerPage.getRecords().forEach(armServer -> {
            PageSelectArmDTO dto = BeanUtil.copyProperties(armServer, PageSelectArmDTO.class);
            dto.setArmId(armServer.getId().toString());
            dto.setDeviceNum(Math.toIntExact(deviceMapper.selectCount(Wrappers.lambdaQuery(MobileDevice.class).eq(MobileDevice::getArmId, armServer.getId()))));
            pageResult.getRecords().add(dto);
        });
        return pageResult;
    }

    @Override
    public String doImportArmInfoByList(List<ArmServer> armModels) {
        log.info("服务层执行批量插入服务器，req：【{}】", JSON.toJSONString(armModels));
        if (!armModels.isEmpty()) {
            for (ArmServer armModel : armModels) {
                armModel.setArmState(DeviceStateEnum.OFFLINE);
                if (NetUtil.ping(armModel.getAddress())) {
                    armModel.setArmState(DeviceStateEnum.ONLINE);
                }
            }
            this.saveBatch(armModels);
            armModels.forEach(armModel -> armMQProducer.sendArmMessage(TopicConstants.ARM_TOPIC_ADD, armModel.getId(), armModel.getAddress(), armModel.getChipCode(),
                    armModel.getNodeUser(), armModel.getNodePasswd(), armModel.getArmPort()));
            log.info("批量插入成功，条数：{}", armModels.size());
            return "新增服务器成功，成功数量：" + armModels.size();
        }
        log.info("批量插入失败，条数：0");
        return "去除重复数据后，数据为空";
    }


    @Override
    public KeyValue<Integer, Integer> expireArmStateJob() {
        // 1.获取全部服务器
        Object o = redis.get(CloudCacheJobKeyUtil.ARM_PANT_ONLINE_CACHE_PREFIX);
        List<ArmServer> arms;
        if (Objects.nonNull(o)) {
            arms = JSON.parseArray(o.toString(), ArmServer.class);
        } else arms = this.list();
        KeyValue<Integer, Integer> keyValue = new KeyValue<>(0, 0);
        arms.forEach(arm -> {
            String onlineKey = CloudCacheJobKeyUtil.ARM_PANT_ONLINE_CACHE_PREFIX.concat(arm.getId().toString().concat("-".concat(arm.getAddress())));
            if (NetUtil.ping(arm.getAddress())) {
                // 离线服务器重新上线
                if (arm.getArmState().equals(DeviceStateEnum.OFFLINE)) {
                    arm.setArmState(DeviceStateEnum.ONLINE);
                    this.getBaseMapper().updateById(arm);
                }
                if (!redis.hasKey(onlineKey)) redis.set(onlineKey, arm);
                keyValue.setValue(keyValue.getValue() + 1);
                // TODO 服务器上线如何
            } else {
                String offlineKey = CloudCacheJobKeyUtil.ARM_PANT_OFFLINE_CACHE_PREFIX.concat(arm.getId().toString().concat("-".concat(arm.getAddress())));
                // 在线服务器离线或网络ping失败
                if (arm.getArmState().equals(DeviceStateEnum.ONLINE)) {
                    arm.setArmState(DeviceStateEnum.OFFLINE);
                    this.getBaseMapper().updateById(arm);
                    // TODO 服务器下线如何
                }
                redis.move(onlineKey, offlineKey, arm);
                keyValue.setKey(keyValue.getKey() + 1);
            }
        });
        return keyValue;
    }


    @Override
    public List<ArmListDTO> all(String armIp) {
        List<ArmListDTO> dtos = new ArrayList<>();
        List<ArmServer> armServers = this.list(Wrappers.lambdaQuery(ArmServer.class)
                .like(StrUtil.isNotBlank(armIp), ArmServer::getAddress, armIp));
        armServers.forEach(armServer -> {
            dtos.add(ArmListDTO.builder().armIp(armServer.getAddress()).armName(armServer.getArmName())
                    .armId(String.valueOf(armServer.getId())).build());
        });
        return dtos;
    }

    @Override
    public List<ArmExcelModel> readExcelFile(MultipartFile file) throws IOException {
        return EasyExcel.read(file.getInputStream(), ArmExcelModel.class, new ExcelListener<ArmExcelModel>()).sheet().doReadSync();
    }
}

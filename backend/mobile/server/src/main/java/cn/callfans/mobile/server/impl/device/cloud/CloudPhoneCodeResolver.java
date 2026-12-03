package cn.callfans.mobile.server.impl.device.cloud;

import cn.callfans.commons.enums.ArmChipEnum;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.mobile.api.service.device.dto.CloudDeviceInfoDTO;
import cn.callfans.mobile.server.impl.device.mapper.MobileDeviceMapper;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 「设备编号 → 云机编号」换算工具。
 * <p>
 * 云 IaaS 开放平台只认云机编号（{@code phoneCode}），而我们的接口对外一律用
 * 自己平台的设备编号（{@code mobile_device.id}），两边对不上就没法调平台。
 * 脚本执行、文件推送都要过这一步，所以抽成静态工具共用一份实现。
 *
 * @author everyBody
 */
public final class CloudPhoneCodeResolver {

    private CloudPhoneCodeResolver() {
    }

    /**
     * 把设备编号换成云机编号。
     *
     * @param mapper    设备数据访问
     * @param deviceIds 我们平台的设备编号集合
     * @param action    动作描述，用于报错文案（例如「执行脚本」「推送文件」）
     * @return 设备编号 → 云机编号，保持入参顺序
     */
    public static Map<String, String> resolve(MobileDeviceMapper mapper, List<String> deviceIds, String action) {
        if (CollUtil.isEmpty(deviceIds)) {
            throw new BusinessException("设备编号集合不可为空");
        }
        List<String> ids = deviceIds.stream()
                .filter(StrUtil::isNotBlank)
                .map(String::trim)
                .distinct()
                .collect(Collectors.toList());
        if (ids.isEmpty()) {
            throw new BusinessException("设备编号集合不可为空");
        }
        Map<Long, CloudDeviceInfoDTO> deviceMap = new LinkedHashMap<>();
        for (CloudDeviceInfoDTO device : mapper.selectCloudDevices(ids)) {
            deviceMap.put(device.getDeviceId(), device);
        }
        Map<String, String> phoneCodeByDeviceId = new LinkedHashMap<>();
        for (String id : ids) {
            Long deviceId;
            try {
                deviceId = Long.valueOf(id);
            } catch (NumberFormatException e) {
                throw new BusinessException(StrUtil.format("设备编号格式错误: {}", id));
            }
            CloudDeviceInfoDTO device = deviceMap.get(deviceId);
            if (device == null) {
                throw new BusinessException(StrUtil.format("设备不存在: {}", id));
            }
            if (!ArmChipEnum.CLOUD_PHONE.equals(device.getChip())) {
                throw new BusinessException(StrUtil.format("设备[{}]不是云机，不能{}", id, action));
            }
            if (StrUtil.isBlank(device.getDeviceCode())) {
                throw new BusinessException(StrUtil.format("云机[{}]没有云机编号，无法{}", id, action));
            }
            phoneCodeByDeviceId.put(id, device.getDeviceCode());
        }
        return phoneCodeByDeviceId;
    }
}

package cn.callfans.mobile.server.impl.device.mapper;


import cn.callfans.commons.config.DB;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.enums.DeviceStateEnum;
import cn.callfans.mobile.api.service.device.dto.*;
import cn.callfans.mobile.api.service.device.param.AllocationPageParam;

import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import cn.callfans.mobile.api.service.device.param.SelectDeviceByUserIdParam;
import cn.callfans.mobile.api.service.device.param.SelectMobileListPageParam;
import cn.callfans.mobile.api.service.device.param.SelectUnusedDeviceParam;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * <p>
 * Mapper 接口
 * </p>
 *
 * @author everyBody
 * @since 2023-12-23
 */
@Mapper
@DS(DB.CS)
public interface MobileDeviceMapper extends BaseMapper<MobileDevice> {

    Page<PageMobileDeviceDTO> page(@Param("page") IPage<PageMobileDeviceDTO> page, @Param("con") SelectMobileListPageParam req);

    Page<PageUnusedDeviceDTO> pageUnused(@Param("page") IPage<PageMobileDeviceDTO> page, @Param("con") SelectUnusedDeviceParam param);

    Page<PageDeviceByUserIdDTO> pageDeviceByUserId(@Param("page") Page<PageDeviceByUserIdDTO> page, @Param("con") SelectDeviceByUserIdParam param);

    List<MobileRunStatusDTO> selectMobileRunStatusByIds(@Param("ids") List<String> ids);

    List<MobileAppInstallRecordDTO> selectInstallRecordByDeviceIdAndAppId(@Param("ids") List<String> ids, @Param("appId") Long appId, @Param("packageName") String packageName);

    List<SelectMobileExDTO> selectMobileDevicesEx(@Param("nodeMac") String nodeMac, @Param("conIdx") String conIdx, @Param("deployed") Boolean deployed);

    List<DeviceNodeArmInfoDTO> selectMobileDevicesJob(@Param("deviceState") String deviceState, @Param("deviceIds") List<String> deviceIds);

    /**
     * 按设备编号查询云机设备信息（投屏用）。
     * <p>
     * 服务器取自设备自身的 {@code arm_id}（而不是节点的 {@code arm_id}），
     * 避免节点服务器编号没配好时把云机设备漏掉。
     *
     * @param deviceIds 设备编号集合
     * @return 云机设备信息
     */
    List<CloudDeviceInfoDTO> selectCloudDevices(@Param("deviceIds") List<String> deviceIds);

    default List<MobileDevice> selectListByNodeId(Long nodeId) {
        return selectList(new LambdaQueryWrapper<>(MobileDevice.class).eq(MobileDevice::getNodeId, nodeId));
    }

    /**
     * 按设备 IP 查设备（可能命中多台，调用方需自行判重）。
     */
    default List<MobileDevice> selectListByDeviceIp(String deviceIp) {
        return selectList(new LambdaQueryWrapper<>(MobileDevice.class)
                .eq(MobileDevice::getDeviceIp, deviceIp));
    }

    default int updateMobileState(Long deviceId, DeviceStateEnum state) {
        return update(new LambdaUpdateWrapper<MobileDevice>()
                .eq(MobileDevice::getId, deviceId)
                .set(MobileDevice::getDeviceStatus, state));
    }

    default Page<MobileDevice> selectPage(AllocationPageParam param) {
        return selectPage(new Page<>(param.getPageNum(), param.getPageSize()), new LambdaQueryWrapper<>(MobileDevice.class)
                .like(MobileDevice::getDeviceIp, param.getDeviceIp())
                .eq(StrUtil.isNotBlank(param.getNodeId()), MobileDevice::getNodeId, param.getNodeId())
                .orderByDesc(MobileDevice::getDeviceIdx));
    }


    /**
     * 根据设备ip查询设备
     *
     * @param deviceIp 设备ip
     * @return 设备
     */
    MobileDevice getDeviceByIp(@Param("deviceIp") String deviceIp);

    PageMobileDeviceDTO selectMobileById(String deviceId);

    /**
     * 设备是否绑定
     *
     * @param deviceId 设备id
     * @return 是否绑定
     */
    String isBind(String deviceId);

    /**
     * 查询所有设备
     *
     * @return 设备列表
     */
    List<MobileDevice> listDevice();

    /**
     * 查询设备数量
     *
     * @return 设备数量
     */
    long countDeviceNum();

    List<MobileDevice> listByDeviceIds(List<String> deviceIds);
}

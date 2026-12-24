package cn.callfans.mobile.api.service.device;

import cn.callfans.commons.constants.KeyValue;
import cn.callfans.commons.constants.MobilePantJobResult;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.enums.DeviceSlotAcquireResultEnum;
import cn.callfans.mobile.api.enums.NetEnum;
import cn.callfans.mobile.api.service.app.dto.PageInstallRecordDTO;
import cn.callfans.mobile.api.service.app.param.PageInstallRecordParam;
import cn.callfans.mobile.api.service.device.dto.*;
import cn.callfans.mobile.api.service.device.param.*;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.IService;
import com.jcraft.jsch.JSchException;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * <p>
 *  服务类
 * </p>
 *
 * @author everyBody
 * @since 2023-12-23
 */
public interface IMobileDeviceService extends IService<MobileDevice> {

    /**
     * 更新节点下设备信息
     * @param param
     * @return
     */
    Integer updateDevicesFromNodes(UpdateDeviceParam param) throws IOException;

    /**
     * 手机设备分页查询
     * @param page
     * @param req
     * @return
     */
    Page<PageMobileDeviceDTO> selectMobilePage(IPage<PageMobileDeviceDTO> page, SelectMobileListPageParam req);

    /**
     * 查询待分配设备资源
     * @param param
     * @return
     */
    Page<MobileDevice> allocation(AllocationPageParam param);
    /**
     * 获取设备列表信息不分页
     * @param deviceId
     * @return
     */
    List<MobileDevice> listByNodeId(Long deviceId);

    /**
     * 获取未使用设备信息
     * @param param
     * @return
     */
    Page<PageUnusedDeviceDTO> selectUnusedMobile(SelectUnusedDeviceParam param);

    /**
     * 社交媒体根据用户ID查询设备信息
     * @param param
     * @return
     */
    Page<PageDeviceByUserIdDTO> selectMobileByUserId(SelectDeviceByUserIdParam param);

    /**
     * 根据设备编号解绑
     * @param deviceId
     * @param accountId
     * @return
     */
    Boolean unbindByDeviceId(String deviceId, String accountId);

    /**
     * 根据账号绑定设备
     * @return
     */
    BindingMobileDTO bindingByDeviceId(BindingDeviceParam param);

    /**
     * 设备状态变更
     * @param deviceParam 修改操作的设备集合及操作指令
     * @return
     */
    MobilePantJobResult<List<String>, List<String>, String> updateMobileDeviceByIds(UpdateMobileDeviceParam deviceParam);


    /**
     * 设备集合安装软件
     * @param param
     * @return
     */
    KeyValue<Integer, Integer> installApkToDevices(InstallApkToDevicesParam param);

    /**
     * 设备集合卸载软件
     * @param param
     * @return
     */
    KeyValue<Integer, Integer> unloadApkToDevices(UnloadApkToDevicesParam param);


    /**
     * 重置设备信息。
     * <p>
     * 按设备所属板卡的芯片类型分派：C_ARM_392000 / AIBOX_L02 / ARM_3588 走各自的本地重置链路；
     * 云机（CLOUD_PHONE）走云 IaaS 开放平台 {@code POST /open-api/phone/reset}。
     * 云平台是异步任务，这里返回的是「是否全部被平台受理」，真正执行完成以平台任务状态为准。
     *
     * @param deviceIds 设备ID集合
     * @return 是否重置成功（云机为是否全部被平台受理）
     */
    Boolean resetMobileDeviceByIds(List<String> deviceIds);

    /**
     * 获取设备信息列表拓展
     * @param nodeMac
     * @param conIdx
     * @param deployed
     * @return
     */
//    AjaxResult selectDevicesEx(String nodeMac, String conIdx, Boolean deployed);

    /**
     * 开启设备wifi代理
     * @param deviceId 设备编号
     * @param operationFlag true 开启代理，false 关闭代理
     * @return 操作结果
     */
    MobileDevice setProxyByDeviceId(String deviceId, boolean operationFlag);

    /**
     * 个人社交媒体操作
     * @param param
     * @return
     */
    Boolean mobileFunction(FunctionMobileParam param) throws IOException;
    /**
     * 定时检查失效投屏任务
     * @return key 失败重启设备数量，value 正常数量
     */
    MobilePantJobResult<Integer, Integer, Integer> expireDeviceScreenJob();

    /**
     * 重启失效端口映射任务
     * @return
     */
    MobilePantJobResult<Integer, Integer, Integer> restartMobilePortJob();


    /**
     * 根据设备ID刷新设备投屏服务
     * @param deviceIds 设备ID集合
     * @param isRestart 是否强制重启
     * @return key=设备ID(字符串), value=刷新后用于投屏的设备IP(仅 AIBOX_L02 同步校正后或非AIBOX 设备会返回当前 deviceIp)
     */
    Map<String, String> refreshScreen(List<String> deviceIds, Boolean isRestart);

    /**
     * 重启 AIBOX 设备容器内的 adbd（5555 端口）。
     * <p>
     * 实现方式与 callfans_tools 启动容器 adbd 一致：SSH 登录盒子 → {@code sudo lxc-attach -n {conIdx}}
     * → {@code stop adbd; start adbd}，随后平台侧探测 {@code deviceIp:5555} 是否恢复。
     * <p>单台失败不影响其他设备，结果按设备逐条返回。
     *
     * @param deviceIds 设备ID集合（mobile_device.id）
     * @param deviceIps 设备IP集合（mobile_device.device_ip），与 deviceIds 取并集，二者至少传一个
     * @return 每台设备的执行结果
     */
    List<AiboxAdbdRestartResultVO> restartAiboxAdbd(List<String> deviceIds, List<String> deviceIps);

    void modifyDeviceInfo(MobileDevice mobileDevice);

    /**
     * 根据设备IDX获取设备信息
     * @param dto
     * @return
     */
    MobileDevice getDeviceByDeviceIdx(BindingMobileDTO dto);

    /**
     * 新增真机设备
     * @param deviceParams 新增参数
     */
    List<String> add(List<AddMobileDeviceParam> deviceParams);

    /**
     * 根据设备ip查询设备
     * @param deviceIp 设备ip
     * @return 设备信息
     */
    MobileDevice getDeviceByIp(String deviceIp);

    /**
     * 一键新机
     * @param onClickNewDeviceDTO
     * @return
     */
    String aiBoxOneClickNewDevice(OnClickNewDeviceDTO onClickNewDeviceDTO) throws IOException;

    /**
     * 批量一键新机
     * @param onClickNewDeviceDTO
     * @return 批量执行结果汇总
     */
    BatchResultSummaryDTO batchAiBoxOneClickNewDevice(BatchOnClickNewDeviceDTO onClickNewDeviceDTO) throws IOException;

    /**
     * 一键生成设备信息
     * @param net
     * @return
     */
    GenFingerDTO genFinger(NetEnum net, String operatorId) throws IOException;

    String pullUiTree(String ip, String port) throws IOException;

    String pullScreencap(String ip, String port) throws IOException;

    String wmByContainerId(String deviceIp, String deviceCode) throws JSchException, IOException;

    /**
     * 根据设备id查询设备信息
     */
    PageMobileDeviceDTO selectMobileById(String deviceId);

    /**
     * 设备绑定状态
     *
     * @param deviceId 设备id
     * @return 是否绑定
     */
    String isBind(String deviceId);

    /**
     * 获取设备列表
     *
     * @return 设备列表
     */
    List<MobileDevice> listDevice();

    /**
     * 获取设备数量
     *
     * @return 设备数量
     */
    long countDeviceNum();
    
    /**
     * 设备新增备注
     *
     * @param deviceId 设备id
     * @param remark   备注
     * @return 结果
     */
    void addRemark(String deviceId, String remark);

    /**
     * 设备锁定
     *
     * @param deviceIds 设备id
     * @param isLock    是否锁定
     */
    void lock(List<String> deviceIds, Boolean isLock);

    /**
     * 更新设备绑定状态
     * @param deviceId 设备id
     */
    void updateBind(String deviceId, String isBind);

    /**
     * 获取设备绑定用户信息
     * @param deviceIds 设备id
     * @return 设备绑定用户信息
     */
    Page<UserInfoVO> selectUser(List<String> deviceIds);

    /**
     * 获取设备绑定用户信息
     * @param userIds 用户id
     * @return 设备绑定用户信息
     */
    Page<PageUserMobileDeviceDTO> selectDevice(List<String> userIds);

    /**
     * 根据设备id查询设备信息
     * @param deviceIds 设备id集合
     * @return 设备信息
     */
    List<MobileDevice> listByDeviceIds(List<String> deviceIds);

    /**
     * 更新设备路由地址
     * <p>
     * 批量操作：单台失败不中断后续设备，失败明细收集到返回值中。
     *
     * @param dto
     * @return 批量执行结果（成功/失败计数 + 失败明细）
     */
    LeaseRouteResultVO updateLeaseRoute(LeaseRouteDTO dto);

    /**
     * 实时查询单台设备已安装第三方应用（ADB），内存过滤，全部返回。
     * <p>
     * 不走 mobile_install_record 表；req.deviceIds 仅取第一个。
     * 应用名称/图标/版本等信息用包名回查常用应用表、直传安装包表补全。
     * 返回值仍用 Page 包装以兼容前端契约，但不做分页切片，records 为全量数据。
     *
     * @param page 包装容器（内部不再使用其分页参数）
     * @param req  查询条件（deviceIds 单设备、appName、packageName）
     * @return 全量结果（Page 包装，total/size = 实际条数，pages = 0 或 1）
     */
    Page<PageInstallRecordDTO> pageRealtimeInstalledApps(Page<PageInstallRecordDTO> page, PageInstallRecordParam req);

    /**
     * 确保设备开机（处理AI Box容量限制）
     * @param deviceId 设备ID
     * @return true=可继续执行任务, false=需排队等待
     */
    boolean ensureDevicePoweredOn(String deviceId);

    /**
     * 抢占设备槽位（用于定时任务调度前的容量判断）
     * <p>算法：
     * <ol>
     *     <li>查 AI Box 设备列表，找到自身已 RUNNING → 直接 {@link DeviceSlotAcquireResultEnum#READY}</li>
     *     <li>否则数同 nodeIp 上 RUNNING 数，小于 {@code MAX_RUNNING_PER_BOX(=5)} → 主动开机后返回 READY</li>
     *     <li>否则在 RUNNING 设备中找非忙设备（即 Redis 中既无 {@code task/{ip}} 也无 {@code boxPending/{ip}}），
     *         先关闭该空闲设备，再开机自身，返回 READY</li>
     *     <li>若无法找到空闲设备或换机失败，返回 {@link DeviceSlotAcquireResultEnum#NEED_QUEUE}</li>
     * </ol>
     * <p>设备不存在 / 参数缺失 / 盒子调用异常 → {@link DeviceSlotAcquireResultEnum#FAILURE}
     * @param deviceId 设备ID
     * @return 抢占结果枚举
     */
    DeviceSlotAcquireResultEnum acquireDeviceSlot(String deviceId);

    /**
     * 提交 AIBOX 批量开机（异步受理，见 T-019）。
     * <p>
     * 接口只负责建批次并返回批次号，真实开机由后台并发下发；
     * 盒子的 {@code start success} 不代表设备可用（实测 ip 要几分钟才回填），
     * 因此批次进度里区分 started / waitingIp / online，由 {@link #getPowerBatch(String)} 轮询。
     *
     * @param deviceIds 待开机设备 ID（AIBOX_L02 OFFLINE）
     * @return 批次号；入参为空时返回空串
     */
    String submitPowerOnBatch(List<String> deviceIds);

    /**
     * 读取批量开机进度（只读 Redis，绝不触发 start/stop）。
     *
     * @param batchId 批次号
     * @return 进度快照；批次不存在/已过期时返回 status=unknown 的空视图
     */
    cn.callfans.mobile.api.service.device.dto.AiboxBatchView getPowerBatch(String batchId);

    /**
     * 查询盒子实况中 RUNNING/Up 的设备 IP 集合（只发一次 INFO 请求，不重试）。
     * <p>供准入侧在"占槽计数已达容量"时复核：计数是缓存，可能因开机换 IP 未平移、
     * 任务终态未释放而虚高；实况里 RUNNING 数小于容量说明存在虚占，清理后即可放行。
     *
     * @param nodeIp 盒子节点 IP
     * @return 运行中设备 IP 集合；盒子不可达/回包异常返回 null（调用方应保守排队）
     */
    Set<String> listRunningDeviceIpsOnBox(String nodeIp);

    /**
     * 关机设备（释放AI Box槽位）
     * @param deviceId 设备ID
     */
    void powerOffDevice(String deviceId);

    /**
     * 按类别汇总分页查询设备
     * @param page 分页参数
     * @param param 查询条件
     * @return 类别汇总分页数据
     */
    Page<DeviceCategorySummaryDTO> selectDeviceCategoryPage(Page<DeviceCategorySummaryDTO> page, SelectDeviceCategoryPageParam param);
}

package cn.callfans.mobile.server.impl.device;


import cn.callfans.commons.config.DB;
import cn.callfans.commons.constants.KeyValue;
import cn.callfans.commons.constants.MobilePantJobResult;
import cn.callfans.commons.core.domain.model.LoginUser;
import cn.callfans.commons.enums.AdbDeviceEnum;
import cn.callfans.commons.enums.ArmChipEnum;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.commons.utils.DateUtils;
import cn.callfans.commons.utils.I18nUtils;
import cn.callfans.commons.utils.ImageDataUriUtils;
import cn.callfans.framework.cache.RedisUtil;
import cn.callfans.mobile.api.constants.LeaseDHCPConstants;
import cn.callfans.mobile.api.entities.*;
import cn.callfans.mobile.api.enums.*;
import cn.callfans.mobile.api.service.app.IApkUploadRecordService;
import cn.callfans.mobile.api.service.app.IAppInstallRecordService;
import cn.callfans.mobile.api.service.app.IOftenAppService;
import cn.callfans.mobile.api.service.app.dto.PageInstallRecordDTO;
import cn.callfans.mobile.api.service.app.param.PageInstallRecordParam;
import cn.callfans.mobile.api.service.device.IAndroidConfigImeiService;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.mobile.api.service.device.dto.*;
import cn.callfans.mobile.api.service.device.enums.MobileFunctionEnum;
import cn.callfans.mobile.api.service.device.param.*;
import cn.callfans.mobile.api.service.notice.INoticeCenterService;
import cn.callfans.mobile.api.service.notice.param.NoticeReportParam;
import org.springframework.beans.factory.ObjectProvider;
import cn.callfans.mobile.api.service.image.ImagesService;
import cn.callfans.mobile.api.service.notify.ISystemNotifyService;
import cn.callfans.mobile.api.service.operator.IMobileOperatorService;
import cn.callfans.mobile.server.config.api.ArmBean;
import cn.callfans.mobile.server.config.api.ArmBean_3399;
import cn.callfans.mobile.server.config.api.ArmFactory;
import cn.callfans.mobile.server.impl.arm.mapper.ArmNodesMapper;
import cn.callfans.mobile.server.impl.arm.mapper.ArmServerMapper;
import cn.callfans.mobile.server.impl.device.aibox.AiboxNewDeviceService;
import cn.callfans.mobile.server.impl.device.aibox.AiboxProxyBlackholeGuard;
import cn.callfans.mobile.server.impl.device.cloud.*;
import cn.callfans.mobile.server.impl.device.cloud.vo.CloudInstallOutcome;
import cn.callfans.mobile.server.impl.device.cloud.vo.CloudLocationOutcome;
import cn.callfans.mobile.server.impl.device.cloud.vo.CloudScriptResultVO;
import cn.callfans.mobile.server.impl.device.cloud.vo.CloudUninstallOutcome;
import cn.callfans.mobile.server.impl.device.dao.MobileDeviceLockDAO;
import cn.callfans.mobile.server.impl.device.mapper.DeviceAccountOrgMapper;
import cn.callfans.mobile.server.impl.device.mapper.DeviceOrgMapper;
import cn.callfans.mobile.server.impl.device.mapper.MobileDeviceMapper;
import cn.callfans.mobile.server.impl.forest.BoxSnapshotProvider;
import cn.callfans.mobile.server.impl.forest.C_ARM_3920_Client;
import cn.callfans.mobile.server.impl.forest.GpsClient;
import cn.callfans.mobile.server.impl.forest.Lease_Client;
import cn.callfans.mobile.server.impl.forest.client.*;
import cn.callfans.mobile.server.impl.forest.client.AIBoxOpType;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneAcceptedTask;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneRejectedTask;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneTaskData;
import cn.callfans.mobile.server.impl.forest.client.param.DeviceRestartParam;
import cn.callfans.mobile.server.impl.forest.client.param.NodeJobParam;
import cn.callfans.mobile.server.impl.forest.client.req.*;
import cn.callfans.mobile.server.impl.forest.client.vo.DeviceVo;
import cn.callfans.mobile.server.impl.forest.cmdexec.ExecResult;
import cn.callfans.mobile.server.impl.forest.cmdexec.remote.ExecRemote;
import cn.callfans.mobile.server.impl.forest.rlt.*;
import cn.callfans.mobile.server.impl.notify.NotifyFacade;
import cn.callfans.social.api.config.api.vo.device.ApkInfoResp;
import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.lang.Validator;
import cn.hutool.core.net.NetUtil;
import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONUtil;
import com.alibaba.fastjson.JSON;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.google.common.collect.Lists;
import com.gy.android.cmd.*;
import com.gy.android.cmd.dg.*;
import com.gy.android.cmd.gen.AiBoxDGGenCmd;
import com.gy.android.cmd.gen.AiBoxSwitchAdbUserCmd;
import com.gy.android.cmdexec.local.ExecLocal;
import com.gy.oss.OssUtil;
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.SftpException;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RLock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.NoSuchMessageException;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static cn.callfans.commons.utils.SecurityUtils.getLoginUser;
import static cn.callfans.mobile.api.constants.CloudCacheJobKeyUtil.*;
import static cn.callfans.mobile.api.constants.LeaseDHCPConstants.RESERVATION_UPDATE;
import static cn.callfans.mobile.api.constants.LeaseDHCPConstants.SERVICE_NAME;
import static cn.callfans.mobile.api.service.device.util.DeviceMaxNumLockUtil.LOCK_EXPIRE;
import static cn.callfans.mobile.api.service.device.util.DeviceMaxNumLockUtil.NUM_PREFIX;
import static cn.callfans.mobile.server.impl.forest.client.DeviceClient.getAiboxDeviceVersionConfigInfo;

/**
 * 手机设备服务实现类
 *
 * @author everyBody
 * @since 2023-12-23
 */
@Slf4j
@Service
@DS(DB.CS)
//@Transactional(rollbackFor = Exception.class)
public class MobileDeviceServiceImpl extends ServiceImpl<MobileDeviceMapper, MobileDevice> implements IMobileDeviceService {

    @Resource
    private DeviceOrgMapper deviceOrgMapper;

    @Resource
    private ObjectProvider<INoticeCenterService> noticeCenterServiceProvider;
    @Resource
    private DeviceAccountOrgMapper deviceAccountOrgMapper;
    @Resource
    private MobileDeviceMapper mobileDeviceMapper;
    @Resource
    @Lazy
    private IAppInstallRecordService recordService;
    @Resource
    @Lazy
    private IOftenAppService oftenAppService;
    @Resource
    @Lazy
    private IApkUploadRecordService apkUploadRecordService;
    @Resource
    @Lazy
    private ImagesService imagesService;

    @Resource(name = "mobile-thread")
    private ThreadPoolTaskExecutor threadPool;

    @Resource(name = "device-thread")
    private ThreadPoolTaskExecutor deviceThreadPool;
    @Resource
    @Lazy
    private ISystemNotifyService systemNotifyService;
    @Resource
    private NotifyFacade notifyFacade;

    /** 安装后自动授予运行时权限（一次性后置动作，失败不影响安装结果）。 */
    @Resource
    private AppPermissionGrantService appPermissionGrantService;

    /** AIBOX 代理黑洞守卫：重置后 / 一键新机后补发黑洞代理，避免流量裸奔。 */
    @Resource
    private AiboxProxyBlackholeGuard aiboxProxyBlackholeGuard;

    @Resource
    private RedisTemplate<String, Object> redisTemplate;

    /**
     * AIBOX 开机/换机轨迹记录器：按设备与盒子写 Redis 时间线，仅用于观测。
     */
    @Resource
    private AiboxTraceRecorder aiboxTraceRecorder;

    /**
     * 板卡注册服务：开机/换容器校准出新的 deviceIp 后，按快照 diff 推一次 RPA 注册。
     * <p>
     * 注册服务内部依赖 {@link IMobileDeviceService}（即本 Bean），用 {@link Lazy} 断开构造期循环依赖。
     */
    @Resource
    @Lazy
    private RpaBoardRegistrationService rpaBoardRegistrationService;

//    private DelayQueue<String> delayQueue = new DelayQueue<>(1024);

    @Value("${mobile.docker.network:android_macvlan}")
    private String network;
    @Value("${mobile.lease.enable:false}")
    private Boolean leaseEnable;

    @Value("${cloud-future.host:1111}")
    private String host;

    @Value("${cloud-future.port:1111}")
    private String port;

    @Value("${cloud-future.port-value:111}")
    private String portValue;

    @Resource
    @Lazy
    private IAndroidConfigImeiService androidConfigImeiService;
    @Resource
    private RedisUtil redisUtil;
    @Resource
    private MobileDeviceLockDAO deviceLockDao;
    @Resource
    private GpsClient gpsClient;
    @Resource
    private ArmNodesMapper nodeMapper;
    @Resource
    private Arm392000Client arm392000Client;
    @Resource
    private AiBoxL02Client aiBoxL02Client;
    @Resource
    private BoxSnapshotProvider boxSnapshotProvider;
    @Resource
    private PowerStateTracker powerStateTracker;
    @Resource
    private AiboxPowerBatchTracker aiboxPowerBatchTracker;
    @Resource
    private Lease_Client leaseClient;
    @Resource
    private ArmServerMapper armServerMapper;
    @Resource
    private C_ARM_3920_Client c_arm_3920_Client;
    @Value("${mobile.c_arm_392000.phone:18818583435}")
    private String mobile;
    @Value("${mobile.c_arm_392000.mm:123456}")
    private String password;
    @Resource
    private ArmNodesMapper armNodesMapper;
    @Resource
    private CloudPhoneOperationService cloudPhoneOperationService;
    @Resource
    private CloudPhoneEnvironmentService cloudPhoneEnvironmentService;
    @Resource
    private CloudPhoneQuickNewService cloudPhoneQuickNewService;

    /**
     * AIBOX 一键新机执行组件：盒子实况预检 + 带超时的 adb 改机链路
     */
    @Resource
    private AiboxNewDeviceService aiboxNewDeviceService;

    /**
     * 批量一键新机同步等待上限（毫秒）：超过后未完成的设备按「处理中」返回，后台继续执行
     */
    @Value("${mobile.aibox.new-device.batch-total-timeout-ms:120000}")
    private long batchTotalTimeoutMs;
    @Resource
    private CloudPhoneAppInstallService cloudPhoneAppInstallService;

    /**
     * 云机应用卸载，走云 IaaS 开放平台的卸载接口
     */
    @Resource
    private CloudPhoneAppUninstallService cloudPhoneAppUninstallService;

    /**
     * 安装包存放的桶，与 MCC/社交侧上传、删除三处同源。
     * <p>
     * 桶名要符合 S3 规范（小写字母、数字、{@code .}、{@code -}），不能带斜杠；
     * 老的 {@code mobile.app.direct-file-path} 配的是路径（形如 {@code /direct-app/}），
     * 当桶名用会被 MinIO 客户端拒掉，这里保留兜底但默认取合法的桶名。
     */
    @Value("${mobile.app.apk-bucket:${mobile.app.direct-file-path:apk-bucket}}")
    private String apkBucket;

    @Resource
    private OssUtil ossUtil;

    /**
     * 云机 ADB 隧道的建立记录，实时查询云机应用列表时从这里取隧道端口。
     * <p>
     * 这个服务只依赖自己的 mapper，注入它不会和本类形成循环依赖；
     * {@code CloudDeviceRpaAddressResolver} 还依赖 armServerService，注入它会成环。
     */
    @Resource
    private CloudAdbTunnelLogService cloudAdbTunnelLogService;

    /**
     * 云机 ADB 隧道的建立与保活，保活任务没轮到这台云机时按需建隧道用
     */
    @Resource
    private CloudAdbTunnelManager cloudAdbTunnelManager;

    /**
     * 云机所在板卡的编码，建隧道时要带上，平台按板卡给 ADB 并发额度
     */
    @Resource
    private CloudPhoneBoardCodeResolver cloudPhoneBoardCodeResolver;

    /**
     * 云机脚本执行服务。
     * <p>
     * 「只建通道」模式下应用不对云机跑 adb 指令，查云机已安装应用改走云平台的脚本接口
     * （{@code pm list packages -e -3}），不占用云机唯一的 ADB 传输。
     */
    @Resource
    private CloudPhoneScriptService cloudPhoneScriptService;

    /**
     * RPA / 外部 adb 访问云机隧道时用的执行机 IP（隧道就建在这台机器上）。
     * <p>
     * 留空表示直接用隧道对外公布的地址（推荐）：公布给别人的地址就是下发给 RPA 的地址，
     * 两处不会配串。默认值不写死具体 IP —— 各环境执行机不同，写死会在别的环境连到不存在的机器。
     */
    @Value("${callfans.cloud.adb.task-execute-ip:}")
    private String cloudAdbTaskExecuteIp;

    private static final String LOCK = "_lock";
    private static final String DEVICE_PREFIX = "device:";

    /**
     * 查云机已安装第三方应用的脚本（与 adb 侧 {@code pm list packages -e -3} 一致）
     */
    private static final String CLOUD_LIST_APPS_SCRIPT = "pm list packages -e -3";

    /**
     * {@code pm list packages} 输出的包名前缀
     */
    private static final String CLOUD_PACKAGE_PREFIX = "package:";

    /**
     * 安装包临时下载地址的有效期（秒）。
     * <p>
     * 库里存的是对象存储里的对象名，安装时现签一个短期可用的地址，
     * 签完即用，不需要长期有效。
     */
    private static final int APK_URL_EXPIRE_SECONDS = 3600;
    /**
     * APK 应用信息 Redis 缓存前缀，与 admin/social/MobileController.CACHE_PREFIX 共享命名空间。
     * 缓存 value 为 ApkInfoResp（apkName/packageName/logo/activityName），
     * 由 social 侧 appList 接口在解析 APK 后写入；mobile 侧只读不写。
     */
    private static final String APK_INFO_CACHE_PREFIX = "apk_info:";
    /**
     * 设备操作互斥锁 key 前缀。基于 deviceId（而不是 deviceIp）做并发控制，
     * 避免未开机设备 deviceIp 为空时锁被跳过、以及 resolveAiboxOperation 改写内存 deviceIp
     * 导致锁 key 与释放 key 不匹配的问题。
     */
    private static final String DEVICE_OPERATION_LOCK_PREFIX = "deviceOp:";
    /**
     * 锁 TTL，覆盖典型开机/重启的最长耗时。
     */
    private static final long DEVICE_OPERATION_LOCK_TTL_SECONDS = 60L;
    private static final String DEVICE_UPDATE_LOCK_PREFIX = "device:update:";

    /**
     * AIBOX 容器 adbd 重启锁前缀与 TTL：同一设备同一时刻只允许一次重启，
     * TTL 覆盖 SSH 登录 + lxc-attach + 端口探测的最长耗时。
     */
    private static final String AIBOX_ADBD_RESTART_LOCK_PREFIX = "aibox:adbd:restart:";
    private static final long AIBOX_ADBD_RESTART_LOCK_SECONDS = 60L;

    /**
     * AIBOX 盒子 SSH 默认凭据（与 ArmBean_AiBox 读取 MAC 时一致）
     */
    private static final String AIBOX_ADBD_DEFAULT_USER = "linaro";
    private static final String AIBOX_ADBD_DEFAULT_PASSWORD = "linaro";

    /**
     * adbd 在容器内监听的 TCP 端口与重启后的探测参数
     */
    private static final int AIBOX_ADB_PORT = 5555;
    private static final int AIBOX_ADBD_PROBE_TIMEOUT_MS = 2000;
    private static final int AIBOX_ADBD_PROBE_ATTEMPTS = 5;

    /**
     * 手机品牌型号列表缓存（从 classpath:cloud_future_mobile_categories.json 加载，仅初始化一次）
     */
    private volatile GetMobileDeviceBrandResp mobileBrandRespCache;

    @Resource
    private IMobileOperatorService operatorService;

    @Override
    // @Transactional(propagation = Propagation.REQUIRED, isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Integer updateDevicesFromNodes(UpdateDeviceParam param) throws IOException {
        // 开始获取节点下设备信息
        List<DeviceVo> deviceVos = new ArrayList<>();
        String returnMsg = null;
        ArmServer armServer = armServerMapper.selectById(param.getArmId());
        ExecRemote execRemote = null;
        try {
            switch (param.getChip()) {
                case ARM_3588 -> {
                    execRemote = new ExecRemote(param.getNodeIp(), param.getNodeUser(), param.getNodePassword(), false);
                    deviceVos.addAll(new DeviceClient().devices_3588(execRemote, param.getNodeIp()));
                }
                case ARM_3399 -> {
                    execRemote = new ExecRemote(param.getNodeIp(), param.getNodeUser(), param.getNodePassword(), false);
                    deviceVos.addAll(new DeviceClient().devices_3399(execRemote, param.getNodeIp()));
                }
                case REAL_MOBILE -> {
                    deviceVos.addAll(DeviceClient.deviceMobileReal(Lists.newArrayList(param.getNodeIp())));
                }
                case C_ARM_392000 -> {
                    deviceVos.addAll(arm392000Client.devices_Arm392000(armServer.getAddress(), param.getBoardSn()));
                }
                case AIBOX_L02 -> {
                    deviceVos.addAll(aiBoxL02Client.devices_AiBox(param.getNodeIp(), AIBOXOperation.builder()
                            .opType(AIBoxOpType.INFO).status("all")
                            .build()));
                }
                default -> log.error("暂不支持的芯片类型");
            }
        } catch (Exception e) {
            log.info("获取节点：【{}】Ip：【{}】下设备信息失败,msg:[{}]", param.getNodeCode(), param.getNodeIp(), e.getMessage());
            returnMsg = e.getMessage();
        } finally {
            // 手动关闭通道
            if (execRemote != null) {
                execRemote.allCloseChannel();
            }
        }
        List<MobileDevice> devicesDbList = new ArrayList<>();
        Map<String, MobileDevice> existingDeviceMap = new HashMap<>();
        List<MobileDevice> existingDevices = mobileDeviceMapper.selectListByNodeId(param.getNodeId());
        for (MobileDevice device : existingDevices) {
            String key = param.getNodeId().toString().concat(":").concat(String.valueOf(device.getConIdx()));
            existingDeviceMap.put(key, device);
        }
        log.info("更新设备数量：【{}】，已存在设备数量：【{}】", deviceVos.size(), existingDeviceMap.size());
        for (DeviceVo deviceVo : deviceVos) {
            String deviceIp = deviceVo.getDeviceIp();
            if (isSlotSyncSkipped(param.getChip(), deviceIp)) {
                log.warn("节点 {} 的设备槽位 {} 返回了无效 IP，跳过同步", param.getNodeId(), deviceVo.getConIdx());
                continue;
            }
            if (param.getChip() == ArmChipEnum.AIBOX_L02 && !isDeviceIpAddress(deviceIp)) {
                // 盒子停机/空槽位不返回 IP：槽位本身仍要入库占位（投屏矩阵按槽位展示与操作），只是不写 device_ip
                log.warn("节点 {} 的设备槽位 {} 未返回有效 IP，入库占位但不写入 device_ip：[{}]",
                        param.getNodeId(), deviceVo.getConIdx(), deviceIp);
            }
            String deviceLockKey = DEVICE_UPDATE_LOCK_PREFIX.concat(param.getNodeId().toString()).concat(":").concat(String.valueOf(deviceVo.getConIdx()));
            Optional<RLock> lockOptional = deviceLockDao.tryLockWithKey(deviceLockKey, 0, 120, TimeUnit.SECONDS);
            if (lockOptional.isEmpty()) {
                log.info("设备【{}】正在更新中，跳过本次处理", deviceVo.getConIdx());
                continue;
            }
            RLock lock = lockOptional.get();
            try {
                String matchKey = param.getNodeId().toString().concat(":").concat(String.valueOf(deviceVo.getConIdx()));
                MobileDevice existingDevice = existingDeviceMap.get(matchKey);
                MobileDevice mobileDevice;
                if (Objects.nonNull(existingDevice)) {
                    mobileDevice = this.updateMobileDevice(existingDevice, param, deviceVo);
                } else {
                    mobileDevice = this.getMobileDevice(param, deviceVo);
                }
                devicesDbList.add(mobileDevice);
            } finally {
                if (lock.isHeldByCurrentThread()) {
                    lock.unlock();
                }
            }
        }
        if (devicesDbList.isEmpty()) {
            if (StrUtil.isBlank(returnMsg)) {
                returnMsg = I18nUtils.getMessage("error.device.update.info.empty");
            }
            throw new BusinessException(returnMsg);
        }
        log.info("开始执行设备信息更新入库：【{}】", JSON.toJSONString(devicesDbList));
        this.saveOrUpdateBatch(devicesDbList);
        log.info("执行设备信息更新入库结束");
        return devicesDbList.size();
    }

    /**
     * 根据容器序号转换链接及投屏端口
     *
     * @param num
     * @param chipEnum
     * @return
     */
    private String convertDevicePorts(int num, ArmChipEnum chipEnum) {
        String port;
        switch (chipEnum) {
            case ARM_3399, ARM_3588, C_ARM_392000 -> port = "1556".concat(String.valueOf(num));
            case AIBOX_L02 -> port = "256".concat(String.valueOf(num));
            default -> port = "5555";
        }
        return port;

    }

    private MobileDevice getMobileDevice(UpdateDeviceParam param, DeviceVo deviceVo) throws IOException {
        log.info("开始转换cmd设备信息到本地：[{}]", JSON.toJSONString(deviceVo));
        MobileDevice device = new MobileDevice();
        Map<String, String> deviceConfigInfo = DeviceClient.getDeviceConfigInfo(device.getDeviceIp(), param.getChip());
        switch (param.getChip()) {
            case ARM_3588, ARM_3399 -> {
                device.setDeviceHost("UN-KNOW"); // USB
                device.setIccid("UN-KNOW");
                device.setAgentVersion("UN-KNOW");
                device.setDeviceMode(deviceConfigInfo.get(AdbDeviceEnum.COMMAND_DEVICE_MODEL.getAdbKey()));
                device.setManufacturer(deviceConfigInfo.get(AdbDeviceEnum.COMMAND_DEVICE_MANUFACTURER.getAdbKey()));
                device.setSystemVersion(deviceConfigInfo.get(AdbDeviceEnum.COMMAND_DEVICE_VERSION.getAdbKey()));
                device.setBaseBand(deviceConfigInfo.get(AdbDeviceEnum.COMMAND_DEVICE_BASEBAND.getAdbKey()));
                device.setBrand(deviceConfigInfo.get(AdbDeviceEnum.COMMAND_DEVICE_BRAND.getAdbKey()));
                device.setPhoneNumber(deviceConfigInfo.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_PHONENUM.getAdbKey()));
                device.setModel(deviceConfigInfo.get(AdbDeviceEnum.COMMAND_DEVICE_MODEL.getAdbKey()));
                device.setImei(deviceConfigInfo.get(AdbDeviceEnum.COMMAND_DEVICE_IMEI.getAdbKey()));
                device.setSn(deviceConfigInfo.get(AdbDeviceEnum.COMMAND_DEVICE_SERIAL_NO.getAdbKey()));
                device.setDeviceCategory(device.getManufacturer());
                device.setTags(deviceConfigInfo.get(AdbDeviceEnum.COMMAND_DEVICE_TAGS.getAdbKey()));
                device.setSerialNumber(device.getSn());
            }

            case AIBOX_L02 -> {
                if (DeviceStateEnum.OFFLINE.name().equalsIgnoreCase(device.getDeviceStatus())) return device;
                device.setDeviceMode(deviceConfigInfo.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_MODEL.getValue()));
                device.setManufacturer(deviceConfigInfo.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_MANUFACTURER.getValue()));
                device.setBaseBand(deviceConfigInfo.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_BASEBAND.getValue()));
                device.setBrand(deviceConfigInfo.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_BRAND.getValue()));
                // 不能无条件 String.valueOf：wsPort 为 null 时会写入字面量 "null"，
                // 而 ws_port 是 varchar，后续按 Integer 读取的查询会直接抛 SQLDataException
                if (deviceVo.getWsPort() != null && deviceVo.getWsPort() > 0) {
                    device.setWsPort(String.valueOf(deviceVo.getWsPort()));
                }
                try {
                    device.setPhoneNumber(deviceConfigInfo.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_PHONENUM.getValue()));
                    device.setModel(deviceConfigInfo.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_MODEL.getValue()));
                    device.setImei(deviceConfigInfo.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_IMEI.getValue()));
                    device.setImsi(deviceConfigInfo.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_IMSI.getValue()));
                    device.setSn(deviceConfigInfo.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_SN.getValue()));
                    device.setDeviceCategory(deviceConfigInfo.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_MANUFACTURER.getValue()));
                    device.setSerialNumber(deviceConfigInfo.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_SERIAL_NO.getValue()));
                    device.setNetOperator(deviceConfigInfo.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_NET.getValue()));
                    String systemVersion = deviceConfigInfo.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_VERSION.getValue());
                    if (StrUtil.isNotBlank(systemVersion) && systemVersion.contains("/")) {
                        systemVersion = systemVersion.split("/")[2];
                        if (systemVersion.contains(":")) {
                            systemVersion = systemVersion.split(":")[1];
                        }
                        device.setSystemVersion(systemVersion);
                    }
                } catch (Exception e) {
                    log.error("获取信息失败：{}", e.getMessage());
                    device.setSystemVersion("15");
                }
            }
        }
        device.setDeployed(StrUtil.isNotBlank(device.getSn()) || !"OTHER".equals(device.getSn()));
        device.setNodeIp(deviceVo.getIp());
        device.setConnIp(param.getConnIp());
        device.setProxyIp(param.getProxyIp());
        device.setConIdx(deviceVo.getConIdx());
        device.setNodeId(param.getNodeId());
        device.setDevicePort("5555");
        device.setArmId(param.getArmId());
        device.setDeviceMac(deviceVo.getDeviceMac());
        device.setConnPort(this.convertDevicePorts(device.getConIdx(), param.getChip()));
        if (StrUtil.isNotBlank(deviceVo.getStatus()) && (deviceVo.getStatus().contains("Up") || deviceVo.getStatus().toUpperCase().contains("RUNNING"))) {
            device.setDeviceStatus(DeviceStateEnum.ONLINE.name());
        } else if (StrUtil.isBlank(deviceVo.getStatus()) || deviceVo.getStatus().contains("Exited") || deviceVo.getStatus().toUpperCase().contains("STOPPED")) {
            device.setDeviceStatus(DeviceStateEnum.OFFLINE.name());
        }
        device.setDeviceCode(deviceVo.getContainerId());
        applySnapshotDeviceIp(device, deviceVo.getDeviceIp());
        if (StrUtil.isNotBlank(deviceVo.getWm()) && deviceVo.getWm().contains("Override size")) {
            deviceVo.setWm(deviceVo.getWm().replace("Override size", ""));
        }
        device.setSystemImageSrc(deviceVo.getImage());
        device.setResolutionRatio(deviceVo.getWm());
        device.setDeviceName(deviceVo.getNames()); // ro.product.name 默认设备名称
        deviceLockDao.lock(device.getNodeId(), LOCK_EXPIRE, () -> {
            device.setDeviceNo(String.valueOf(deviceLockDao.getDeviceIdx(NUM_PREFIX)));
        });
        device.setDeviceIdx(deviceLockDao.getDeviceIdx(device.getConIdx(), device.getDeviceNo(), param.getArmId().toString()));
        return device;
    }

    private MobileDevice updateMobileDevice(MobileDevice existingDevice, UpdateDeviceParam param, DeviceVo deviceVo) throws IOException {
        log.info("更新已存在设备信息：[{}]", deviceVo.getConIdx());
        if (param.getChip() == ArmChipEnum.AIBOX_L02 && !"RUNNING".equalsIgnoreCase(deviceVo.getStatus())) {
            repairOfflineBoxIp(existingDevice, deviceVo);
            return existingDevice;
        }
        Map<String, String> deviceConfigInfo = DeviceClient.getDeviceConfigInfo(deviceVo.getDeviceIp(), param.getChip());
        switch (param.getChip()) {
            case ARM_3588, ARM_3399 -> {
                existingDevice.setDeviceMode(deviceConfigInfo.get(AdbDeviceEnum.COMMAND_DEVICE_MODEL.getAdbKey()));
                existingDevice.setManufacturer(deviceConfigInfo.get(AdbDeviceEnum.COMMAND_DEVICE_MANUFACTURER.getAdbKey()));
                existingDevice.setSystemVersion(deviceConfigInfo.get(AdbDeviceEnum.COMMAND_DEVICE_VERSION.getAdbKey()));
                existingDevice.setBaseBand(deviceConfigInfo.get(AdbDeviceEnum.COMMAND_DEVICE_BASEBAND.getAdbKey()));
                existingDevice.setBrand(deviceConfigInfo.get(AdbDeviceEnum.COMMAND_DEVICE_BRAND.getAdbKey()));
                existingDevice.setPhoneNumber(deviceConfigInfo.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_PHONENUM.getAdbKey()));
                existingDevice.setModel(deviceConfigInfo.get(AdbDeviceEnum.COMMAND_DEVICE_MODEL.getAdbKey()));
                existingDevice.setImei(deviceConfigInfo.get(AdbDeviceEnum.COMMAND_DEVICE_IMEI.getAdbKey()));
                existingDevice.setSn(deviceConfigInfo.get(AdbDeviceEnum.COMMAND_DEVICE_SERIAL_NO.getAdbKey()));
                existingDevice.setDeviceCategory(existingDevice.getManufacturer());
                existingDevice.setTags(deviceConfigInfo.get(AdbDeviceEnum.COMMAND_DEVICE_TAGS.getAdbKey()));
                existingDevice.setSerialNumber(existingDevice.getSn());
            }
            case AIBOX_L02 -> {
                existingDevice.setDeviceMode(deviceConfigInfo.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_MODEL.getValue()));
                existingDevice.setManufacturer(deviceConfigInfo.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_MANUFACTURER.getValue()));
                existingDevice.setBaseBand(deviceConfigInfo.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_BASEBAND.getValue()));
                existingDevice.setBrand(deviceConfigInfo.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_BRAND.getValue()));
                // 同上：wsPort 为 null 时不得写入字面量 "null"
                if (deviceVo.getWsPort() != null && deviceVo.getWsPort() > 0) {
                    existingDevice.setWsPort(String.valueOf(deviceVo.getWsPort()));
                }
                try {
                    existingDevice.setPhoneNumber(deviceConfigInfo.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_PHONENUM.getValue()));
                    existingDevice.setModel(deviceConfigInfo.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_MODEL.getValue()));
                    existingDevice.setImei(deviceConfigInfo.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_IMEI.getValue()));
                    existingDevice.setImsi(deviceConfigInfo.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_IMSI.getValue()));
                    existingDevice.setSn(deviceConfigInfo.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_SN.getValue()));
                    existingDevice.setDeviceCategory(deviceConfigInfo.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_MANUFACTURER.getValue()));
                    existingDevice.setSerialNumber(deviceConfigInfo.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_SERIAL_NO.getValue()));
                    existingDevice.setNetOperator(deviceConfigInfo.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_NET.getValue()));
                    String systemVersion = deviceConfigInfo.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_VERSION.getValue());
                    if (StrUtil.isNotBlank(systemVersion) && systemVersion.contains("/")) {
                        systemVersion = systemVersion.split("/")[2];
                        if (systemVersion.contains(":")) {
                            systemVersion = systemVersion.split(":")[1];
                        }
                        existingDevice.setSystemVersion(systemVersion);
                    }
                } catch (Exception e) {
                    log.error("获取信息失败：{}", e.getMessage());
                    existingDevice.setSystemVersion("15");
                }
            }
        }
        existingDevice.setDeployed(StrUtil.isNotBlank(existingDevice.getSn()) || !"OTHER".equals(existingDevice.getSn()));
        existingDevice.setNodeIp(deviceVo.getIp());
        existingDevice.setConnIp(param.getConnIp());
        existingDevice.setProxyIp(param.getProxyIp());
        existingDevice.setDeviceMac(deviceVo.getDeviceMac());
        if (StrUtil.isNotBlank(deviceVo.getStatus()) && (deviceVo.getStatus().contains("Up") || deviceVo.getStatus().toUpperCase().contains("RUNNING"))) {
            existingDevice.setDeviceStatus(DeviceStateEnum.ONLINE.name());
        } else if (StrUtil.isBlank(deviceVo.getStatus()) || deviceVo.getStatus().contains("Exited") || deviceVo.getStatus().toUpperCase().contains("STOPPED")) {
            existingDevice.setDeviceStatus(DeviceStateEnum.OFFLINE.name());
        }
        existingDevice.setDeviceCode(deviceVo.getContainerId());
        applySnapshotDeviceIp(existingDevice, deviceVo.getDeviceIp());
        if (StrUtil.isNotBlank(deviceVo.getWm()) && deviceVo.getWm().contains("Override size")) {
            deviceVo.setWm(deviceVo.getWm().replace("Override size", ""));
        }
        existingDevice.setSystemImageSrc(deviceVo.getImage());
        existingDevice.setResolutionRatio(deviceVo.getWm());
        existingDevice.setDeviceName(deviceVo.getNames());
        return existingDevice;
    }


    @Override
    public List<MobileDevice> listByNodeId(Long nodeId) {
        return baseMapper.selectListByNodeId(nodeId);
    }

    @Override
    public Page<PageMobileDeviceDTO> selectMobilePage(IPage<PageMobileDeviceDTO> page, SelectMobileListPageParam req) {
        LoginUser loginUser = getLoginUser();
        if (null == loginUser || loginUser.getUserId() == null) {
            // 无登录上下文 / 无用户ID：不再放开全量（原实现 setIsShowAll(true) 会把全部设备返回）
            long current = page == null ? 1L : page.getCurrent();
            long size = page == null ? 10L : page.getSize();
            return new Page<>(current, size, 0L);
        }
        // 仅 admin（userId==1）看全量；普通用户只看 mobile_device_org 分配给自己的设备。
        // 历史实现把 condition 为 "管理员"/"admin" 前缀（含 "管"/"a"）当成管理员全量旁路，已移除。
        boolean isAdmin = loginUser.isAdmin();
        req.setIsShowAll(isAdmin);
        if (!isAdmin) {
            req.setUserId(loginUser.getUserId().toString());
        }
        if (CollUtil.isNotEmpty(req.getOrgUserIds())) {
            List<DeviceOrg> deviceOrgs = deviceOrgMapper.selectList(Wrappers.lambdaQuery(DeviceOrg.class)
                    .in(CollUtil.isNotEmpty(req.getOrgUserIds()), DeviceOrg::getUserId, req.getOrgUserIds()));
            req.setDeviceIds(deviceOrgs.stream().map(d -> String.valueOf(d.getDeviceId())).collect(Collectors.toList()));
        }
        Page<PageMobileDeviceDTO> resultPage = mobileDeviceMapper.page(page, req);
        resultPage.getRecords().forEach(record -> {
            record.setPhoneUserIds(deviceOrgMapper.getPhoneUserIdsByDeviceId(record.getId()));

            List<UserInfoVO> userInfos = deviceOrgMapper.getUserInfoByDeviceId(String.valueOf(record.getId()));
            if (userInfos == null) {
                userInfos = new ArrayList<>();
            }

            Map<String, UserInfoVO> userInfoMap = userInfos.stream()
                    .collect(Collectors.toMap(UserInfoVO::getUserId, user -> user, (existing, replacement) -> existing));

            String creatorId = record.getCreator();
            if (StrUtil.isNotBlank(creatorId)) {
                UserInfoVO creatorInfo = userInfoMap.get(creatorId);
                if (creatorInfo == null) {
                    creatorInfo = new UserInfoVO();
                    creatorInfo.setUserId(creatorId);
                    creatorInfo.setUserName("admin");
                    creatorInfo.setNickName("管理员");
                    creatorInfo.setStatus("0");
                    userInfoMap.put(creatorId, creatorInfo);
                }
                record.setOwner(creatorInfo.getUserName());
            }

            record.setUserInfos(new ArrayList<>(userInfoMap.values()));
        });
        return resultPage;
    }

    @Override
    public Page<MobileDevice> allocation(AllocationPageParam param) {
        return mobileDeviceMapper.selectPage(param);
    }

    @Override
    public Page<PageUnusedDeviceDTO> selectUnusedMobile(SelectUnusedDeviceParam param) {
        return mobileDeviceMapper.pageUnused(new Page<>(param.getPageNum(), param.getPageSize()), param);
    }

    /**
     * 社交媒体根据用户ID查询设备信息
     *
     * @param param
     * @return
     */
    @Override
    public Page<PageDeviceByUserIdDTO> selectMobileByUserId(SelectDeviceByUserIdParam param) {
        return mobileDeviceMapper.pageDeviceByUserId(new Page<>(param.getPageNum(), param.getPageSize()), param);
    }

    @Override
    // @Transactional(propagation = Propagation.REQUIRED, isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Boolean unbindByDeviceId(String deviceId, String accountId) {
        MobileDevice mobileDevice = baseMapper.selectById(deviceId);
        if (Objects.nonNull(mobileDevice)) {
            deviceAccountOrgMapper.delete(Wrappers.lambdaQuery(DeviceAccountOrg.class).eq(DeviceAccountOrg::getDeviceId, deviceId)
                    .eq(DeviceAccountOrg::getAppAccount, accountId));
            //TODO 执行退账号脚本？
        }
        return Boolean.TRUE;
    }

    @Override
    // @Transactional(propagation = Propagation.REQUIRED, isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public BindingMobileDTO bindingByDeviceId(BindingDeviceParam param) {
        MobileDevice mobileDevice = baseMapper.selectById(param.getDeviceId());
        if (Objects.nonNull(mobileDevice)) {
            if (StrUtil.isNotBlank(param.getOrgId())) {
                deviceAccountOrgMapper.deleteById(param.getOrgId());
            } else {
                List<DeviceAccountOrg> deviceAccountOrgs = deviceAccountOrgMapper.selectList(Wrappers.lambdaQuery(DeviceAccountOrg.class).eq(DeviceAccountOrg::getDeviceId, param.getDeviceId())
                        .eq(DeviceAccountOrg::getAppId, param.getAppId()));
                if (CollUtil.isNotEmpty(deviceAccountOrgs)) {
                    log.info("社交媒体导入账号删除绑定关系：{}", JSONUtil.toJsonStr(deviceAccountOrgs));
                    deviceAccountOrgMapper.deleteBatchIds(deviceAccountOrgs);
                }
            }
            ArmNodes armNode = nodeMapper.selectOne(Wrappers.lambdaQuery(ArmNodes.class).eq(ArmNodes::getId, mobileDevice.getNodeId()));
            deviceAccountOrgMapper.insert(DeviceAccountOrg.builder().deviceId(Long.valueOf(param.getDeviceId())).appAccount(param.getAccountId())
                    .appId(param.getAppId().toString()).deviceIp(mobileDevice.getDeviceIp()).nodeId(mobileDevice.getNodeId()).appType(param.getAppType())
                    .armId(armNode.getArmId()).build());
            return BindingMobileDTO.builder()
                    .deviceIdx(mobileDevice.getDeviceIdx())
                    .deviceNo(mobileDevice.getDeviceNo())
                    .deviceId(mobileDevice.getId())
                    .deviceIp(mobileDevice.getDeviceIp())
                    .armId(armNode.getArmId())
                    .nodeId(mobileDevice.getNodeId())
                    .devicePort(mobileDevice.getDevicePort())
                    .deviceAliases(mobileDevice.getDeviceAliases())
                    .build();
        }
        throw new BusinessException(I18nUtils.getMessage("error.device.not.exists"));
    }

    @Override
//   @Transactional(propagation = Propagation.REQUIRED, isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public MobilePantJobResult<List<String>, List<String>, String> updateMobileDeviceByIds(UpdateMobileDeviceParam mobileDeviceReq) {
        log.info("服务层开始获取需操作的设备信息");
        MobilePantJobResult<List<String>, List<String>, String> result = new MobilePantJobResult<>(new ArrayList<>(), new ArrayList<>(), I18nUtils.getMessage("error.device.other.command.processing"));

        List<DeviceNodeArmInfoDTO> mobileDevices = mobileDeviceMapper.selectMobileDevicesJob(null, mobileDeviceReq.getDeviceIds());

        if (CollectionUtils.isEmpty(mobileDevices)) {
            result.setEx(I18nUtils.getMessage("error.device.info.empty"));
            return result;
        }

        MobileOperationEnum operation = MobileOperationEnum.convert(mobileDeviceReq.getOperation());


        DeviceClient deviceClient = new DeviceClient();

        // 同一请求内复用盒子实况快照、并按批次去重槽位分配：
        // 盒子资源有限，批量开关机时每台设备各查一次 info 会把盒子打满
        // （50 台设备 = 50 次全量列表查询）。同 nodeIp 只在首次查一次，后续设备复用。
        Map<String, List<DeviceVo>> boxSnapshotCache = new HashMap<>();
        Map<String, Set<String>> reservedVmSNs = new HashMap<>();

        switch (Objects.requireNonNull(operation)) {
            case POWER_ON, SHUTDOWN, RESTART -> {
                // 云机不在本地节点上，开关机/重启走云平台开放接口（批量受理任务）
                List<DeviceNodeArmInfoDTO> cloudDevices = mobileDevices.stream()
                        .filter(device -> ArmChipEnum.CLOUD_PHONE.equals(device.getChip()))
                        .toList();
                if (CollUtil.isNotEmpty(cloudDevices)) {
                    handleCloudPhoneOperation(cloudDevices, operation, result);
                }
                // 其余设备走本地 ARM/盒子的开关机、重启
                List<DeviceNodeArmInfoDTO> localDevices = mobileDevices.stream()
                        .filter(device -> !ArmChipEnum.CLOUD_PHONE.equals(device.getChip()))
                        .toList();
                localDevices.forEach(mobileDevice -> {
                    // 用 deviceId 加锁：deviceId 稳定、未开机设备也有值、不会被盒子回包改写
                    final Long deviceId = mobileDevice.getDeviceId();
                    Object o = checkDeviceLock(deviceId, operation);
                    if (Objects.isNull(o)) {
                        // 拿到锁后，prep 阶段（resolveAiboxOperation / updateMobileDevice / ArmFactory.getBean）
                        // 与 runAsync 提交本身（线程池饱和会同步抛 RejectedExecutionException）任何一处抛出，
                        // 都进不到 thenAccept/exceptionally → 锁需等到 60s TTL 才释放。
                        // 这里用兜底 try/catch 把"锁所有权"完整覆盖到异步链挂上为止，
                        // 再配合幂等的 releaseDeviceOperationLock，避免锁泄漏。
                        try {
                            // AIBOX 开机：盒子是单任务模型，同一时刻只受理一个 start。
                            // 同批多台若各自并发 start，只有第一台成功，其余被盒子拒绝
                            // （投屏矩阵勾选多台开机只起来一台）。这里改为按 nodeIp 单线程串行，
                            // 并走 acquireDeviceSlot 的槽位抢占（已 RUNNING 时幂等返回 READY）。
                            if (ArmChipEnum.AIBOX_L02.equals(mobileDevice.getChip())
                                    && MobileOperationEnum.POWER_ON == operation) {
                                submitAiboxPowerOn(deviceId, mobileDevice, result);
                                return;
                            }
                            AIBOXOperation aiboxOperation = null;
                            if (ArmChipEnum.AIBOX_L02.equals(mobileDevice.getChip())) {
                                AiboxResolveResult resolveResult;
                                try {
                                    resolveResult = resolveAiboxOperation(mobileDevice, operation,
                                            boxSnapshotCache, reservedVmSNs);
                                } catch (Exception e) {
                                    log.error("解析百度盒子设备实时槽位失败, deviceId={}, deviceIp={}",
                                            mobileDevice.getDeviceId(), mobileDevice.getDeviceIp(), e);
                                    releaseDeviceOperationLock(deviceId);
                                    result.setEx(I18nUtils.getMessage("error.aibox.resolve.failed", e.getMessage()));
                                    result.getFailIds().add(deviceId.toString());
                                    return;
                                }
                                if (resolveResult != null && resolveResult.isNoop()) {
                                    // 幂等分支：盒子侧已经是目标状态（已关机再点关机），
                                    // 不再下发指令，只把库内状态对齐为关机，并按成功返回。
                                    updateMobileDevice(operation, mobileDevice);
                                    releaseDeviceOperationLock(deviceId);
                                    log.info("设备已处于目标状态，按幂等成功返回, deviceId={}, operation={}", deviceId, operation);
                                    result.getSuccessIds().add(deviceId.toString());
                                    return;
                                }
                                if (resolveResult == null || resolveResult.getOperation() == null) {
                                    releaseDeviceOperationLock(deviceId);
                                    // 解析失败时把 i18n 原因写入响应 ex，前端按语言展示
                                    String reasonKey = resolveResult == null ? null : resolveResult.getFailReasonKey();
                                    if (StrUtil.isNotBlank(reasonKey)) {
                                        result.setEx(I18nUtils.getMessage(reasonKey));
                                    }
                                    result.getFailIds().add(deviceId.toString());
                                    return;
                                }
                                aiboxOperation = resolveResult.getOperation();
                            }
                            // 更改设备状态
                            updateMobileDevice(operation, mobileDevice);
                            // 检查通过 获取ARM操作bean
                            ArmBean bean = ArmFactory.getBean(mobileDevice.getChip(), mobileDevice.getArmIp(), mobileDevice.getArmId());
                            DeviceRestartParam deviceParam = DeviceRestartParam.builder().operation(operation) // 操作类型赋值
                                    .dockerReq(NodeJobParam.builder().deviceCode(mobileDevice.getDeviceCode())
                                            .nodeIp(mobileDevice.getNodeIp()).nodeUser(mobileDevice.getNodeUser()).nodePasd(mobileDevice.getNodePasswd())
                                            .build()) // 3588、3399 容器ID赋值
//                                    .carmRestartReq(CARMRestartReq.builder().padCode(mobileDevice.getDeviceCode())
//                                            .armIp(mobileDevice.getArmIp())// 板卡机器重启，padCode 赋值
//                                            .type("reboot").build())
                                    .carmStartOrStopReq(CARMStartOrStopReq.builder() // 板卡机器开机或关机
                                            .list(List.of(CARMStartOrStopReq.Device.builder()
                                                    .vid(mobileDevice.getConIdx())
                                                    .action(operation.equals(MobileOperationEnum.SHUTDOWN) ? "stop" :
                                                            operation.equals(MobileOperationEnum.RESTART) ? "reboot" : "start")
                                                    .boardIp(mobileDevice.getNodeIp())
                                                    .padSn(mobileDevice.getDeviceCode())
                                                    .boardSn(mobileDevice.getNodeBoardSn())
                                                    .armIp(mobileDevice.getArmIp())
                                                    .build())).build())
                                    .aiboxOperation(aiboxOperation).build();
                            CompletableFuture.runAsync(() -> {
                                // 开关机、重启执行操作
                                bean.updatePhoneRunningState(deviceParam);
                            }, deviceThreadPool).thenAccept(resultValue -> {
                                releaseDeviceOperationLock(deviceId);
                                //  返回成功
                                result.getSuccessIds().add(deviceId.toString());
                            }).exceptionally(throwable -> {
                                releaseDeviceOperationLock(deviceId);
                                log.error("重启容器失败：", throwable);
                                // 异步执行异常时也写入真实原因，避免一直显示默认文案
                                result.setEx(I18nUtils.getMessage("error.device.restart.container.failed"));
                                result.getFailIds().add(deviceId.toString());
                                return null;
                            });
                        } catch (Throwable prepareOrSubmit) {
                            // 覆盖三种泄漏路径：
                            //   1. updateMobileDevice 写库异常
                            //   2. ArmFactory.getBean 抛错
                            //   3. deviceThreadPool 饱和/关闭导致 runAsync 同步抛 RejectedExecutionException
                            // 锁一旦获取，必须保证在本分支返回前释放，否则只能等 60s TTL。
                            releaseDeviceOperationLock(deviceId);
                            log.error("设备操作准备阶段异常，已释放锁, deviceId={}, operation={}",
                                    deviceId, operation, prepareOrSubmit);
                            result.setEx(safePrepareFailedMessage(prepareOrSubmit));
                            result.getFailIds().add(deviceId.toString());
                        }
                    } else {
                        // 锁已被占：保留默认 ex（设备正在处理其他指令）以匹配实际情况
                        result.getFailIds().add(deviceId.toString());
                    }
                });
            }
            case CHANGE_IMG -> {
                Images imageInfo = imagesService.getById(Long.valueOf(mobileDeviceReq.getImgId()));
                mobileDevices.forEach(mobileDevice -> {
                    final Long deviceId = mobileDevice.getDeviceId();
                    Object o = checkDeviceLock(deviceId, operation);
                    if (Objects.isNull(o)) {
//                        String imei = makeImei(mobileDevice);
//                        mobileDevice.setImei(imei);
                        // 与开关机分支同样的漏锁窗口：拿锁 → updateMobileDevice → asynChangeImg(runAsync) 之间抛错
                        // 同样兜底释放
                        try {
                            updateMobileDevice(operation, mobileDevice);
                            result.getSuccessIds().add(deviceId.toString());
                            // 变更镜像
                            asynChangeImg(mobileDevice, imageInfo, () -> log("success")/*sendQueue(deviceClient, mobileDevice, finalImei)*/);
                        } catch (Throwable prepareOrSubmit) {
                            releaseDeviceOperationLock(deviceId);
                            log.error("变更镜像准备阶段异常，已释放锁, deviceId={}, operation={}",
                                    deviceId, operation, prepareOrSubmit);
                            result.setEx(safePrepareFailedMessage(prepareOrSubmit));
                            result.getFailIds().add(deviceId.toString());
                        }
                    } else {
                        log.info("操作失败， 当前该设备正在被操作：deviceId={}, heldOp={}", deviceId, o);
                        result.getFailIds().add(deviceId.toString());
                    }
                });
            }
            case MODIFY -> {
                List<MobileDevice> devices = mobileDevices.stream().map(mobileDevice -> {
                    MobileDevice updateDbMobile = new MobileDevice();
                    updateDbMobile.setBrand(mobileDeviceReq.getModifyDeviceInfoReq().getBrand());
                    updateDbMobile.setModel(mobileDeviceReq.getModifyDeviceInfoReq().getCategory());
                    updateDbMobile.setDeviceCategory(mobileDeviceReq.getModifyDeviceInfoReq().getCategory());
                    updateDbMobile.setPhoneNumber(mobileDeviceReq.getModifyDeviceInfoReq().getPhoneNumber());
                    updateDbMobile.setId(mobileDevice.getDeviceId());
                    updateDbMobile.setNetOperator(mobileDeviceReq.getModifyDeviceInfoReq().getNetOperator());
                    updateDbMobile.setBattery(mobileDeviceReq.getModifyDeviceInfoReq().getBattery());
                    // 设置imei码
                    updateDbMobile.setImei(mobileDeviceReq.getModifyDeviceInfoReq().getImei());
                    updateDbMobile.setSn(mobileDeviceReq.getModifyDeviceInfoReq().getSn());
                    updateDbMobile.setIccid(mobileDeviceReq.getModifyDeviceInfoReq().getIccid());
                    updateDbMobile.setImsi(mobileDeviceReq.getModifyDeviceInfoReq().getImsi());
                    // 设置序列号
                    updateDbMobile.setSerialNumber(mobileDeviceReq.getModifyDeviceInfoReq().getSerialNumber());
                    return updateDbMobile;
                }).collect(Collectors.toList());
                // 修改服务器上文件
                mobileDevices.forEach(mobile -> {
                    MobileDevice mobileDevice = this.getById(mobile.getDeviceId());
                    ArmServer armServer = armServerMapper.selectById(mobileDevice.getArmId());
                    switch (armServer.getChipCode()) {
                        case ARM_3588 -> {
                            if (StrUtil.isNotBlank(mobileDeviceReq.getModifyDeviceInfoReq().getImei()) && !mobileDevice.getImei().equals(mobileDeviceReq.getModifyDeviceInfoReq().getImei())) {
                                // 修改imei码
                                String command = "sudo sed -i 's/" + mobileDevice.getImei() + "/" + mobileDeviceReq.getModifyDeviceInfoReq().getImei() + "/g'/etc/.build." + mobileDevice.getDeviceName();
                                try {
                                    deviceClient.executeRemoteCommand(mobileDevice.getNodeIp(), command);
                                } catch (Exception e) {
                                    log.error("执行命令失败: " + command, e);
                                    throw new BusinessException(I18nUtils.getMessage("error.execute.instruction.failed"));
                                }
                                // 修改序列号
                                String command2 = "sudo sed -i 's/" + mobileDevice.getSerialNumber() + "/" + mobileDeviceReq.getModifyDeviceInfoReq().getSerialNumber() + "/g'/etc/.build." + mobileDevice.getDeviceName();
                                try {
                                    deviceClient.executeRemoteCommand(mobileDevice.getNodeIp(), command2);
                                } catch (Exception e) {
                                    log.error("执行命令失败: " + command2, e);
                                    throw new BusinessException(I18nUtils.getMessage("error.execute.instruction.failed"));
                                }
                                // 重启容器
                                new ContainerClient().asynReboot(mobile, () -> {
                                    log(mobile.getDeviceIp());
                                });
                            }
                        }
                        case AIBOX_L02 -> {
                            com.gy.android.cmdexec.ExecResult execResult = null;
                            // 黑洞生效时 dg mock update 无法联网（实测 SIM 指纹生成报 DNS/SSL 失败），
                            // 必须先摘黑洞、改完再补回；正式代理一律不碰。
                            if (StrUtil.isNotBlank(mobileDeviceReq.getModifyDeviceInfoReq().getBrand())
                                    && !mobileDevice.getBrand().equals(mobileDeviceReq.getModifyDeviceInfoReq().getBrand())) {
                                try {
                                    execResult = this.runAiboxBrandModelCommand(mobileDevice,
                                            new AiBoxDGOneClickBrandCmd(mobileDeviceReq.getModifyDeviceInfoReq().getBrand(), mobileDevice.getDeviceIp()));
                                    // 更新设备信息
                                } catch (IOException e) {
                                    log.error("更新设备信息失败，失败原因：[{}]", e.getMessage());
                                }
                            }
                            if (StrUtil.isNotBlank(mobileDeviceReq.getModifyDeviceInfoReq().getCategory())
                                    && !mobileDevice.getDeviceCategory().equals(mobileDeviceReq.getModifyDeviceInfoReq().getCategory())) {
                                try {
                                    execResult = this.runAiboxBrandModelCommand(mobileDevice,
                                            new AiBoxDGOneClickModelCmd(mobileDeviceReq.getModifyDeviceInfoReq().getCategory(), mobileDevice.getDeviceIp()));
                                    // 更新设备信息
                                } catch (IOException e) {
                                    log.error("更新设备信息失败，失败原因：[{}]", e.getMessage());
                                }
                            }
                            if (Objects.nonNull(execResult) && execResult.getStates()) {
                                String adbExecResult = execResult.getResult();
                                if (StrUtil.isNotBlank(adbExecResult) && adbExecResult.contains("Success")) {
                                    adbExecResult = adbExecResult.replace("Success", "");
                                    Map<String, String> prop = JSONUtil.parseObj(adbExecResult).get("prop", Map.class);
                                    log.info("新机后 adb prop 信息：[{}]", JSON.toJSONString(prop));
                                    // MAC 以盒子 API 返回为准（ADB 的 net.if.mac 是容器网卡地址，不是设备物理 MAC）；
                                    // 盒子实况拿不到时保留库内原值
                                    String boxMac = resolveAiboxMacFromBox(mobileDevice);
                                    MobileDevice build = MobileDevice.builder().deviceIp(mobileDevice.getDeviceIp())
                                            .nodeIp(mobileDevice.getNodeIp())
                                            .deviceMode(prop.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_MODEL.getAdbKey()))
                                            .manufacturer(prop.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_MANUFACTURER.getAdbKey()))
                                            .systemVersion(getAiboxDeviceVersionConfigInfo(mobileDevice.getDeviceIp()))
                                            .baseBand(prop.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_BASEBAND.getAdbKey()))
                                            .brand(prop.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_BRAND.getAdbKey()))
                                            .model(prop.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_MODEL.getAdbKey()))
                                            .imei(prop.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_IMEI.getAdbKey()))
                                            .sn(prop.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_SN.getAdbKey()))
                                            .deviceCategory(prop.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_MODEL.getAdbKey()))
                                            .phoneNumber(prop.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_PHONENUM.getAdbKey()))
                                            .netOperator(prop.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_NET.getAdbKey()))
                                            .imsi(prop.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_IMSI.getAdbKey()))
                                            .serialNumber(prop.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_SERIAL_NO.getAdbKey()))
                                            .iccid(prop.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_ICCID.getAdbKey()))
                                            .deviceMac(StrUtil.isNotBlank(boxMac) ? boxMac : mobileDevice.getDeviceMac())
                                            .id(mobile.getDeviceId()).build();
                                    if (StrUtil.isBlank(build.getPhoneNumber()) || StrUtil.isBlank(build.getNetOperator())) {
                                        String s = JSONUtil.parseObj(result).get("sim", String.class);
                                        if (StrUtil.isNotBlank(s) && !s.contains("error")) {
                                            Map<String, String> sim = JSONUtil.parseObj(result).get("sim", Map.class);
                                            log.info("新机后 adb sim 信息：[{}]", JSON.toJSONString(sim));
                                            if (sim != null && !sim.isEmpty()) {
                                                String phoneNumber = sim.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_PHONENUM.getAdbKey());
                                                if (StrUtil.isNotBlank(phoneNumber)) {
                                                    build.setPhoneNumber(phoneNumber);
                                                }
                                                String netOperator = sim.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_NET.getAdbKey());
                                                if (StrUtil.isNotBlank(netOperator)) {
                                                    build.setNetOperator(netOperator);
                                                }
                                                build.setIccid(sim.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_ICCID.getAdbKey()));
                                                build.setImsi(sim.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_IMSI.getAdbKey()));
                                            }
                                        }
                                    }
                                    build.setDeployed(Boolean.TRUE);
                                    mobileDevice = build;
                                }
                            }
                            try {
                                this.modifyDeviceInfo(mobileDevice, mobileDeviceReq.getModifyDeviceInfoReq().getPhoneNumber(),
                                        mobileDeviceReq.getModifyDeviceInfoReq().getNetOperator(), mobileDeviceReq.getModifyDeviceInfoReq().getImei(),
                                        mobileDeviceReq.getModifyDeviceInfoReq().getImsi(), mobileDeviceReq.getModifyDeviceInfoReq().getIccid(),
                                        mobileDeviceReq.getModifyDeviceInfoReq().getSn(), mobileDeviceReq.getModifyDeviceInfoReq().getSerialNumber(),
                                        mobileDeviceReq.getModifyDeviceInfoReq().getCategory(),
                                        mobileDevice.getDeviceIp());
                            } catch (IOException e) {
                                log.error("修改设备信息失败：{}", e.getMessage());
                            }
                            // 重新获取盒子设备信息
                            if (updateById(mobileDevice)) {
//                                        this.callLeaseDhcp(build.getDeviceIp(), build.getDeviceMac());
                                aiBoxL02Client.optAI_BOXDevice(AIBOXOperation.builder().opType(AIBoxOpType.RESTART)
                                                .vmSN(mobileDevice.getDeviceCode()).build(),
                                        mobileDevice.getNodeIp());
                            }
                            this.updateBatchById(devices);
                        }
                        case C_ARM_392000 -> {
                            this.updateBatchById(devices);
                        }
                    }
                });
            }
            case GPS -> {
                // 云机跑在云平台容器里，设备表里的 device_ip 是平台内网地址，
                // 本地 GPS 注入接口（http://deviceIp:8080/api）连不上，
                // 云机统一走云平台的环境设置位置接口，本地设备仍走原来的注入逻辑
                List<DeviceNodeArmInfoDTO> cloudDevices = mobileDevices.stream()
                        .filter(device -> ArmChipEnum.CLOUD_PHONE.equals(device.getChip()))
                        .toList();
                if (CollUtil.isNotEmpty(cloudDevices)) {
                    handleCloudPhoneLocation(cloudDevices, mobileDeviceReq, result);
                }
                List<DeviceNodeArmInfoDTO> localDevices = mobileDevices.stream()
                        .filter(device -> !ArmChipEnum.CLOUD_PHONE.equals(device.getChip()))
                        .toList();
                localDevices.forEach(mobile -> {
                    GpsConfig gpsConfig = new GpsConfig();
                    gpsConfig.setEmu_location_lat(mobileDeviceReq.getModifyDeviceInfoReq().getLat());
                    gpsConfig.setEmu_location_lon(mobileDeviceReq.getModifyDeviceInfoReq().getLon());
                    gpsConfig.setEmu_location_alt(mobileDeviceReq.getModifyDeviceInfoReq().getAlt());
                    gpsConfig.setDeviceIp(mobile.getDeviceIp());
                    try {
                        GpsRlt gpsRlt = gpsClient.setGps(mobile.getDeviceIp(), gpsConfig);
                        if (Objects.isNull(gpsRlt) || !Integer.valueOf(0).equals(gpsRlt.getCode())) {
                            throw new RuntimeException(Objects.isNull(gpsRlt) ? "GPS 注入没有返回结果" : gpsRlt.getDescription());
                        }
                        result.getSuccessIds().add(mobile.getDeviceId().toString());
                    } catch (Exception e) {
                        log.error("「{}」设置GPS失败", mobile.getDeviceIp());
                        log.error("失败原因：", e);
                        result.getFailIds().add(mobile.getDeviceId().toString());
                    }
                });
            }
            default -> throw new BusinessException(I18nUtils.getMessage("error.operation.not.supported"));
        }
        log.info("批量更新成功");
        return result;
    }

    /**
     * 云机（{@code chip_code = CLOUD_PHONE}）的开关机/重启。
     * <p>
     * 云机跑在云平台的容器里，本地那套「SSH 登节点 + 操作容器」的路子对云机不适用，
     * 这里统一走云 IaaS 开放平台的任务接口（{@code /open-api/phone/start|stop|restart}）：
     * <ul>
     *     <li>平台受理成功：本地状态同步为目标状态（关机→离线，开机/重启→在线），计入成功；</li>
     *     <li>平台拒绝：带上平台给出的原因，计入失败。</li>
     * </ul>
     * 平台侧是异步任务，真正执行结果以节点刷新为准；这里同步状态与本地设备保持一致的处理方式。
     *
     * @param cloudDevices 云机设备列表
     * @param operation    操作类型（开机 / 关机 / 重启）
     * @param result       操作结果
     */
    private void handleCloudPhoneOperation(List<DeviceNodeArmInfoDTO> cloudDevices, MobileOperationEnum operation,
                                           MobilePantJobResult<List<String>, List<String>, String> result) {
        // 只处理能拿到锁的设备，避免与其它指令并发操作同一台云机
        List<DeviceNodeArmInfoDTO> lockedDevices = new ArrayList<>();
        for (DeviceNodeArmInfoDTO device : cloudDevices) {
            Long deviceId = device.getDeviceId();
            Object lock = checkDeviceLock(deviceId, operation);
            if (Objects.nonNull(lock)) {
                // 锁已被占：保留默认 ex（设备正在处理其他指令）以匹配实际情况
                log.info("设备正在处理其他指令，跳过云机操作, deviceId={}, operation={}", deviceId, operation);
                result.getFailIds().add(deviceId.toString());
                continue;
            }
            if (StrUtil.isBlank(device.getDeviceCode())) {
                // 没有云机编号就无法向平台下单，直接释放锁并按失败返回
                releaseDeviceOperationLock(deviceId);
                log.warn("云机缺少平台编号，跳过操作, deviceId={}", deviceId);
                result.setEx("云机缺少平台编号，请先刷新节点后再操作");
                result.getFailIds().add(deviceId.toString());
                continue;
            }
            lockedDevices.add(device);
        }
        if (lockedDevices.isEmpty()) {
            return;
        }
        try {
            List<String> phoneCodes = lockedDevices.stream()
                    .map(DeviceNodeArmInfoDTO::getDeviceCode)
                    .distinct()
                    .toList();
            CloudPhoneTaskData taskData = cloudPhoneOperationService.execute(operation, phoneCodes);
            Set<String> acceptedCodes = new HashSet<>();
            if (taskData != null && CollUtil.isNotEmpty(taskData.getAcceptedTasks())) {
                for (CloudPhoneAcceptedTask acceptedTask : taskData.getAcceptedTasks()) {
                    acceptedCodes.add(acceptedTask.getPhoneCode());
                    log.info("云机[{}]操作[{}]已被云平台受理, taskId={}, status={}",
                            acceptedTask.getPhoneCode(), operation.getValue(), acceptedTask.getTaskId(),
                            acceptedTask.getStatus());
                }
            }
            Map<String, String> rejectReasons = new HashMap<>();
            if (taskData != null && CollUtil.isNotEmpty(taskData.getRejectedTasks())) {
                for (CloudPhoneRejectedTask rejectedTask : taskData.getRejectedTasks()) {
                    rejectReasons.put(rejectedTask.getPhoneCode(), rejectedTask.getReasonMessage());
                    log.warn("云机[{}]操作[{}]被云平台拒绝, 原因={}",
                            rejectedTask.getPhoneCode(), operation.getValue(), rejectedTask.getReasonMessage());
                }
            }
            for (DeviceNodeArmInfoDTO device : lockedDevices) {
                String phoneCode = device.getDeviceCode();
                if (acceptedCodes.contains(phoneCode)) {
                    // 平台已受理，同步本地状态为操作后的目标状态
                    updateMobileDevice(operation, device);
                    result.getSuccessIds().add(device.getDeviceId().toString());
                } else {
                    result.setEx(StrUtil.isBlank(rejectReasons.get(phoneCode))
                            ? "云平台未受理该云机的操作" : rejectReasons.get(phoneCode));
                    result.getFailIds().add(device.getDeviceId().toString());
                }
            }
        } catch (Exception e) {
            // 云机操作失败不能影响同一批里的其它设备，这里兜住所有异常并按失败返回
            log.error("云机操作失败, operation={}", operation.getValue(), e);
            result.setEx(e instanceof BusinessException ? e.getMessage() : "云机操作失败：" + e.getMessage());
            for (DeviceNodeArmInfoDTO device : lockedDevices) {
                result.getFailIds().add(device.getDeviceId().toString());
            }
        } finally {
            for (DeviceNodeArmInfoDTO device : lockedDevices) {
                releaseDeviceOperationLock(device.getDeviceId());
            }
        }
    }

    /**
     * 给云机设置 GPS 位置。
     * <p>
     * 云机跑在云平台的容器里，设备表里的 {@code device_ip} 是平台内网地址，
     * 本地 GPS 注入接口（{@code http://deviceIp:8080/api}）连不上，
     * 这里统一走云 IaaS 开放平台的环境设置位置接口。
     * <ul>
     *     <li>平台受理：计入成功，并记录平台任务编号；</li>
     *     <li>平台拒绝：带上平台给出的原因，计入失败；</li>
     *     <li>缺少云机编号 / 平台调用异常：整批云机计入失败，不影响同一批里的本地设备。</li>
     * </ul>
     *
     * @param cloudDevices 云机设备列表
     * @param request      修改设备请求（里面带经纬度）
     * @param result       操作结果
     */
    private void handleCloudPhoneLocation(List<DeviceNodeArmInfoDTO> cloudDevices,
                                          UpdateMobileDeviceParam request,
                                          MobilePantJobResult<List<String>, List<String>, String> result) {
        Map<String, Long> deviceIdByPhoneCode = new LinkedHashMap<>();
        for (DeviceNodeArmInfoDTO device : cloudDevices) {
            if (StrUtil.isBlank(device.getDeviceCode())) {
                // 没有云机编号就没法向平台下单，直接按失败返回，不中断整批
                log.warn("云机缺少平台编号，跳过设置位置, deviceId={}", device.getDeviceId());
                result.setEx("云机缺少平台编号，请先刷新节点后再设置位置");
                result.getFailIds().add(device.getDeviceId().toString());
                continue;
            }
            deviceIdByPhoneCode.put(device.getDeviceCode(), device.getDeviceId());
        }
        if (deviceIdByPhoneCode.isEmpty()) {
            return;
        }
        try {
            CloudLocationOutcome outcome = applyCloudPhoneLocation(new ArrayList<>(deviceIdByPhoneCode.keySet()),
                    request.getModifyDeviceInfoReq().getLat(), request.getModifyDeviceInfoReq().getLon(),
                    request.getModifyDeviceInfoReq().getAlt());
            for (Map.Entry<String, Long> entry : deviceIdByPhoneCode.entrySet()) {
                String phoneCode = entry.getKey();
                if (outcome.isAccepted(phoneCode)) {
                    result.getSuccessIds().add(entry.getValue().toString());
                } else {
                    result.setEx(StrUtil.isBlank(outcome.rejectReason(phoneCode))
                            ? "云平台未受理该云机的位置设置" : outcome.rejectReason(phoneCode));
                    result.getFailIds().add(entry.getValue().toString());
                }
            }
        } catch (Exception e) {
            // 云机设置位置失败不能影响同一批里的其它设备，这里兜住所有异常并按失败返回
            log.error("云机设置位置失败", e);
            result.setEx(e instanceof BusinessException ? e.getMessage() : "云机设置位置失败：" + e.getMessage());
            for (Long deviceId : deviceIdByPhoneCode.values()) {
                result.getFailIds().add(deviceId.toString());
            }
        }
    }

    /**
     * 调用云平台设置云机的位置，返回受理结果。
     *
     * @param phoneCodes     云机编号集合
     * @param latitude       纬度
     * @param longitude      经度
     * @param altitudeMeters 海拔（米），可为空
     * @return 平台受理结果（已受理 + 未受理）
     */
    private CloudLocationOutcome applyCloudPhoneLocation(List<String> phoneCodes, Double latitude,
                                                          Double longitude, Double altitudeMeters) {
        CloudPhoneTaskData taskData = cloudPhoneEnvironmentService.setLocation(phoneCodes, latitude, longitude,
                altitudeMeters);
        Map<String, String> accepted = new LinkedHashMap<>();
        Map<String, String> rejected = new LinkedHashMap<>();
        if (taskData != null && CollUtil.isNotEmpty(taskData.getAcceptedTasks())) {
            for (CloudPhoneAcceptedTask acceptedTask : taskData.getAcceptedTasks()) {
                accepted.put(acceptedTask.getPhoneCode(), acceptedTask.getTaskId());
                log.info("云机[{}]设置位置已被云平台受理, taskId={}, status={}",
                        acceptedTask.getPhoneCode(), acceptedTask.getTaskId(), acceptedTask.getStatus());
            }
        }
        if (taskData != null && CollUtil.isNotEmpty(taskData.getRejectedTasks())) {
            for (CloudPhoneRejectedTask rejectedTask : taskData.getRejectedTasks()) {
                rejected.put(rejectedTask.getPhoneCode(), rejectedTask.getReasonMessage());
                log.warn("云机[{}]设置位置被云平台拒绝, 原因={}",
                        rejectedTask.getPhoneCode(), rejectedTask.getReasonMessage());
            }
        }
        return new CloudLocationOutcome(accepted, rejected);
    }

    private void log(String deviceIp) {
        log.info("{}, 容器重启成功", deviceIp);
    }

    /**
     * 更新缓存中设备信息
     *
     * @param mobileCacheKey
     * @param nextCacheKey
     * @param mobileDevice
     */
    private void updateMobileCache(String mobileCacheKey, String nextCacheKey, DeviceNodeArmInfoDTO mobileDevice) {
        // 新录入未开机设备 deviceIp 可能为空，统一用空字符串兜底，避免 NPE
        String safeDeviceIp = StrUtil.blankToDefault(mobileDevice.getDeviceIp(), "");
        String suffix = mobileDevice.getDeviceId().toString().concat("-").concat(safeDeviceIp);
        String deviceKey = mobileCacheKey.concat(suffix);
        if (redisUtil.hasKey(deviceKey)) {
            redisUtil.del(deviceKey);
        }
        redisUtil.set(nextCacheKey.concat(suffix), mobileDevice);
    }

    /**
     * 检测设备操作是否被占用。
     * <p>
     * 锁 key 由 {@link #DEVICE_OPERATION_LOCK_PREFIX} + deviceId + {@link #LOCK} 拼接，
     * 与 deviceIp 解耦：deviceId 是稳定主键，未开机设备也有值；resolveAiboxOperation 改写
     * 内存 deviceIp 不会影响锁 key。
     *
     * @param deviceId      设备主键（来自 mobile_device.id）
     * @param operationEnum 当前操作类型
     * @return null 表示锁获取成功；非 null 表示当前正在被该值对应的操作占用
     */
    private Object checkDeviceLock(Long deviceId, MobileOperationEnum operationEnum) {
        if (deviceId == null) {
            log.warn("设备操作时 deviceId 为空，跳过分布式锁检查，operationEnum={}", operationEnum);
            return null;
        }
        String deviceLock = DEVICE_OPERATION_LOCK_PREFIX.concat(deviceId.toString()).concat(LOCK);
        if (redisUtil.hasKey(deviceLock)) {
            Object o = redisUtil.get(deviceLock);
            log.info("当前设备正在操作处理中， deviceId={}， operationType={}", deviceId, o);
            return o;
        }
        redisUtil.set(deviceLock, operationEnum.name(), DEVICE_OPERATION_LOCK_TTL_SECONDS);
        return null;
    }

    /**
     * 释放设备操作锁。{@link Long#TYPE} 而非 String，避免任何 IP/编码导致 key 失配。
     *
     * @param deviceId 设备主键（与 {@link #checkDeviceLock} 传入的 deviceId 一致）
     */
    private void releaseDeviceOperationLock(Long deviceId) {
        if (deviceId == null) {
            return;
        }
        String deviceLock = DEVICE_OPERATION_LOCK_PREFIX.concat(deviceId.toString()).concat(LOCK);
        if (redisUtil.hasKey(deviceLock)) {
            redisUtil.del(deviceLock);
        }
    }

    /**
     * 根据盒子当前设备列表解析开关机或重启参数，不使用数据库中的历史 vmSN/phoneSN。
     * <p>
     * 返回 {@link AiboxResolveResult}：operation 非空表示解析成功可继续执行；
     * failReasonKey 非空表示失败原因（i18n key），由调用方写入响应 ex。
     *
     * <p><b>AIBOX_L02 开机/重启/关机分流规则</b>（解决 mobileDevice.deviceStatus 与盒子
     * 真实状态可能不同步的问题——开关机动作仅以 {@link #aiBoxL02Client#devices_AiBox}
     * 返回的实时设备列表为准）：
     * <ol>
     *   <li>设备处于 OFFLINE 时，仅允许 POWER_ON；RESTART 直接以
     *       {@code error.device.aibox.restart.offline} 失败，提示前端先开机</li>
     *   <li>设备处于 ONLINE 时，SHUTDOWN 与 RESTART 均合法，
     *       状态判定以盒子实时设备列表为准</li>
     *   <li>POWER_ON → {@link AIBOXOperation} <b>必须</b>同时携带 phoneSN 与 vmSN</li>
     *   <li>RESTART → {@link AIBOXOperation} 仅依据 vmSN 操作，phoneSN 不携带</li>
     *   <li>SHUTDOWN → {@link AIBOXOperation} 仅依据 vmSN 操作，phoneSN 不携带</li>
     * </ol>
     */
    private AiboxResolveResult resolveAiboxOperation(DeviceNodeArmInfoDTO mobileDevice, MobileOperationEnum operation) {
        return resolveAiboxOperation(mobileDevice, operation, null, null);
    }

    /**
     * 解析 AIBOX 操作（带批量快照复用）。
     * <p>
     * 盒子资源有限、info 接口是全量列表且开销大，批量开关机时若每台设备各查一次实况，
     * 50 台设备就是 50 次 info 调用。同一请求内把同一 nodeIp 的实况快照复用一次即可：
     * 快照为本请求开始时的状态，与批量语义一致（每台设备的判定都基于同一份盒子实况）。
     * <p>
     * 同时用 {@code reservedVmSNs} 记录本批次已分配的槽位，避免同一批次内两台设备
     * 基于同一份快照算出同一个空闲槽位（后一台必然被盒子拒绝，白白多一次 start）。
     *
     * @param snapshotCache nodeIp → 盒子实况快照（null 表示不复用，单台调用）
     * @param reservedVmSNs nodeIp → 本批次已分配的 vmSN（null 表示不做批次内去重）
     */
    private AiboxResolveResult resolveAiboxOperation(DeviceNodeArmInfoDTO mobileDevice, MobileOperationEnum operation,
                                                     Map<String, List<DeviceVo>> snapshotCache,
                                                     Map<String, Set<String>> reservedVmSNs) {
        List<DeviceVo> boxDevices = loadBoxSnapshot(mobileDevice.getNodeIp(), snapshotCache);

        DeviceVo target;
        // 不论开关机一律通过 phoneSN（conIdx）定位本设备
        target = boxDevices.stream()
                .filter(device -> Objects.equals(device.getConIdx(), mobileDevice.getConIdx()))
                .findFirst()
                .orElse(null);
        if (target == null || target.getConIdx() == null) {
            // 关机幂等：盒子实况里根本没有这台设备（容器已被移除/重建，或本就不在该盒子上），
            // 说明它当前不可能处于开机态。旧实现一律报 slot.not.found，于是「盒子已关机、
            // 平台仍为开机」的设备永远关不掉，状态变更一直失败且无法自愈。
            if (MobileOperationEnum.SHUTDOWN.equals(operation) && isAbsentFromBox(mobileDevice)) {
                log.warn("盒子实况无此 phoneSN, 关机按幂等成功处理, deviceId={}, deviceIp={}, phoneSN={}, nodeIp={}",
                        mobileDevice.getDeviceId(), mobileDevice.getDeviceIp(),
                        mobileDevice.getConIdx(), mobileDevice.getNodeIp());
                return AiboxResolveResult.noop();
            }
            log.warn("盒子当前设备列表中未找到有效 phoneSN, operation={}, deviceId={}, deviceIp={}, phoneSN={}",
                    operation, mobileDevice.getDeviceId(), mobileDevice.getDeviceIp(), mobileDevice.getConIdx());
            // 不再返回 null：null 会让调用方拿不到 failReasonKey，前端只能看到默认 ex
            // "设备正在处理其他指令"，把"盒子侧查不到槽位"误报成"设备忙"。
            return AiboxResolveResult.fail("error.device.aibox.slot.not.found");
        }
        // 以盒子实时返回的设备主机 IP 校正内存 deviceIp，确保后续 ARM 操作使用最新 IP
        if (isDeviceIpAddress(target.getDeviceIp())) {
            log.info("以盒子实时数据校正 DTO, operation={}, deviceId={}, nodeIp: {}->{}, deviceIp: {}->{}, deviceCode: {}->{}, wsPort: {}->{}",
                    operation, mobileDevice.getDeviceId(),
                    mobileDevice.getNodeIp(), target.getIp(),
                    mobileDevice.getDeviceIp(), target.getDeviceIp(),
                    mobileDevice.getDeviceCode(), target.getContainerId(),
                    mobileDevice.getWsPort(), target.getWsPort());
            // 注意：target.getIp() 是宿主机 IP（172.26.10.X），不是设备 IP（172.26.11.X），
            // 与 target.getDeviceIp() 必须分别写到 DTO 的 nodeIp / deviceIp 字段上。
            mobileDevice.setNodeIp(target.getIp());
            mobileDevice.setDeviceIp(target.getDeviceIp());
            mobileDevice.setDeviceCode(target.getContainerId());
            mobileDevice.setWsPort(target.getWsPort());
        }

        // 真实设备状态：以盒子 devices_AiBox 实时返回为准，不依赖 mobileDevice.deviceStatus
        final boolean isRunning = isUpOrRunning(target);

        // Rule 0: 盒子侧已 RUNNING 的 POWER_ON 是幂等操作 → 一条指令都不下发。
        // 盒子的 start 对"已经跑着的 phone"只会回 "config is used with running vm sn:X"，
        // 白占一次单线程任务队列（盒子资源有限，会挤占真正要开机的设备），
        // 还需额外回查实况才能收敛成成功。这里直接按幂等成功返回。
        if (MobileOperationEnum.POWER_ON.equals(operation) && isRunning) {
            if (StrUtil.isNotBlank(target.getContainerId())) {
                mobileDevice.setDeviceCode(target.getContainerId());
            }
            if (target.getWsPort() != null && target.getWsPort() > 0) {
                mobileDevice.setWsPort(target.getWsPort());
            }
            log.info("设备在盒子侧已 RUNNING, 开机按幂等处理不下发指令, deviceId={}, deviceIp={}, phoneSN={}, vmSN={}",
                    mobileDevice.getDeviceId(), target.getDeviceIp(), target.getConIdx(), target.getContainerId());
            return AiboxResolveResult.noop();
        }

        // Rule 1: 设备已关机时禁止重启（前端应改为 POWER_ON），返回 i18n 失败原因
        if (MobileOperationEnum.RESTART.equals(operation) && !isRunning) {
            log.warn("设备已关机时拒绝重启, deviceId={}, deviceIp={}, phoneSN={}",
                    mobileDevice.getDeviceId(), mobileDevice.getDeviceIp(), mobileDevice.getConIdx());
            return AiboxResolveResult.fail("error.device.aibox.restart.offline");
        }

        // Rule 2: 设备在盒子侧已经不是 RUNNING/Up → 关机按幂等处理，直接返回 noop：
        // 不再下发 stop，也不算失败，由调用方同步库内状态为关机并计入 successIds。
        // 旧实现在这里会继续取 target.getContainerId()（已停止的槽位通常为空）→ vmSN 为空 →
        // return null → 调用方没有 failReasonKey → 前端显示默认 ex"设备正在处理其他指令"，
        // 这正是"只有关机报设备忙、开机重启都正常"的根因。
        if (MobileOperationEnum.SHUTDOWN.equals(operation) && !isRunning) {
            log.info("设备在盒子侧已处于停止状态，关机按幂等成功处理, deviceId={}, deviceIp={}, phoneSN={}, boxStatus={}",
                    mobileDevice.getDeviceId(), mobileDevice.getDeviceIp(), mobileDevice.getConIdx(), target.getStatus());
            return AiboxResolveResult.noop();
        }

        // 解析 vmSN：
        //  - POWER_ON 且真实关机 → 需要从空闲槽位中分配 vmSN（findFreeVmSN）
        //  - 其余场景（POWER_ON 已开 / RESTART 已校验在线 / SHUTDOWN 不论开关）
        //    → 一律以本设备在盒子侧的 containerId 为准，不去抢占他人空闲槽位
        final String vmSN;
        if (MobileOperationEnum.POWER_ON.equals(operation) && !isRunning) {
            // 批次内已分配但尚未出现在盒子快照里的槽位也要排除：
            // 否则同一批的两台设备会基于同一份快照算出同一个空闲槽，后一台必然被盒子拒绝
            Set<String> reserved = reservedVmSNs == null ? null
                    : reservedVmSNs.computeIfAbsent(mobileDevice.getNodeIp(), k -> new HashSet<>());
            vmSN = findFreeVmSN(boxDevices, null, reserved);
        } else {
            vmSN = target.getContainerId();
        }
        if (StrUtil.isBlank(vmSN)) {
            log.warn("盒子当前设备列表中无可用 vmSN, operation={}, deviceId={}, deviceIp={}",
                    operation, mobileDevice.getDeviceId(), mobileDevice.getDeviceIp());
            // 真实关机 + 芯片已满载（POWER_ON 必然）→ 满载文案；
            // 其余情况（SHUTDOWN/RESTART 已在上方分流，走到这里说明盒子回包状态与 containerId 自相矛盾）
            // → 返回明确的槽位缺失原因，不再 return null 让默认 ex 掩盖真实问题。
            if (MobileOperationEnum.POWER_ON.equals(operation)) {
                return AiboxResolveResult.fail("error.device.aibox.no.free.vmsn");
            }
            return AiboxResolveResult.fail("error.device.aibox.slot.not.found");
        }
        // 批次内占位：本批次后续设备不再分配该槽位
        if (reservedVmSNs != null) {
            reservedVmSNs.computeIfAbsent(mobileDevice.getNodeIp(), k -> new HashSet<>()).add(vmSN);
        }
        // 把解析出的 vmSN 回填 DTO，确保随 updateMobileDevice 落库：
        // POWER_ON-from-stopped 时 vmSN 来自 findFreeVmSN（本次新分配的槽位），而停机设备的
        // 盒子侧 containerId 为空（或 target.deviceIp 为空导致上方拷贝块整体被跳过），
        // 不回填的话 updateMobileDevice 的 isNotBlank 条件会跳过 deviceCode 写入，
        // DB 便永远停留在上一时代的旧槽位 —— 这正是"盒子实际 50-1 / DB 50-0"错位的根因。
        // 其余分支 vmSN 即实况 containerId，回填幂等。
        mobileDevice.setDeviceCode(vmSN);

        AIBoxOpType opType = switch (operation) {
            case POWER_ON -> AIBoxOpType.START;
            case SHUTDOWN -> AIBoxOpType.STOP;
            case RESTART -> AIBoxOpType.RESTART;
            default -> throw new IllegalArgumentException("不支持的百度盒子设备操作: " + operation);
        };

        // Rules 3/4/5：AIBOXOperation 参数收敛
        //   - POWER_ON（start）：phoneSN + vmSN 必传
        //   - RESTART / SHUTDOWN：仅依据 vmSN 操作，phoneSN 留空
        AIBOXOperation.AIBOXOperationBuilder builder = AIBOXOperation.builder()
                .opType(opType)
                .vmSN(vmSN);
        if (MobileOperationEnum.POWER_ON.equals(operation)) {
            builder.phoneSN(target.getConIdx().toString());
        }

        log.info("使用盒子实时设备信息执行操作, operation={}, deviceId={}, deviceIp={}, phoneSN={}, vmSN={}",
                operation, mobileDevice.getDeviceId(), mobileDevice.getDeviceIp(),
                MobileOperationEnum.POWER_ON.equals(operation) ? target.getConIdx() : null, vmSN);
        return AiboxResolveResult.ok(builder.build());
    }

    /**
     * 严格确认盒子侧确实没有这台设备（仅供关机幂等判定使用）。
     *
     * <p>{@link AiBoxL02Client#devices_AiBox} 在盒子 info 回包失败时会静默降级成空列表，
     * 空列表与「盒子上确实没有这台设备」无法区分。若直接按本批次快照判关机，会把
     * 「盒子读不到」误判成「已关机」，导致平台把仍在运行的设备写成离线。
     * 所以这里用一次严格读取（回包失败直接抛异常）复核：只有 info 成功返回、
     * 且列表里仍然没有该 phoneSN，才认为设备已不在盒子上。</p>
     *
     * @return true 表示可按"已关机"处理；读取失败或无法判定时返回 false（保持原有报错）
     */
    private boolean isAbsentFromBox(DeviceNodeArmInfoDTO mobileDevice) {
        if (mobileDevice.getConIdx() == null || StrUtil.isBlank(mobileDevice.getNodeIp())) {
            // 没有 phoneSN / nodeIp 时无从定位，不做幂等推断
            return false;
        }
        try {
            List<DeviceVo> devices = aiBoxL02Client.devices_AiBoxStrict(mobileDevice.getNodeIp());
            return devices.stream().noneMatch(device -> Objects.equals(device.getConIdx(), mobileDevice.getConIdx()));
        } catch (Exception e) {
            log.warn("关机幂等复核盒子实况失败, 不按已关机处理, deviceId={}, phoneSN={}, nodeIp={}: {}",
                    mobileDevice.getDeviceId(), mobileDevice.getConIdx(), mobileDevice.getNodeIp(), e.getMessage());
            return false;
        }
    }

    /**
     * 解析 AIBOX 操作的结果封装，三态：
     * <ul>
     *     <li>{@link #ok(AIBOXOperation)}：operation 非空，继续下发盒子指令</li>
     *     <li>{@link #fail(String)}：failReasonKey 非空，调用方写入响应 ex 并计入 failIds</li>
     *     <li>{@link #noop()}：目标状态已达成（如已关机再点关机），按幂等成功处理，
     *         不下发指令、不计入失败</li>
     * </ul>
     * 使用纯 Java 编写以避免 Lombok 注解处理器不处理同文件嵌套类的问题。
     */
    private static final class AiboxResolveResult {
        private final AIBOXOperation operation;
        private final String failReasonKey;
        private final boolean noop;

        private AiboxResolveResult(AIBOXOperation operation, String failReasonKey, boolean noop) {
            this.operation = operation;
            this.failReasonKey = failReasonKey;
            this.noop = noop;
        }

        static AiboxResolveResult ok(AIBOXOperation op) {
            return new AiboxResolveResult(op, null, false);
        }

        static AiboxResolveResult fail(String key) {
            return new AiboxResolveResult(null, key, false);
        }

        /** 目标状态已达成，无需下发指令，按成功返回。 */
        static AiboxResolveResult noop() {
            return new AiboxResolveResult(null, null, true);
        }

        AIBOXOperation getOperation() {
            return operation;
        }

        String getFailReasonKey() {
            return failReasonKey;
        }

        boolean isNoop() {
            return noop;
        }
    }

    /**
     * 制作 imei
     *
     * @param mobileDevice
     * @return
     */
    private String makeImei(MobileRunStatusDTO mobileDevice) {
        String imei = null;
        try {
            Map<String, String> deviceConfigInfo = DeviceClient.getDeviceConfigInfo(mobileDevice.getDeviceIp(), null);
            imei = deviceConfigInfo.get(AdbDeviceEnum.COMMAND_DEVICE_IMEI.getAdbKey());
        } catch (IOException e) {
            log.error("adb获取设备信息失败：", e);
        }

        if (StrUtil.isBlank(imei)) {
            imei = mobileDevice.getImei();
        }

        if (StrUtil.isBlank(imei)) {
            imei = genarateImei();
        }
        return imei;
    }

    /**
     * 发送到延迟队列，延迟修改 imei
     *
     * @param deviceClient
     * @param mobileDevice
     * @param finalImei
     */
    private void sendQueue(DeviceClient deviceClient, MobileRunStatusDTO mobileDevice, String finalImei) {
        try {
            log.info("【{}】尝试设置 imei 码", mobileDevice.getProxyIp() + ":" + mobileDevice.getDevicePort());
            deviceClient.setProp(mobileDevice.getProxyIp(), mobileDevice.getDevicePort(), "ro.ril.oem.imei", finalImei);
            String[] imeiAssembly = AndroidConfigImei.separate(finalImei);
            androidConfigImeiService.lambdaUpdate().eq(AndroidConfigImei::getTenant, "guyuan")
                    .eq(AndroidConfigImei::getTac, imeiAssembly[0])
                    .eq(AndroidConfigImei::getFac, imeiAssembly[1])
                    .eq(AndroidConfigImei::getSnr, imeiAssembly[2])
                    .eq(AndroidConfigImei::getSp, imeiAssembly[3])
                    .set(AndroidConfigImei::getStatus, ImeiStatusEnum.DISSEIZIN.name())
                    .update();
        } catch (IOException e) {
            log.error("设置 IMEI 失败", e);
            throw new RuntimeException(e);
        } finally {
            String deviceLock = DEVICE_PREFIX.concat(mobileDevice.getId().toString().concat(LOCK));
            if (redisUtil.hasKey(deviceLock)) {
                redisUtil.del(deviceLock);
            }
        }

//        delayQueue.write(mobileDevice.getProxyIp() + ":" + mobileDevice.getDevicePort(), (item) -> {
//        });
    }

    /**
     * 生成 IMEI 码
     *
     * @return
     */
    private String genarateImei() {

        AndroidConfigImei one = androidConfigImeiService.lambdaQuery()
                .eq(AndroidConfigImei::getTenant, "guyuan")
                .eq(AndroidConfigImei::getStatus, ImeiStatusEnum.LEISURE.name())
                .orderByAsc(AndroidConfigImei::getSnr)
                .last("limit 1")
                .one();
        // StrUtil.format("86644005{}6", RandomUtil.randomNumbers(6));
        return one.getImei();
    }

    /**
     * 更新手机设备
     *
     * @param operation
     * @param mobileDevice
     */
    private void updateMobileDevice(MobileOperationEnum operation, DeviceNodeArmInfoDTO mobileDevice) {
        DeviceStateEnum deviceState = DeviceStateEnum.operaConvert(operation.name());
        mobileDevice.setDeviceStatus(deviceState);
        this.update(Wrappers.lambdaUpdate(MobileDevice.class)
                .set(StrUtil.isNotBlank(mobileDevice.getDeviceIp()), MobileDevice::getDeviceIp, mobileDevice.getDeviceIp())
                .set(StrUtil.isNotBlank(mobileDevice.getDeviceCode()), MobileDevice::getDeviceCode, mobileDevice.getDeviceCode())
                .set(mobileDevice.getWsPort() != null && mobileDevice.getWsPort() > 0, MobileDevice::getWsPort, mobileDevice.getWsPort())
                .set(MobileDevice::getDeviceStatus, deviceState)
                .eq(MobileDevice::getId, mobileDevice.getDeviceId()));
    }

    /**
     * 异步变更镜像
     */
    private void asynChangeImg(DeviceNodeArmInfoDTO mobileDevice, Images imageInfo, Runnable runnable) {
        log.info("1 开始异步执行");
        log.info("设备数据：{}", JSONUtil.toJsonStr(mobileDevice));
        log.info("镜像数据：{}", JSONUtil.toJsonStr(imageInfo));
        CompletableFuture.runAsync(() -> {
                    try {
                        log.info("2 尝试修改 daemon.json 并重新加载（systemctl daemon-reload）");
                        DeviceClient deviceClient = new DeviceClient();
                        deviceClient.daemonAppend(mobileDevice.getNodeIp());

                        log.info("3 拉取对应版本的镜像");
                        ExecResult execResult = deviceClient.pullImages(mobileDevice.getNodeIp(), imageInfo.getImgName(), imageInfo.getImgVersion());
                        if (!execResult.getStates()) {
                            log.error("拉取镜像失败：{}", execResult.getResult());
                            throw new BusinessException(execResult.getResult());
                        }

                        log.info("4 停止并移出对应的容器");
                        ContainerClient containerClient = new ContainerClient();
                        ExecResult stop = containerClient.stop(mobileDevice);
                        if (!stop.getStates()) {
                            log.error("无法停止并移出容器:{}", stop.getResult());
                            throw new BusinessException(execResult.getResult());
                        }
//            containerClient.rm(mobileDevice.getNodeId(), mobileDevice.getDeviceCode());
                        log.info("5 指定镜像启动容器");
                        Map<String, Integer> countor = deviceClient.countNum(Arrays.asList(mobileDevice.getNodeIp()));
                        log.info("容器统计：{}", countor);

                        Integer num = countor.get(mobileDevice.getNodeIp());

                        log.info("5 开始启动");
                        ExecResult run = new ExecResult(false);
                        String imagesName = imageInfo.getImgName() + ":" + imageInfo.getImgVersion();
                        log.info("imagesName : {}", imagesName);
                        log.info("network : {}", network);
                        log.info("当前计数加一前的值 : {}", num);
                        num += 1;
                        log.info("当前计数加一后的值 : {}", num);
                        run = containerClient.runForScript(mobileDevice.getDeviceIp(), mobileDevice.getNodeIp(),
                                imagesName, num);
                        if (!run.getStates()) {
                            log.error("容器启动失败：{}", run.getResult());
                            throw new BusinessException(run.getResult());
                        }
                        log.info("6 更新设备记录");
                        // 执行成功docker响应的容器id在第三行
                        log.info("deviceCode:{}", run.getLineResult().get(2));
                        this.lambdaUpdate()
                                .eq(MobileDevice::getId, mobileDevice.getDeviceId())
                                .set(MobileDevice::getDeviceCode, run.getLineResult().get(2))
                                .set(MobileDevice::getDeviceStatus, DeviceStateEnum.ONLINE.name())
                                .set(MobileDevice::getImageId, imageInfo.getImgId())
                                .set(MobileDevice::getSystemImageSrc, imageInfo.getImgName() + ":" + imageInfo.getImgVersion())
                                .update();
                    } catch (Exception e) {
                        log.error("异步执行异常,{}", e.getMessage());
                        log.error("异常详情,{}", JSONUtil.toJsonStr(e));
                        e.printStackTrace();
                    }
                }, threadPool).thenRun(runnable)
                .exceptionally(throwable -> {
                    log.error("修改设备镜像失败");
                    return null;
                });
    }


    @Override
    public KeyValue<Integer, Integer> installApkToDevices(InstallApkToDevicesParam param) {
        log.info("服务层入参信息：【{}】", JSON.toJSONString(param));
        // 入口处先重置上次未完成的 INSTALLING 记录，防止进程崩溃后状态永久卡死
        // 筛选：本批次涉及的设备中，30 分钟前仍卡在 INSTALLING 状态的记录（视为上次崩溃遗留）
        Date resetThreshold = new Date(System.currentTimeMillis() - 30 * 60 * 1000);
        List<InstallRecord> staleRecords = recordService.list(
                new LambdaQueryWrapper<InstallRecord>()
                        .eq(InstallRecord::getInstallResult, InstallStatusEnum.INSTALLING.getCode())
                        .lt(InstallRecord::getInstallTime, resetThreshold)
                        .in(InstallRecord::getDeviceId, param.getDeviceIds())
        );
        if (!staleRecords.isEmpty()) {
            log.warn("检测到 {} 条上次未完成的安装记录（INSTALLING 超过 30 分钟），开始自动重置", staleRecords.size());
            staleRecords.forEach(r -> {
                r.setInstallResult(InstallStatusEnum.UNLOADED.getCode());
                r.setAdbMsg("上次安装未完成，已自动重置");
            });
            recordService.updateBatchById(staleRecords);
            log.info("超时未完成的安装记录已自动重置完成");
        }
        List<MobileAppInstallRecordDTO> mobileAppInstallRecordDTOS = mobileDeviceMapper.selectInstallRecordByDeviceIdAndAppId(param.getDeviceIds(), null
                , param.getPackageName());

        // 用 ConcurrentHashMap 替代 ArrayList，支持多线程并发按 deviceId 安全更新记录
        ConcurrentHashMap<Long, InstallRecord> recordMap = new ConcurrentHashMap<>();
        mobileAppInstallRecordDTOS.forEach(dto -> {
            InstallRecord installRecord = new InstallRecord();
            installRecord.setInstallType(param.getInstallType());
            installRecord.setDeviceId(dto.getDeviceId());
            installRecord.setInstallResult(InstallStatusEnum.INSTALLING.getCode());
            installRecord.setAppName(param.getAppName());
            installRecord.setAppVersion(param.getAppVersion());
            installRecord.setPackageName(param.getPackageName());
            installRecord.setInstallTime(new Date());
            installRecord.setAppId(param.getAppId());
            installRecord.setId(dto.getRecordId());
            recordMap.put(dto.getDeviceId(), installRecord);
        });
        // 先把所有记录标为 INSTALLING 入库（保留原行为）
        if (recordService.saveOrUpdateBatch(new ArrayList<>(recordMap.values())))
            log.info("安装中状态已更新：【{}】", JSON.toJSONString(recordMap.values()));

        // 用 AtomicInteger 替代 KeyValue 的非原子计数，支持多线程并发 +1 不丢更新
        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger failCount = new AtomicInteger(0);

        // ============ 多线程并发安装（并发度 10，单台 10min 超时） ============
        // 注意：ADB server 是单实例，并发度过高会拖垮 daemon；10 是保守安全值
        // jar 内脚本的并发安全（wget 缓存复用、temp_unzip_dir 防撞名等）由 callfans-tools 团队保证
        int concurrency = 10;
        ExecutorService pool = Executors.newFixedThreadPool(concurrency,
                r -> {
                    Thread t = new Thread(r, "apk-install-pool-" + System.currentTimeMillis());
                    t.setDaemon(true);
                    return t;
                });
        List<CompletableFuture<Void>> futures = new ArrayList<>();
        // ============ 云机（chip_code = CLOUD_PHONE）单独走云平台安装接口 ============
        // 云机跑在云平台的容器里，本地「下 APK → adb install」那套对云机不适用，
        // 这里先把云机的平台编号收集起来，循环结束后整批提交给云平台安装
        Map<Long, CloudDeviceInfoDTO> cloudDeviceMap = loadCloudDeviceMap(param.getDeviceIds());
        // 云机编号 → 设备 ID（平台不接受重复的云机编号，用 LinkedHashMap 去重）
        Map<String, Long> cloudPhoneCodeMap = new LinkedHashMap<>();
        for (MobileAppInstallRecordDTO datum : mobileAppInstallRecordDTOS) {
            // 离线设备：主线程串行处理，不入并发池
            if (DeviceStateEnum.OFFLINE.name().equals(datum.getDeviceStatus())) {
                log.info("该设备：【{}】当前状态不在线，操作跳过", datum.getDeviceId());
                failCount.incrementAndGet();
                InstallRecord r = recordMap.get(datum.getDeviceId());
                if (r != null) {
                    r.setInstallResult(InstallStatusEnum.UNLOADED.getCode());
                    r.setAdbMsg("设备不在线，无法安装");
                }
                continue;
            }
            // 云机：收集平台云机编号，循环结束后统一走云平台安装
            CloudDeviceInfoDTO cloudDevice = cloudDeviceMap.get(datum.getDeviceId());
            if (cloudDevice != null && ArmChipEnum.CLOUD_PHONE.equals(cloudDevice.getChip())) {
                if (StrUtil.isBlank(cloudDevice.getDeviceCode())) {
                    log.warn("云机设备【{}】缺少平台云机编号，无法安装", datum.getDeviceId());
                    failCount.incrementAndGet();
                    InstallRecord r = recordMap.get(datum.getDeviceId());
                    if (r != null) {
                        r.setInstallResult(InstallStatusEnum.UNLOADED.getCode());
                        r.setAdbMsg("云机缺少平台编号，无法安装");
                    }
                    continue;
                }
                cloudPhoneCodeMap.put(cloudDevice.getDeviceCode(), datum.getDeviceId());
                continue;
            }
            // 在线设备：丢进并发池
            futures.add(CompletableFuture.runAsync(() -> {
                com.gy.android.cmdexec.ExecResult execResult = null;
                try {
                    // 安装脚本要的是可下载的地址，库里存的是对象存储里的对象名，这里现签一个临时地址
                    String apkUrl = resolveApkDownloadUrl(param.getApkPath(), param.getAppFullName());
                    execResult = ExecLocal.execCommand(
                            new ApkUrlInstallCmd(apkUrl, datum.getDeviceIp(), param.getAppFullName()));
                    log.info("execResult：{}|{}|{}|", execResult.getStates(), execResult.getResult(), execResult.getLineResult());
                    if (execResult.getStates()) {
                        successCount.incrementAndGet();
                        // 安装成功后再补授权：-g 只覆盖 Android 6~12，
                        // Android 13+ 的 READ_MEDIA_* / POST_NOTIFICATIONS 与特殊权限需单独授予。
                        // 授权失败只记日志，不改变安装结果与计数。
                        if (AppPermissionGrantService.shouldGrant(param.getAutoGrantPermission(), true)) {
                            // adb -s 按 adb devices 的序列号精确匹配，库里存纯 IP，必须补端口
                            appPermissionGrantService.grantForDeviceIps(
                                    List.of(toAdbTarget(datum.getDeviceIp(), datum.getPort())),
                                    param.getPackageName());
                        }
                    } else {
                        failCount.incrementAndGet();
                    }
                    updateInstallRecord(recordMap, datum, execResult);
                } catch (IOException e) {
                    log.error("节点：【{}】设备IP：【{}:{}】，安装【{}】失败，失败原因：{}", datum.getNodeCode(),
                            datum.getNodeAddress(), datum.getPort(), param.getPackageName(), e.getMessage());
                    failCount.incrementAndGet();
                    markInstallFailed(recordMap, datum.getDeviceId(), "安装失败：" + errMsg(e));
                } catch (Exception e) {
                    // 业务异常（如安装包下载地址签发失败）必须就地消化，
                    // 否则会冒泡到 exceptionally 里被误报成「安装超时」
                    log.error("设备【{}】安装【{}】失败，失败原因：{}", datum.getDeviceId(), param.getPackageName(), errMsg(e), e);
                    failCount.incrementAndGet();
                    markInstallFailed(recordMap, datum.getDeviceId(), "安装失败：" + errMsg(e));
                }
            }, pool).orTimeout(10, TimeUnit.MINUTES).exceptionally(ex -> {
                // 业务异常已在上面就地处理，走到这里的只剩超时（或任务被意外中断）
                boolean timeout = ex instanceof TimeoutException || ex.getCause() instanceof TimeoutException;
                String reason = timeout ? "安装超时（10min），设备可能离线或 adb 无响应"
                        : "安装任务异常中断：" + errMsg(ex);
                log.error("设备【{}】安装失败：{}", datum.getDeviceId(), reason, ex);
                failCount.incrementAndGet();
                markInstallFailed(recordMap, datum.getDeviceId(), reason);
                return null;
            }));
        }
        // 云机安装：整批提交给云平台（内部含上传安装包、任务受理、轮询任务终态）
        if (!cloudPhoneCodeMap.isEmpty()) {
            futures.add(CompletableFuture.runAsync(
                    () -> installToCloudPhones(new ArrayList<>(cloudPhoneCodeMap.keySet()), cloudPhoneCodeMap,
                            param, recordMap, successCount, failCount), pool)
                    .exceptionally(ex -> {
                        log.error("云机安装应用异常：{}", ex.getMessage());
                        return null;
                    }));
        }
        // 等待所有并发任务完成
        CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).join();
        pool.shutdown();

        // 收尾：组装 KeyValue 返回，并发任务期间已更新 recordMap，这里批量入库 + 发通知
        List<InstallRecord> records = new ArrayList<>(recordMap.values());
        KeyValue<Integer, Integer> installResult = new KeyValue<>(failCount.get(), successCount.get());
        log.info("软件安装结果：成功 {} 台，失败 {} 台。详情：【{}】", successCount.get(), failCount.get(), JSON.toJSONString(records));
        if (!records.isEmpty() && recordService.updateBatchById(records)) {
            log.info("[异步安装] 设备安装记录更新完成，开始按条通知 userId={}", param.getUserId());
            String userId = param.getUserId();
            // 构建 deviceId → deviceIp 映射，InstallRecord 本身无 deviceIp 字段
            java.util.Map<Long, String> deviceIpMap = new java.util.HashMap<>();
            for (MobileAppInstallRecordDTO dto : mobileAppInstallRecordDTOS) {
                if (dto.getDeviceId() != null) {
                    deviceIpMap.put(dto.getDeviceId(), dto.getDeviceIp());
                }
            }
            for (InstallRecord record : records) {
                boolean success = InstallStatusEnum.INSTALLED.getCode().equals(record.getInstallResult());
                NotifyScene scene = success ? NotifyScene.APK_INSTALL_SUCCESS : NotifyScene.APK_INSTALL_FAILED;
                String adbMsg = StrUtil.isNotBlank(record.getAdbMsg()) ? record.getAdbMsg() : "";
                String deviceIp = deviceIpMap.getOrDefault(record.getDeviceId(), "");
                // 标题带设备IP，前端一眼定位是哪台设备
                String title = "软件安装-" + (StrUtil.isNotBlank(deviceIp) ? deviceIp : record.getDeviceId());
                // 简介带软件名 + 结果
                String desc = String.format("软件：%s %s", record.getAppName(), scene.getResultText());
                String content = record.getAppName().concat("-").concat(adbMsg);
                Map<String, Object> payload = new HashMap<>();
                payload.put("appId", param.getAppId());
                payload.put("appName", record.getAppName());
                payload.put("deviceId", record.getDeviceId());
                payload.put("deviceIp", deviceIp);
                payload.put("packageName", param.getPackageName());
                payload.put("installResult", record.getInstallResult());
                payload.put("async", true);
                notifyFacade.notify(scene, userId, title, desc, content, payload);
            }
        }
        return installResult;
    }

    /**
     * 拼出 adb 的 {@code -s} 目标（{@code ip:port}）。
     * <p>库里的 {@code device_ip} 是纯 IP，端口单独存在 {@code device_port}；
     * adb 的 {@code -s} 按 {@code adb devices} 列出的序列号精确匹配，
     * 只传纯 IP 会命中不到已连接的 {@code ip:5555} 设备。
     * <p>IP 为空或已带端口时原样返回（后者兼容历史脏数据）。
     */
    private static String toAdbTarget(String deviceIp, String port) {
        if (StrUtil.isBlank(deviceIp)) {
            return "";
        }
        if (deviceIp.contains(":")) {
            return deviceIp;
        }
        return StrUtil.isBlank(port) ? deviceIp + ":5555" : deviceIp + ":" + port;
    }

    /**
     * 线程安全的安装记录更新方法（替代旧的 getInstallRecord）
     * 使用 ConcurrentHashMap 按 deviceId 直接定位记录，避免多线程下 ArrayList 的并发修改问题
     */
    private void updateInstallRecord(ConcurrentHashMap<Long, InstallRecord> recordMap,
                                      MobileAppInstallRecordDTO datum,
                                      com.gy.android.cmdexec.ExecResult execResult) {
        InstallRecord installRecord = recordMap.get(datum.getDeviceId());
        if (installRecord == null) {
            return;
        }
        installRecord.setInstallResult(Objects.isNull(execResult) ? InstallStatusEnum.UNLOADED.getCode() :
                execResult.getStates() ? InstallStatusEnum.INSTALLED.getCode() : InstallStatusEnum.UNLOADED.getCode());
        installRecord.setAdbMsg(Objects.isNull(execResult) ? "安装失败，请排查日志" : execResult.getStates().toString());
        recordMap.put(datum.getDeviceId(), installRecord);
    }

    /**
     * 标记单台设备安装失败并写入失败原因。
     * <p>统一收口在这里，避免各处抛异常的地方文案不一致。
     *
     * @param recordMap 安装记录（按设备 ID）
     * @param deviceId  设备 ID
     * @param message   失败原因
     */
    private void markInstallFailed(ConcurrentHashMap<Long, InstallRecord> recordMap, Long deviceId, String message) {
        InstallRecord record = recordMap.get(deviceId);
        if (record == null) {
            return;
        }
        record.setInstallResult(InstallStatusEnum.UNLOADED.getCode());
        record.setAdbMsg(message);
    }

    /**
     * 取异常的可读信息，避免 message 为空时打出 null。
     *
     * @param e 异常
     * @return 可读原因
     */
    private String errMsg(Throwable e) {
        if (e == null) {
            return "未知异常";
        }
        return StrUtil.blankToDefault(e.getMessage(), e.getClass().getSimpleName());
    }

    /**
     * 给云机安装应用。
     * <p>
     * 云机跑在云平台的容器里，本地「下 APK → adb install」那套不适用，
     * 这里走云 IaaS 开放平台的应用安装接口：安装包先上传成云端租户文件，
     * 再按租户文件编号让云机批量安装。
     *
     * @param phoneCodes    云机编号集合
     * @param phoneCodeMap  云机编号 → 设备 ID
     * @param param         安装参数
     * @param recordMap     安装记录（按设备 ID）
     * @param successCount  成功计数
     * @param failCount     失败计数
     */
    private void installToCloudPhones(List<String> phoneCodes,
                                      Map<String, Long> phoneCodeMap,
                                      InstallApkToDevicesParam param,
                                      ConcurrentHashMap<Long, InstallRecord> recordMap,
                                      AtomicInteger successCount,
                                      AtomicInteger failCount) {
        log.info("开始给云机安装应用，云机数量：【{}】，安装包：【{}】", phoneCodes.size(), param.getPackageName());
        Map<String, CloudInstallOutcome> outcomes;
        try {
            outcomes = cloudPhoneAppInstallService.install(phoneCodes, param.getApkPath(), param.getAppFullName());
        } catch (Exception e) {
            log.error("云机安装应用失败，云机编号集合：【{}】", phoneCodes, e);
            outcomes = new HashMap<>();
            for (String phoneCode : phoneCodes) {
                outcomes.put(phoneCode, CloudInstallOutcome.fail("云平台安装失败：" + e.getMessage()));
            }
        }
        for (Map.Entry<String, CloudInstallOutcome> entry : outcomes.entrySet()) {
            Long deviceId = phoneCodeMap.get(entry.getKey());
            if (deviceId == null) {
                continue;
            }
            CloudInstallOutcome outcome = entry.getValue();
            if (outcome.isSuccess()) {
                successCount.incrementAndGet();
            } else {
                failCount.incrementAndGet();
            }
            InstallRecord record = recordMap.get(deviceId);
            if (record == null) {
                continue;
            }
            record.setInstallResult(outcome.isSuccess() ? InstallStatusEnum.INSTALLED.getCode()
                    : InstallStatusEnum.UNLOADED.getCode());
            record.setAdbMsg(outcome.getMessage());
            recordMap.put(deviceId, record);
        }
    }

    /**
     * 取安装包的下载地址。
     * <p>
     * 安装脚本（{@code download_and_install_apk.sh}）要的是一个能 wget 的地址，
     * 而上传记录里存的是对象存储里的对象名，这里按需现签一个临时地址。
     * <ul>
     *     <li>本来就是 http(s) 地址：直接用；</li>
     *     <li>是对象名：签发临时地址；</li>
     *     <li>对象不存在时再试应用包文件名（老数据里文件名就是对象名）。</li>
     * </ul>
     *
     * @param apkPath     安装包地址（下载地址或对象名）
     * @param appFullName 安装包文件名（对象名）
     * @return 可下载地址
     */
    private String resolveApkDownloadUrl(String apkPath, String appFullName) {
        if (StrUtil.isNotBlank(apkPath) && (apkPath.startsWith("http://") || apkPath.startsWith("https://"))) {
            return apkPath;
        }
        String objectName = apkPath;
        if (StrUtil.isNotBlank(objectName) && !objectExists(objectName) && StrUtil.isNotBlank(appFullName)
                && objectExists(appFullName)) {
            // 老数据里 apk_file_path 存的不是对象名，用文件名兜底
            objectName = appFullName;
        }
        if (StrUtil.isBlank(objectName)) {
            throw new BusinessException("安装包地址为空，无法安装");
        }
        try {
            return ossUtil.getPresignedObjectUrl(apkBucket, objectName, APK_URL_EXPIRE_SECONDS);
        } catch (Exception e) {
            log.error("签发安装包下载地址失败，对象名：{}", objectName, e);
            throw new BusinessException("安装包下载地址生成失败：" + e.getMessage());
        }
    }

    /**
     * 对象存储里有没有这个对象。
     *
     * @param objectName 对象名
     * @return 存在返回 true
     */
    private boolean objectExists(String objectName) {
        try {
            return ossUtil.isObjectExist(apkBucket, objectName);
        } catch (Exception e) {
            log.warn("查询安装包对象是否存在失败，对象名：{}", objectName, e);
            return false;
        }
    }

    /**
     * 查设备的芯片类型与云机编号。
     * <p>
     * 以数据库里「设备 → 所属服务器」的芯片类型为准（{@code mobile_arm_server.chip_code = CLOUD_PHONE}），
     * 不依赖前端传的 chipCode，避免前端漏传时把云机当普通盒子处理。
     *
     * @param deviceIds 设备 ID 集合
     * @return 设备 ID → 云机信息
     */
    private Map<Long, CloudDeviceInfoDTO> loadCloudDeviceMap(List<String> deviceIds) {
        if (CollUtil.isEmpty(deviceIds)) {
            return Map.of();
        }
        List<CloudDeviceInfoDTO> cloudDevices = mobileDeviceMapper.selectCloudDevices(deviceIds);
        if (CollUtil.isEmpty(cloudDevices)) {
            return Map.of();
        }
        Map<Long, CloudDeviceInfoDTO> deviceMap = new HashMap<>();
        for (CloudDeviceInfoDTO cloudDevice : cloudDevices) {
            if (cloudDevice.getDeviceId() != null) {
                deviceMap.putIfAbsent(cloudDevice.getDeviceId(), cloudDevice);
            }
        }
        return deviceMap;
    }


    @Override
    public KeyValue<Integer, Integer> unloadApkToDevices(UnloadApkToDevicesParam param) {
        // 1. 参数校验
        if (CollUtil.isEmpty(param.getDeviceIds())) {
            throw new BusinessException("设备编号不可为空");
        }
        String packageName = param.getPackageName();
        Long appId = null;
        if (StrUtil.isNotBlank(param.getAppId())) {
            try {
                appId = Long.valueOf(param.getAppId());
            } catch (NumberFormatException e) {
                log.warn("appId 非数字格式: {}", param.getAppId());
            }
        }
        if (StrUtil.isBlank(packageName) && appId == null) {
            throw new BusinessException("packageName 与 appId 不能同时为空");
        }

        // 2. 优先用 packageName 直接按设备卸载（不依赖 DB 安装记录表）；
        //    packageName 为空时回退通过 appId 查安装记录表补全包名（兼容老调用方）
        List<MobileAppInstallRecordDTO> dtos;
        if (StrUtil.isNotBlank(packageName)) {
            List<MobileDevice> devices = this.listByIds(param.getDeviceIds());
            dtos = devices.stream().map(d -> {
                MobileAppInstallRecordDTO dto = new MobileAppInstallRecordDTO();
                dto.setDeviceId(d.getId());
                dto.setDeviceIp(d.getDeviceIp());
                dto.setDeviceStatus(d.getDeviceStatus());
                dto.setPackageName(packageName);
                dto.setPort(d.getDevicePort());
                dto.setNodeCode(d.getNodeIp());
                return dto;
            }).collect(Collectors.toList());
        } else {
            dtos = mobileDeviceMapper.selectInstallRecordByDeviceIdAndAppId(param.getDeviceIds(), appId, null);
        }

        // 3. 空结果处理：避免误判成功
        if (CollUtil.isEmpty(dtos)) {
            log.warn("未找到可卸载的应用记录, deviceIds:{}, appId:{}, packageName:{}",
                    param.getDeviceIds(), param.getAppId(), packageName);
            return new KeyValue<>(param.getDeviceIds().size(), 0);
        }

        // 4. 执行卸载
        List<InstallRecord> records = new ArrayList<>();
        // 每条的单独结果：用于按条拆分通知（success / fail 分场景）
        List<UnloadResultItem> resultItems = new ArrayList<>();
        KeyValue<Integer, Integer> installResult = new KeyValue<>(0, 0);
        // 云机（chip_code = CLOUD_PHONE）跑在云平台容器里，本地「adb uninstall」对云机不适用，
        // 云机统一走云平台卸载接口，这里先把云机挑出来，最后整批提交
        Map<Long, CloudDeviceInfoDTO> cloudDeviceMap = loadCloudDeviceMap(param.getDeviceIds());
        // 云机编号 → 待卸载的设备信息（平台不接受重复的云机编号，用 LinkedHashMap 去重）
        Map<String, MobileAppInstallRecordDTO> cloudPhoneMap = new LinkedHashMap<>();
        // 设备 ID → 安装记录编号，卸载后要回写记录
        Map<Long, Long> recordIdMap = loadInstallRecordIds(param.getDeviceIds(), packageName, dtos);
        for (MobileAppInstallRecordDTO dto : dtos) {
            String failReason = null;
            ExecResult execResult = null;
            boolean success = false;
            CloudDeviceInfoDTO cloudDevice = cloudDeviceMap.get(dto.getDeviceId());
            boolean cloudPhone = cloudDevice != null && ArmChipEnum.CLOUD_PHONE.equals(cloudDevice.getChip());
            // 云机在线状态由平台判断，离线时平台会明确拒绝，这里不提前跳过
            if (!cloudPhone && DeviceStateEnum.OFFLINE.name().equals(dto.getDeviceStatus())) {
                log.info("[异步卸载] 该设备：【{}】当前状态不在线，操作跳过", dto.getDeviceId());
                failReason = "设备非在线状态";
                installResult.setKey(installResult.getKey() + 1);
                continue;
            }
            if (StringUtils.isEmpty(dto.getPackageName())) {
                log.info("[异步卸载] 该设备无安装记录，result:[{}]", dto.getDeviceId());
                failReason = "设备无此应用安装记录";
                installResult.setKey(installResult.getKey() + 1);
                continue;
            }
            if (cloudPhone) {
                if (StrUtil.isBlank(cloudDevice.getDeviceCode())) {
                    log.warn("[异步卸载] 云机设备【{}】缺少平台云机编号，无法卸载", dto.getDeviceId());
                    failReason = "云机缺少平台编号，无法卸载";
                    installResult.setKey(installResult.getKey() + 1);
                    continue;
                }
                // 云机：收集平台云机编号，循环结束后统一走云平台卸载
                cloudPhoneMap.put(cloudDevice.getDeviceCode(), dto);
                continue;
            }
            try {
                execResult = new AppClient().uninstallPackage(dto.getDeviceIp(), dto.getPort(), dto.getPackageName());
                // execResult.getStates() = true 代表 adb 返回成功，视为卸载成功
                success = execResult != null && execResult.getStates();
                if (success) {
                    installResult.setValue(installResult.getValue() + 1);
                } else {
                    failReason = (execResult != null && StrUtil.isNotBlank(execResult.getResult()))
                            ? execResult.getResult() : "卸载失败，请排查日志";
                    installResult.setKey(installResult.getKey() + 1);
                }
            } catch (IOException | IllegalAccessException e) {
                log.error("[异步卸载] 节点：【{}】设备IP：【{}:{}】，卸载【{}】失败，失败原因：{}",
                        dto.getNodeCode(), dto.getDeviceIp(), dto.getPort(), param.getAppName(), e.getMessage());
                failReason = "设备卸载应用失败：" + e.getMessage();
                installResult.setKey(installResult.getKey() + 1);
            }
            // 写 InstallRecord（success 或失败都写 unload 记录，统一 UNLOADED，附加 adbMsg 表明原因）
            if (success || failReason != null) {
                InstallRecord installRecord = new InstallRecord();
                installRecord.setId(dto.getRecordId() != null ? dto.getRecordId() : recordIdMap.get(dto.getDeviceId()));
                installRecord.setUnloadTime(new Date());
                installRecord.setInstallResult(InstallStatusEnum.UNLOADED.getCode());
                installRecord.setAdbMsg(success
                        ? (execResult != null && StrUtil.isNotBlank(execResult.getResult()) ? execResult.getResult() : "卸载成功")
                        : failReason);
                records.add(installRecord);
                resultItems.add(new UnloadResultItem(dto.getRecordId(), String.valueOf(dto.getDeviceId()),
                        dto.getDeviceIp(), dto.getPackageName(), param.getAppName(), success,
                        success ? installRecord.getAdbMsg() : failReason));
            }
        }
        // 云机卸载：整批提交给云平台（内部含任务受理、轮询任务终态）
        if (!cloudPhoneMap.isEmpty()) {
            unloadFromCloudPhones(cloudPhoneMap, recordIdMap, param, records, resultItems, installResult);
        }
        log.info("[异步卸载] 软件卸载结果：【{}】", JSON.toJSONString(records));
        if (!records.isEmpty() && recordService.updateBatchById(records)) {
            log.info("[异步卸载] 软件卸载更新完成，开始按条通知 userId={}", param.getUserId());
            String userId = param.getUserId();
            for (UnloadResultItem item : resultItems) {
                NotifyScene scene = item.success ? NotifyScene.APK_UNINSTALL_SUCCESS : NotifyScene.APK_UNINSTALL_FAILED;
                String appName = item.appName == null ? item.packageName : item.appName;
                String content = appName.concat("-").concat(item.msg == null ? "" : item.msg);
                // 标题带设备IP
                String title = "软件卸载-" + (StrUtil.isNotBlank(item.deviceIp) ? item.deviceIp : item.deviceId);
                // 简介带软件名 + 结果
                String desc = String.format("软件：%s %s", appName, scene.getResultText());
                Map<String, Object> payload = new HashMap<>();
                payload.put("appId", param.getAppId());
                payload.put("appName", item.appName);
                payload.put("deviceId", item.deviceId);
                payload.put("deviceIp", item.deviceIp);
                payload.put("packageName", item.packageName);
                payload.put("async", true);
                notifyFacade.notify(scene, userId, title, desc, content, payload);
            }
        }
        return installResult;
    }

    /**
     * 给云机卸载应用。
     * <p>
     * 云机跑在云平台的容器里，本地「adb uninstall」那套不适用，
     * 这里走云 IaaS 开放平台的应用卸载接口：按包名批量受理，再轮询任务终态。
     *
     * @param cloudPhoneMap 云机编号 → 设备信息
     * @param recordIdMap   设备 ID → 安装记录编号
     * @param param         卸载参数
     * @param records       安装记录（待落库）
     * @param resultItems   单条通知内容
     * @param installResult 成功 / 失败计数
     */
    private void unloadFromCloudPhones(Map<String, MobileAppInstallRecordDTO> cloudPhoneMap,
                                       Map<Long, Long> recordIdMap,
                                       UnloadApkToDevicesParam param,
                                       List<InstallRecord> records,
                                       List<UnloadResultItem> resultItems,
                                       KeyValue<Integer, Integer> installResult) {
        // 同一批云机的包名可能不同（按包名分批提交）
        Map<String, List<String>> phoneCodesByPackage = new LinkedHashMap<>();
        Map<String, MobileAppInstallRecordDTO> dtoByPhoneCode = new LinkedHashMap<>();
        for (Map.Entry<String, MobileAppInstallRecordDTO> entry : cloudPhoneMap.entrySet()) {
            String packageName = entry.getValue().getPackageName();
            phoneCodesByPackage.computeIfAbsent(packageName, k -> new ArrayList<>()).add(entry.getKey());
            dtoByPhoneCode.put(entry.getKey(), entry.getValue());
        }
        for (Map.Entry<String, List<String>> entry : phoneCodesByPackage.entrySet()) {
            String packageName = entry.getKey();
            List<String> phoneCodes = entry.getValue();
            Map<String, CloudUninstallOutcome> outcomes;
            try {
                outcomes = cloudPhoneAppUninstallService.uninstall(phoneCodes, packageName);
            } catch (Exception e) {
                log.error("云机卸载应用失败，云机编号集合：【{}】，包名：【{}】", phoneCodes, packageName, e);
                outcomes = new HashMap<>();
                for (String phoneCode : phoneCodes) {
                    outcomes.put(phoneCode, CloudUninstallOutcome.fail("云平台卸载失败：" + e.getMessage()));
                }
            }
            for (Map.Entry<String, CloudUninstallOutcome> outcomeEntry : outcomes.entrySet()) {
                String phoneCode = outcomeEntry.getKey();
                MobileAppInstallRecordDTO dto = dtoByPhoneCode.get(phoneCode);
                if (dto == null) {
                    continue;
                }
                CloudUninstallOutcome outcome = outcomeEntry.getValue();
                boolean success = outcome.isSuccess();
                if (success) {
                    installResult.setValue(installResult.getValue() + 1);
                } else {
                    installResult.setKey(installResult.getKey() + 1);
                }
                InstallRecord record = new InstallRecord();
                record.setId(dto.getRecordId() != null ? dto.getRecordId() : recordIdMap.get(dto.getDeviceId()));
                record.setUnloadTime(new Date());
                record.setInstallResult(InstallStatusEnum.UNLOADED.getCode());
                record.setAdbMsg(outcome.getMessage());
                records.add(record);
                resultItems.add(new UnloadResultItem(record.getId(), String.valueOf(dto.getDeviceId()),
                        dto.getDeviceIp(), packageName, param.getAppName(), success, outcome.getMessage()));
            }
        }
    }

    /**
     * 查设备上某个包的安装记录编号。
     * <p>
     * 卸载时要回写安装记录（状态改成 UNLOADED），按包名直接卸载的调用方拿不到记录编号，
     * 这里按「设备 + 包名」回查一次。
     *
     * @param deviceIds   设备 ID 集合
     * @param packageName 应用包名
     * @param dtos        已查出的安装记录（可能自带记录编号）
     * @return 设备 ID → 安装记录编号
     */
    private Map<Long, Long> loadInstallRecordIds(List<String> deviceIds, String packageName,
                                                 List<MobileAppInstallRecordDTO> dtos) {
        Map<Long, Long> recordIdMap = new HashMap<>();
        if (CollUtil.isNotEmpty(dtos)) {
            for (MobileAppInstallRecordDTO dto : dtos) {
                if (dto.getRecordId() != null) {
                    recordIdMap.putIfAbsent(dto.getDeviceId(), dto.getRecordId());
                }
            }
        }
        if (CollUtil.isEmpty(deviceIds) || StrUtil.isBlank(packageName)) {
            return recordIdMap;
        }
        List<MobileAppInstallRecordDTO> records =
                mobileDeviceMapper.selectInstallRecordByDeviceIdAndAppId(deviceIds, null, packageName);
        if (CollUtil.isEmpty(records)) {
            return recordIdMap;
        }
        for (MobileAppInstallRecordDTO record : records) {
            if (record.getRecordId() != null) {
                recordIdMap.putIfAbsent(record.getDeviceId(), record.getRecordId());
            }
        }
        return recordIdMap;
    }

    /** 卸载每台设备的单条通知用 DTO（内部用，不外传） */
    private static class UnloadResultItem {
        final Long recordId;
        final String deviceId;
        final String deviceIp;
        final String packageName;
        final String appName;
        final boolean success;
        final String msg;
        UnloadResultItem(Long recordId, String deviceId, String deviceIp, String packageName, String appName,
                         boolean success, String msg) {
            this.recordId = recordId;
            this.deviceId = deviceId;
            this.deviceIp = deviceIp;
            this.packageName = packageName;
            this.appName = appName;
            this.success = success;
            this.msg = msg;
        }
    }


    @Override
    // @Transactional(propagation = Propagation.REQUIRED, isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Boolean resetMobileDeviceByIds(List<String> deviceIds) {
        log.info("服务层开始重置设备信息：【{}】", JSON.toJSONString(deviceIds));
        // 删除该设备的安装记录
        List<InstallRecord> list = recordService.list(new LambdaQueryWrapper<InstallRecord>().in(InstallRecord::getDeviceId, deviceIds));
        if (null != list && !list.isEmpty()) {
            List<Long> collectById = list.stream().map(InstallRecord::getId).collect(Collectors.toList());
            if (!recordService.removeByIds(collectById)) {
                log.error("删除设备下安装记录失败，deviceIds：【{}】", JSON.toJSONString(deviceIds));
                return Boolean.FALSE;
            }
        }

        List<MobileDevice> resetDeviceList = this.list(new LambdaQueryWrapper<MobileDevice>().in(MobileDevice::getId, deviceIds));
        // 重置会清空设备身份信息，绑定过网络专线的设备必须同步解绑：
        // 否则 Kea reservation 里的 routers 选项和库内 route_ip 都还指向专线网关，重置后设备仍走旧专线
        unbindDedicatedLineOnReset(resetDeviceList);
//        List<Future<?>> futures = new ArrayList<>();
        // 云机走云平台任务接口且按批提交，先收集、循环结束后统一提交
        List<MobileDevice> cloudDevices = new ArrayList<>();
        for (MobileDevice device : resetDeviceList) {
            /*Future<?> submit = */
            ArmServer armServer = armServerMapper.selectById(device.getArmId());
            switch (armServer.getChipCode()) {
                case CLOUD_PHONE -> cloudDevices.add(device);
                case C_ARM_392000 -> {
                    threadPool.execute(() -> {
                        try {
                            arm392000Client.restartOrResetC_ARM_392000Device(CARMRestartReq.builder().type("reset").padCode(device.getDeviceCode()).build());
                            log.info("C_ARM_392000设备重置成功，deviceId:[{}]", device.getId());
                        } catch (Exception e) {
                            log.error("C_ARM_392000设备重置失败，deviceId:[{}]", device.getId(), e);
                        }
                    });
                }
                case AIBOX_L02 -> {
                    threadPool.execute(() -> {
                        try {
                            AIBoxRestartOrResetResp resp = (AIBoxRestartOrResetResp) aiBoxL02Client.optAI_BOXDevice(AIBOXOperation.builder()
                                    .opType(AIBoxOpType.RESET)
                                    .vmSN(device.getDeviceCode()).resetType("DATA_AND_IMAGE")
                                    .build(), armServer.getAddress());
                            if (resp == null || !resp.isSuccess()) {
                                log.error("AIBOX_L02设备重置失败，deviceId:[{}], code:[{}], info:[{}]", device.getId(),
                                        resp == null ? "null" : resp.getCode(),
                                        resp == null ? "null" : resp.getInfo());
                                return;
                            }
                            // 盒子确认重置成功后才清空机型/运营商等身份信息，避免重置失败时把库里可用数据清掉
                            device.clean();
                            // 显式 set 逐列更新：不依赖实体 updateById 的空值策略（线上若配置 NOT_EMPTY 会跳过空串）
                            boolean cleared = this.update(Wrappers.<MobileDevice>lambdaUpdate()
                                    .eq(MobileDevice::getId, device.getId())
                                    .set(MobileDevice::getImei, device.getImei())
                                    .set(MobileDevice::getImsi, device.getImsi())
                                    .set(MobileDevice::getBaseBand, device.getBaseBand())
                                    .set(MobileDevice::getBrand, device.getBrand())
                                    .set(MobileDevice::getSerialNumber, device.getSerialNumber())
                                    .set(MobileDevice::getIccid, device.getIccid())
                                    .set(MobileDevice::getSn, device.getSn())
                                    .set(MobileDevice::getPhoneNumber, device.getPhoneNumber())
                                    .set(MobileDevice::getModel, device.getModel())
                                    .set(MobileDevice::getDeviceMode, device.getDeviceMode())
                                    .set(MobileDevice::getDeviceName, device.getDeviceName())
                                    .set(MobileDevice::getDeviceCategory, device.getDeviceCategory())
                                    .set(MobileDevice::getManufacturer, device.getManufacturer())
                                    .set(MobileDevice::getNetOperator, device.getNetOperator())
                                    .set(MobileDevice::getDeployed, Boolean.FALSE));
                            MobileDevice clearedDevice = this.getById(device.getId());
                            log.info("AIBOX_L02设备重置成功并清空身份信息，deviceId:[{}], updateResult:[{}], 库内值: netOperator:[{}], brand:[{}], manufacturer:[{}], model:[{}], imei:[{}], deployed:[{}]",
                                    device.getId(), cleared,
                                    clearedDevice == null ? "null" : clearedDevice.getNetOperator(),
                                    clearedDevice == null ? "null" : clearedDevice.getBrand(),
                                    clearedDevice == null ? "null" : clearedDevice.getManufacturer(),
                                    clearedDevice == null ? "null" : clearedDevice.getModel(),
                                    clearedDevice == null ? "null" : clearedDevice.getImei(),
                                    clearedDevice == null ? "null" : clearedDevice.getDeployed());
                            // 重置按镜像重建容器，dg 配置（/data/misc/dg）随之清空，设备会裸奔。
                            // 容器重启时长不可预期，必须等 adb 可连接后再补发黑洞，不能固定 sleep。
                            // 补发失败不影响重置结果（重置本身已成功），只记日志。
                            boolean blackhole = aiboxProxyBlackholeGuard.ensureBlackholeAfterReset(device.getDeviceIp());
                            log.info("AIBOX_L02设备重置后补发黑洞代理, deviceId:[{}], deviceIp:[{}], result:[{}]",
                                    device.getId(), device.getDeviceIp(), blackhole);
                        } catch (Exception e) {
                            log.error("AIBOX_L02设备重置失败，deviceId:[{}]", device.getId(), e);
                        }
                    });
                }
                case ARM_3588 -> {
                    threadPool.execute(() -> {
                        try {
                            DeviceVo deviceVo = new DeviceClient().resetDevice_3588(device.getNodeIp(), device.getConIdx().toString(), device.getSystemImageSrc(), device.getDeviceName());
                            if (null != deviceVo) {
                                log.info("重置之后设备信息：{}", JSON.toJSONString(deviceVo));
                                MobileDevice device1 = this.getMobileDevice(new UpdateDeviceParam().setNodeId(device.getNodeId())
                                        .setProxyIp(device.getProxyIp()).setConnIp(device.getConnIp()), deviceVo);
                                device1.setId(device.getId());
                                saveOrUpdate(device1);
                            }
                        } catch (JSchException | IOException | IllegalAccessException e) {
                            log.error("设备重置失败，deviceId:[{}]", device.getId());
                        }
                    });
                }
                default -> throw new BusinessException(I18nUtils.getMessage("error.device.reset.not.supported"));
            }
//            futures.add(submit);
        }
//        try {
//            for (Future<?> future : futures) {
//                future.get();
//            }
//        } catch (InterruptedException | ExecutionException e) {
//            throw new RuntimeException(e);
//        }
        boolean cloudResetOk = resetCloudPhones(cloudDevices);
        log.info("服务层重置设备信息结束：【{}】", JSON.toJSONString(deviceIds));
        return cloudResetOk;
    }

    /**
     * 云机（{@code chip_code = CLOUD_PHONE}）重置：走云平台 {@code POST /open-api/phone/reset}。
     * <p>
     * 平台按云机编号（{@link MobileDevice#getDeviceCode()}）操作，单次最多受理 100 台、服务内自动分批；
     * 返回的是受理结果而非执行结果（异步任务），真正生效以平台任务状态 / 云机查询刷新为准。
     * <p>
     * 失败时直接抛业务异常并带上平台给的拒绝原因：重置接口返回体只有设备 ID 列表，
     * 不透出原因的话调用方（平台/前端）只能看到"重置失败"，无法判断是云机未运行还是编号不对。
     *
     * @param cloudDevices 本次待重置的云机
     * @return 全部被平台受理返回 true；无云机时返回 true
     */
    private boolean resetCloudPhones(List<MobileDevice> cloudDevices) {
        if (CollUtil.isEmpty(cloudDevices)) {
            return Boolean.TRUE;
        }
        List<String> phoneCodes = cloudDevices.stream()
                .map(MobileDevice::getDeviceCode)
                .filter(StrUtil::isNotBlank)
                .distinct()
                .collect(Collectors.toList());
        if (phoneCodes.isEmpty()) {
            log.error("云机重置失败：设备缺少云机编号, deviceIds={}",
                    cloudDevices.stream().map(MobileDevice::getId).collect(Collectors.toList()));
            throw new BusinessException("云机重置失败：设备缺少云机编号，请先同步云机信息");
        }
        if (phoneCodes.size() < cloudDevices.size()) {
            log.warn("云机重置部分设备缺少云机编号已跳过, 待重置={}, 有效={}", cloudDevices.size(), phoneCodes.size());
        }
        CloudPhoneTaskData taskData;
        try {
            taskData = cloudPhoneOperationService.reset(phoneCodes);
        } catch (BusinessException e) {
            // 云平台错误已被翻译成友好提示（如"云机未运行或已离线，请先启动云机"），原样透出
            log.error("云机重置调用云平台失败, phoneCodes={}, msg={}", phoneCodes, e.getMessage());
            throw e;
        } catch (Exception e) {
            log.error("云机重置调用云平台失败, phoneCodes={}", phoneCodes, e);
            throw new BusinessException("云机重置失败：" + e.getMessage());
        }
        List<CloudPhoneAcceptedTask> accepted = taskData == null || taskData.getAcceptedTasks() == null
                ? List.of() : taskData.getAcceptedTasks();
        List<CloudPhoneRejectedTask> rejected = taskData == null || taskData.getRejectedTasks() == null
                ? List.of() : taskData.getRejectedTasks();
        log.info("云机重置平台受理完成, 请求={}, 受理={}, 拒绝={}, taskIds={}", phoneCodes.size(), accepted.size(),
                rejected.size(), accepted.stream().map(CloudPhoneAcceptedTask::getTaskId).collect(Collectors.toList()));
        if (!rejected.isEmpty()) {
            String detail = rejected.stream()
                    .map(item -> item.getPhoneCode() + " "
                            + StrUtil.blankToDefault(item.getReasonMessage(), "平台未受理"))
                    .collect(Collectors.joining("；"));
            log.error("云机重置未被受理, detail={}", detail);
            throw new BusinessException("云机重置失败：" + detail);
        }
        List<String> acceptedCodes = accepted.stream()
                .map(CloudPhoneAcceptedTask::getPhoneCode)
                .collect(Collectors.toList());
        List<String> missing = phoneCodes.stream()
                .filter(code -> !acceptedCodes.contains(code))
                .collect(Collectors.toList());
        if (!missing.isEmpty()) {
            log.error("云机重置存在未受理的云机, missing={}", missing);
            throw new BusinessException("云机重置失败：以下云机未受理 " + String.join("、", missing));
        }
        return Boolean.TRUE;
    }

    /**
     * 重置设备前解绑网络专线。
     * <p>
     * 只处理确实绑定了专线（{@code route_ip} 非空）的设备：复用「取消专线」链路
     * {@link #updateLeaseRoute}——routeIp 为空时不写 routers 选项，从而让 Kea reservation 回退到子网默认网关，
     * 同时把库内 {@code route_ip} 清空。
     * <p>
     * 解绑失败直接抛出，避免设备重置后仍残留专线路由却无人感知。
     *
     * @param devices 本次待重置的设备
     */
    private void unbindDedicatedLineOnReset(List<MobileDevice> devices) {
        if (CollUtil.isEmpty(devices)) {
            return;
        }
        List<MobileDevice> boundDevices = devices.stream()
                .filter(device -> StrUtil.isNotBlank(device.getRouteIp()))
                .collect(Collectors.toList());
        if (CollUtil.isEmpty(boundDevices)) {
            return;
        }
        List<String> unbindIds = new ArrayList<>();
        for (MobileDevice device : boundDevices) {
            // Kea reservation 以 MAC 定位，缺 MAC 时无法解绑 routers 选项，只清库避免整批重置被卡住
            if (StrUtil.isBlank(device.getDeviceMac())) {
                log.warn("设备缺少 MAC，无法更新 Kea 专线 reservation，仅清空库内 route_ip, deviceId={}, deviceIp={}",
                        device.getId(), device.getDeviceIp());
                this.update(Wrappers.lambdaUpdate(MobileDevice.class)
                        .eq(MobileDevice::getId, device.getId())
                        .set(MobileDevice::getRouteIp, null));
                continue;
            }
            unbindIds.add(String.valueOf(device.getId()));
        }
        if (!unbindIds.isEmpty()) {
            log.info("重置设备前解绑网络专线, deviceIds={}", unbindIds);
            LeaseRouteDTO unbind = new LeaseRouteDTO();
            unbind.setDeviceIds(unbindIds);
            // routeIp 为空即取消专线：Kea 回包时不带 routers 选项
            unbind.setRouteIp(null);
            updateLeaseRoute(unbind);
            log.info("重置设备前解绑网络专线完成, deviceIds={}", unbindIds);
        }
        // 内存对象同步清空，避免分批更新时把旧 route_ip 又写回库里
        devices.forEach(device -> device.setRouteIp(null));
    }


//    @Override
//    public ServiceResponse selectDevicesEx(String nodeMac, String conIdx, Boolean deployed) {
//        log.info("开始获取设备信息（拓展方法）");
//        List<SelectMobileExDTO> selectMobileExDTOS = mobileDeviceMapper.selectMobileDevicesEx(nodeMac, conIdx, deployed);
//        log.info("获取设备信息（拓展方法）结束");
//        return selectMobileExDTOS);
//    }

    @Override
    public MobileDevice setProxyByDeviceId(String deviceId, boolean operaFlag) {
        log.info("开始设置动态代理服务");
        MobileDevice byId = this.getById(deviceId);
        if (null == byId) {
            log.error("查询无果：【{}】", deviceId);
            throw new BusinessException(I18nUtils.getMessage("error.device.query.no.result"));
        }
//        try {
        if (operaFlag) {
            String[] split = byId.getProxyIp().split("\\.");
            Integer proxyPort = Integer.parseInt(split[split.length - 2] + split[split.length - 1]);
//                new DeviceClient().setProxyIpAndPort(byId.getProxyIp(), byId.getProxyPort(), proxyPort);
            byId.setConnPort(String.valueOf(proxyPort));
            threadPool.execute(() -> {
//                    try {
//                        log.info("开始设置动态代理设置");
//                        new SocketServer(proxyPort).startService(byId.getProxyIp(), byId.getProxyPort());
//                    } catch (IOException e) {
//                        log.error("代理服务错误日志输出：", e);
//                    }
            });
        } /*else new DeviceClient().delProxyIpAndPort(byId.getProxyIp(), byId.getProxyPort())*/
        ;
        return byId;
       /* } catch (IOException e) {
            log.error("发生异常，e：【{}】", e.getMessage());
        }*/
//        return "代理服务设置失败请稍后再试！");
    }

    @Override
    public Boolean mobileFunction(FunctionMobileParam param) {
        log.info("收到社交媒体操作");
        List<MobileRunStatusDTO> mobileDevices = mobileDeviceMapper.selectMobileRunStatusByIds(param.getDeviceIds());

        // 云机不在本地网段，老的 GPS 注入接口（http://deviceIp:8080/api）连不上，
        // 位置信息统一交给云平台环境设置接口，返回本轮已处理掉的设备 ID
        Set<Long> cloudLocationDeviceIds = Collections.emptySet();
        if (MobileFunctionEnum.LOCATION == param.getOperation()) {
            cloudLocationDeviceIds = setCloudPhoneLocation(param);
        }

        if (CollUtil.isEmpty(mobileDevices)) {
            log.warn("无需操作设备");
            return Boolean.TRUE;
        }
        switch (param.getOperation()) {
            case LOCATION:
                // 位置信息（云机已在 setCloudPhoneLocation 里交给平台处理，这里只处理本地设备）
                Set<Long> handledCloudDeviceIds = cloudLocationDeviceIds;
                mobileDevices.stream()
                        .filter(mobile -> !handledCloudDeviceIds.contains(mobile.getId()))
                        .forEach(mobile -> {
                            FunctionMobileParam.LocationReqVo mobileDeviceReq = param.getLocationReqVo();
                            GpsConfig gpsConfig = new GpsConfig();
                            gpsConfig.setEmu_location_lat(mobileDeviceReq.getEmu_location_lat());
                            gpsConfig.setEmu_location_lon(mobileDeviceReq.getEmu_location_lon());
                            gpsConfig.setEmu_location_alt(mobileDeviceReq.getEmu_location_alt());
                            gpsConfig.setDeviceIp(mobile.getDeviceIp());
                            try {
                                GpsRlt gpsRlt = gpsClient.setGps(mobile.getDeviceIp(), gpsConfig);
                                if (Objects.isNull(gpsRlt) || !Integer.valueOf(0).equals(gpsRlt.getCode())) {
                                    throw new RuntimeException(gpsRlt.getDescription());
                                }
                            } catch (Exception e) {
                                log.error("「{}」设置GPS失败", mobile.getDeviceIp());
                                log.error("失败原因：", e);
                            }
                        });
                break;
            case RESOLUTION_RATIO:
                // 分辨率
                mobileDevices.forEach(mobile -> {
                    threadPool.submitListenable(() -> {
                        try {
                            ExecLocal.execCommand(new ResolutionRatioCmdEx(mobile.getDeviceIp().concat(":5555"), param.getRatioValue()));
                        } catch (IOException e) {
                            log.error("设备修改分辨率失败：{}", mobile.getDeviceIp());
                        }
                    });
                });
                break;
            case RESTORE_RESOLUTION:
                // 重置分辨率
                mobileDevices.forEach(mobile -> {
                    threadPool.submitListenable(() -> {
                        try {
                            ExecLocal.execCommand(new ResetResolutionRatioCmd(mobile.getDeviceIp().concat(":5555")));
                        } catch (IOException e) {
                            log.error("设备重置分辨率失败：{}", mobile.getDeviceIp());
                        }
                    });
                });
                break;
            case SCREENSHOT_TO_ALBUM:
                // 截图到相册
                mobileDevices.forEach(mobile -> {
                    threadPool.submitListenable(() -> {
                        try {
                            ExecLocal.execCommand(new ScreenCapToSdCardCmd(mobile.getDeviceIp().concat(":5555"),
                                    String.valueOf(System.currentTimeMillis()).concat(".png")));
                        } catch (IOException e) {
                            log.error("设备到手机失败：{}", mobile.getDeviceIp());
                        }
                    });
                });
                break;
            case SCREENSHOT_TO_COMPUTER:
                // 截图到电脑
                mobileDevices.forEach(mobile -> {
                    try {
                        ExecLocal.execCommand(new ScreenCapToSdCardCmd(mobile.getDeviceIp().concat(":5555")));
                        ExecLocal.execCommand(new PullFileToPcCmd(mobile.getDeviceIp().concat(":5555"), param.getScreenCupOutPath().concat("/").concat(String.valueOf(mobile.getId())).concat("/screen.png")));
                    } catch (IOException e) {
                        log.error("设备到手机失败：{}", mobile.getDeviceIp());
                    }
                });
                break;
            case ROTATE:
                // 旋转
                mobileDevices.forEach(mobile -> {
                    try {
                        ExecLocal.execCommand(new AccelerometerRotationCmd(mobile.getDeviceIp().concat(":5555"), "0"));
                        ExecLocal.execCommand(new RotationScreenCmd(mobile.getDeviceIp().concat(":5555"), "0"));
                    } catch (IOException e) {
                        log.error("设备屏幕旋转失败：{}", mobile.getDeviceIp());
                    }
                });
                break;
            case APK:
                FunctionMobileParam.InstallApkInfo apkInfo = param.getApkInfo();
                InstallApkToDevicesParam.InstallApkToDevicesParamBuilder builder = InstallApkToDevicesParam.builder()
                        .apkPath(apkInfo.getFilePath())
                        .deviceIds(param.getDeviceIds())
                        .installType(InstallSourceTypeEnum.MINIO.name())
                        .appId(apkInfo.getAppId());
                // 非 Web 上下文（如 MQ、定时任务）里 SecurityUtils.getUserId() 可能返回 null，
                // set 不进去就不塞，但也不要抛异常——没有 userId 的通知 notifyFacade 会自己 warn 跳过，不影响业务
                try {
                    Long uid = getLoginUser() != null && getLoginUser().getUserId() != null
                            ? getLoginUser().getUserId() : null;
                    if (uid != null) builder.userId(String.valueOf(uid));
                } catch (Exception ignored) {
                    // userId 拿不到忽略，不影响执行
                }
                InstallApkToDevicesParam build = builder.build();
                this.installApkToDevices(build);
                break;
            case VOLUME_UP:
                // 音量+
                mobileDevices.forEach(mobile -> {
                    threadPool.submitListenable(() -> {
                        try {
                            ExecLocal.execCommand(new AudioUpCmd(mobile.getDeviceIp().concat(":5555")));
                        } catch (IOException e) {
                            log.error("设备音量+失败：{}", mobile.getDeviceIp());
                        }
                    });
                });
                break;
            case VOLUME_DOWN:
                // 音量-
                mobileDevices.forEach(mobile -> {
                    threadPool.submitListenable(() -> {
                        try {
                            ExecLocal.execCommand(new AudioDownCmd(mobile.getDeviceIp().concat(":5555")));
                        } catch (IOException e) {
                            log.error("设备音量-失败：{}", mobile.getDeviceIp());
                        }
                    });
                });
                break;
            default:
                log.error("在不支持的操作");
                break;
        }
        return Boolean.TRUE;
    }

    /**
     * 给云机设置位置。
     * <p>
     * 云机（{@code chip_code = CLOUD_PHONE}）跑在云平台容器里，设备表里的
     * {@code device_ip} 是平台内网地址，本地 GPS 注入接口（{@code http://deviceIp:8080/api}）
     * 连不上，统一改走云平台 {@code /open-api/phone/environment/location}。
     * 平台是异步任务，这里只同步受理结果：被拒绝时直接抛给前端，已受理的任务记日志，
     * 由平台按 taskId 异步执行。
     *
     * @param param 社交媒体功能参数（包含设备 ID 与经纬度）
     * @return 已交给云平台处理的设备 ID 集合；这些设备不再走本地 GPS 注入
     */
    private Set<Long> setCloudPhoneLocation(FunctionMobileParam param) {
        FunctionMobileParam.LocationReqVo location = param.getLocationReqVo();
        if (location == null) {
            throw new BusinessException("设置位置需要提供经纬度");
        }
        if (CollUtil.isEmpty(param.getDeviceIds())) {
            // selectCloudDevices 在 deviceIds 为空时会查全部设备，这里必须先挡住，避免误改所有云机
            return Collections.emptySet();
        }
        List<CloudDeviceInfoDTO> cloudDevices = mobileDeviceMapper.selectCloudDevices(param.getDeviceIds());
        if (CollUtil.isEmpty(cloudDevices)) {
            return Collections.emptySet();
        }
        List<CloudDeviceInfoDTO> cloudPhones = cloudDevices.stream()
                .filter(device -> ArmChipEnum.CLOUD_PHONE.equals(device.getChip()))
                .toList();
        if (cloudPhones.isEmpty()) {
            return Collections.emptySet();
        }
        List<String> phoneCodes = new ArrayList<>();
        Set<Long> cloudDeviceIds = new HashSet<>();
        for (CloudDeviceInfoDTO cloudPhone : cloudPhones) {
            if (StrUtil.isBlank(cloudPhone.getDeviceCode())) {
                // 没有云机编号就没法向平台下单，直接报错，避免用户误以为设置成功
                throw new BusinessException("云机缺少平台编号，请先刷新节点后再设置位置");
            }
            phoneCodes.add(cloudPhone.getDeviceCode());
            cloudDeviceIds.add(cloudPhone.getDeviceId());
        }
        CloudLocationOutcome outcome = applyCloudPhoneLocation(phoneCodes,
                location.getEmu_location_lat(), location.getEmu_location_lon(), location.getEmu_location_alt());
        if (!outcome.getRejected().isEmpty()) {
            String detail = outcome.getRejected().entrySet().stream()
                    .map(entry -> entry.getKey() + "：" + entry.getValue())
                    .collect(Collectors.joining("；"));
            throw new BusinessException("云机设置位置失败：" + detail);
        }
        return cloudDeviceIds;
    }

    @Override
    public MobilePantJobResult<Integer, Integer, Integer> expireDeviceScreenJob() {
        // 1.删除redis中全部的设备信息
        redisUtil.del(MOBILE_PANT_ALL_CACHE_PREFIX);
        List<DeviceNodeArmInfoDTO> dtos = mobileDeviceMapper.selectMobileDevicesJob(null, null);
        MobilePantJobResult<Integer, Integer, Integer> keyValue = new MobilePantJobResult<>(0, 0, 0); // 统计投屏失效、设备离线或正常
        if (CollUtil.isEmpty(dtos)) return keyValue;
        for (DeviceNodeArmInfoDTO mobileDevice : dtos) {
            mobileDevice.setCacheTime(DateUtils.getNow());
            String key = MOBILE_PANT_ALL_CACHE_PREFIX.concat(mobileDevice.getDeviceId().toString());
            redisUtil.set(key, mobileDevice);
            keyValue.setSuccessIds(keyValue.getSuccessIds() + 1);
        }
        return keyValue;
    }

    @Override
    public MobilePantJobResult<Integer, Integer, Integer> restartMobilePortJob() {
        Object o = redisUtil.get(MOBILE_PANT_PORT_OFFLINE_CACHE_PREFIX);
        MobilePantJobResult<Integer, Integer, Integer> result = new MobilePantJobResult<>(0, 0, 0);
        if (Objects.nonNull(o)) {
            List<DeviceNodeArmInfoDTO> jobs = JSON.parseArray(o.toString(), DeviceNodeArmInfoDTO.class);
            result.setFailIds(jobs.size());
            jobs.forEach(job -> {
                boolean ping = NetUtil.ping(job.getConnIp());
                String portOfflineKey = MOBILE_PANT_PORT_OFFLINE_CACHE_PREFIX.concat(job.getDeviceId().toString().concat("-" + job.getDeviceIp()));
                switch (job.getChip()) {
                    case ARM_3399:
                        if (ping) {
                            NodeJobParam build = NodeJobParam.builder().nodeIp(job.getConnIp()).targetIp(job.getDeviceIp()).localPort(job.getConnPort())
                                    .nodeUser(job.getNodeUser()).nodePasd(job.getNodePasswd()).scriptName("websocket_start.py").build();
                            try {
                                if (new ArmBean_3399().restartMapping(build)) {
                                    // 端口重启成功
                                    if (NetUtil.isOpen(NetUtil.createAddress(job.getConnIp(), Integer.parseInt(job.getConnPort())), 3000)) {
                                        redisUtil.del(portOfflineKey);
                                        if (NetUtil.isOpen(NetUtil.createAddress(job.getDeviceIp(), 5555), 1000)) {
                                            redisUtil.set(MOBILE_PANT_ONLINE_CACHE_PREFIX.concat(job.getDeviceId().toString().concat("-" + job.getDeviceIp())), job);
                                            result.setSuccessIds(result.getSuccessIds() + 1);
                                            result.setFailIds(result.getFailIds() - 1);
                                        }
                                    }
                                }
                            } catch (JSchException | IOException e) {
                                log.error("重启失败：{}", e.getMessage());
                            }
                        } else {
                            log.error("{}：依赖节点：{}，链接失败", job.getDeviceIp(), job.getConnIp());
                        }
                        break;
                    case ARM_3588:
                        if (ping) {
                            try {
                                if (NodeClient.portWebSocketMapping_3588("websocket_start.py", job.getConnIp(),
                                        job.getNodeUser(), job.getNodePasswd(), job.getConnPort(), job.getDeviceIp())) {
                                    redisUtil.del(portOfflineKey);
                                    if (NetUtil.isOpen(NetUtil.createAddress(job.getDeviceIp(), 5555), 1000)) {
                                        redisUtil.set(MOBILE_PANT_ONLINE_CACHE_PREFIX.concat(job.getDeviceId().toString().concat("-" + job.getDeviceIp())), job);
                                        result.setSuccessIds(result.getSuccessIds() + 1);
                                        result.setFailIds(result.getFailIds() - 1);
                                    }
                                }
                            } catch (IOException | JSchException e) {
                                log.error("重启失败：{}", e.getMessage());
                            }
                        }
                        break;
                    case REAL_MOBILE:
                        // TODO
                    default:
                        break;
                }
            });
        }
        return result;
    }

    @Override
    public Map<String, String> refreshScreen(List<String> deviceIds, Boolean isRestart) {
        log.info("重启设备投屏服务");
        // key=设备ID(字符串) value=本次投屏所使用的 deviceIp(AIBOX_L02 同步校正后的最新值，其他设备使用当前 deviceIp)
        Map<String, String> deviceIpMap = new HashMap<>();
        List<DeviceNodeArmInfoDTO> refreshDevices = mobileDeviceMapper.selectMobileDevicesJob(DeviceStateEnum.ONLINE.name(), deviceIds);
        if (refreshDevices != null && !refreshDevices.isEmpty()) {
            Map<String, Future> taskFutures = new HashMap<>();
            ScheduledExecutorService scheduled = Executors.newSingleThreadScheduledExecutor();
            for (DeviceNodeArmInfoDTO refreshDevice : refreshDevices) {
//                    if (NetUtil.isOpen(NetUtil.createAddress(refreshDevice.getConnIp(), Integer.parseInt(refreshDevice.getConnPort())), 1000)) {
//                        log.info("设备：{}:{},投屏服务正常", refreshDevice.getDeviceNo(), refreshDevice.getDeviceIp());
//                        continue;
//                    }
                // AIBOX_L02 在投屏前按 phoneSN 实时校正设备 IP：先写回库，再让线程池闭包内 portMapping / cache key 使用最新 IP
                if (ArmChipEnum.AIBOX_L02.equals(refreshDevice.getChip())) {
                    String syncedIp = syncAiboxDeviceIpFromBox(refreshDevice);
                    if (StrUtil.isNotBlank(syncedIp)) {
                        deviceIpMap.put(refreshDevice.getDeviceId().toString(), syncedIp);
                    }
                } else if (StrUtil.isNotBlank(refreshDevice.getDeviceIp())) {
                    deviceIpMap.put(refreshDevice.getDeviceId().toString(), refreshDevice.getDeviceIp());
                }
                String taskId = deviceThreadPool.getThreadNamePrefix() + refreshDevice.getDeviceId().toString();
                Future<?> submit = deviceThreadPool.submit(() -> {
                    // 开关机、重启执行操作
                    String offlineDeviceKey = MOBILE_PANT_OFFLINE_CACHE_PREFIX.concat(refreshDevice.getDeviceId().toString().concat("-" + refreshDevice.getDeviceIp()));
                    if (redisUtil.hasKey(offlineDeviceKey)) {
                        redisUtil.del(offlineDeviceKey);
                    }
                    try {
                        DeviceClient.portMapping(refreshDevice.getNodeUser(), refreshDevice.getNodePasswd(), refreshDevice.getConnIp(), refreshDevice.getConnPort(),
                                refreshDevice.getDeviceIp(), refreshDevice.getChip(), isRestart);
                        String onlineDeviceKey = MOBILE_PANT_ONLINE_CACHE_PREFIX.concat(refreshDevice.getDeviceId().toString()).concat("-" + refreshDevice.getDeviceIp());
                        redisUtil.set(onlineDeviceKey, refreshDevice);
                    } catch (JSchException | IOException | BusinessException | SftpException e) {
                        log.error("服务重启失败，失败原因：{}", e.getMessage());
                    }
                });
                taskFutures.put(taskId, submit);
                scheduled.schedule(() -> {
                    taskFutures.keySet().forEach((key) -> {
                        Future future = taskFutures.get(key);
                        if (future != null && !future.isDone()) {
                            log.error("任务执行超时：[{}], 超时取消", key);
                            boolean cancel = future.cancel(true);
                            if (cancel) {
                                log.error("任务执行超时：[{}], 取消成功", key);
                            }
                        }
                    });
                }, 5, TimeUnit.SECONDS);
            }
            scheduled.shutdown();
        }
        return deviceIpMap;
    }

    /**
     * 按 phoneSN 从盒子实时设备列表中定位设备，ip 非空时校正内存中的 deviceIp 并写回 MobileDevice 表。
     * 用于 refreshScreen 投屏前，避免盒子迁移/重启后 deviceIp 与库内不一致导致 portMapping 失败。
     *
     * @return 校正后(若发生变更)或原本的 deviceIp；若无法定位/查询异常则返回 null
     */
    private String syncAiboxDeviceIpFromBox(DeviceNodeArmInfoDTO refreshDevice) {
        try {
            // 一次投屏刷新会覆盖同一盒子上的全部设备：走快照入口，
            // 同一 nodeIp 在 2s 内只打一次盒子 info，而不是每台设备各打一次。
            List<DeviceVo> boxDevices = boxSnapshotProvider.getOrNull(refreshDevice.getNodeIp());
            if (boxDevices == null) {
                return null;
            }
            // 无论是否开机设备都通过 phoneSN 定位
            DeviceVo target = boxDevices.stream()
                    .filter(device -> Objects.equals(device.getConIdx(), refreshDevice.getConIdx()))
                    .findFirst().orElse(null);
            if (target == null || target.getConIdx() == null) {
                log.warn("盒子当前设备列表中未找到有效 phoneSN, deviceId={}, phoneSN={}",
                        refreshDevice.getDeviceId(), refreshDevice.getConIdx());
                return null;
            }
            if (isDeviceIpAddress(target.getDeviceIp())) {
                String oldDeviceIp = refreshDevice.getDeviceIp();
                // 只有真正变化的字段才写库：批量刷新时大部分设备 IP/槽位无变化，
                // 逐台无条件 UPDATE 会白刷一遍表。
                boolean ipChanged = !target.getDeviceIp().equals(oldDeviceIp);
                // 与 syncDeviceFromBox 的防护对齐：containerId 为空（停机/容器未就绪）时
                // 不得写 deviceCode —— 无条件 set 会把库内正确槽位覆盖为 NULL 或滞后旧值。
                boolean codeChanged = StrUtil.isNotBlank(target.getContainerId())
                        && !target.getContainerId().equals(refreshDevice.getDeviceCode());
                boolean wsPortChanged = target.getWsPort() != null && target.getWsPort() > 0
                        && !String.valueOf(target.getWsPort()).equals(Objects.toString(refreshDevice.getWsPort(), null));
                // MAC 以盒子 API 返回为准（已由 AiBoxL02Client 归一脏值），与 IP 一起校正
                boolean macChanged = StrUtil.isNotBlank(target.getDeviceMac())
                        && !target.getDeviceMac().equals(refreshDevice.getDeviceMac());
                refreshDevice.setDeviceIp(target.getDeviceIp());
                refreshDevice.setDeviceMac(target.getDeviceMac());
                if (ipChanged || codeChanged || wsPortChanged || macChanged) {
                    log.info("盒子实况校正入库, deviceId={}, oldDeviceIp={}, newDeviceIp={}, codeChanged={}, wsPortChanged={}, macChanged={}",
                            refreshDevice.getDeviceId(), oldDeviceIp, target.getDeviceIp(), codeChanged, wsPortChanged, macChanged);
                    this.lambdaUpdate()
                            .eq(MobileDevice::getId, refreshDevice.getDeviceId())
                            .set(codeChanged, MobileDevice::getDeviceCode, target.getContainerId())
                            .set(wsPortChanged, MobileDevice::getWsPort, String.valueOf(target.getWsPort()))
                            .set(ipChanged, MobileDevice::getDeviceIp, target.getDeviceIp())
                            .set(macChanged, MobileDevice::getDeviceMac, target.getDeviceMac())
                            .update();
                }
            }
            return refreshDevice.getDeviceIp();
        } catch (Exception e) {
            log.warn("查询盒子设备信息失败，跳过 IP 校正, deviceId={}", refreshDevice.getDeviceId(), e);
            return null;
        }
    }

    /**
     * 取 AIBOX 盒子 info 回包中该设备的 MAC（脏值已在 {@code AiBoxL02Client} 归一）。
     * <p>
     * ADB / docker 侧读到的 {@code net.if.mac} 是容器网卡地址，不是设备物理 MAC，
     * 盒子 API 的 mac 才是设备真实 MAC。盒子实况不可用、未匹配到容器或 mac 为空时返回 null，
     * 由调用方保留库内原值，避免用错误值覆盖。
     *
     * @param device 设备（按 nodeIp + conIdx 定位）
     * @return 盒子 API 返回的 MAC；取不到返回 null
     */
    private String resolveAiboxMacFromBox(MobileDevice device) {
        if (device == null || StrUtil.isBlank(device.getNodeIp()) || device.getConIdx() == null) {
            return null;
        }
        try {
            List<DeviceVo> boxDevices = boxSnapshotProvider.getOrNull(device.getNodeIp());
            if (CollUtil.isEmpty(boxDevices)) {
                return null;
            }
            return boxDevices.stream()
                    .filter(vo -> Objects.equals(vo.getConIdx(), device.getConIdx()))
                    .map(DeviceVo::getDeviceMac)
                    .filter(StrUtil::isNotBlank)
                    .findFirst()
                    .orElse(null);
        } catch (Exception e) {
            log.warn("读取盒子 MAC 失败, deviceId={}, nodeIp={}", device.getId(), device.getNodeIp(), e);
            return null;
        }
    }

    /**
     * 重启 AIBOX 容器内 adbd（5555 端口）。
     * <p>
     * 与 callfans_tools 启动容器 adbd 的方式保持一致：SSH 登录盒子（默认 linaro/linaro）→
     * {@code sudo lxc-attach -n {conIdx} -- setprop/stop/start adbd}，
     * 随后在平台侧探测 {@code deviceIp:5555} 是否恢复监听。
     * <p>
     * 逐台执行，单台失败不影响其他设备；同一设备的多次调用用分布式锁互斥。
     */
    @Override
    public List<AiboxAdbdRestartResultVO> restartAiboxAdbd(List<String> deviceIds, List<String> deviceIps) {
        Set<String> targetIds = new LinkedHashSet<>();
        if (CollUtil.isNotEmpty(deviceIds)) {
            deviceIds.stream().filter(StrUtil::isNotBlank).map(String::trim).forEach(targetIds::add);
        }
        // 按 IP 反查设备：IP 可能同时命中多条历史记录，全部纳入，重复的按设备ID去重
        List<String> unmatchedIps = new ArrayList<>();
        if (CollUtil.isNotEmpty(deviceIps)) {
            for (String deviceIp : deviceIps) {
                if (StrUtil.isBlank(deviceIp)) {
                    continue;
                }
                String ip = deviceIp.trim();
                List<MobileDevice> matched = mobileDeviceMapper.selectListByDeviceIp(ip);
                if (CollUtil.isEmpty(matched)) {
                    unmatchedIps.add(ip);
                    continue;
                }
                matched.stream()
                        .map(MobileDevice::getId)
                        .filter(Objects::nonNull)
                        .map(String::valueOf)
                        .forEach(targetIds::add);
            }
        }
        if (targetIds.isEmpty() && unmatchedIps.isEmpty()) {
            return Collections.emptyList();
        }
        List<AiboxAdbdRestartResultVO> results = new ArrayList<>(targetIds.size() + unmatchedIps.size());
        if (!targetIds.isEmpty()) {
            List<DeviceNodeArmInfoDTO> devices = mobileDeviceMapper.selectMobileDevicesJob(null, new ArrayList<>(targetIds));
            for (DeviceNodeArmInfoDTO device : devices) {
                results.add(restartSingleAiboxAdbd(device));
            }
        }
        // IP 未命中任何设备时也回一条，避免调用方误以为已处理
        for (String ip : unmatchedIps) {
            AiboxAdbdRestartResultVO result = new AiboxAdbdRestartResultVO();
            result.setSuccess(Boolean.FALSE);
            result.setMessage("未找到该IP对应的设备");
            result.setDeviceIp(ip);
            result.setCostMs(0L);
            log.warn("[AIBOX-ADBD] 按IP未找到设备, deviceIp={}", ip);
            results.add(result);
        }
        return results;
    }

    /**
     * 重启单台设备容器内的 adbd，并探测 5555 端口。
     */
    private AiboxAdbdRestartResultVO restartSingleAiboxAdbd(DeviceNodeArmInfoDTO device) {
        long begin = System.currentTimeMillis();
        AiboxAdbdRestartResultVO result = new AiboxAdbdRestartResultVO();
        result.setDeviceId(String.valueOf(device.getDeviceId()));
        result.setNodeIp(device.getNodeIp());
        result.setContainerIndex(device.getConIdx());
        result.setDeviceIp(device.getDeviceIp());

        if (!ArmChipEnum.AIBOX_L02.equals(device.getChip())) {
            return adbdFail(result, begin, "非 AIBOX 设备，不支持重启容器 adbd");
        }
        if (device.getConIdx() == null) {
            return adbdFail(result, begin, "设备缺少容器序号(conIdx)，无法定位 LXC 容器");
        }
        if (StrUtil.isBlank(device.getNodeIp())) {
            return adbdFail(result, begin, "设备缺少盒子(节点)IP，无法 SSH");
        }

        String lockKey = AIBOX_ADBD_RESTART_LOCK_PREFIX.concat(String.valueOf(device.getDeviceId()));
        Optional<RLock> lockOptional = deviceLockDao.tryLockWithKey(lockKey, 0, AIBOX_ADBD_RESTART_LOCK_SECONDS, TimeUnit.SECONDS);
        if (lockOptional.isEmpty()) {
            return adbdFail(result, begin, "该设备正在重启 adbd，请稍后重试");
        }
        RLock lock = lockOptional.get();
        try {
            String nodeUser = StrUtil.blankToDefault(device.getNodeUser(), AIBOX_ADBD_DEFAULT_USER);
            String nodePasswd = StrUtil.blankToDefault(device.getNodePasswd(), AIBOX_ADBD_DEFAULT_PASSWORD);
            ExecRemote execRemote = new ExecRemote(device.getNodeIp(), nodeUser, nodePasswd, false);
            ExecResult startResult;
            try {
                // 1) 确保 adbd 以 5555 为 TCP 端口；失败不阻断（老容器可能未装 setprop）
                ExecResult propResult = execRemote.exec(aiboxContainerCommand(device.getConIdx(), "setprop service.adb.tcp.port 5555"));
                if (!Boolean.TRUE.equals(propResult.getStates())) {
                    log.warn("[AIBOX-ADBD] setprop 5555 失败，继续重启, deviceId={}, msg={}",
                            device.getDeviceId(), propResult.getResult());
                }
                // 2) 停掉旧 adbd；失败不阻断（adbd 可能已异常退出）
                ExecResult stopResult = execRemote.exec(aiboxContainerCommand(device.getConIdx(), "stop adbd"));
                if (!Boolean.TRUE.equals(stopResult.getStates())) {
                    log.warn("[AIBOX-ADBD] stop adbd 失败，继续启动, deviceId={}, msg={}",
                            device.getDeviceId(), stopResult.getResult());
                }
                // 3) 启动 adbd，失败即返回
                startResult = execRemote.exec(aiboxContainerCommand(device.getConIdx(), "start adbd"));
            } finally {
                execRemote.allCloseChannel();
            }
            log.info("[AIBOX-ADBD] 容器 adbd 重启命令执行完成, deviceId={}, nodeIp={}, conIdx={}, success={}, result={}",
                    device.getDeviceId(), device.getNodeIp(), device.getConIdx(),
                    startResult.getStates(), startResult.getResult());
            if (!Boolean.TRUE.equals(startResult.getStates())) {
                return adbdFail(result, begin, "容器内启动 adbd 失败: "
                        + StrUtil.blankToDefault(startResult.getResult(), "命令无输出"));
            }

            // 盒子迁移/重启后容器 IP 可能已变化，探测前按 conIdx 取盒子实况中的最新 IP
            String probeIp = resolveAiboxDeviceIpFromBox(device);
            result.setDeviceIp(probeIp);
            if (!probeTcpPort(probeIp, AIBOX_ADB_PORT, AIBOX_ADBD_PROBE_TIMEOUT_MS, AIBOX_ADBD_PROBE_ATTEMPTS)) {
                return adbdFail(result, begin, "adbd 已重启，但 5555 端口在探测窗口内不可达，设备IP="
                        + StrUtil.blankToDefault(probeIp, "空"));
            }
            result.setSuccess(Boolean.TRUE);
            result.setMessage("adbd 已重启，5555 端口可达");
            result.setCostMs(System.currentTimeMillis() - begin);
            return result;
        } catch (Exception e) {
            log.error("[AIBOX-ADBD] 重启容器 adbd 异常, deviceId={}, nodeIp={}, conIdx={}",
                    device.getDeviceId(), device.getNodeIp(), device.getConIdx(), e);
            return adbdFail(result, begin, "重启 adbd 异常: " + e.getMessage());
        } finally {
            if (lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    /**
     * 包装成 lxc-attach 命令：{@code lxc-attach -n {conIdx} -- {command}}。
     * ExecRemote 会自动加 {@code sudo} 前缀。
     */
    private String aiboxContainerCommand(Integer conIdx, String command) {
        return "lxc-attach -n " + conIdx + " -- " + command;
    }

    /**
     * 探测 adbd 重启后设备 5555 端口是否恢复。
     */
    private boolean probeTcpPort(String ip, int port, int timeoutMillis, int attempts) {
        if (StrUtil.isBlank(ip)) {
            return false;
        }
        for (int i = 1; i <= attempts; i++) {
            if (NetUtil.isOpen(NetUtil.createAddress(ip, port), timeoutMillis)) {
                return true;
            }
            if (i < attempts) {
                try {
                    Thread.sleep(1000L);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
        }
        return false;
    }

    /**
     * 按 conIdx 从盒子实况取最新设备 IP，取不到回落库内 deviceIp。
     */
    private String resolveAiboxDeviceIpFromBox(DeviceNodeArmInfoDTO device) {
        try {
            List<DeviceVo> boxDevices = boxSnapshotProvider.getOrNull(device.getNodeIp());
            if (CollUtil.isNotEmpty(boxDevices)) {
                String ip = boxDevices.stream()
                        .filter(vo -> Objects.equals(vo.getConIdx(), device.getConIdx()))
                        .map(DeviceVo::getDeviceIp)
                        .filter(StrUtil::isNotBlank)
                        .findFirst()
                        .orElse(null);
                if (StrUtil.isNotBlank(ip)) {
                    return ip;
                }
            }
        } catch (Exception e) {
            log.warn("[AIBOX-ADBD] 读取盒子实况失败，回落到库内 deviceIp, deviceId={}, nodeIp={}",
                    device.getDeviceId(), device.getNodeIp(), e);
        }
        return device.getDeviceIp();
    }

    private AiboxAdbdRestartResultVO adbdFail(AiboxAdbdRestartResultVO result, long begin, String message) {
        result.setSuccess(Boolean.FALSE);
        result.setMessage(message);
        result.setCostMs(System.currentTimeMillis() - begin);
        log.warn("[AIBOX-ADBD] 重启失败, deviceId={}, nodeIp={}, conIdx={}, message={}",
                result.getDeviceId(), result.getNodeIp(), result.getContainerIndex(), message);
        return result;
    }

    @Override
    public void modifyDeviceInfo(MobileDevice mobileDevice) {
        this.update(Wrappers.lambdaUpdate(MobileDevice.class)
                .set(MobileDevice::getDeviceAliases, mobileDevice.getDeviceAliases())
                .eq(MobileDevice::getId, mobileDevice.getId()));
    }

    @Override
    public MobileDevice getDeviceByDeviceIdx(BindingMobileDTO dto) {
        List<MobileDevice> devices = this.list(Wrappers.lambdaQuery(MobileDevice.class)
                .eq(MobileDevice::getDeviceIdx, dto.getDeviceIdx()).or().eq(MobileDevice::getDeviceNo, dto.getDeviceIdx()));
        if (CollUtil.isNotEmpty(devices)) {
            return devices.get(0);
        }
        return null;
    }

    /**
     * 新增真机
     *
     * @param deviceParams 新增参数
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public List<String> add(List<AddMobileDeviceParam> deviceParams) {

        if (CollectionUtils.isEmpty(deviceParams)) {
            return Collections.emptyList();
        }

        // 检查序列号是否已存在
        List<String> serialNumbers = deviceParams.stream()
                .map(AddMobileDeviceParam::getSerialNumber)
                .filter(StrUtil::isNotBlank)
                .toList();

        List<MobileDevice> existingDevices = new ArrayList<>();
        if (CollUtil.isNotEmpty(serialNumbers)) {
            existingDevices = this.list(new LambdaQueryWrapper<MobileDevice>()
                    .in(MobileDevice::getSerialNumber, serialNumbers));
        }

        // 分离需要新增和更新的设备
        List<MobileDevice> devicesToSave = new ArrayList<>();
        List<MobileDevice> devicesToUpdate = new ArrayList<>();

        for (AddMobileDeviceParam deviceParam : deviceParams) {

            // 查找是否已存在该序列号的设备
            Optional<MobileDevice> existingDeviceOpt = existingDevices.stream()
                    .filter(device -> deviceParam.getSerialNumber().equals(device.getSerialNumber()))
                    .findFirst();

            if (existingDeviceOpt.isPresent()) {
                // 存在则更新设备信息
                MobileDevice existingDevice = existingDeviceOpt.get();
                BeanUtil.copyProperties(deviceParam, existingDevice);

                // 更新必要的字段
                existingDevice.setIsRealPhone(String.valueOf(Boolean.TRUE));
                existingDevice.setDeviceHost("UN-KNOW");
                existingDevice.setIccid("UN-KNOW");
                existingDevice.setAgentVersion("UN-KNOW");
                existingDevice.setDeviceStatus(deviceParam.getDeviceStatus());
                existingDevice.setDeployed(true);
                existingDevice.setDeviceIp(deviceParam.getSerialNumber());
                existingDevice.setModel(deviceParam.getDeviceMode());
                existingDevice.setBrand(deviceParam.getManufacturer());
                existingDevice.setDeviceCategory(deviceParam.getManufacturer());
                existingDevice.setManufacturer(deviceParam.getManufacturer());
                existingDevice.setDeviceCode(deviceParam.getBrand());
                devicesToUpdate.add(existingDevice);
            } else {
                // 不存在则新增设备
                MobileDevice device = new MobileDevice();
                BeanUtil.copyProperties(deviceParam, device);

                // 设置默认值
                device.setIsRealPhone(String.valueOf(Boolean.TRUE));
                device.setDeviceHost("UN-KNOW");
                device.setIccid("UN-KNOW");
                device.setAgentVersion("UN-KNOW");
                device.setDeployed(true);
                device.setDeviceNo(String.valueOf(deviceLockDao.getDeviceIdx(NUM_PREFIX)));
                device.setDeviceIdx(String.valueOf(deviceLockDao.getDeviceIdx(NUM_PREFIX)));
                device.setImei("OTHER");
                device.setBrand("OTHER");
                device.setDeviceIp(deviceParam.getSerialNumber());
                device.setPhoneNumber("155-5555-5555");
                device.setDeviceStatus(deviceParam.getDeviceStatus());
                device.setModel(deviceParam.getDeviceMode());
                device.setBrand(deviceParam.getManufacturer());
                device.setDeviceCategory(deviceParam.getManufacturer());
                device.setManufacturer(deviceParam.getManufacturer());
                device.setDeviceCode(deviceParam.getBrand());

                devicesToSave.add(device);
            }
        }

        // 批量保存和更新
        if (!devicesToSave.isEmpty()) {
            this.saveBatch(devicesToSave);
        }

        if (!devicesToUpdate.isEmpty()) {
            this.updateBatchById(devicesToUpdate);
        }

        // 返回id集合
        return devicesToSave.stream()
                .map(device -> device.getId().toString())
                .toList();
    }

    @Override
    public String aiBoxOneClickNewDevice(OnClickNewDeviceDTO dto) throws IOException {
        if (ArmChipEnum.ARM_3588.equals(dto.getChipCode())) {
            throw new BusinessException(I18nUtils.getMessage("exception.mobile.arm.3588"));
        }
        MobileDevice device = this.getById(dto.getDeviceId());
        if (device == null) {
            throw new BusinessException("设备不存在：" + dto.getDeviceId());
        }
        // 云机一键新机：云机跑在云平台容器里，本地 adb 那套不适用，走云 IaaS 开放平台。
        // 按设备所属服务器的芯片类型判断，不依赖前端传的 chipCode。
        if (cloudPhoneQuickNewService.isCloudDevice(device)) {
            log.info("开始云机一键新机，设备编号：[{}]", dto.getDeviceId());
            return cloudPhoneQuickNewService.quickNew(device, dto);
        }
        // 百度盒子一键新机
        if (ArmChipEnum.AIBOX_L02.equals(dto.getChipCode())) {
            // 品牌与型号至少要有一个，盒子新机靠它们决定刷成什么机器
            if (StrUtil.isBlank(dto.getBrand()) && StrUtil.isBlank(dto.getCategory())) {
                throw new BusinessException("品牌与型号不可为空");
            }
            long chainStart = System.currentTimeMillis();
            AiboxNewDeviceService.AiboxChainResult chain = aiboxNewDeviceService.runNewDeviceChain(
                    device, dto.getBrand(), dto.getCategory(), dto.getAreaCodeZone());
            if (!chain.isSuccess()) {
                // 失败原因显性化：前端可直接看到是设备离线、容器未运行、超时还是某条指令失败
                log.error("[AIBOX新机] 单台执行失败, deviceId={}, deviceIp={}, stage={}, message={}, cost={}ms",
                        device.getId(), device.getDeviceIp(), chain.getStage(), chain.getMessage(), chain.getDurationMs());
                throw new BusinessException("一键新机失败（阶段：" + chain.getStage() + "）：" + chain.getMessage());
            }
            String result = chain.getResult();
            Map<String, String> prop = chain.getProp();
            log.info("[AIBOX新机] 单台执行完成, deviceId={}, deviceIp={}, cost={}ms, clipboardEnabled={}, clipboard={}, stageCosts={}",
                    device.getId(), device.getDeviceIp(), System.currentTimeMillis() - chainStart,
                    chain.getClipboardEnabled(), chain.getClipboardMessage(), chain.stageSummary());
            // 改机指令与硬件信息解析统一由 AiboxNewDeviceService 执行，这里只负责落库
            device.setDeviceMode(prop.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_MODEL.getAdbKey()));
            device.setManufacturer(prop.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_MANUFACTURER.getAdbKey()));
            device.setSystemVersion(chain.getSystemVersion());
            // 分辨率以回读校验结果为准，未生效时保留原值
            if (StrUtil.isNotBlank(chain.getResolutionRatio())) {
                device.setResolutionRatio(chain.getResolutionRatio());
            }
            device.setBaseBand(prop.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_BASEBAND.getAdbKey()));
            device.setBrand(prop.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_BRAND.getAdbKey()));
            device.setModel(prop.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_MODEL.getAdbKey()));
            device.setImei(prop.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_IMEI.getAdbKey()));

            device.setSn(prop.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_SN.getAdbKey()));
            device.setSerialNumber(prop.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_SERIAL_NO.getAdbKey()));
            device.setDeployed(Boolean.TRUE);// 标识是否一键新机过
            device.setDeviceCategory(prop.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_MODEL.getAdbKey()));
            device.setPhoneNumber(prop.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_PHONENUM.getAdbKey()));
            device.setNetOperator(prop.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_NET.getAdbKey()));
            device.setImsi(prop.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_IMSI.getAdbKey()));
            device.setIccid(prop.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_ICCID.getAdbKey()));
            // MAC 以盒子 API 返回为准（ADB 的 net.if.mac 是容器网卡地址，不是设备物理 MAC），拿不到时保留原值
            String boxMac = resolveAiboxMacFromBox(device);
            if (StrUtil.isNotBlank(boxMac)) {
                device.setDeviceMac(boxMac);
            }
            if (StrUtil.isBlank(device.getPhoneNumber()) || StrUtil.isBlank(device.getNetOperator())) {
                String sim1 = JSONUtil.parseObj(result).get("sim", String.class);
                if (!sim1.contains("error")) {
                    Map<String, String> sim = JSONUtil.parseObj(result).get("sim", Map.class);
                    if (sim != null && !sim.isEmpty()) {
                        String phoneNumber = sim.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_PHONENUM.getAdbKey());
                        if (StrUtil.isNotBlank(phoneNumber)) {
                            device.setPhoneNumber(phoneNumber);
                        }
                        String netOperator = sim.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_NET.getAdbKey());
                        if (StrUtil.isNotBlank(netOperator)) {
                            device.setNetOperator(netOperator);
                        }
                        device.setIccid(sim.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_ICCID.getAdbKey()));
                        device.setImsi(sim.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_IMSI.getAdbKey()));
                    }
                }
            }
            try {
                this.modifyDeviceInfo(device, dto.getPhoneNumber(), dto.getNetOperator(), dto.getImei(),
                        dto.getImsi(), dto.getIccid(), dto.getSn(), dto.getSerialNumber(), device.getDeviceCategory(), device.getDeviceIp());
            } catch (IOException e) {
                log.error("修改设备信息失败：{}", e.getMessage());
            }
            updateById(device);
//            this.callLeaseDhcp(device.getDeviceIp(), device.getDeviceMac());
            // 一键新机链内的 STAGE_DG_PROXY 执行了 dg config -a proxy.enabled=false，
            // 设备此时处于裸奔状态。必须在 RESTART 之前补回黑洞：
            // 重启后 adb 断开无法下发，且 dg 配置持久化在 /data/misc/dg 能跨重启保留。
            // 已是黑洞或正式代理时守卫内部会跳过，不会覆盖正式代理。
            if (AiboxProxyBlackholeGuard.shouldApplyAfterNewDevice(chain.isSuccess())) {
                boolean blackhole = aiboxProxyBlackholeGuard.ensureBlackhole(device.getDeviceIp());
                log.info("[AIBOX新机] 重启前补发黑洞代理, deviceId={}, deviceIp={}, result={}",
                        device.getId(), device.getDeviceIp(), blackhole);
            }
            aiBoxL02Client.optAI_BOXDevice(AIBOXOperation.builder().opType(AIBoxOpType.RESTART)
                            .vmSN(device.getDeviceCode()).build(),
                    device.getNodeIp());
            return dto.getDeviceId();
            // 云端未来一件新机
        } else if (ArmChipEnum.C_ARM_392000.equals(dto.getChipCode())) {
            log.info("开始云端未来一键新机");
            // 登录云端未来
            NewCARMResp<Object> objectNewCARMResp = c_arm_3920_Client.newLogin(device.getDeviceIp(), port, new CARMLoginReq(mobile, password));
            if (!objectNewCARMResp.getCode().equals(0)) {
                log.error("登录云端未来失败：{}", objectNewCARMResp.getMessage());
                return dto.getDeviceId();
            }
            log.info("登录云端未来成功");
            // 新机操作
            NewCARMResp<Object> newCARMResp = c_arm_3920_Client.newDeviceRandom(device.getDeviceIp(), port, "CN", dto.getCategory());
            if (!newCARMResp.getCode().equals(0)) {
                log.error("新机操作失败：{}", newCARMResp.getMessage());
                return dto.getDeviceId();
            }
            log.info("新机操作成功");
            // 查询设备板子信息
            ArmNodes armNodes = armNodesMapper.selectById(device.getNodeId());
            // 获取设备是节点的第几台设备
            NewCARMPadsListResp<Object> objectNewCARMPadsListResp = c_arm_3920_Client.newPadsList(device.getNodeIp());
            if (!objectNewCARMPadsListResp.getCode().equals(0)) {
                log.error("获取节点下设备详情失败");
                return dto.getDeviceId();
            }
            log.info("获取节点下设备详情成功");
            List<NewCARMPadsListResp.ResponseField> datum = objectNewCARMPadsListResp.getData();
            // 取相同ip的设备的vid
            Integer vid = datum.stream()
                    .filter(item -> item.getIp().equals(device.getDeviceIp()))
                    .findFirst()
                    .map(NewCARMPadsListResp.ResponseField::getVid)
                    .orElse(null);
            log.info("设备vid：{}", vid);

            // 重启设备
            String proxyUrl = "http://" + device.getNodeIp() + "/vm/set?vid=" + vid + "&act=reboot";
            log.info("重启指令的 proxyUrl:{}", proxyUrl);
            NewCARMResp<Object> resp = c_arm_3920_Client.newStartOrStop(host, portValue, armNodes.getBoardSn(), proxyUrl, String.valueOf(vid), "reboot");
            if (!resp.getCode().equals(0)) {
                log.error("重启设备失败");
                return dto.getDeviceId();
            }
            log.info("重启设备成功");

            // 查询设备信息
            String url = "http://" + device.getDeviceIp() + ":18081/app/device/info";
            log.info("设备sn：{}", device.getDeviceCode());
            DeviceInfoResp<Object> deviceInfo = c_arm_3920_Client.newDeviceInfo(host, portValue, device.getDeviceCode(), url);
            if (!deviceInfo.getStatusCode().equals(0)) {
                log.error("查询设备信息失败");
                return dto.getDeviceId();
            }
            log.info("查询设备信息成功");

            // 更新设备信息
            device.setDeviceMode(dto.getBrand());
            device.setImsi(deviceInfo.getData().getImsi());
            device.setImei(deviceInfo.getData().getImei());
            device.setDeviceCategory(deviceInfo.getData().getDname());
            device.setIccid(deviceInfo.getData().getIccid());
            device.setSerialNumber(deviceInfo.getData().getImsi());
            device.setBrand(deviceInfo.getData().getRoProductBrand());
            device.setPhoneNumber(deviceInfo.getData().getNbPrefix() + deviceInfo.getData().getPhoneNum());
            device.setDeployed(Boolean.TRUE);
            mobileDeviceMapper.updateById(device);
            log.info("更新设备信息成功");

        } else if (ArmChipEnum.CLOUD_PHONE.equals(dto.getChipCode())) {
            // 云机一键新机：云机跑在云平台容器里，本地 adb 那套不适用，
            // 走云 IaaS 开放平台的一键新机任务，由平台重新生成实例与设备身份信息
            log.info("开始云机一键新机，设备编号：[{}]", dto.getDeviceId());
            return cloudPhoneQuickNewService.quickNew(device, dto);
        }
        return dto.getDeviceId();
    }



    /**
     * 从 classpath:cloud_future_mobile_categories.json 加载手机品牌型号列表（仅加载一次，后续走缓存）
     */
    private GetMobileDeviceBrandResp loadMobileBrandResp() {
        if (mobileBrandRespCache != null) {
            return mobileBrandRespCache;
        }
        synchronized (this) {
            if (mobileBrandRespCache != null) {
                return mobileBrandRespCache;
            }
            try {
                ClassPathResource resource = new ClassPathResource("cloud_future_mobile_categories.json");
                try (InputStream is = resource.getInputStream()) {
                    mobileBrandRespCache = JSON.parseObject(is, StandardCharsets.UTF_8, GetMobileDeviceBrandResp.class);
                }
            } catch (IOException e) {
                log.error("加载手机品牌型号列表失败", e);
            }
            return mobileBrandRespCache;
        }
    }

    /**
     * 根据品牌名从 JSON 配置中随机获取一个型号
     *
     * @param brand 手机品牌
     * @return 随机型号，未找到返回 null
     */
    private String getRandomModelByBrand(String brand) {
        GetMobileDeviceBrandResp resp = loadMobileBrandResp();
        if (resp == null || CollUtil.isEmpty(resp.getMobileDeviceModels())) {
            log.warn("手机品牌型号列表为空");
            return null;
        }
        return resp.getMobileDeviceModels().stream()
                .filter(m -> m.getBrand().equalsIgnoreCase(brand))
                .findFirst()
                .map(m -> {
                    List<GetMobileDeviceBrandResp.MobileDeviceCategories> categories = m.getCategories();
                    if (CollUtil.isEmpty(categories)) {
                        return null;
                    }
                    return categories.get(new Random().nextInt(categories.size())).getModel();
                })
                .orElse(null);
    }

    @Override
    public BatchResultSummaryDTO batchAiBoxOneClickNewDevice(BatchOnClickNewDeviceDTO onClickNewDeviceDTO) throws IOException {
        long totalStart = System.currentTimeMillis();
        List<BatchOnClickNewDeviceDTO.OnClickNewDeviceReq> deviceReqs = onClickNewDeviceDTO.getDeviceReqs();
        List<BatchOnClickNewDeviceDTO.OnClickNewBrandReq> brandReqs = onClickNewDeviceDTO.getOnClickNewBrandReqs();
        List<BatchOnClickNewDeviceDTO.OnClickNewNetOperatorReq> operatorReqs = onClickNewDeviceDTO.getOperatorReqs();
        if (CollUtil.isEmpty(deviceReqs) || CollUtil.isEmpty(brandReqs) || CollUtil.isEmpty(operatorReqs)) {
            log.warn("批量一键新机参数为空: deviceReqs={}, brandReqs={}, operatorReqs={}",
                    CollUtil.size(deviceReqs), CollUtil.size(brandReqs), CollUtil.size(operatorReqs));
            return new BatchResultSummaryDTO();
        }

        Random random = new Random();
        // 设备一次性批量加载：原来逐台 getById，N 次 DB 往返全部发生在任何并发动作之前
        Map<String, MobileDevice> deviceMap = loadBatchDevices(deviceReqs);
        // AIBOX 设备按 nodeIp 分组预检：同一台盒子只拉一次实况，非运行态直接返回可读原因
        List<MobileDevice> aiboxDevices = deviceReqs.stream()
                .filter(req -> ArmChipEnum.AIBOX_L02.equals(req.getChipCode()))
                .map(req -> deviceMap.get(req.getDeviceId()))
                .filter(Objects::nonNull)
                .toList();
        Map<String, List<DeviceVo>> boxSnapshots = aiboxNewDeviceService.loadBoxSnapshots(aiboxDevices);

        // deviceId -> 异步任务，超时后仍能按设备给出「处理中」结果
        Map<String, CompletableFuture<BatchOneClickResult>> pendingFutures = new LinkedHashMap<>();
        // 进入异步段之前就已经有确定结论的结果（参数校验失败、预检未通过）
        Map<String, BatchOneClickResult> settledResults = new LinkedHashMap<>();

        for (BatchOnClickNewDeviceDTO.OnClickNewDeviceReq req : deviceReqs) {
            log.info("[批量新机] 开始处理, deviceId={}, chipCode={}", req.getDeviceId(), req.getChipCode());

            // 1. 设备存在性校验：失败必须产出该台的失败结果，不能静默丢弃
            MobileDevice device = deviceMap.get(req.getDeviceId());
            if (device == null || StrUtil.isBlank(device.getDeviceIp())) {
                log.error("[批量新机] 设备不存在或IP为空, deviceId={}", req.getDeviceId());
                settledResults.put(req.getDeviceId(), batchFail(req.getDeviceId(), null, "PARAM_CHECK",
                        "设备不存在或设备IP为空", 0L, null));
                continue;
            }

            // 2. AIBOX 状态预检：容器不在运行态时直接给出原因，跳过完整 adb 链
            if (ArmChipEnum.AIBOX_L02.equals(req.getChipCode())) {
                long precheckStart = System.currentTimeMillis();
                AiboxNewDeviceService.AiboxPrecheckResult precheck =
                        aiboxNewDeviceService.precheck(device, boxSnapshots);
                if (precheck.isKnown() && !precheck.isRunning()) {
                    log.warn("[批量新机] 预检未通过, deviceId={}, nodeIp={}, reason={}",
                            device.getId(), device.getNodeIp(), precheck.getMessage());
                    settledResults.put(req.getDeviceId(), batchFail(device.getId().toString(), device,
                            AiboxNewDeviceService.STAGE_PRECHECK, precheck.getMessage(),
                            System.currentTimeMillis() - precheckStart, null));
                    continue;
                }
            }

            // 3. 随机获取品牌/运营商配置
            BatchOnClickNewDeviceDTO.OnClickNewBrandReq brandReq = brandReqs.get(random.nextInt(brandReqs.size()));
            BatchOnClickNewDeviceDTO.OnClickNewNetOperatorReq operatorReq = operatorReqs.get(random.nextInt(operatorReqs.size()));

            // 3.1 仅传了品牌时，从 JSON 配置中随机获取一个型号
            String category = brandReq.getCategory();
            if (StrUtil.isBlank(category)) {
                category = getRandomModelByBrand(brandReq.getBrand());
                log.info("品牌[{}]随机获取型号: {}", brandReq.getBrand(), category);
            }

            // 3.2 解析运营商名称，netOperator 为 null 时用 netOperatorId 兜底
            String netOperatorName = operatorReq.getNetOperator() != null
                    ? operatorReq.getNetOperator()
                    : operatorReq.getNetOperatorId();

            final String deviceIp = device.getDeviceIp();
            final BatchOnClickNewDeviceDTO.OnClickNewBrandReq brand = brandReq;
            final String resolvedCategory = category;
            final String resolvedNetOperatorName = netOperatorName;
            final String operatorId = operatorReq.getNetOperatorId();
            final MobileDevice dev = device;
            final ArmChipEnum chipCode = req.getChipCode();

            // 4. 异步执行设备一键新机
            CompletableFuture<BatchOneClickResult> future = CompletableFuture.supplyAsync(() -> {
                long start = System.currentTimeMillis();
                try {
                    // 指纹生成从主线程移入异步段：原来每台设备都在主线程串行起一次 python 进程
                    GenFingerDTO finger = this.genFinger(null, operatorId);
                    if (finger == null) {
                        log.error("[批量新机] 指纹生成失败, deviceId={}", dev.getId());
                        return batchFail(dev.getId().toString(), dev, "FINGERPRINT",
                                "指纹生成失败，已跳过该设备", System.currentTimeMillis() - start, null);
                    }

                    // ========== 百度盒子 AIBOX_L02 ==========
                    if (ArmChipEnum.AIBOX_L02.equals(chipCode)) {
                        // 批量链路沿用改造前的「只按品牌改机」，型号仅在云端未来分支使用
                        return batchAiboxOneClick(dev, brand.getBrand(), resolvedNetOperatorName, finger, start);

                    // ========== 云端未来 C_ARM_392000 ==========
                    } else if (ArmChipEnum.C_ARM_392000.equals(chipCode)) {
                        log.info("开始云端未来批量一键新机, 设备: {}", dev.getId());

                        // 登录云端未来
                        NewCARMResp<Object> loginResp = c_arm_3920_Client.newLogin(dev.getDeviceIp(), port, new CARMLoginReq(mobile, password));
                        if (!loginResp.getCode().equals(0)) {
                            log.error("登录云端未来失败：{}", loginResp.getMessage());
                            return BatchOneClickResult.builder()
                                    .deviceIp(deviceIp)
                                    .success(false)
                                    .message("登录云端未来失败: " + loginResp.getMessage())
                                    .duration(System.currentTimeMillis() - start)
                                    .build();
                        }
                        log.info("登录云端未来成功");

                        // 新机操作
                        NewCARMResp<Object> newDeviceResp = c_arm_3920_Client.newDeviceRandom(dev.getDeviceIp(), port, "CN", resolvedCategory);
                        if (!newDeviceResp.getCode().equals(0)) {
                            log.error("新机操作失败：{}", newDeviceResp.getMessage());
                            return BatchOneClickResult.builder()
                                    .deviceIp(deviceIp)
                                    .success(false)
                                    .message("新机操作失败: " + newDeviceResp.getMessage())
                                    .duration(System.currentTimeMillis() - start)
                                    .build();
                        }
                        log.info("新机操作成功");

                        // 查询设备板子信息，获取 vid
                        ArmNodes armNodes = armNodesMapper.selectById(dev.getNodeId());
                        NewCARMPadsListResp<Object> padsListResp = c_arm_3920_Client.newPadsList(dev.getNodeIp());
                        if (!padsListResp.getCode().equals(0)) {
                            log.error("获取节点下设备详情失败");
                            return BatchOneClickResult.builder()
                                    .deviceIp(deviceIp)
                                    .success(false)
                                    .message("获取节点下设备详情失败")
                                    .duration(System.currentTimeMillis() - start)
                                    .build();
                        }
                        List<NewCARMPadsListResp.ResponseField> datum = padsListResp.getData();
                        Integer vid = datum.stream()
                                .filter(item -> item.getIp().equals(dev.getDeviceIp()))
                                .findFirst()
                                .map(NewCARMPadsListResp.ResponseField::getVid)
                                .orElse(null);
                        log.info("设备vid：{}", vid);

                        // 重启设备
                        String proxyUrl = "http://" + dev.getNodeIp() + "/vm/set?vid=" + vid + "&act=reboot";
                        NewCARMResp<Object> rebootResp = c_arm_3920_Client.newStartOrStop(host, portValue, armNodes.getBoardSn(), proxyUrl, String.valueOf(vid), "reboot");
                        if (!rebootResp.getCode().equals(0)) {
                            log.error("重启设备失败");
                            return BatchOneClickResult.builder()
                                    .deviceIp(deviceIp)
                                    .success(false)
                                    .message("重启设备失败")
                                    .duration(System.currentTimeMillis() - start)
                                    .build();
                        }
                        log.info("重启设备成功");

                        // 查询设备信息（硬件信息）
                        String url = "http://" + dev.getDeviceIp() + ":18081/app/device/info";
                        DeviceInfoResp<Object> deviceInfo = c_arm_3920_Client.newDeviceInfo(host, portValue, dev.getDeviceCode(), url);
                        if (!deviceInfo.getStatusCode().equals(0)) {
                            log.error("查询设备信息失败");
                            return BatchOneClickResult.builder()
                                    .deviceIp(deviceIp)
                                    .success(false)
                                    .message("查询设备信息失败")
                                    .duration(System.currentTimeMillis() - start)
                                    .build();
                        }
                        log.info("查询设备信息成功");

                        // 硬件信息来自 deviceInfo
                        dev.setDeviceMode(brand.getBrand());
                        dev.setBrand(deviceInfo.getData().getRoProductBrand());
                        dev.setDeviceCategory(deviceInfo.getData().getDname());

                        // 身份信息来自 genFinger
                        dev.setPhoneNumber(finger.getPhoneNum());
                        dev.setImei(finger.getImei());
                        dev.setSn(finger.getSn());
                        dev.setSerialNumber(finger.getSerialNumber());
                        dev.setImsi(finger.getImsi());
                        dev.setIccid(finger.getIccid());
                        dev.setNetOperator(resolvedNetOperatorName);
                        dev.setDeployed(Boolean.TRUE);

                        // 保存数据库
                        mobileDeviceMapper.updateById(dev);
                        log.info("设备批量一键新机完成(C_ARM_392000): {}", dev.getId());
                        return BatchOneClickResult.builder()
                                .deviceIp(deviceIp)
                                .success(true)
                                .duration(System.currentTimeMillis() - start)
                                .build();

                    } else {
                        log.warn("批量一键新机暂不支持芯片: {}", chipCode);
                        return BatchOneClickResult.builder()
                                .deviceIp(deviceIp)
                                .success(false)
                                .message("暂不支持芯片: " + chipCode)
                                .duration(System.currentTimeMillis() - start)
                                .build();
                    }
                } catch (Exception e) {
                    log.error("批量一键新机异常, 设备: {}", deviceIp, e);
                    try {
                        dev.setBrand("-");dev.setDeviceCategory("-");dev.setDeviceMode("-");
                        this.modifyDeviceInfo(dev, "-", "-", "-", "-", "-", "-", "-", "-", dev.getDeviceIp());
                        // 保存数据库
                        mobileDeviceMapper.updateById(dev);
                    } catch (IOException ex) {
                        log.error("[批量新机] 异常清理设备信息失败, deviceId={}", dev.getId(), ex);
                    }
                    return batchFail(dev.getId().toString(), dev, "EXECUTE",
                            "执行异常: " + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()),
                            System.currentTimeMillis() - start, null);
                }
            }, threadPool);
            pendingFutures.put(req.getDeviceId(), future);
        }

        // 5. 带总超时等待异步任务：超时未完成的设备返回「处理中」，不再无限等最慢一台
        try {
            CompletableFuture.allOf(pendingFutures.values().toArray(new CompletableFuture[0]))
                    .get(batchTotalTimeoutMs, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            log.warn("[批量新机] 等待超过 {}ms，未完成的设备按「处理中」返回, 总数={}, 未完成={}",
                    batchTotalTimeoutMs, pendingFutures.size(),
                    pendingFutures.values().stream().filter(f -> !f.isDone()).count());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("[批量新机] 等待结果被中断，未完成的设备按「处理中」返回");
        } catch (Exception e) {
            log.error("[批量新机] 等待执行结果异常", e);
        }

        BatchResultSummaryDTO summary = new BatchResultSummaryDTO();
        summary.setTotalCount(deviceReqs.size());
        int successCount = 0;
        int failedCount = 0;
        int processingCount = 0;
        long maxDuration = 0;

        // 按入参顺序输出结果，保证前端展示顺序稳定
        for (BatchOnClickNewDeviceDTO.OnClickNewDeviceReq req : deviceReqs) {
            BatchOneClickResult result = settledResults.get(req.getDeviceId());
            if (result == null) {
                CompletableFuture<BatchOneClickResult> future = pendingFutures.get(req.getDeviceId());
                if (future == null) {
                    result = batchFail(req.getDeviceId(), deviceMap.get(req.getDeviceId()), "PARAM_CHECK",
                            "设备未进入执行队列", 0L, null);
                } else if (future.isDone() && !future.isCompletedExceptionally() && !future.isCancelled()) {
                    try {
                        result = future.get();
                        if (result == null) {
                            result = batchFail(req.getDeviceId(), deviceMap.get(req.getDeviceId()), "EXECUTE",
                                    "执行未返回结果", 0L, null);
                        }
                    } catch (Exception e) {
                        log.error("[批量新机] 获取执行结果异常, deviceId={}", req.getDeviceId(), e);
                        result = batchFail(req.getDeviceId(), deviceMap.get(req.getDeviceId()), "EXECUTE",
                                "获取执行结果异常: " + e.getMessage(), 0L, null);
                    }
                } else {
                    // 超时仍在执行：后台线程会继续跑完并落库，这里只如实告知「处理中」
                    result = batchProcessing(req.getDeviceId(), deviceMap.get(req.getDeviceId()));
                }
            }
            normalizeBatchResult(result, deviceMap.get(req.getDeviceId()));
            summary.getResults().add(result);
            if (BatchOneClickResult.STATUS_SUCCESS.equals(result.getStatus())) {
                successCount++;
            } else if (BatchOneClickResult.STATUS_PROCESSING.equals(result.getStatus())) {
                processingCount++;
            } else {
                failedCount++;
            }
            maxDuration = Math.max(maxDuration, result.getDuration());
        }

        summary.setSuccessCount(successCount);
        summary.setFailedCount(failedCount);
        summary.setProcessingCount(processingCount);
        summary.setTotalDuration(System.currentTimeMillis() - totalStart);

        log.info("[批量新机] 完成: 总数={}, 成功={}, 失败={}, 处理中={}, 最慢单台={}ms, 总耗时={}ms",
                summary.getTotalCount(), summary.getSuccessCount(), summary.getFailedCount(),
                summary.getProcessingCount(), maxDuration, summary.getTotalDuration());

        reportBatchNewDevice(summary.getTotalCount(), summary.getFailedCount(), summary.getProcessingCount());
        return summary;
    }

    private void reportBatchNewDevice(int count, int failed, int processing) {
        try {
            boolean partial = failed > 0;
            NoticeReportParam param = new NoticeReportParam();
            param.setEventId("n6-new-device-" + java.time.LocalDate.now());
            param.setNoticeType("N6");
            param.setPhase("open");
            param.setStage(partial ? 3 : 2);
            param.setLevel(partial ? "AMBER" : "NEUTRAL");
            param.setTitle(partial
                    ? "批量一键新机完成，" + failed + " 台失败"
                    : "批量一键新机完成");
            param.setImpactText("本次处理 " + count + " 台设备"
                    + (failed > 0 ? "，失败 " + failed + " 台" : "")
                    + (processing > 0 ? "，" + processing + " 台处理中" : ""));
            param.setActionText(partial ? "查看失败清单" : "查看设备");
            param.setBizType("batch");
            param.setBizId("BATCH_NEW_DEVICE:" + java.time.LocalDate.now());
            param.setAggregationKey("N6:batch:BATCH_NEW_DEVICE:" + java.time.LocalDate.now());
            param.setReasonCode(partial ? "BATCH_PARTIAL_FAILED" : "BATCH_FINISHED");
            param.setBizLink("/Device/MobileManage");
            param.setBadge(partial);
            noticeCenterServiceProvider.getObject().report(param);
        } catch (Exception e) {
            log.warn("N6 一键新机完成通知失败", e);
        }
    }

    /**
     * 批量加载设备：一次 {@code IN} 查询替代逐台 {@code getById}。
     *
     * @param deviceReqs 批量入参
     * @return deviceId(字符串) -> 设备，未查到的设备不出现在结果里
     */
    private Map<String, MobileDevice> loadBatchDevices(List<BatchOnClickNewDeviceDTO.OnClickNewDeviceReq> deviceReqs) {
        Map<String, MobileDevice> deviceMap = new HashMap<>();
        List<Long> ids = deviceReqs.stream()
                .map(req -> parseDeviceId(req.getDeviceId()))
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (ids.isEmpty()) {
            return deviceMap;
        }
        Map<Long, MobileDevice> byId = this.listByIds(ids).stream()
                .collect(Collectors.toMap(MobileDevice::getId, device -> device, (a, b) -> a));
        for (BatchOnClickNewDeviceDTO.OnClickNewDeviceReq req : deviceReqs) {
            Long id = parseDeviceId(req.getDeviceId());
            if (id != null && byId.containsKey(id)) {
                deviceMap.put(req.getDeviceId(), byId.get(id));
            }
        }
        log.info("[批量新机] 设备批量加载完成, 请求数={}, 命中={}", deviceReqs.size(), deviceMap.size());
        return deviceMap;
    }

    /**
     * 解析设备ID，非数字返回 null（由调用方产出「设备ID非法」的失败结果）。
     */
    private Long parseDeviceId(String deviceId) {
        if (StrUtil.isBlank(deviceId)) {
            return null;
        }
        try {
            return Long.valueOf(deviceId.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * 在 AIBOX 设备上执行一条需要联网的改机命令（{@code dg mock update --brand/--model}）。
     * <p>
     * 黑洞代理 {@code 10.0.0.1:34567} 会掐断网络，而 {@code dg mock update} 要联网生成 SIM 指纹，
     * 实测返回 {@code SIM/IP generation failed: DNS resolution failed} 并被静默吞掉。
     * 因此执行期间临时摘掉黑洞，{@code finally} 无条件补回；正式代理不摘也不补。
     * <p>
     * 摘除失败时直接返回 null（不继续改机）：网络仍被黑洞阻断，改也只会静默失败。
     *
     * @param device  设备（取 deviceIp）
     * @param command 改机命令
     * @return 命令执行结果；黑洞摘除失败或设备 IP 为空时返回 null
     * @throws IOException 命令执行异常
     */
    private com.gy.android.cmdexec.ExecResult runAiboxBrandModelCommand(MobileDevice device,
                                                                       com.gy.android.cmd.AdbCmd command)
            throws IOException {
        String deviceIp = device.getDeviceIp();
        if (StrUtil.isBlank(deviceIp)) {
            log.warn("[AIBOX改机] 设备 IP 为空，跳过改机命令, deviceId={}", device.getId());
            return null;
        }
        boolean blackholeLifted = aiboxProxyBlackholeGuard.disableBlackhole(deviceIp);
        if (blackholeLifted) {
            log.info("[AIBOX改机] 已临时摘除黑洞代理, deviceId={}, deviceIp={}", device.getId(), deviceIp);
        }
        try {
            return ExecLocal.execCommand(command);
        } finally {
            if (blackholeLifted) {
                // 无条件补回：改机成功、失败、抛异常都要恢复黑洞，否则设备裸奔
                boolean restored = aiboxProxyBlackholeGuard.ensureBlackhole(deviceIp);
                log.info("[AIBOX改机] 改机后补回黑洞代理, deviceId={}, deviceIp={}, result={}",
                        device.getId(), deviceIp, restored);
            }
        }
    }

    /**
     * 改品牌/型号：黑洞生效时临时摘除，改完补回。
     * <p>
     * 供同包测试驱动，生产路径见 {@link #updateMobileDeviceByIds} 的 AIBOX 分支。
     *
     * @param device   设备
     * @param brand    新品牌；为空表示不改
     * @param category 新型号；为空表示不改
     * @return 是否至少下发了一条改机命令
     * @throws IOException 命令执行异常
     */
    boolean applyAiboxBrandModel(MobileDevice device, String brand, String category) throws IOException {
        boolean changed = false;
        if (StrUtil.isNotBlank(brand)) {
            this.runAiboxBrandModelCommand(device, new AiBoxDGOneClickBrandCmd(brand, device.getDeviceIp()));
            changed = true;
        }
        if (StrUtil.isNotBlank(category)) {
            this.runAiboxBrandModelCommand(device, new AiBoxDGOneClickModelCmd(category, device.getDeviceIp()));
            changed = true;
        }
        return changed;
    }

    /**
     * 批量链路的 AIBOX 单台执行：改机指令与结果解析复用 {@link AiboxNewDeviceService}，
     * 设备身份、落库与重启指令仍在本方法内完成，成功路径写入行为与改造前一致。
     *
     * @param dev            设备
     * @param brand          目标品牌（批量链路沿用改造前的「只按品牌改机」）
     * @param netOperatorName 运营商名称
     * @param finger         指纹信息
     * @param start          该设备开始执行的毫秒时间戳
     * @return 该设备的执行结果
     */
    BatchOneClickResult batchAiboxOneClick(MobileDevice dev, String brand, String netOperatorName,
                                           GenFingerDTO finger, long start) {
        AiboxNewDeviceService.AiboxChainResult chain =
                aiboxNewDeviceService.runNewDeviceChain(dev, brand, null, null);
        if (!chain.isSuccess()) {
            // 保留改造前的失败处理：写 "-" 占位并落库，避免库里残留半改的机型信息
            try {
                dev.setBrand("-");
                dev.setDeviceCategory("-");
                dev.setDeviceMode("-");
                this.modifyDeviceInfo(dev, "-", "-", "-", "-", "-", "-", "-", "-", dev.getDeviceIp());
                mobileDeviceMapper.updateById(dev);
            } catch (IOException ex) {
                log.error("[批量新机] 失败占位写入异常, deviceId={}", dev.getId(), ex);
            }
            return batchFail(dev.getId().toString(), dev, chain.getStage(), chain.getMessage(),
                    System.currentTimeMillis() - start, chain.stageSummary());
        }

        Map<String, String> prop = chain.getProp();
        dev.setDeviceMode(prop.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_MODEL.getAdbKey()));
        dev.setManufacturer(prop.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_MANUFACTURER.getAdbKey()));
        dev.setSystemVersion(chain.getSystemVersion());
        // 分辨率以回读校验结果为准，未生效时保留原值
        if (StrUtil.isNotBlank(chain.getResolutionRatio())) {
            dev.setResolutionRatio(chain.getResolutionRatio());
        }
        dev.setBaseBand(prop.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_BASEBAND.getAdbKey()));
        dev.setBrand(prop.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_BRAND.getAdbKey()));
        dev.setModel(prop.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_MODEL.getAdbKey()));
        // MAC 以盒子 API 返回为准（ADB 的 net.if.mac 是容器网卡地址，不是设备物理 MAC），拿不到时保留原值
        String boxMac = resolveAiboxMacFromBox(dev);
        if (StrUtil.isNotBlank(boxMac)) {
            dev.setDeviceMac(boxMac);
        }
        dev.setDeviceCategory(prop.get(AiboxDeviceAdbEnum.COMMAND_DEVICE_MODEL.getAdbKey()));

        // 身份信息来自 genFinger
        dev.setPhoneNumber(finger.getPhoneNum());
        dev.setNetOperator(netOperatorName);
        dev.setImei(finger.getImei());
        dev.setSn(finger.getSn());
        dev.setSerialNumber(finger.getSerialNumber());
        dev.setImsi(finger.getImsi());
        dev.setIccid(finger.getIccid());
        dev.setDeployed(Boolean.TRUE);

        // 调用 modifyDeviceInfo 写入指纹到设备
        try {
            this.modifyDeviceInfo(dev, finger.getPhoneNum(), netOperatorName, finger.getImei(),
                    finger.getImsi(), finger.getIccid(), finger.getSn(), finger.getSerialNumber(),
                    dev.getDeviceCategory(), dev.getDeviceIp());
        } catch (IOException e) {
            log.error("[批量新机] 修改设备信息失败, deviceId={}: {}", dev.getId(), e.getMessage());
        }

        // 保存数据库
        mobileDeviceMapper.updateById(dev);

        // 与单台链路一致：链内 STAGE_DG_PROXY 执行了 dg config -a proxy.enabled=false，设备此时裸奔。
        // 必须在 RESTART 之前补回黑洞：重启后 adb 断开无法下发，且 dg 配置持久化在 /data/misc/dg 能跨重启保留。
        // 已是黑洞或正式代理时守卫内部会跳过，不会覆盖正式代理；补发失败只记日志，不改批量结果。
        boolean blackhole = aiboxProxyBlackholeGuard.ensureBlackhole(dev.getDeviceIp());
        log.info("[批量新机] 重启前补发黑洞代理, deviceId={}, deviceIp={}, result={}",
                dev.getId(), dev.getDeviceIp(), blackhole);

        // 发送重启指令
        aiBoxL02Client.optAI_BOXDevice(AIBOXOperation.builder().opType(AIBoxOpType.RESTART)
                        .vmSN(dev.getDeviceCode()).build(),
                dev.getNodeIp());

        long duration = System.currentTimeMillis() - start;
        log.info("[批量新机] AIBOX 执行完成, deviceId={}, deviceIp={}, cost={}ms, clipboardEnabled={}, clipboard={}, stageCosts={}",
                dev.getId(), dev.getDeviceIp(), duration, chain.getClipboardEnabled(),
                chain.getClipboardMessage(), chain.stageSummary());
        return BatchOneClickResult.builder()
                .deviceId(dev.getId().toString())
                .deviceIp(dev.getDeviceIp())
                .nodeIp(dev.getNodeIp())
                .status(BatchOneClickResult.STATUS_SUCCESS)
                .success(true)
                .stage(AiboxNewDeviceService.STAGE_COMPLETED)
                .message("执行成功")
                .duration(duration)
                .stageCosts(chain.stageSummary())
                .build();
    }

    /**
     * 构造单台设备的失败结果。
     */
    private BatchOneClickResult batchFail(String deviceId, MobileDevice device, String stage, String message,
                                          long durationMs, String stageCosts) {
        log.warn("[批量新机] 设备失败, deviceId={}, deviceIp={}, stage={}, cost={}ms, message={}",
                deviceId, device == null ? null : device.getDeviceIp(), stage, durationMs, message);
        return BatchOneClickResult.builder()
                .deviceId(deviceId)
                .deviceIp(device == null ? null : device.getDeviceIp())
                .nodeIp(device == null ? null : device.getNodeIp())
                .status(BatchOneClickResult.STATUS_FAILED)
                .success(false)
                .stage(stage)
                .message(message)
                .duration(durationMs)
                .stageCosts(stageCosts)
                .build();
    }

    /**
     * 构造单台设备的「处理中」结果。
     */
    private BatchOneClickResult batchProcessing(String deviceId, MobileDevice device) {
        log.warn("[批量新机] 设备处理中, deviceId={}, deviceIp={}", deviceId,
                device == null ? null : device.getDeviceIp());
        return BatchOneClickResult.builder()
                .deviceId(deviceId)
                .deviceIp(device == null ? null : device.getDeviceIp())
                .nodeIp(device == null ? null : device.getNodeIp())
                .status(BatchOneClickResult.STATUS_PROCESSING)
                .success(false)
                .stage("ASYNC_WAIT")
                .message("处理超过 " + batchTotalTimeoutMs + "ms 仍未完成，后台继续执行，请稍后刷新设备状态")
                .duration(batchTotalTimeoutMs)
                .build();
    }

    /**
     * 补齐云端未来等分支未显式设置的公共字段，保证每台设备的返回结构一致。
     */
    private void normalizeBatchResult(BatchOneClickResult result, MobileDevice device) {
        if (result == null) {
            return;
        }
        if (StrUtil.isBlank(result.getDeviceId()) && device != null) {
            result.setDeviceId(device.getId().toString());
        }
        if (device != null) {
            if (StrUtil.isBlank(result.getDeviceIp())) {
                result.setDeviceIp(device.getDeviceIp());
            }
            if (StrUtil.isBlank(result.getNodeIp())) {
                result.setNodeIp(device.getNodeIp());
            }
        }
        if (StrUtil.isBlank(result.getStatus())) {
            result.setStatus(result.isSuccess() ? BatchOneClickResult.STATUS_SUCCESS : BatchOneClickResult.STATUS_FAILED);
        }
        if (StrUtil.isBlank(result.getStage())) {
            result.setStage(result.isSuccess() ? AiboxNewDeviceService.STAGE_COMPLETED : "EXECUTE");
        }
    }

    /**
     * 根据设备ip查询设备
     *
     * @param deviceIp 设备ip
     * @return 设备信息
     */
    @Override
    public MobileDevice getDeviceByIp(String deviceIp) {
        return mobileDeviceMapper.getDeviceByIp(deviceIp);
    }

    @Override
    public GenFingerDTO genFinger(NetEnum net, String operatorId) throws IOException {
        Random random = new Random();

        String userHome = System.getProperty("user.home");
        Path scriptDir = Paths.get(userHome, "data", "script");
        Path scriptFile = scriptDir.resolve("gen_fingerprint.py");

        if (!scriptFile.toFile().exists()) {
            Files.createDirectories(scriptDir);
            ClassPathResource resource = new ClassPathResource("script/gen_fingerprint.py");
            if (!resource.exists()) {
                throw new BusinessException(I18nUtils.getMessage("error.script.file.not.exists"));
            }
            try (InputStream inputStream = resource.getInputStream();
                 OutputStream outputStream = new FileOutputStream(scriptFile.toFile())) {
                byte[] buffer = new byte[1024];
                int length;
                while ((length = inputStream.read(buffer)) > 0) {
                    outputStream.write(buffer, 0, length);
                }
            }
        }

        if (StrUtil.isNotBlank(operatorId) || Objects.isNull(net)) {
            MobileOperator operator = operatorService.getById(operatorId);
            String[] phonePrefix = operator.getPhonePrefix().replace("[", "").replace("\"", "")
                    .replace("]", "").split(",");
            String profix = phonePrefix[0];
            if (phonePrefix.length > 1) {
                profix = phonePrefix[random.nextInt(phonePrefix.length - 1)];
            }
            String[] mncSplit = operator.getMnc().replace("[", "").replace("\"", "")
                    .replace("]", "").split(",");
            String mnc = mncSplit[0];
            if (mncSplit.length > 1) {
                mnc = mncSplit[random.nextInt(mncSplit.length - 1)];
            }
            com.gy.android.cmdexec.ExecResult execResult = ExecLocal.execCommand(new AiBoxDGGenCmd(scriptFile.toAbsolutePath().toString(), operator.getCountryCode(), profix,
                    "", operator.getMcc(), mnc, operator.getIssuerId(), operator.getPhoneLength()));
            if (execResult.getStates()) {
                GenFingerDTO bean = JSONUtil.toBean(execResult.getResult(), GenFingerDTO.class);
                bean.setAreaCodeZone(operator.getAreaCodeZone());
                return bean;
            }
        } else {
            com.gy.android.cmdexec.ExecResult execResult = ExecLocal.execCommand(new AiBoxDGGenCmd(scriptFile.toAbsolutePath().toString(),
                    net.getCountry_code(), net.getPhone_prefix()[random.nextInt(net.getPhone_prefix().length - 1)],
                    "", net.getMcc(), net.getMnc()[random.nextInt(net.getMcc().length() - 1)], net.getIssuer_id(), "8"));
            if (execResult.getStates()) {
                return JSONUtil.toBean(execResult.getResult(), GenFingerDTO.class);
            }
        }
        return null;
    }

    @Override
    public String pullUiTree(String ip, String port) throws IOException {
        return new DeviceClient().pullUiTree(ip, port);
    }

    @Override
    public String pullScreencap(String ip, String port) throws IOException {
        return new DeviceClient().pullScreencap(ip, port);
    }

    @Override
    public String wmByContainerId(String deviceIp, String deviceCode) throws JSchException, IOException {
        return new DeviceClient().wmByContainerId(deviceIp, deviceCode);
    }

    /**
     * 切换ADB用户
     *
     * @param container_ip
     * @return
     * @throws IOException
     */
    public Boolean swiftAdbUser(String container_ip) throws IOException {
        // 1. 加载 ClassPathResource 资源
        ClassPathResource resource = new ClassPathResource("script/BoxManager.py");
        if (!resource.exists()) {
            throw new BusinessException(I18nUtils.getMessage("error.script.file.not.exists"));
        }
        // 2. 创建临时文件并复制资源内容
        File tempFile = Files.createTempFile("script", ".py").toFile();
        try (InputStream inputStream = resource.getInputStream();
             OutputStream outputStream = new FileOutputStream(tempFile)) {
            byte[] buffer = new byte[1024];
            int length;
            while ((length = inputStream.read(buffer)) > 0) {
                outputStream.write(buffer, 0, length);
            }
            com.gy.android.cmdexec.ExecResult execResult = ExecLocal.execCommand(new AiBoxSwitchAdbUserCmd(tempFile.getAbsolutePath(), container_ip));
            return execResult.getStates();
        } finally {
            // 5. 清理临时文件
            if (tempFile != null && tempFile.exists()) {
                tempFile.delete();
            }
        }
    }

    /**
     * 修改设备信息
     *
     * @param phoneNumber
     * @param netOperator
     * @param imei
     * @param imsi
     * @param iccid
     * @param deviceIp
     * @throws IOException
     */
    private void modifyDeviceInfo(MobileDevice device, String phoneNumber, String netOperator, String imei, String imsi, String iccid, String sn, String serialNumber, String deviceName, String deviceIp) throws IOException {
        log.info("原imei:[{}]", device.getImei());
//        this.swiftAdbUser(device.getDeviceIp());
        // 手机号
        if (StrUtil.isNotBlank(phoneNumber)) {
            ExecLocal.execCommand(new AiBoxDGOneClickPhoneNumCmd(phoneNumber, deviceIp));
            device.setPhoneNumber(phoneNumber);
        }
        // 网络运行
        if (StrUtil.isNotBlank(netOperator)) {
            ExecLocal.execCommand(new AiBoxDGOneClickNetCmd(netOperator, deviceIp));
            device.setNetOperator(netOperator);
        }
        if (StrUtil.isNotBlank(imei)) {
            ExecLocal.execCommand(new AiBoxDGOneClickImeiCmd(imei, deviceIp));
            device.setImei(imei);
        }
        if (StrUtil.isNotBlank(imsi)) {
            ExecLocal.execCommand(new AiBoxDGOneClickImsiCmd(imsi, deviceIp));
            device.setImsi(imsi);
        }
        if (StrUtil.isNotBlank(iccid)) {
            ExecLocal.execCommand(new AiBoxDGOneClickIccidCmd(iccid, deviceIp));
            device.setIccid(iccid);
        }
        if (StrUtil.isNotBlank(serialNumber)) {
            ExecLocal.execCommand(new AiBoxDGOneClickSNCmd(serialNumber, deviceIp));
            device.setSn(sn);
            device.setSerialNumber(serialNumber);
        }
        if (StrUtil.isNotBlank(deviceName)) {
            ExecLocal.execCommand(new AiBoxDGDeviceNameCmd(deviceName, deviceIp));
            device.setDeviceName(deviceName);
        }
        log.info("新imei:[{}]", device.getImei());
    }

    /**
     * 外呼dhcp服务
     *
     * @param deviceIp
     * @param deviceMac
     */
    private void callLeaseDhcp(String deviceIp, String deviceMac) {
//        log.info("是否外呼：{}", leaseEnable);
//        if (!leaseEnable) return;
        Map<String, Object> foundArguments = new HashMap<>();
        foundArguments.put("ip-address", deviceIp);
        List<LeaseFoundResp> foundList = leaseClient.leaseFound(LeaseDHCPReq.builder()
                .service(List.of(SERVICE_NAME))
                .command(LeaseDHCPConstants.GET_BY_ADDRESS)
                .arguments(foundArguments)
                .build());
        LeaseFoundResp leaseFoundResp = CollUtil.isNotEmpty(foundList) ? foundList.get(0) : null;
        log.info("租约信息：{}", JSON.toJSONString(leaseFoundResp));
        if (leaseFoundResp != null && leaseFoundResp.isSuccess()
                && CollUtil.isNotEmpty(leaseFoundResp.getArguments().getHosts())) {
            Object subnetId = leaseFoundResp.getArguments().getHosts().get(0).get("subnet-id");
            Map<String, Object> delArguments = new HashMap<>();
            delArguments.put("ip-address", deviceIp);
            delArguments.put("subnet-id", subnetId);
            List<LeaseDefaultResp> delList = leaseClient.leaseDel(LeaseDHCPReq.builder()
                    .service(List.of(SERVICE_NAME))
                    .command(LeaseDHCPConstants.DELETE)
                    .arguments(delArguments)
                    .build());
            LeaseDefaultResp delResp = CollUtil.isNotEmpty(delList) ? delList.get(0) : null;
            log.info("删除租约信息：{}", JSON.toJSONString(delResp));
        }
        Map<String, Object> reservation = new HashMap<>();
        reservation.put("ip-address", deviceIp);
        reservation.put("hw-address", deviceMac);
        reservation.put("subnet-id", 1);
        LeaseDHCPReq build1 = LeaseDHCPReq.builder().command(LeaseDHCPConstants.ADD).service(List.of(SERVICE_NAME)).arguments(new HashMap<>()).build();
        build1.getArguments().put("reservation", reservation);
        List<LeaseDefaultResp> addList = leaseClient.leaseAdd(build1);
        LeaseDefaultResp addResp = CollUtil.isNotEmpty(addList) ? addList.get(0) : null;
        log.info("新增租约信息：{}", JSON.toJSONString(addResp));
    }


    /**
     * 根据设备id查询设备信息
     *
     * @param deviceId
     */
    @Override
    public PageMobileDeviceDTO selectMobileById(String deviceId) {
        PageMobileDeviceDTO mobileDevice = mobileDeviceMapper.selectMobileById(deviceId);
        return mobileDevice;
    }

    /**
     * 设备绑定状态
     *
     * @param deviceId 设备id
     * @return 是否绑定
     */
    @Override
    public String isBind(String deviceId) {
        return mobileDeviceMapper.isBind(deviceId);

    }

    /**
     * 获取设备列表
     *
     * @return 设备列表
     */
    @Override
    public List<MobileDevice> listDevice() {
        return mobileDeviceMapper.listDevice();
    }

    /**
     * 获取设备数量
     *
     * @return 设备数量
     */
    @Override
    public long countDeviceNum() {
        return mobileDeviceMapper.countDeviceNum();
    }

    /**
     * 设备新增备注
     *
     * @param deviceId 设备id
     * @param remark   备注
     */
    @Override
    public void addRemark(String deviceId, String remark) {
        MobileDevice mobileDevice = mobileDeviceMapper.selectById(deviceId);
        if (mobileDevice != null) {
            mobileDevice.setRemark(remark);
            mobileDeviceMapper.updateById(mobileDevice);
        }
    }

    /**
     * 设备锁定
     *
     * @param deviceIds 设备id
     * @param isLock    是否锁定
     * @return 结果
     */
    public void lock(List<String> deviceIds, Boolean isLock) {
        List<MobileDevice> mobileDevices = mobileDeviceMapper.selectBatchIds(deviceIds);
        ArrayList<MobileDevice> mobileDeviceList = new ArrayList<>();
        for (MobileDevice mobileDevice : mobileDevices) {
            mobileDevice.setIsLock(isLock);
            mobileDeviceList.add(mobileDevice);
        }
        this.updateBatchById(mobileDeviceList);
    }

    /**
     * 更新设备绑定状态
     *
     * @param deviceId 设备id
     */
    @Override
    public void updateBind(String deviceId, String isBind) {
        MobileDevice mobileDevice = mobileDeviceMapper.selectById(deviceId);
        if (ObjectUtil.isNotEmpty(mobileDevice)) {
            mobileDevice.setIsBindAccount(isBind);
            mobileDeviceMapper.updateById(mobileDevice);
        }
    }

    /**
     * 获取设备绑定用户信息
     *
     * @param deviceIds 设备id
     * @return 设备绑定用户信息
     */
    @Override
    public Page<UserInfoVO> selectUser(List<String> deviceIds) {
        if (CollUtil.isEmpty(deviceIds)) {
            Page<UserInfoVO> page = new Page<>();
            page.setRecords(new ArrayList<>());
            page.setTotal(0);
            return page;
        }

        Map<Long, Set<DeviceOrg>> deviceToUsersMap = new HashMap<>();
        for (String deviceId : deviceIds) {
            List<DeviceOrg> deviceOrgs = deviceOrgMapper.selectList(
                    new LambdaQueryWrapper<DeviceOrg>()
                            .eq(DeviceOrg::getDeviceId, Long.valueOf(deviceId)));

            if (CollUtil.isNotEmpty(deviceOrgs)) {
                deviceToUsersMap.put(Long.valueOf(deviceId), new HashSet<>(deviceOrgs));
            } else {
                deviceToUsersMap.put(Long.valueOf(deviceId), new HashSet<>());
            }
        }

        if (deviceToUsersMap.isEmpty()) {
            Page<UserInfoVO> page = new Page<>();
            page.setRecords(new ArrayList<>());
            page.setTotal(0);
            return page;
        }

        Set<Long> commonUserIds = null;
        for (Set<DeviceOrg> orgSet : deviceToUsersMap.values()) {
            Set<Long> userIds = orgSet.stream()
                    .map(org -> Long.valueOf(org.getUserId()))
                    .collect(Collectors.toSet());

            if (commonUserIds == null) {
                commonUserIds = new HashSet<>(userIds);
            } else {
                commonUserIds.retainAll(userIds);
            }
        }

        if (CollUtil.isEmpty(commonUserIds)) {
            Page<UserInfoVO> page = new Page<>();
            UserInfoVO adminVO = new UserInfoVO();
            adminVO.setUserId("1");
            adminVO.setUserName("admin");
            adminVO.setNickName("管理员");
            adminVO.setStatus("0");
            page.setRecords(Collections.singletonList(adminVO));
            page.setTotal(1);
            return page;
        }

        Long adminUserId = 1L;
        commonUserIds.add(adminUserId);

        Set<Long> finalCommonUserIds = commonUserIds;

        Map<String, UserInfoVO> userInfoMap = new HashMap<>();
        for (String deviceId : deviceIds) {
            List<UserInfoVO> userInfoList = deviceOrgMapper.getUserInfoByDeviceId(deviceId);
            if (CollUtil.isNotEmpty(userInfoList)) {
                for (UserInfoVO userInfo : userInfoList) {
                    if (finalCommonUserIds.contains(Long.valueOf(userInfo.getUserId()))) {
                        userInfoMap.put(userInfo.getUserId(), userInfo);
                    }
                }
            }
        }

        List<UserInfoVO> result = new ArrayList<>(userInfoMap.values());

        boolean hasAdmin = result.stream()
                .anyMatch(vo -> "1".equals(vo.getUserId()));

        if (!hasAdmin) {
            UserInfoVO adminVO = new UserInfoVO();
            adminVO.setUserId("1");
            adminVO.setUserName("admin");
            adminVO.setNickName("管理员");
            adminVO.setStatus("0");
            result.add(adminVO);
        }

        Page<UserInfoVO> page = new Page<>();
        page.setRecords(result);
        page.setTotal(result.size());

        return page;
    }

    /**
     * 获取设备绑定用户信息
     *
     * @param userIds 用户id
     * @return 设备绑定用户信息
     */
    @Override
    public Page<PageUserMobileDeviceDTO> selectDevice(List<String> userIds) {
        if (CollUtil.isEmpty(userIds)) {
            Page<PageUserMobileDeviceDTO> page = new Page<>();
            page.setRecords(new ArrayList<>());
            page.setTotal(0);
            return page;
        }

        List<Long> userIdsLong = userIds.stream()
                .map(Long::valueOf)
                .toList();

        Long adminUserId = 1L;
        boolean hasAdmin = userIdsLong.contains(adminUserId);

        if (hasAdmin) {
            List<Long> nonAdminUserIds = userIdsLong.stream()
                    .filter(id -> !id.equals(adminUserId))
                    .collect(Collectors.toList());

            if (nonAdminUserIds.isEmpty()) {
                List<MobileDevice> allDevices = mobileDeviceMapper.selectList(
                        new LambdaQueryWrapper<MobileDevice>()
                                .eq(MobileDevice::getDeleted, 0)
                );

                if (CollUtil.isEmpty(allDevices)) {
                    Page<PageUserMobileDeviceDTO> page = new Page<>();
                    page.setRecords(new ArrayList<>());
                    page.setTotal(0);
                    return page;
                }

                Set<Long> allDeviceIds = allDevices.stream()
                        .map(MobileDevice::getId)
                        .collect(Collectors.toSet());

                List<DeviceOrg> allDeviceOrgs = deviceOrgMapper.selectList(
                        new LambdaQueryWrapper<DeviceOrg>()
                );

                Map<Long, ArmServer> armServerMap = new HashMap<>();
                Set<Long> armIds = allDevices.stream()
                        .map(MobileDevice::getArmId)
                        .filter(Objects::nonNull)
                        .collect(Collectors.toSet());

                if (CollUtil.isNotEmpty(armIds)) {
                    List<ArmServer> armServers = armServerMapper.selectBatchIds(armIds);
                    armServerMap = armServers.stream()
                            .collect(Collectors.toMap(ArmServer::getId, server -> server));
                }

                List<Long> deviceIdsList = new ArrayList<>(allDeviceIds);
                List<Map<String, Object>> suiteInfoList = deviceOrgMapper.selectSuiteNamesByDeviceIds(deviceIdsList);

                Map<Long, List<String>> deviceToSuitesMap = new HashMap<>();
                for (Map<String, Object> suiteInfo : suiteInfoList) {
                    Long deviceId = ((Number) suiteInfo.get("device_id")).longValue();
                    String suiteName = (String) suiteInfo.get("suite_name");
                    deviceToSuitesMap.computeIfAbsent(deviceId, k -> new ArrayList<>()).add(suiteName);
                }

                Map<Long, List<DeviceOrg>> deviceUserMap = new HashMap<>();
                if (CollUtil.isNotEmpty(allDeviceOrgs)) {
                    deviceUserMap = allDeviceOrgs.stream()
                            .filter(org -> allDeviceIds.contains(org.getDeviceId()))
                            .collect(Collectors.groupingBy(DeviceOrg::getDeviceId));
                }

                Set<String> deviceIdsToQuery = allDeviceIds.stream()
                        .map(String::valueOf)
                        .collect(Collectors.toSet());

                Map<String, UserInfoVO> userInfoMap = new HashMap<>();
                for (String deviceId : deviceIdsToQuery) {
                    List<UserInfoVO> userInfoList = deviceOrgMapper.getUserInfoByDeviceId(deviceId);
                    if (CollUtil.isNotEmpty(userInfoList)) {
                        for (UserInfoVO userInfo : userInfoList) {
                            userInfoMap.put(userInfo.getUserId(), userInfo);
                        }
                    }
                }

                Map<Long, ArmServer> finalArmServerMap = armServerMap;
                Map<Long, List<String>> finalDeviceToSuitesMap = deviceToSuitesMap;
                Map<Long, List<DeviceOrg>> finalDeviceUserMap = deviceUserMap;
                List<PageUserMobileDeviceDTO> result = allDevices.stream().map(device -> {
                    PageUserMobileDeviceDTO dto = new PageUserMobileDeviceDTO();

                    dto.setDeviceId(String.valueOf(device.getId()));
                    dto.setDeviceIp(device.getDeviceIp());
                    dto.setRemark(device.getRemark());
                    dto.setIsLock(device.getIsLock());

                    List<String> suiteNames = finalDeviceToSuitesMap.getOrDefault(device.getId(), new ArrayList<>());
                    dto.setSuiteName(suiteNames);

                    ArmServer armServer = finalArmServerMap.get(device.getArmId());
                    if (armServer != null) {
                        dto.setServer(armServer.getAddress());
                        dto.setDeviceVersion(armServer.getArmArea());
                    }

                    List<DeviceOrg> orgList = finalDeviceUserMap.get(device.getId());
                    if (CollUtil.isNotEmpty(orgList)) {
                        List<UserInfoVO> userInfos = new ArrayList<>();
                        for (DeviceOrg org : orgList) {
                            UserInfoVO userInfo = userInfoMap.get(org.getUserId());
                            if (userInfo != null) {
                                userInfos.add(userInfo);
                            }
                        }

                        if (CollUtil.isEmpty(userInfos)) {
                            UserInfoVO adminInfo = new UserInfoVO();
                            adminInfo.setUserId("1");
                            adminInfo.setUserName("admin");
                            adminInfo.setNickName("管理员");
                            adminInfo.setStatus("0");
                            userInfos.add(adminInfo);
                        }

                        dto.setUserInfos(userInfos);
                    } else {
                        UserInfoVO adminInfo = new UserInfoVO();
                        adminInfo.setUserId("1");
                        adminInfo.setUserName("admin");
                        adminInfo.setNickName("管理员");
                        adminInfo.setStatus("0");
                        dto.setUserInfos(Collections.singletonList(adminInfo));
                    }

                    return dto;
                }).toList();

                Page<PageUserMobileDeviceDTO> page = new Page<>();
                page.setRecords(result);
                page.setTotal(result.size());

                return page;
            } else {
                List<DeviceOrg> deviceOrgs = deviceOrgMapper.selectList(
                        new LambdaQueryWrapper<DeviceOrg>()
                                .in(DeviceOrg::getUserId, nonAdminUserIds));

                Map<Long, Set<Long>> userIdToDeviceIdsMap = new HashMap<>();
                for (Long userId : nonAdminUserIds) {
                    userIdToDeviceIdsMap.put(userId, new HashSet<>());
                }

                if (CollUtil.isNotEmpty(deviceOrgs)) {
                    for (DeviceOrg org : deviceOrgs) {
                        userIdToDeviceIdsMap.computeIfAbsent(Long.valueOf(org.getUserId()), k -> new HashSet<>())
                                .add(org.getDeviceId());
                    }
                }

                Set<Long> commonDeviceIds = null;
                for (Set<Long> deviceIdSet : userIdToDeviceIdsMap.values()) {
                    if (commonDeviceIds == null) {
                        commonDeviceIds = new HashSet<>(deviceIdSet);
                    } else {
                        commonDeviceIds.retainAll(deviceIdSet);
                    }
                }

                if (CollUtil.isEmpty(commonDeviceIds)) {
                    Page<PageUserMobileDeviceDTO> page = new Page<>();
                    page.setRecords(new ArrayList<>());
                    page.setTotal(0);
                    return page;
                }

                List<MobileDevice> devices = mobileDeviceMapper.selectList(
                        new LambdaQueryWrapper<MobileDevice>()
                                .in(MobileDevice::getId, commonDeviceIds));

                if (CollUtil.isEmpty(devices)) {
                    Page<PageUserMobileDeviceDTO> page = new Page<>();
                    page.setRecords(new ArrayList<>());
                    page.setTotal(0);
                    return page;
                }

                Map<Long, ArmServer> armServerMap = new HashMap<>();
                Set<Long> armIds = devices.stream()
                        .map(MobileDevice::getArmId)
                        .filter(Objects::nonNull)
                        .collect(Collectors.toSet());

                if (CollUtil.isNotEmpty(armIds)) {
                    List<ArmServer> armServers = armServerMapper.selectBatchIds(armIds);
                    armServerMap = armServers.stream()
                            .collect(Collectors.toMap(ArmServer::getId, server -> server));
                }

                List<Long> deviceIdsList = new ArrayList<>(commonDeviceIds);
                List<Map<String, Object>> suiteInfoList = deviceOrgMapper.selectSuiteNamesByDeviceIds(deviceIdsList);

                Map<Long, List<String>> deviceToSuitesMap = new HashMap<>();
                for (Map<String, Object> suiteInfo : suiteInfoList) {
                    Long deviceId = ((Number) suiteInfo.get("device_id")).longValue();
                    String suiteName = (String) suiteInfo.get("suite_name");
                    deviceToSuitesMap.computeIfAbsent(deviceId, k -> new ArrayList<>()).add(suiteName);
                }

                Set<Long> finalCommonDeviceIds = commonDeviceIds;
                Map<Long, List<DeviceOrg>> deviceUserMap = deviceOrgs.stream()
                        .filter(org -> finalCommonDeviceIds.contains(org.getDeviceId()))
                        .collect(Collectors.groupingBy(DeviceOrg::getDeviceId));

                Set<String> deviceIdsToQuery = commonDeviceIds.stream()
                        .map(String::valueOf)
                        .collect(Collectors.toSet());

                Map<String, UserInfoVO> userInfoMap = new HashMap<>();
                for (String deviceId : deviceIdsToQuery) {
                    List<UserInfoVO> userInfoList = deviceOrgMapper.getUserInfoByDeviceId(deviceId);
                    if (CollUtil.isNotEmpty(userInfoList)) {
                        for (UserInfoVO userInfo : userInfoList) {
                            userInfoMap.put(userInfo.getUserId(), userInfo);
                        }
                    }
                }

                Map<Long, ArmServer> finalArmServerMap = armServerMap;
                Map<Long, List<String>> finalDeviceToSuitesMap = deviceToSuitesMap;
                List<PageUserMobileDeviceDTO> result = devices.stream().map(device -> {
                    PageUserMobileDeviceDTO dto = new PageUserMobileDeviceDTO();

                    dto.setDeviceId(String.valueOf(device.getId()));
                    dto.setDeviceIp(device.getDeviceIp());
                    dto.setRemark(device.getRemark());
                    dto.setIsLock(device.getIsLock());

                    List<String> suiteNames = finalDeviceToSuitesMap.getOrDefault(device.getId(), new ArrayList<>());
                    dto.setSuiteName(suiteNames);

                    ArmServer armServer = finalArmServerMap.get(device.getArmId());
                    if (armServer != null) {
                        dto.setServer(armServer.getAddress());
                        dto.setDeviceVersion(armServer.getArmArea());
                    }

                    List<DeviceOrg> orgList = deviceUserMap.get(device.getId());
                    if (CollUtil.isNotEmpty(orgList)) {
                        List<UserInfoVO> userInfos = new ArrayList<>();
                        for (DeviceOrg org : orgList) {
                            UserInfoVO userInfo = userInfoMap.get(org.getUserId());
                            if (userInfo != null) {
                                userInfos.add(userInfo);
                            }
                        }

                        if (CollUtil.isEmpty(userInfos)) {
                            UserInfoVO adminInfo = new UserInfoVO();
                            adminInfo.setUserId("1");
                            adminInfo.setUserName("admin");
                            adminInfo.setNickName("管理员");
                            adminInfo.setStatus("0");
                            userInfos.add(adminInfo);
                        }

                        dto.setUserInfos(userInfos);
                    } else {
                        UserInfoVO adminInfo = new UserInfoVO();
                        adminInfo.setUserId("1");
                        adminInfo.setUserName("admin");
                        adminInfo.setNickName("管理员");
                        adminInfo.setStatus("0");
                        dto.setUserInfos(Collections.singletonList(adminInfo));
                    }

                    return dto;
                }).toList();

                Page<PageUserMobileDeviceDTO> page = new Page<>();
                page.setRecords(result);
                page.setTotal(result.size());

                return page;
            }
        } else {
            List<DeviceOrg> deviceOrgs = deviceOrgMapper.selectList(
                    new LambdaQueryWrapper<DeviceOrg>()
                            .in(DeviceOrg::getUserId, userIdsLong));

            Map<Long, Set<Long>> userIdToDeviceIdsMap = new HashMap<>();
            for (Long userId : userIdsLong) {
                userIdToDeviceIdsMap.put(userId, new HashSet<>());
            }

            if (CollUtil.isNotEmpty(deviceOrgs)) {
                for (DeviceOrg org : deviceOrgs) {
                    userIdToDeviceIdsMap.computeIfAbsent(Long.valueOf(org.getUserId()), k -> new HashSet<>())
                            .add(org.getDeviceId());
                }
            }

            Set<Long> commonDeviceIds = null;
            for (Set<Long> deviceIdSet : userIdToDeviceIdsMap.values()) {
                if (commonDeviceIds == null) {
                    commonDeviceIds = new HashSet<>(deviceIdSet);
                } else {
                    commonDeviceIds.retainAll(deviceIdSet);
                }
            }

            if (CollUtil.isEmpty(commonDeviceIds)) {
                Page<PageUserMobileDeviceDTO> page = new Page<>();
                page.setRecords(new ArrayList<>());
                page.setTotal(0);
                return page;
            }

            List<MobileDevice> devices = mobileDeviceMapper.selectList(
                    new LambdaQueryWrapper<MobileDevice>()
                            .in(MobileDevice::getId, commonDeviceIds));

            if (CollUtil.isEmpty(devices)) {
                Page<PageUserMobileDeviceDTO> page = new Page<>();
                page.setRecords(new ArrayList<>());
                page.setTotal(0);
                return page;
            }

            Map<Long, ArmServer> armServerMap = new HashMap<>();
            Set<Long> armIds = devices.stream()
                    .map(MobileDevice::getArmId)
                    .filter(Objects::nonNull)
                    .collect(Collectors.toSet());

            if (CollUtil.isNotEmpty(armIds)) {
                List<ArmServer> armServers = armServerMapper.selectBatchIds(armIds);
                armServerMap = armServers.stream()
                        .collect(Collectors.toMap(ArmServer::getId, server -> server));
            }

            List<Long> deviceIdsList = new ArrayList<>(commonDeviceIds);
            List<Map<String, Object>> suiteInfoList = deviceOrgMapper.selectSuiteNamesByDeviceIds(deviceIdsList);

            Map<Long, List<String>> deviceToSuitesMap = new HashMap<>();
            for (Map<String, Object> suiteInfo : suiteInfoList) {
                Long deviceId = ((Number) suiteInfo.get("device_id")).longValue();
                String suiteName = (String) suiteInfo.get("suite_name");
                deviceToSuitesMap.computeIfAbsent(deviceId, k -> new ArrayList<>()).add(suiteName);
            }

            Set<Long> finalCommonDeviceIds = commonDeviceIds;
            Map<Long, List<DeviceOrg>> deviceUserMap = deviceOrgs.stream()
                    .filter(org -> finalCommonDeviceIds.contains(org.getDeviceId()))
                    .collect(Collectors.groupingBy(DeviceOrg::getDeviceId));

            Set<String> deviceIdsToQuery = commonDeviceIds.stream()
                    .map(String::valueOf)
                    .collect(Collectors.toSet());

            Map<String, UserInfoVO> userInfoMap = new HashMap<>();
            for (String deviceId : deviceIdsToQuery) {
                List<UserInfoVO> userInfoList = deviceOrgMapper.getUserInfoByDeviceId(deviceId);
                if (CollUtil.isNotEmpty(userInfoList)) {
                    for (UserInfoVO userInfo : userInfoList) {
                        userInfoMap.put(userInfo.getUserId(), userInfo);
                    }
                }
            }

            Map<Long, ArmServer> finalArmServerMap = armServerMap;
            Map<Long, List<String>> finalDeviceToSuitesMap = deviceToSuitesMap;
            List<PageUserMobileDeviceDTO> result = devices.stream().map(device -> {
                PageUserMobileDeviceDTO dto = new PageUserMobileDeviceDTO();

                dto.setDeviceId(String.valueOf(device.getId()));
                dto.setDeviceIp(device.getDeviceIp());
                dto.setRemark(device.getRemark());
                dto.setIsLock(device.getIsLock());

                List<String> suiteNames = finalDeviceToSuitesMap.getOrDefault(device.getId(), new ArrayList<>());
                dto.setSuiteName(suiteNames);

                ArmServer armServer = finalArmServerMap.get(device.getArmId());
                if (armServer != null) {
                    dto.setServer(armServer.getAddress());
                    dto.setDeviceVersion(armServer.getArmArea());
                }

                List<DeviceOrg> orgList = deviceUserMap.get(device.getId());
                if (CollUtil.isNotEmpty(orgList)) {
                    List<UserInfoVO> userInfos = new ArrayList<>();
                    for (DeviceOrg org : orgList) {
                        UserInfoVO userInfo = userInfoMap.get(org.getUserId());
                        if (userInfo != null) {
                            userInfos.add(userInfo);
                        }
                    }

                    if (CollUtil.isEmpty(userInfos)) {
                        UserInfoVO adminInfo = new UserInfoVO();
                        adminInfo.setUserId("1");
                        adminInfo.setUserName("admin");
                        adminInfo.setNickName("管理员");
                        adminInfo.setStatus("0");
                        userInfos.add(adminInfo);
                    }

                    dto.setUserInfos(userInfos);
                } else {
                    UserInfoVO adminInfo = new UserInfoVO();
                    adminInfo.setUserId("1");
                    adminInfo.setUserName("admin");
                    adminInfo.setNickName("管理员");
                    adminInfo.setStatus("0");
                    dto.setUserInfos(Collections.singletonList(adminInfo));
                }

                return dto;
            }).toList();

            Page<PageUserMobileDeviceDTO> page = new Page<>();
            page.setRecords(result);
            page.setTotal(result.size());

            return page;
        }
    }

    /**
     * 根据设备id查询设备信息
     *
     * @param deviceIds 设备id集合
     * @return 设备信息
     */
    @Override
    public List<MobileDevice> listByDeviceIds(List<String> deviceIds) {
        return mobileDeviceMapper.listByDeviceIds(deviceIds);
    }

    @Override
    public LeaseRouteResultVO updateLeaseRoute(LeaseRouteDTO dto) {
        List<MobileDevice> mobileDevices = this.listByIds(dto.getDeviceIds());
        mobileDevices.forEach(mobileDevice -> {
            Map<String, Object> foundArguments = new HashMap<>();
            foundArguments.put("ip-address", mobileDevice.getDeviceIp());
            List<LeaseFoundResp> foundList = leaseClient.leaseFound(LeaseDHCPReq.builder()
                    .service(List.of(SERVICE_NAME))
                    .command(LeaseDHCPConstants.GET_BY_ADDRESS)
                    .arguments(foundArguments)
                    .build());
            LeaseFoundResp leaseFoundResp = CollUtil.isNotEmpty(foundList) ? foundList.get(0) : null;
            log.info("DHCP信息：{}", JSON.toJSONString(leaseFoundResp));
            if (leaseFoundResp == null || !leaseFoundResp.isSuccess()
                    || CollUtil.isEmpty(leaseFoundResp.getArguments().getHosts())) {
                Map<String, Object> reservation = new HashMap<>();
                reservation.put("ip-address", mobileDevice.getDeviceIp());
                if (!mobileDevice.getDeviceMac().startsWith("00")) {
                    mobileDevice.setDeviceMac("00" + mobileDevice.getDeviceMac().substring(2));
                }
                reservation.put("hw-address", mobileDevice.getDeviceMac());
                reservation.put("subnet-id", 1);
                LeaseDHCPReq build1 = LeaseDHCPReq.builder().command(LeaseDHCPConstants.ADD).service(List.of(SERVICE_NAME)).arguments(new HashMap<>()).build();
                build1.getArguments().put("reservation", reservation);
                List<LeaseDefaultResp> addList = leaseClient.leaseAdd(build1);
                LeaseDefaultResp addResp = CollUtil.isNotEmpty(addList) ? addList.get(0) : null;
                log.info("新增DHCP信息：{}", JSON.toJSONString(addResp));
            }
            LeaseDHCPReq.LeaseDHCPReqBuilder dhcp4 = LeaseDHCPReq.builder().command(RESERVATION_UPDATE).service(List.of(SERVICE_NAME));
            Map<String, Object> arguments = new HashMap<>();
            arguments.put("subnet-id", 1);
            arguments.put("identifier-type", "hw-address");
            arguments.put("identifier", mobileDevice.getDeviceMac());// 用MAC地址定位旧记录
            Map<String, Object> reservation = new HashMap<>();
            reservation.put("subnet-id", 1);
            reservation.put("hw-address", mobileDevice.getDeviceMac());
            reservation.put("ip-address", mobileDevice.getDeviceIp());// 用MAC地址定位旧记录
            if (StrUtil.isNotBlank(dto.getRouteIp())) {
                Map<String, Object> option_data = new HashMap<>();
                option_data.put("name", "routers");
                option_data.put("data", dto.getRouteIp());
                reservation.put("option-data", List.of(option_data));
            }
            arguments.put("reservation", reservation);
            dhcp4.arguments(arguments);
            LeaseDHCPReq build = dhcp4.build();
            List<LeaseDefaultResp> resp = leaseClient.leaseRouteUpdate(build);
            if (resp != null && !resp.isEmpty() && resp.get(0).isSuccess()) {
                mobileDevice.setRouteIp(dto.getRouteIp());
            } else {
                throw new BusinessException("配置网络信息失败");
            }
        });
        this.updateBatchById(mobileDevices);
        return LeaseRouteResultVO.success(mobileDevices.size());
    }

    /**
     * 实时查询单台设备已安装第三方应用（ADB），内存过滤+内存分页。
     * <p>
     * 实现链路（数据源按优先级回退）：
     * <ol>
     *     <li>取 deviceIds[0] → getById 校验设备存在；云机走隧道「执行 IP:端口」，其它设备用 deviceIp:5555</li>
     *     <li>ADB 实时获取第三方包名：pm list packages -e -3（云机查询完断开传输，把云机唯一那条 ADB 连接让出去）</li>
     *     <li>multiGet 批量查 Redis {@code apk_info:{pkg}} 缓存（与 social 侧共享命名空间）</li>
     *     <li>缓存未命中的包名查 often_app 表（often 优先，含 version/size/appId 等完整字段）</li>
     *     <li>often 未命中的包名查 apk_upload_record 表（direct 次优先）</li>
     *     <li>缓存/平台表均无记录的包名 → appName 回退为包名，其余字段 null</li>
     *     <li>内存过滤 appName/packageName（忽略大小写）+ appName 排序 + subList 分页</li>
     * </ol>
     * 详细字段映射规则与异常场景见
     * {@link /dev/design/callfans-standard-设备已安装应用实时查询设计方案.md} 第 4、5 章。
     *
     * @param page 分页容器（current/size 由 controller 传入，records/total 由本方法回填）
     * @param req  查询条件（deviceIds 仅取第一个；appName/packageName 模糊过滤）
     * @return 全量结果（Page 包装，total/size = 实际条数，pages = 总页数）
     */
    @Override
    public Page<PageInstallRecordDTO> pageRealtimeInstalledApps(Page<PageInstallRecordDTO> page, PageInstallRecordParam req) {
        // 1. 入参校验
        if (CollUtil.isEmpty(req.getDeviceIds())) {
            throw new BusinessException("设备编码不可为空");
        }
        String deviceId = req.getDeviceIds().get(0);
        MobileDevice device = this.getById(deviceId);
        if (device == null) {
            throw new BusinessException(StrUtil.format("设备不存在: {}", deviceId));
        }
        // 2. 实时获取第三方应用包名
        List<String> packageNames;
        String adbAddress;
        if (isCloudPhoneDevice(device) && cloudAdbTunnelManager.isChannelOnly()) {
            // 只建通道模式：不对云机执行任何 adb 指令，也不用为这次查询建隧道。
            // 云机的 adbd 只接一条传输，应用这边一连就把 RPA 的传输顶掉了（对方一直 offline），
            // 所以查已安装应用改走云平台的脚本接口，脚本由平台下发到云机执行，不经过 ADB。
            packageNames = listCloudInstalledPackages(device);
            adbAddress = "云机脚本";
        } else {
            AdbEndpoint endpoint = resolveRealtimeAdbEndpoint(device);
            adbAddress = endpoint.host() + ":" + endpoint.port();
            try {
                packageNames = new AppClient().appList(endpoint.host(), String.valueOf(endpoint.port()), null);
            } catch (Exception e) {
                log.error("实时获取设备 {}({}) 已安装应用列表失败: {}", deviceId, adbAddress, e.getMessage(), e);
                throw new BusinessException(StrUtil.format("获取设备已安装应用列表失败: {}", e.getMessage()));
            } finally {
                // 云机的 adbd 只接一条传输：查询完不释放，这条传输会一直挂在本机 adb 服务里，
                // RPA 再连同一台云机就是 offline
                if (endpoint.cloud()) {
                    new AppClient().disconnect(endpoint.host(), String.valueOf(endpoint.port()));
                }
            }
        }
        log.info("设备 {}({}) 实时第三方应用包名 {} 个", deviceId, adbAddress, packageNames.size());

        // 空列表直接返回空分页
        if (CollUtil.isEmpty(packageNames)) {
            page.setRecords(Collections.emptyList());
            page.setTotal(0);
            return page;
        }

        // 3. 优先批量查 Redis 缓存（apk_info:{pkg}），一次 multiGet 减少 RTT
        List<String> cacheKeys = packageNames.stream()
                .map(pkg -> APK_INFO_CACHE_PREFIX + pkg)
                .collect(Collectors.toList());
        List<Object> cacheValues = redisTemplate.opsForValue().multiGet(cacheKeys);

        Map<String, ApkInfoResp> cacheMap = new HashMap<>();
        if (cacheValues != null) {
            for (int i = 0; i < packageNames.size(); i++) {
                Object cacheObj = cacheValues.get(i);
                if (cacheObj == null) {
                    continue;
                }
                ApkInfoResp cacheApk;
                if (cacheObj instanceof ApkInfoResp) {
                    cacheApk = (ApkInfoResp) cacheObj;
                } else {
                    // Redis 序列化器可能返回 LinkedHashMap，按 social 侧同样的方式兜底反序列化
                    String jsonStr = JSON.toJSONString(cacheObj);
                    cacheApk = JSON.parseObject(jsonStr, ApkInfoResp.class);
                }
                cacheMap.put(packageNames.get(i), cacheApk);
            }
        }
        log.info("设备 {}({}) 缓存命中应用 {}/{} 个", deviceId, adbAddress, cacheMap.size(), packageNames.size());

        // 4. 缓存未命中的包名 → often_app / apk_upload_record 表批量回查
        List<String> uncachedPackages = packageNames.stream()
                .filter(pkg -> !cacheMap.containsKey(pkg))
                .collect(Collectors.toList());

        // 4.1 often_app 一次性 IN 查询
        Map<String, OftenApp> oftenMap = CollUtil.isEmpty(uncachedPackages)
                ? Collections.emptyMap()
                : oftenAppService.list(
                        Wrappers.<OftenApp>lambdaQuery().in(OftenApp::getPackageName, uncachedPackages)
                ).stream().collect(Collectors.toMap(OftenApp::getPackageName, o -> o, (a, b) -> a, HashMap::new));

        // 4.2 仅对 often 未命中的包名查 apk_upload_record，减少 IN 量
        List<String> missingPackages = uncachedPackages.stream()
                .filter(pkg -> !oftenMap.containsKey(pkg))
                .collect(Collectors.toList());
        Map<String, ApkUploadRecord> directMap = CollUtil.isEmpty(missingPackages)
                ? Collections.emptyMap()
                : apkUploadRecordService.list(
                        Wrappers.<ApkUploadRecord>lambdaQuery().in(ApkUploadRecord::getPackageName, missingPackages)
                ).stream().collect(Collectors.toMap(ApkUploadRecord::getPackageName, d -> d, (a, b) -> a, HashMap::new));

        // 5. 组装 DTO（按数据源优先级回填：缓存 > often > direct > 包名兜底）
        List<PageInstallRecordDTO> records = packageNames.stream().map(pkg -> {
            PageInstallRecordDTO dto = new PageInstallRecordDTO();
            dto.setRecordId(pkg);
            dto.setDeviceId(deviceId);
            dto.setPackageName(pkg);
            dto.setInstallResult(Boolean.TRUE);

            // 5.1 缓存命中：用缓存里的 apkName/logo，installType/version/size 等保持 null
            ApkInfoResp cacheApk = cacheMap.get(pkg);
            if (cacheApk != null) {
                dto.setAppName(StrUtil.blankToDefault(cacheApk.getApkName(), pkg));
                dto.setAppIcon(ImageDataUriUtils.toDataUri(cacheApk.getLogo()));
                return dto;
            }

            // 5.2 often 表命中：补全 version/size/appId/installType
            OftenApp often = oftenMap.get(pkg);
            if (often != null) {
                dto.setAppName(often.getAppName());
                dto.setAppVersion(often.getAppVersion());
                dto.setAppId(often.getId().toString());
                dto.setAppIcon(ImageDataUriUtils.toDataUri(often.getAppPicture()));
                dto.setPackageSize(often.getPackageSize());
                dto.setInstallType("often");
                return dto;
            }

            // 5.3 direct 表命中
            ApkUploadRecord direct = directMap.get(pkg);
            if (direct != null) {
                dto.setAppName(direct.getAppName());
                dto.setAppVersion(direct.getApkVersion());
                dto.setAppId(direct.getId().toString());
                dto.setAppIcon(ImageDataUriUtils.toDataUri(direct.getAppIcon()));
                dto.setPackageSize(direct.getPackageSize());
                dto.setInstallType("direct");
                return dto;
            }

            // 5.4 缓存/平台表均无记录：appName 回退包名，其余字段保持 null
            dto.setAppName(pkg);
            return dto;
        }).collect(Collectors.toList());

        // 6. 内存过滤 appName/packageName（忽略大小写，包名/应用名任一命中即保留）
        String appNameFilter = req.getAppName();
        String pkgFilter = req.getPackageName();
        if (StrUtil.isNotBlank(appNameFilter) || StrUtil.isNotBlank(pkgFilter)) {
            String appNameLower = StrUtil.isBlank(appNameFilter) ? null : appNameFilter.toLowerCase();
            String pkgLower = StrUtil.isBlank(pkgFilter) ? null : pkgFilter.toLowerCase();
            records = records.stream().filter(dto -> {
                boolean appNameMatch = appNameLower == null
                        || (StrUtil.isNotBlank(dto.getAppName()) && dto.getAppName().toLowerCase().contains(appNameLower));
                boolean pkgMatch = pkgLower == null
                        || (StrUtil.isNotBlank(dto.getPackageName()) && dto.getPackageName().toLowerCase().contains(pkgLower));
                return appNameMatch && pkgMatch;
            }).collect(Collectors.toList());
        }

        // 7. 按 appName 字母序稳定排序（翻页顺序一致）
        records.sort(Comparator.comparing(
                d -> StrUtil.blankToDefault(d.getAppName(), ""),
                String.CASE_INSENSITIVE_ORDER));

        // 8. 内存分页（subList），回填 total/records
        int total = records.size();
        long current = page.getCurrent() <= 0 ? 1L : page.getCurrent();
        long size = page.getSize() <= 0 ? 10L : page.getSize();
        int from = (int) Math.min((current - 1) * size, total);
        int to = (int) Math.min(from + size, total);
        List<PageInstallRecordDTO> pageRecords = from >= to
                ? Collections.emptyList()
                : new ArrayList<>(records.subList(from, to));

        page.setRecords(pageRecords);
        page.setTotal(total);
        // current/size 已是入参传入；pages 由 Page 自身根据 total/size 计算（IPage.getPages）
        return page;
    }

    /**
     * 查云机已安装的第三方应用包名。
     * <p>
     * 「只建通道」模式下应用不对云机执行 adb 指令（云机的 adbd 只接一条传输，
     * 应用这边一连就把 RPA 的传输顶掉了），改用云平台的脚本执行接口跑
     * {@code pm list packages -e -3}：脚本由平台下发到云机里执行，不经过 ADB 传输。
     *
     * @param device 云机设备
     * @return 第三方应用包名
     */
    private List<String> listCloudInstalledPackages(MobileDevice device) {
        List<CloudScriptResultVO> results = cloudPhoneScriptService.execute(
                Collections.singletonList(String.valueOf(device.getId())),
                CLOUD_LIST_APPS_SCRIPT, null);
        if (CollUtil.isEmpty(results)) {
            throw new BusinessException(StrUtil.format(
                    "云机[{}]没有返回脚本执行结果，无法获取已安装应用列表", device.getDeviceCode()));
        }
        CloudScriptResultVO result = results.get(0);
        if (!Boolean.TRUE.equals(result.getSuccess())) {
            log.warn("云机[{}]查询已安装应用失败：{}", device.getDeviceCode(), result.getRemark());
            throw new BusinessException(StrUtil.format(
                    "云机[{}]查询已安装应用失败：{}", device.getDeviceCode(), result.getRemark()));
        }
        List<String> packageNames = parsePackageNames(result.getOutput());
        log.info("云机[{}]通过平台脚本取到已安装应用 {} 个", device.getDeviceCode(), packageNames.size());
        return packageNames;
    }

    /**
     * 解析 {@code pm list packages} 的输出，取出包名。
     * <p>
     * 输出形如 {@code package:com.example.app}，一行一个。
     *
     * @param output 脚本输出
     * @return 包名列表
     */
    private List<String> parsePackageNames(String output) {
        if (StrUtil.isBlank(output)) {
            return new ArrayList<>();
        }
        List<String> packageNames = new ArrayList<>();
        for (String line : output.split("\\R")) {
            String trimmed = line.trim();
            if (!trimmed.startsWith(CLOUD_PACKAGE_PREFIX)) {
                continue;
            }
            String packageName = trimmed.substring(CLOUD_PACKAGE_PREFIX.length()).trim();
            if (StrUtil.isNotBlank(packageName) && !packageNames.contains(packageName)) {
                packageNames.add(packageName);
            }
        }
        return packageNames;
    }

    /**
     * 实时查询已安装应用时 ADB 要连的地址。
     * <p>
     * 云机（所属服务器 {@code chip_code = CLOUD_PHONE}）跑在云平台容器里，设备表里的
     * {@code device_ip} 是平台内网地址（10.128.x.x），后端连不上，要走本机 ADB 隧道
     * 对外公布的「执行 IP:隧道端口」；其它设备仍用 {@code deviceIp:5555}。
     *
     * @param device 设备
     * @return ADB 地址
     */
    protected AdbEndpoint resolveRealtimeAdbEndpoint(MobileDevice device) {
        if (isCloudPhoneDevice(device)) {
            String address = cloudAdbTunnelLogService.latestLocalAddress(device.getDeviceCode());
            if (StrUtil.isBlank(parsePort(address))) {
                // 保活任务没开或还没轮到这台云机时隧道不存在，这里按需建一条
                address = ensureCloudAdbTunnel(device);
            }
            String port = parsePort(address);
            if (StrUtil.isBlank(port)) {
                throw new BusinessException(StrUtil.format(
                        "云机[{}]还没有可用的 ADB 隧道，请稍后重试", device.getDeviceCode()));
            }
            // 显式配了执行机 IP 就用它（NAT 场景）；没配就用隧道对外公布的地址，
            // 保证「公布给别人的地址」和「本机 adb 连的地址」是同一个
            String host = StrUtil.isNotBlank(cloudAdbTaskExecuteIp)
                    ? cloudAdbTaskExecuteIp : parseHost(address);
            if (StrUtil.isBlank(host)) {
                throw new BusinessException(StrUtil.format(
                        "云机[{}]的 ADB 隧道地址解析不出主机地址：{}", device.getDeviceCode(), address));
            }
            return new AdbEndpoint(host, Integer.parseInt(port), true);
        }
        String deviceIp = device.getDeviceIp();
        if (StrUtil.isBlank(deviceIp)) {
            throw new BusinessException(StrUtil.format("设备IP为空，无法获取应用列表: {}", device.getId()));
        }
        return new AdbEndpoint(deviceIp, 5555, false);
    }

    /**
     * 按需给云机建立 ADB 隧道，返回对外可用的地址。
     * <p>
     * 保活任务（{@code callfans.cloud.adb.keep-alive-job-enabled}）没开或还没轮到这台云机时，
     * 隧道记录里没有可用地址；这里现建一条，让「查已安装应用」这类只读操作不必等保活。
     *
     * @param device 云机设备
     * @return 对外可用的 ADB 地址（形如 {@code 127.0.0.1:5746}）；建不出来返回 null
     */
    private String ensureCloudAdbTunnel(MobileDevice device) {
        String phoneCode = device.getDeviceCode();
        try {
            String boardCode = cloudPhoneBoardCodeResolver.resolveBoardCode(phoneCode);
            String address = cloudAdbTunnelManager.ensureTunnel(phoneCode, device.getDeviceIp(), boardCode);
            log.info("云机[{}]按需建立 ADB 隧道，本地地址：[{}]，板卡：[{}]", phoneCode, address, boardCode);
            return address;
        } catch (Exception e) {
            // 建隧道失败原因比较多（额度满、通道被占、别的实例持有），统一转成可读提示
            log.warn("云机[{}]按需建立 ADB 隧道失败：{}", phoneCode, e.getMessage());
            throw new BusinessException(StrUtil.format(
                    "云机[{}]暂时无法建立 ADB 通道：{}，请稍后重试", phoneCode, e.getMessage()));
        }
    }

    /**
     * 设备是不是云机（所属服务器的 {@code chip_code = CLOUD_PHONE}）。
     * <p>
     * 直接走 mapper 查，不注入 {@code CloudDeviceRpaAddressResolver}：它依赖 armServerService，
     * 而 armServerService 的链路最终又回到本类，注入进来会形成循环依赖。
     *
     * @param device 设备
     * @return true 表示云机
     */
    private boolean isCloudPhoneDevice(MobileDevice device) {
        if (device == null || device.getId() == null) {
            return false;
        }
        List<CloudDeviceInfoDTO> cloudDevices = mobileDeviceMapper.selectCloudDevices(
                Collections.singletonList(String.valueOf(device.getId())));
        return CollUtil.isNotEmpty(cloudDevices) && cloudDevices.stream()
                .anyMatch(cloud -> ArmChipEnum.CLOUD_PHONE.equals(cloud.getChip()));
    }

    /**
     * 从隧道记录里的本地地址取端口，形如 {@code 127.0.0.1:5746}。
     *
     * @param localAddress 隧道本地地址
     * @return 端口，解析失败返回 null
     */
    private static String parseHost(String localAddress) {
        if (StrUtil.isBlank(localAddress)) {
            return null;
        }
        int index = localAddress.lastIndexOf(':');
        if (index <= 0) {
            return null;
        }
        String host = localAddress.substring(0, index).trim();
        if (host.startsWith("[") && host.endsWith("]")) {
            host = host.substring(1, host.length() - 1);
        }
        return StrUtil.isBlank(host) ? null : host;
    }

    private static String parsePort(String localAddress) {
        if (StrUtil.isBlank(localAddress)) {
            return null;
        }
        int index = localAddress.lastIndexOf(':');
        if (index < 0 || index == localAddress.length() - 1) {
            return null;
        }
        String port = localAddress.substring(index + 1).trim();
        if (StrUtil.isBlank(port)) {
            return null;
        }
        try {
            Integer.parseInt(port);
            return port;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * 实时 ADB 查询的连接地址。
     *
     * @param host  地址
     * @param port  端口
     * @param cloud 是否云机（云机用完要断开云机唯一那条 ADB 传输）
     */
    protected record AdbEndpoint(String host, int port, boolean cloud) {
    }

    private static final int MAX_RUNNING_PER_BOX = 5;
    private static final String TASK_EXECUTING_KEY = "task/";
    private static final String BOX_PENDING_KEY = "boxPending/";
    private static final String BOX_PENDING_SET_KEY = "boxPendingSet:";
    private static final String ACQUIRE_LOCK_KEY = "acquireLock:";
    private static final long ACQUIRE_LOCK_TTL_SECONDS = 5;
    /**
     * 盒子级槽位抢占锁 key 前缀: {@code acquireBoxLock:{nodeIp}}。
     * <p>
     * 与 {@link #ACQUIRE_LOCK_KEY}（按空闲设备 IP 粒度、只保护换机路径）不同，
     * 这把锁保护"挑空闲 vmSN + 开机"整个临界区：同一盒子上多个任务并发抢占时
     * 会基于同一份盒子快照算出同一个空闲 vmSN，后到者被盒子拒绝
     * （{@code config is used with running vm sn:X}），被误判成"槽位抢占失败"。
     */
    private static final String ACQUIRE_BOX_LOCK_KEY = "acquireBoxLock:";
    /**
     * 盒子级锁 TTL：必须覆盖临界区内最长操作——start readTimeout 120s + stop 30s
     * + 超时认领轮询上限 90s（见 {@link #BOX_BOOT_POLL_TIMEOUT_MILLIS}），取 300s 留足余量。
     * 正常路径在 finally 里主动释放，TTL 只是进程崩溃时的兜底。
     */
    private static final long ACQUIRE_BOX_LOCK_TTL_SECONDS = 300L;
    /**
     * 抢盒子锁的最长等待：盒子是单任务模型，同盒并发抢占属于常态。
     * <p>
     * 只等 30s：一次开机最坏要经历"读实况 + start + 超时认领轮询"，等满 180s 会让
     * 同盒其它设备全部以 boxLockWaitTimeout 排队，整块板卡长时间没有新任务能起来
     * （广州现场：一台起不来的设备把盒子锁占死 3 分钟，队列全部卡住）。
     * 抢不到就立即回队列，由 10 秒扫描 / 槽位释放事件重试。
     */
    private static final long ACQUIRE_BOX_LOCK_WAIT_MS = 30_000L;
    /** 抢盒子锁的轮询间隔。 */
    private static final long ACQUIRE_BOX_LOCK_WAIT_INTERVAL_MS = 200L;
    /**
     * 开机指令最多尝试次数：盒子拒绝（容器被占 / info 滞后）时重读实况换下一个空闲槽位再试。
     * <p>上限取槽位总数（0-4）：快照里有多少空槽就允许试多少个，避免只试 3 个就放弃，
     * 而盒子上其实还有第 4、5 个空槽。</p>
     */
    private static final int POWER_ON_MAX_ATTEMPTS = MAX_RUNNING_PER_BOX;
    /**
     * 单个设备"逐个空闲槽位试开"的总耗时预算。
     * <p>盒子拒绝里的 {@code already running} 会触发最长 90s 的 info 轮询认领，
     * 若 5 个槽都试一遍最坏要 400s+，会超过盒子锁 TTL（300s）并堵住同盒其它设备的开机。
     * 预算用尽即转排队，把盒子锁让出去。</p>
     */
    private static final long BOX_SLOT_PROBE_BUDGET_MS = 240_000L;
    /**
     * 最近一次槽位抢占失败的盒子原因，key 后缀为 deviceId。
     * <p>排队中的任务需要知道自己为什么起不来：盒子原始报文（如
     * {@code config is used with running vm sn:2}、{@code task is blocking}）
     * 只出现在 mobile 侧，写进 Redis 后由 social 侧读取并展示给用户/排障。</p>
     */
    public static final String SLOT_ERROR_KEY_PREFIX = "aibox:slotError:";
    /** 槽位失败原因保留时长：1 天（够覆盖一次长时间排队） */
    private static final long SLOT_ERROR_TTL_SECONDS = TimeUnit.DAYS.toSeconds(1);
    /**
     * 坏槽位集合：后缀为 nodeIp，成员为 vmSN。
     * <p>
     * 盒子 info 里显示空闲、start 却报 {@code container is already running, need stop vm frist}
     * 的槽位，说明容器进程残留但没挂任何 phone（僵尸容器）。stop 后仍开不起来时把它标记为
     * 坏槽位，一段时间内不再尝试，避免整块板卡的设备每轮都在这几个槽位上白等数分钟。
     */
    private static final String BAD_SLOT_KEY_PREFIX = "aibox:badSlot:";
    private static final long BAD_SLOT_TTL_SECONDS = TimeUnit.MINUTES.toSeconds(10);
    /** 读盒子实况的最大尝试次数。 */
    private static final int BOX_LIST_MAX_ATTEMPTS = 3;
    /** 读盒子实况失败 / 开机被拒后重试前的等待（等盒子 info 列表追上 start 指令）。 */
    private static final long BOX_LIST_RETRY_INTERVAL_MS = 500L;
    /** 超时/"already running"后轮询盒子实况等本机 RUNNING 的间隔与上限（覆盖容器冷启动耗时）。 */
    private static final long BOX_BOOT_POLL_INTERVAL_MILLIS = 5_000L;
    private static final long BOX_BOOT_POLL_TIMEOUT_MILLIS = 90_000L;
    /**
     * 开机成功后回读设备接入信息（deviceIp / wsPort）的尝试次数与间隔。
     * <p>
     * 容器重启可能重新分配 IP，而任务执行用的是库里的 deviceIp —— 开机后必须校准一次；
     * 盒子 info 相对 start 有滞后窗口，故允许短暂重试，仍读不到则保留旧值（不阻塞开机结果）。
     */
    private static final int BOX_ENDPOINT_SYNC_MAX_ATTEMPTS = 3;
    private static final long BOX_ENDPOINT_SYNC_RETRY_INTERVAL_MILLIS = 1_000L;
    /**
     * 盒子返回 "task is blocking"（单线程忙碌）时的最长等待时长。
     * <p>
     * 忙 ≠ 失败：说明盒子正在执行别的开机/关机，我们的 start 被直接拒绝、根本还没执行。
     * 因此在此时长内持续同参数退避重试（<b>绝不换槽</b>，换了只会再被拒）；
     * 等待超时仍忙则抛出 {@link BoxBusyException}，由调用方按"排队"处理而不是判失败。
     */
    private static final long BOX_BLOCKING_WAIT_TIMEOUT_MILLIS = 60_000L;
    /**
     * 盒子拒绝 start 时的回包文本里指明"本 phone 的配置绑在哪个运行中的容器上"。
     * <p>
     * 盒子 start 失败时 {@code info} 是纯文本（不是 JSON 列表，见 {@link AIBoxResp#parseDevices()}），
     * 形如 {@code "phone sn:58, config is used with running vm sn:2"}。
     * 这里把容器号抠出来，决定是"换个空闲容器重试"还是"把该容器上的空闲设备关掉做容器切换"。
     */
    private static final Pattern BOX_BUSY_VM_SN_PATTERN =
            Pattern.compile("running vm sn:(\\d+)", Pattern.CASE_INSENSITIVE);

    @Override
    public boolean ensureDevicePoweredOn(String deviceId) {
        MobileDevice device = this.getById(deviceId);
        if (device == null) {
            log.warn("设备不存在, deviceId={}", deviceId);
            return false;
        }

        String nodeIp = device.getNodeIp();
        if (StrUtil.isBlank(nodeIp)) {
            log.warn("设备无nodeIp, deviceId={}", deviceId);
            return false;
        }

        List<DeviceVo> boxDevices = aiBoxL02Client.devices_AiBox(nodeIp, AIBOXOperation.builder()
                .opType(AIBoxOpType.INFO).status("all").build());

        DeviceVo targetOnBox = boxDevices.stream()
                .filter(d -> Objects.equals(d.getConIdx(), device.getConIdx()))
                .findFirst().orElse(null);

        if (targetOnBox != null && StrUtil.isNotBlank(targetOnBox.getStatus())
                && (targetOnBox.getStatus().contains("Up") || targetOnBox.getStatus().toUpperCase().contains("RUNNING"))) {
            if (!DeviceStateEnum.ONLINE.name().equals(device.getDeviceStatus())) {
                device.setDeviceStatus(DeviceStateEnum.ONLINE.name());
                // 只落状态字段，避免整实体 updateById 用旧快照覆盖并发修正的其他字段
                this.update(Wrappers.lambdaUpdate(MobileDevice.class)
                        .set(MobileDevice::getDeviceStatus, DeviceStateEnum.ONLINE.name())
                        .eq(MobileDevice::getId, device.getId()));
            }
            return false;
        }

        List<DeviceVo> runningDevices = boxDevices.stream()
                .filter(d -> StrUtil.isNotBlank(d.getStatus()) && (d.getStatus().contains("Up") || d.getStatus().toUpperCase().contains("RUNNING")))
                .toList();
        int onlineCount = runningDevices.size();

        if (onlineCount < MAX_RUNNING_PER_BOX) {
            // 对齐 acquireDeviceSlot：不用 DB deviceCode 当 vmSN（它可能是上一时代的旧槽位，
            // 用它开机会把指令打到别人正占用的槽），从盒子实况取第一个空闲 vmSN。
            String freeVmSN = findFreeVmSN(boxDevices);
            if (freeVmSN == null) {
                log.warn("盒子 {} RUNNING 数 {} < {} 但 0-{} vmSN 均已被占用, 状态不一致, 设备需排队, deviceId={}",
                        nodeIp, onlineCount, MAX_RUNNING_PER_BOX - 1, MAX_RUNNING_PER_BOX - 1, deviceId);
                return true;
            }
            try {
                powerOnDevice(device, freeVmSN);
                redisTemplate.delete(BOX_PENDING_KEY + device.getDeviceIp());
                redisTemplate.opsForSet().remove("boxPendingSet:" + nodeIp, device.getDeviceIp());
                return false;
            } catch (Exception e) {
                log.error("设备开机异常, deviceId={}", device.getId(), e);
                return true;
            }
        }

        List<MobileDevice> sameBoxRunning = this.list(
                new LambdaQueryWrapper<MobileDevice>()
                        .eq(MobileDevice::getNodeIp, nodeIp)
                        .in(MobileDevice::getConIdx, runningDevices.stream()
                                .map(DeviceVo::getConIdx).filter(Objects::nonNull)
                                .toList()));

        boolean allExecuting = sameBoxRunning.stream()
                .allMatch(d -> redisTemplate.hasKey(TASK_EXECUTING_KEY + d.getDeviceIp()));

        if (allExecuting) {
            log.info("盒子{}上{}台设备均执行中，设备{}需排队, deviceId={}", nodeIp, onlineCount, deviceId);
            return true;
        }

        for (MobileDevice runningDevice : sameBoxRunning) {
            if (Boolean.FALSE.equals(redisTemplate.hasKey(TASK_EXECUTING_KEY + runningDevice.getDeviceIp()))) {
                log.info("盒子{}带宽已满，关闭空闲设备{}以释放资源，开机目标设备{}",
                        nodeIp, runningDevice.getId(), deviceId);
                // 对齐 acquireDeviceSlot 的换机逻辑：freedVmSN 以盒子实况 containerId 为准，
                // DB deviceCode 只作兜底 —— 若直接用 DB 旧值会关错槽位，把错位传染给被误关的设备。
                String freedVmSN = boxDevices.stream()
                        .filter(d -> Objects.equals(d.getConIdx(), runningDevice.getConIdx()))
                        .filter(MobileDeviceServiceImpl::isUpOrRunning)
                        .map(DeviceVo::getContainerId)
                        .filter(StrUtil::isNotBlank)
                        .findFirst()
                        .orElse(runningDevice.getDeviceCode());
                try {
                    powerOffDevice(runningDevice, freedVmSN);
                } catch (Exception e) {
                    log.error("关闭空闲设备失败, deviceId={}, 设备需排队", runningDevice.getId(), e);
                    return true;
                }
                try {
                    powerOnDevice(device, freedVmSN);
                    redisTemplate.delete(BOX_PENDING_KEY + device.getDeviceIp());
                    redisTemplate.opsForSet().remove("boxPendingSet:" + nodeIp, device.getDeviceIp());
                    return false;
                } catch (Exception e) {
                    log.error("设备开机异常, deviceId={}", device.getId(), e);
                    return true;
                }
            }
        }

        return true;
    }

    /**
     * AIBOX 开机执行器：key=nodeIp，单线程保证同一盒子串行、不同盒子并行。
     * <p>
     * 盒子同一时刻只受理一个 start，批量开机并发下发时除第一台外都会被拒绝。
     * 与 {@code MobileController#aiboxBoxExecutor} 同构；跨实例互斥由
     * {@code acquireBoxLock:{nodeIp}} 分布式锁保证。
     */
    private static final Map<String, ExecutorService> AIBOX_POWER_ON_EXECUTORS = new ConcurrentHashMap<>();

    private static ExecutorService aiboxPowerOnExecutor(String nodeIp) {
        String key = StrUtil.isBlank(nodeIp) ? "unknown" : nodeIp;
        return AIBOX_POWER_ON_EXECUTORS.computeIfAbsent(key, k -> Executors.newSingleThreadExecutor(r -> {
            Thread thread = new Thread(r, "mcc-aibox-power-on-" + k);
            thread.setDaemon(true);
            return thread;
        }));
    }

    /**
     * 提交单台 AIBOX 开机到盒子级串行执行器，异步回填结果。
     *
     * @param deviceId     设备 ID
     * @param mobileDevice 设备信息（取 nodeIp 做盒子维度串行）
     * @param result       批量操作结果（successIds/failIds 异步回填，与既有异步链一致）
     */
    private void submitAiboxPowerOn(Long deviceId, DeviceNodeArmInfoDTO mobileDevice,
                                    MobilePantJobResult<List<String>, List<String>, String> result) {
        aiboxPowerOnExecutor(mobileDevice.getNodeIp()).execute(() -> {
            try {
                DeviceSlotAcquireResultEnum slot = acquireDeviceSlot(deviceId.toString());
                if (DeviceSlotAcquireResultEnum.READY == slot) {
                    result.getSuccessIds().add(deviceId.toString());
                    log.info("AIBOX 批量开机成功, deviceId={}, nodeIp={}", deviceId, mobileDevice.getNodeIp());
                } else {
                    result.getFailIds().add(deviceId.toString());
                    result.setEx(I18nUtils.getMessage("error.device.other.command.processing"));
                    log.warn("AIBOX 批量开机未成功, deviceId={}, nodeIp={}, result={}",
                            deviceId, mobileDevice.getNodeIp(), slot);
                }
            } catch (Exception e) {
                result.getFailIds().add(deviceId.toString());
                result.setEx(I18nUtils.getMessage("error.device.other.command.processing"));
                log.error("AIBOX 批量开机异常, deviceId={}, nodeIp={}", deviceId, mobileDevice.getNodeIp(), e);
            } finally {
                releaseDeviceOperationLock(deviceId);
            }
        });
    }

    /**
     * 抢占设备槽位（定时任务调度前的容量判断 / 点击开机时的槽位分配）。
     * <p>
     * 目标：<b>盒子还有槽位就一定要把设备开起来</b>，只有真的一个槽位都腾不出来时才提示用户。
     * <ol>
     *     <li>同一盒子上的"挑空闲 vmSN + 开机"用盒子级分布式锁串行化 —— 并发抢同一个 vmSN
     *         是"槽位抢占失败"误报的主要来源</li>
     *     <li>自身已 RUNNING → READY</li>
     *     <li>同 nodeIp RUNNING 数 &lt; 5 → 用空闲 vmSN 开机；盒子拒绝（容器被占）时
     *         重读盒子实况换槽位重试 → READY</li>
     *     <li>否则在 RUNNING 设备中找非忙设备 → 关闭空闲 + 开机自身 → READY</li>
     *     <li>真的没有槽位（5 个容器都在跑且都忙）→ NEED_QUEUE</li>
     * </ol>
     * 设备不存在 / 无 nodeIp / 盒子实况读不出来 → FAILURE
     *
     * @param deviceId 设备ID
     * @return 抢占结果枚举
     */
    @Override
    public DeviceSlotAcquireResultEnum acquireDeviceSlot(String deviceId) {
        MobileDevice device = this.getById(deviceId);
        if (device == null) {
            log.warn("设备不存在, acquireDeviceSlot deviceId={}", deviceId);
            return DeviceSlotAcquireResultEnum.FAILURE;
        }

        String nodeIp = device.getNodeIp();
        if (StrUtil.isBlank(nodeIp)) {
            log.warn("设备无 nodeIp, deviceId={}", deviceId);
            return DeviceSlotAcquireResultEnum.FAILURE;
        }
        // deviceIp 允许为空：新录入 / 从未开过机的设备，mobile_device.device_ip 天然是空串
        // （MobileDevice.setDeviceIp 把 null 兜底成 ""）。本方法全程按 phoneSN(conIdx)
        // 定位盒子上的那台设备，不依赖 deviceIp；旧实现在这里额外要求 deviceIp 非空，
        // 导致这类设备连盒子实况都没查就判 FAILURE，前端显示"设备槽位抢占失败"——
        // 与盒子实际还有空槽完全无关。
        String deviceIp = device.getDeviceIp();

        // 盒子级互斥：同一盒子上"挑空闲 vmSN + 开机"必须串行。
        // 并发时每个任务基于同一份盒子快照会算出同一个空闲 vmSN，后到者被盒子拒绝
        // （config is used with running vm sn:X），白跑一趟还被误报成"设备槽位抢占失败"。
        // 抢锁带等待：点击开机时盒子上正有别的开机在跑，宁可等它跑完再抢，也不要直接报错。
        String boxLockKey = ACQUIRE_BOX_LOCK_KEY + nodeIp;
        // 轨迹：一次抢占一条时间线（设备 + 盒子双写），用于复盘排队/换机的真实判定依据
        aiboxTraceRecorder.begin(deviceId, deviceIp, device.getConIdx(), nodeIp);
        try {
            if (!acquireBoxLock(boxLockKey, nodeIp, deviceId)) {
                log.info("盒子 {} 正在执行其它开机操作, 本次排队, deviceId={}", nodeIp, deviceId);
                aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_QUEUE, AiboxTraceRecorder.RESULT_QUEUE,
                        "reason=boxLockWaitTimeout, waitMs=" + ACQUIRE_BOX_LOCK_WAIT_MS);
                recordSlotErrorQuietly(device, "boxLockWaitTimeout",
                        "等盒子锁超时 " + ACQUIRE_BOX_LOCK_WAIT_MS + "ms, nodeIp=" + nodeIp);
                aiboxTraceRecorder.end(DeviceSlotAcquireResultEnum.NEED_QUEUE.name(), null);
                return DeviceSlotAcquireResultEnum.NEED_QUEUE;
            }
            try {
                DeviceSlotAcquireResultEnum result = acquireSlotOnBox(device, deviceId, nodeIp, deviceIp);
                aiboxTraceRecorder.end(result.name(), null);
                return result;
            } finally {
                releaseBoxLock(boxLockKey, deviceId);
            }
        } finally {
            aiboxTraceRecorder.clear();
        }
    }

    /* ==================== 批量开机（T-019 异步受理 + 进度轮询） ==================== */

    /** 批次进度原因码：设备不存在 / 未绑定节点 */
    private static final String BATCH_REASON_DEVICE_NOT_FOUND = "deviceNotFound";
    /** 批次进度原因码：提交后台执行器失败 */
    private static final String BATCH_REASON_SUBMIT_FAILED = "submitFailed";
    /** 批次进度原因码：盒子拒绝 start（非 busy / 非缺配置） */
    private static final String BATCH_REASON_BOX_REJECTED = "boxRejected";
    /** 批次进度原因码：盒子单线程忙碌，start 未被受理 */
    private static final String BATCH_REASON_BOX_TASK_BLOCKING = "boxTaskBlocking";
    /** 批次进度原因码：盒子缺该 phone 的配置 */
    private static final String BATCH_REASON_PHONE_CONFIG_MISSING = "phoneConfigMissing";
    /** 批次进度原因码：盒子不可达 / 回包异常 */
    private static final String BATCH_REASON_BOX_UNREACHABLE = "boxUnreachable";
    /** 批次进度原因码：没有空闲视窗 */
    private static final String BATCH_REASON_NO_FREE_VM_SN = "noFreeVmSN";
    /** 批次进度原因码：等盒子锁超时 */
    private static final String BATCH_REASON_BOX_LOCK_TIMEOUT = "boxLockWaitTimeout";
    /** 批次进度原因码：盒子实况读取失败 */
    private static final String BATCH_REASON_BOX_SNAPSHOT_UNAVAILABLE = "boxSnapshotUnavailable";
    /** 批次进度原因码：等盒子分配设备地址超时 */
    private static final String BATCH_REASON_IP_TIMEOUT = "ipTimeout";
    /** 批次进度原因码：已启动，等盒子分配设备地址 */
    private static final String BATCH_REASON_WAITING_IP = "waitingIp";

    /**
     * 槽位租约：{@code aibox:slotLease:{nodeIp}:{vmSN}} = deviceId。
     * <p>实测同一 vmSN 并发 start 必被盒子拒（{@code task is blocking}），不同 vmSN 可并发；
     * 因此互斥粒度是槽位而不是整台盒子：盒子锁只保护「读实况 + 挑槽 + 写租约」这一小段。</p>
     */
    private static final String SLOT_LEASE_KEY_PREFIX = "aibox:slotLease:";
    /** 租约 TTL：必须覆盖 start readTimeout 120s，进程崩溃时靠它自动过期 */
    private static final long SLOT_LEASE_TTL_SECONDS = 180L;

    /**
     * 批量开机 start 执行器：按槽位并发下发。
     * <p>实测 5 台（槽位 0..4）并发总耗时 32s，串行需 150s+；池大小覆盖满盒并发即可。</p>
     */
    private static final ExecutorService AIBOX_START_EXECUTOR = Executors.newFixedThreadPool(
            MAX_RUNNING_PER_BOX * 2, r -> {
                Thread thread = new Thread(r, "mcc-aibox-batch-start");
                thread.setDaemon(true);
                return thread;
            });

    /** 等盒子回填 deviceIp 的轮询间隔 */
    private static final long IP_BACKFILL_INTERVAL_MS = 10_000L;
    /** 等盒子回填 deviceIp 的最长时间（实测 start 成功后 60s 内 ip 仍为空，约 3 分钟才回填） */
    private static final long IP_BACKFILL_TIMEOUT_MS = TimeUnit.MINUTES.toMillis(5);
    /** 待回填地址的设备：deviceId → 等待信息（一盒一个轮询线程，共用一次 info） */
    private static final Map<Long, IpBackfillTask> AIBOX_IP_BACKFILL_TASKS = new ConcurrentHashMap<>();
    /** 已在跑地址回填轮询的节点，避免同盒重复起轮询任务：nodeIp → 句柄（队列空时自取消） */
    private static final Map<String, ScheduledFuture<?>> AIBOX_IP_BACKFILL_POLLERS = new ConcurrentHashMap<>();
    private static final ScheduledExecutorService AIBOX_IP_BACKFILL_POLLER =
            Executors.newScheduledThreadPool(2, r -> {
                Thread thread = new Thread(r, "mcc-aibox-ip-backfill");
                thread.setDaemon(true);
                return thread;
            });

    /** 一台设备在盒子上的槽位分配结果 */
    private record SlotAssignment(MobileDevice device, String vmSN, String leaseKey) { }

    /** 等盒子分配设备地址的挂起任务 */
    private record IpBackfillTask(String batchId, String nodeIp, Integer conIdx, String vmSN,
                                  long deadlineMillis) { }

    @Override
    public String submitPowerOnBatch(List<String> deviceIds) {
        if (CollUtil.isEmpty(deviceIds)) {
            return "";
        }
        List<String> ids = deviceIds.stream().filter(StrUtil::isNotBlank).distinct().collect(Collectors.toList());
        if (CollUtil.isEmpty(ids)) {
            return "";
        }
        String batchId = IdUtil.fastSimpleUUID();
        aiboxPowerBatchTracker.create(batchId, ids);
        Map<Long, MobileDevice> byId = new HashMap<>();
        for (MobileDevice d : this.listByIds(ids)) {
            if (d != null && d.getId() != null) {
                byId.put(d.getId(), d);
            }
        }
        // 按节点分组：同盒整批在锁内挑一次槽，之后按槽位并发 start
        Map<String, List<MobileDevice>> byNode = new LinkedHashMap<>();
        for (String id : ids) {
            MobileDevice device = null;
            try {
                device = byId.get(Long.parseLong(id));
            } catch (NumberFormatException ignore) {
                // 非数字 deviceId：按设备不存在处理
            }
            if (device == null || StrUtil.isBlank(device.getNodeIp())) {
                aiboxPowerBatchTracker.update(batchId, id,
                        AiboxBatchView.STATE_FAILED, BATCH_REASON_DEVICE_NOT_FOUND, null, null, null);
                continue;
            }
            byNode.computeIfAbsent(device.getNodeIp(), k -> new ArrayList<>()).add(device);
        }
        for (Map.Entry<String, List<MobileDevice>> entry : byNode.entrySet()) {
            List<MobileDevice> group = entry.getValue();
            try {
                AIBOX_START_EXECUTOR.submit(() -> powerOnBatchOnBox(batchId, group));
            } catch (Exception e) {
                log.error("AIBOX 批量开机提交失败, nodeIp={}", entry.getKey(), e);
                for (MobileDevice d : group) {
                    failOrQueue(batchId, d, AiboxBatchView.STATE_FAILED, BATCH_REASON_SUBMIT_FAILED, null);
                }
            }
        }
        return batchId;
    }

    @Override
    public AiboxBatchView getPowerBatch(String batchId) {
        AiboxBatchView view = aiboxPowerBatchTracker.read(batchId);
        return view != null ? view : AiboxBatchView.unknown(batchId);
    }

    /**
     * 同一盒子上的批量开机（后台执行）：
     * <ol>
     *     <li>盒子锁内读实况 + 按槽位租约挑空闲 vmSN（毫秒级临界区，锁只保护这一段）</li>
     *     <li>锁释放后按槽位并发下发 start（实测不同槽位可并发，同槽位必被拒）</li>
     *     <li>start 成功 ≠ 可用：ip 未回填时进 waitingIp，由回填轮询器最长等 5 分钟</li>
     * </ol>
     */
    private void powerOnBatchOnBox(String batchId, List<MobileDevice> group) {
        String nodeIp = group.get(0).getNodeIp();
        String firstId = String.valueOf(group.get(0).getId());
        String lockKey = ACQUIRE_BOX_LOCK_KEY + nodeIp;
        if (!acquireBoxLock(lockKey, nodeIp, firstId)) {
            for (MobileDevice d : group) {
                failOrQueue(batchId, d, AiboxBatchView.STATE_QUEUED, BATCH_REASON_BOX_LOCK_TIMEOUT, null);
            }
            return;
        }
        List<SlotAssignment> assigned = new ArrayList<>();
        try {
            List<DeviceVo> boxDevices = readBoxDevices(nodeIp, firstId);
            if (boxDevices == null) {
                for (MobileDevice d : group) {
                    failOrQueue(batchId, d, AiboxBatchView.STATE_FAILED,
                            BATCH_REASON_BOX_SNAPSHOT_UNAVAILABLE, "盒子实况读取失败, nodeIp=" + nodeIp);
                    recordSlotErrorQuietly(d, BATCH_REASON_BOX_SNAPSHOT_UNAVAILABLE,
                            "盒子实况读取失败, nodeIp=" + nodeIp);
                }
                return;
            }
            assignSlotsByLease(batchId, group, nodeIp, boxDevices, assigned);
        } catch (Exception e) {
            log.error("AIBOX 批量开机挑槽异常, nodeIp={}", nodeIp, e);
            for (MobileDevice d : group) {
                failOrQueue(batchId, d, AiboxBatchView.STATE_FAILED, BATCH_REASON_BOX_REJECTED, e.getMessage());
            }
            return;
        } finally {
            releaseBoxLock(lockKey, firstId);
        }
        // 锁外按槽位并发下发 start：父子任务共用一个池，父任务只派发不等待，避免线程饥饿死锁
        for (SlotAssignment assignment : assigned) {
            try {
                AIBOX_START_EXECUTOR.submit(() -> startOne(batchId, assignment));
            } catch (Exception e) {
                releaseSlotLeaseQuietly(assignment);
                failOrQueue(batchId, assignment.device(), AiboxBatchView.STATE_FAILED,
                        BATCH_REASON_SUBMIT_FAILED, e.getMessage());
            }
        }
    }

    /**
     * 盒子锁内挑槽：跳过实况 RUNNING、本批已占用、已被租约占用的 vmSN。
     * <p>本 phone 已在运行的设备按幂等直接记 online；没有可用槽位的记 queued(noFreeVmSN)。</p>
     */
    private void assignSlotsByLease(String batchId, List<MobileDevice> group, String nodeIp,
                                    List<DeviceVo> boxDevices, List<SlotAssignment> assigned) {
        List<MobileDevice> ordered = new ArrayList<>(group);
        ordered.sort(Comparator.comparingInt((MobileDevice d) ->
                d.getConIdx() == null ? Integer.MAX_VALUE : d.getConIdx()));
        Set<String> snapshotRunning = boxDevices.stream()
                .filter(MobileDeviceServiceImpl::isUpOrRunning)
                .map(DeviceVo::getContainerId)
                .filter(StrUtil::isNotBlank)
                .collect(Collectors.toSet());
        Set<String> batchUsedVmSN = new HashSet<>();
        for (MobileDevice d : ordered) {
            String deviceId = String.valueOf(d.getId());
            // 幂等：本 phone 已在运行 → 直接按实况落库为 online，不再发 start
            DeviceVo self = boxDevices.stream()
                    .filter(vo -> Objects.equals(vo.getConIdx(), d.getConIdx()))
                    .filter(MobileDeviceServiceImpl::isUpOrRunning)
                    .filter(vo -> StrUtil.isNotBlank(vo.getContainerId()))
                    .findFirst().orElse(null);
            if (self != null) {
                markDeviceOnline(d, self.getContainerId(), self);
                aiboxPowerBatchTracker.update(batchId, deviceId, AiboxBatchView.STATE_ONLINE,
                        null, null, self.getContainerId(),
                        isDeviceIpAddress(self.getDeviceIp()) ? self.getDeviceIp() : null);
                continue;
            }
            String vmSN = null;
            String leaseKey = null;
            for (int i = 0; i < MAX_RUNNING_PER_BOX && vmSN == null; i++) {
                String candidate = String.valueOf(i);
                if (snapshotRunning.contains(candidate) || batchUsedVmSN.contains(candidate)) {
                    continue;
                }
                String key = SLOT_LEASE_KEY_PREFIX + nodeIp + ":" + candidate;
                Boolean leased;
                try {
                    leased = redisTemplate.opsForValue()
                            .setIfAbsent(key, deviceId, SLOT_LEASE_TTL_SECONDS, TimeUnit.SECONDS);
                } catch (Exception e) {
                    // Redis 抖动：降级为本批内存去重，不因锁服务不可用判死开机
                    log.warn("获取槽位租约失败, 降级为本批内存去重, deviceId={}, key={}", deviceId, key, e);
                    leased = Boolean.TRUE;
                }
                if (Boolean.TRUE.equals(leased)) {
                    vmSN = candidate;
                    leaseKey = key;
                }
            }
            if (vmSN == null) {
                aiboxPowerBatchTracker.update(batchId, deviceId,
                        AiboxBatchView.STATE_QUEUED, BATCH_REASON_NO_FREE_VM_SN,
                        "同盒 " + MAX_RUNNING_PER_BOX + " 个视窗已被占用", null, null);
                recordSlotErrorQuietly(d, BATCH_REASON_NO_FREE_VM_SN,
                        "同盒 " + MAX_RUNNING_PER_BOX + " 个视窗已被占用");
                continue;
            }
            batchUsedVmSN.add(vmSN);
            assigned.add(new SlotAssignment(d, vmSN, leaseKey));
        }
    }

    /**
     * 单台 start 下发（已持槽位租约，运行在并发执行器上）。
     * <p>成功后按盒子实况的 ip 决定 online / waitingIp；失败按盒子原话分类并释放租约。</p>
     */
    private void startOne(String batchId, SlotAssignment assignment) {
        MobileDevice device = assignment.device();
        String deviceId = String.valueOf(device.getId());
        String vmSN = assignment.vmSN();
        aiboxPowerBatchTracker.update(batchId, deviceId, AiboxBatchView.STATE_STARTING, null, null, vmSN, null);
        try {
            powerOnDeviceDeferredOnline(device, vmSN);
        } catch (BoxPhoneConfigMissingException e) {
            releaseSlotLeaseQuietly(assignment);
            failOrQueue(batchId, device, AiboxBatchView.STATE_FAILED, BATCH_REASON_PHONE_CONFIG_MISSING, boxMsgOf(e));
            recordSlotErrorQuietly(device, BATCH_REASON_PHONE_CONFIG_MISSING, boxMsgOf(e));
            return;
        } catch (BoxBusyException e) {
            releaseSlotLeaseQuietly(assignment);
            failOrQueue(batchId, device, AiboxBatchView.STATE_QUEUED, BATCH_REASON_BOX_TASK_BLOCKING, boxMsgOf(e));
            recordSlotErrorQuietly(device, BATCH_REASON_BOX_TASK_BLOCKING, boxMsgOf(e));
            return;
        } catch (BoxCommandException e) {
            releaseSlotLeaseQuietly(assignment);
            failOrQueue(batchId, device, AiboxBatchView.STATE_FAILED, BATCH_REASON_BOX_REJECTED, boxMsgOf(e));
            recordSlotErrorQuietly(device, BATCH_REASON_BOX_REJECTED, boxMsgOf(e));
            return;
        } catch (Exception e) {
            releaseSlotLeaseQuietly(assignment);
            failOrQueue(batchId, device, AiboxBatchView.STATE_FAILED, BATCH_REASON_BOX_REJECTED, e.getMessage());
            recordSlotErrorQuietly(device, BATCH_REASON_BOX_REJECTED, e.getMessage());
            return;
        }
        // start 成功 ≠ 可用：只有盒子实况给出有效 ip 才算 online，否则进 waitingIp 等回填
        DeviceVo self = findRunningDeviceOfPhone(device);
        if (self != null && isDeviceIpAddress(self.getDeviceIp())) {
            markDeviceOnline(device, self.getContainerId(), self);
            aiboxPowerBatchTracker.update(batchId, deviceId, AiboxBatchView.STATE_ONLINE,
                    null, null, self.getContainerId(), self.getDeviceIp());
        } else {
            aiboxPowerBatchTracker.update(batchId, deviceId, AiboxBatchView.STATE_WAITING_IP,
                    BATCH_REASON_WAITING_IP, null, vmSN, device.getDeviceIp());
            scheduleIpBackfill(batchId, device, vmSN);
        }
    }

    /** 登记等待 ip 回填的设备，并确保该盒子有一个轮询任务在跑。 */
    private void scheduleIpBackfill(String batchId, MobileDevice device, String vmSN) {
        AIBOX_IP_BACKFILL_TASKS.put(device.getId(),
                new IpBackfillTask(batchId, device.getNodeIp(), device.getConIdx(), vmSN,
                        System.currentTimeMillis() + IP_BACKFILL_TIMEOUT_MS));
        AIBOX_IP_BACKFILL_POLLERS.computeIfAbsent(device.getNodeIp(),
                k -> AIBOX_IP_BACKFILL_POLLER.scheduleWithFixedDelay(() -> pollIpBackfill(k),
                        IP_BACKFILL_INTERVAL_MS, IP_BACKFILL_INTERVAL_MS, TimeUnit.MILLISECONDS));
    }

    /**
     * 同盒一次 info，逐台核对等待中的设备：ip 出现 → 落库 + online；超时 → 停止等待（保持 waitingIp + ipTimeout）。
     */
    private void pollIpBackfill(String nodeIp) {
        try {
            List<Map.Entry<Long, IpBackfillTask>> mine = AIBOX_IP_BACKFILL_TASKS.entrySet().stream()
                    .filter(e -> nodeIp.equals(e.getValue().nodeIp()))
                    .collect(Collectors.toList());
            if (mine.isEmpty()) {
                ScheduledFuture<?> poller = AIBOX_IP_BACKFILL_POLLERS.remove(nodeIp);
                if (poller != null) {
                    poller.cancel(false);
                }
                return;
            }
            List<DeviceVo> boxDevices;
            try {
                boxDevices = aiBoxL02Client.devices_AiBox(nodeIp,
                        AIBOXOperation.builder().opType(AIBoxOpType.INFO).status("all").build());
            } catch (Exception e) {
                log.warn("等待设备地址回填读盒子失败, nodeIp={}", nodeIp, e);
                return;
            }
            long now = System.currentTimeMillis();
            for (Map.Entry<Long, IpBackfillTask> entry : mine) {
                Long deviceId = entry.getKey();
                IpBackfillTask task = entry.getValue();
                DeviceVo self = boxDevices == null ? null : boxDevices.stream()
                        .filter(vo -> Objects.equals(vo.getConIdx(), task.conIdx()))
                        .filter(MobileDeviceServiceImpl::isUpOrRunning)
                        .filter(vo -> isDeviceIpAddress(vo.getDeviceIp()))
                        .findFirst().orElse(null);
                if (self != null) {
                    AIBOX_IP_BACKFILL_TASKS.remove(deviceId);
                    try {
                        MobileDevice fresh = this.getById(deviceId);
                        if (fresh != null) {
                            markDeviceOnline(fresh, self.getContainerId(), self);
                        }
                    } catch (Exception e) {
                        log.warn("设备地址回填落库失败, deviceId={}", deviceId, e);
                    }
                    boxSnapshotProvider.invalidate(nodeIp);
                    aiboxPowerBatchTracker.update(task.batchId(), String.valueOf(deviceId),
                            AiboxBatchView.STATE_ONLINE, null, null, task.vmSN(), self.getDeviceIp());
                    log.info("设备地址已回填, deviceId={}, ip={}, vmSN={}", deviceId, self.getDeviceIp(), task.vmSN());
                } else if (now >= task.deadlineMillis()) {
                    AIBOX_IP_BACKFILL_TASKS.remove(deviceId);
                    aiboxPowerBatchTracker.update(task.batchId(), String.valueOf(deviceId),
                            AiboxBatchView.STATE_WAITING_IP, BATCH_REASON_IP_TIMEOUT, null, task.vmSN(), null);
                    log.warn("等待设备地址回填超时({}ms), deviceId={}", IP_BACKFILL_TIMEOUT_MS, deviceId);
                }
            }
        } catch (Exception e) {
            log.warn("设备地址回填轮询异常, nodeIp={}", nodeIp, e);
        }
    }

    private void releaseSlotLeaseQuietly(SlotAssignment assignment) {
        try {
            redisTemplate.delete(assignment.leaseKey());
        } catch (Exception e) {
            log.warn("释放槽位租约失败(有 TTL 兜底), key={}", assignment.leaseKey(), e);
        }
    }

    /** 批次进度写入（boxMsg 截断到 500，避免盒子异常报文撑爆 Redis 值）。 */
    private void failOrQueue(String batchId, MobileDevice device, String state, String reason, String boxMsg) {
        aiboxPowerBatchTracker.update(batchId, String.valueOf(device.getId()), state, reason,
                StrUtil.maxLength(StrUtil.nullToEmpty(boxMsg), 500), null, null);
    }

    /** 从异常 message 里抠出 {@code boxMsg=} 段（start 失败时盒子原话在这里），没有则用原文。 */
    private static String boxMsgOf(Throwable e) {
        String msg = e == null ? null : e.getMessage();
        if (StrUtil.isBlank(msg)) {
            return null;
        }
        int idx = msg.indexOf("boxMsg=");
        return idx >= 0 ? msg.substring(idx + "boxMsg=".length()) : msg;
    }

    /**
     * 盒子锁内的槽位抢占主流程。
     *
     * @see #acquireDeviceSlot(String)
     */
    private DeviceSlotAcquireResultEnum acquireSlotOnBox(MobileDevice device, String deviceId,
                                                          String nodeIp, String deviceIp) {
        // 1. 列盒子设备（读不到实况时自动重试）
        List<DeviceVo> boxDevices = readBoxDevices(nodeIp, deviceId);
        if (boxDevices == null) {
            // 盒子实况读不出来：既不是"没槽位"也不是"抢不到"，属硬失败
            log.error("盒子实况读取失败, 无法抢占槽位, deviceId={}, nodeIp={}", deviceId, nodeIp);
            aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_FAILURE, AiboxTraceRecorder.RESULT_FAIL,
                    "reason=boxSnapshotUnavailable");
            recordSlotErrorQuietly(device, "boxSnapshotUnavailable",
                    "盒子实况读取失败, nodeIp=" + nodeIp);
            return DeviceSlotAcquireResultEnum.FAILURE;
        }
        aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_BOX_SNAPSHOT, AiboxTraceRecorder.RESULT_INFO,
                "total=" + boxDevices.size() + ", running=" + boxDevices.stream()
                        .filter(MobileDeviceServiceImpl::isUpOrRunning).count()
                        + ", slots=" + describeBoxSlots(boxDevices));

        // 2. 自身是否已 RUNNING
        DeviceVo self = boxDevices.stream()
                .filter(d -> Objects.equals(d.getDeviceIp(), deviceIp))
                .findFirst().orElse(null);
        if (self != null && isUpOrRunning(self)) {
            // 已拿到的实况条目直接用于回写 deviceCode / wsPort / deviceIp，
            // 不再额外发起一次 info（盒子资源有限，批量开机时每台省一次调用）。
            markDeviceOnline(device, self.getContainerId(), self);
            log.info("设备 {} 已 RUNNING, 设备槽位抢占直接返回 READY, deviceId={}", deviceIp, deviceId);
            aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_SELF_RUNNING, AiboxTraceRecorder.RESULT_OK,
                    "by=deviceIp, vmSN=" + self.getContainerId());
            return DeviceSlotAcquireResultEnum.READY;
        }

        // 2.1 按 phoneSN(conIdx) 再判一次"本 phone 是否已运行" —— deviceIp 不能当主键：
        // 容器每次重启盒子都会重新分配 IP，DB 里的 deviceIp 只是上次开机的快照，
        // 一旦漂移就判不出"已经开着"，于是又去抢一个新槽位发 start，
        // 盒子回 "config is used with running vm sn:X"（该 phone 的配置已被运行中的槽位占用），
        // 白跑一趟还被判成 NEED_QUEUE（前端误报"该节点设备都在执行任务"）。
        // 盒子侧稳定的主键是 phoneSN，与 admin 对账 / 刷新设备路径的定位方式一致。
        DeviceVo selfByPhone = boxDevices.stream()
                .filter(d -> Objects.equals(d.getConIdx(), device.getConIdx()))
                .filter(MobileDeviceServiceImpl::isUpOrRunning)
                .findFirst().orElse(null);
        if (selfByPhone != null) {
            // 已运行：按幂等成功处理，把实况槽位/状态落库（deviceIp、wsPort 由 syncDeviceFromBox 校正）
            markDeviceOnline(device, selfByPhone.getContainerId(), selfByPhone);
            log.info("设备按 phoneSN={} 判定已 RUNNING, 槽位抢占直接返回 READY, 实际槽位={}, deviceId={}",
                    device.getConIdx(), selfByPhone.getContainerId(), deviceId);
            aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_SELF_RUNNING, AiboxTraceRecorder.RESULT_OK,
                    "by=phoneSN, phoneSN=" + device.getConIdx()
                            + ", vmSN=" + selfByPhone.getContainerId()
                            + ", boxIp=" + selfByPhone.getDeviceIp());
            return DeviceSlotAcquireResultEnum.READY;
        }

        // 3. 数同 box RUNNING 数量
        List<DeviceVo> runningDevices = boxDevices.stream()
                .filter(MobileDeviceServiceImpl::isUpOrRunning)
                .toList();
        int onlineCount = runningDevices.size();
        aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_CAPACITY, AiboxTraceRecorder.RESULT_INFO,
                "running=" + onlineCount + "/" + MAX_RUNNING_PER_BOX);

        if (onlineCount < MAX_RUNNING_PER_BOX) {
            // 有空闲容器：直接开机。盒子拒绝（容器实际被占 / info 列表滞后）时重读实况换槽位重试，
            // 这样"点击开机"不会被一次偶发的槽位竞争打断。
            DeviceSlotAcquireResultEnum direct = tryPowerOnFreeSlot(device, deviceId, nodeIp, deviceIp,
                    boxDevices, onlineCount);
            if (direct != DeviceSlotAcquireResultEnum.NEED_QUEUE) {
                return direct;
            }
            // 还有空闲容器却没能直接开起来（盒子单线程忙 / info 滞后 / 本 phone 配置被钉在别的容器上）：
            // 失败原因不是"没槽位"，绝不能换机——换机要关掉同盒子正常在线的设备。
            // 这里曾经直接落到 swapPowerOn，于是目标机一直起不来时，会把它所在盒子上的空闲设备一台台关光。
            log.warn("盒子 {} 仍有空闲容器(RUNNING {}/{}), 直接开机未成功, 不换机, 转排队重试, deviceId={}",
                    nodeIp, onlineCount, MAX_RUNNING_PER_BOX, deviceId);
            aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_QUEUE, AiboxTraceRecorder.RESULT_QUEUE,
                    "reason=freeSlotButStartFailed, running=" + onlineCount + "/" + MAX_RUNNING_PER_BOX);
            recordSlotErrorQuietly(device, "freeSlotButStartFailed",
                    "仍有空闲容器(RUNNING " + onlineCount + "/" + MAX_RUNNING_PER_BOX + ")但开机未成功");
            return DeviceSlotAcquireResultEnum.NEED_QUEUE;
        }

        // 4. 真没有空闲容器（5 个都在 RUNNING）才换机: 关闭一台空闲设备腾出槽位再开机
        return swapPowerOn(device, deviceId, nodeIp, deviceIp, boxDevices);
    }

    /**
     * 有空闲容器时直接开机；盒子拒绝（容器实际被占）时重读盒子实况换槽位重试。
     * <p>
     * 盒子拒绝 start 的两种典型回包：
     * <ul>
     *     <li>{@code config is used with running vm sn:X}：本 phone 的配置已绑在某个运行中的容器上
     *         （可能盒子 info 列表还没刷新出来）→ 退避后重读实况复核，多半能按幂等成功收口</li>
     *     <li>容器被别的 phone 占用 → 重读实况后会算出另一个空闲 vmSN，换槽位再试</li>
     * </ul>
     * 两种情况都不该直接判失败，否则用户点一次开机就被告知"槽位抢占失败"，而盒子上其实还有空槽。
     *
     * @return READY=已开起来；NEED_QUEUE=没能直接开起来（交给换机路径）；
     *         FAILURE=盒子实况读不出来（硬失败）
     */
    private DeviceSlotAcquireResultEnum tryPowerOnFreeSlot(MobileDevice device, String deviceId, String nodeIp,
                                                            String deviceIp, List<DeviceVo> boxDevices, int onlineCount) {
        List<DeviceVo> snapshot = boxDevices;
        // 已试过的槽位：盒子拒绝后重读 info 可能仍滞后（该槽还显示 STOPPED），
        // 只记"刚试的那一个"会导致后续轮次又挑回同一个槽，所以要记录全部已试槽位。
        Set<String> triedVmSNs = new LinkedHashSet<>();
        // 近期清理失败过的僵尸容器槽位直接跳过：它们只会被盒子以
        // "container is already running, need stop vm frist" 拒绝，
        // 每轮重试都要白等一次认领轮询，并把同盒其它设备堵在盒子锁外。
        Set<String> badVmSNs = loadBadSlotsQuietly(nodeIp);
        if (CollUtil.isNotEmpty(badVmSNs)) {
            triedVmSNs.addAll(badVmSNs);
            aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_CAPACITY, AiboxTraceRecorder.RESULT_SKIP,
                    "reason=skipBadSlots, badVmSNs=" + badVmSNs);
        }
        long probeDeadline = System.currentTimeMillis() + BOX_SLOT_PROBE_BUDGET_MS;
        // 最近一次盒子拒绝原文：所有空槽都试完后写进 Redis，供排队提示与排障
        String lastBoxError = null;
        for (int attempt = 1; attempt <= POWER_ON_MAX_ATTEMPTS; attempt++) {
            if (System.currentTimeMillis() >= probeDeadline) {
                aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_QUEUE, AiboxTraceRecorder.RESULT_QUEUE,
                        "reason=slotProbeTimeout, budgetMs=" + BOX_SLOT_PROBE_BUDGET_MS
                                + ", attempt=" + attempt + ", tried=" + triedVmSNs);
                recordSlotErrorQuietly(device, "slotProbeTimeout", lastBoxError);
                return DeviceSlotAcquireResultEnum.NEED_QUEUE;
            }
            // 从 0-4 中找第一个未被占用、且本次还没试过的 vmSN
            String freeVmSN = findFreeVmSN(snapshot, null, triedVmSNs);
            if (freeVmSN == null) {
                // 快照里 5 个容器都被占了（或已全部试过）：交给排队/换机路径
                aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_QUEUE, AiboxTraceRecorder.RESULT_QUEUE,
                        "reason=noFreeVmSN, attempt=" + attempt + ", tried=" + triedVmSNs);
                // 坏槽位（残留容器）必须写进排队原因，否则用户只看到"没空闲卡槽"，
                // 不知道是盒子上有僵尸容器需要清理。
                recordSlotErrorQuietly(device, "noFreeVmSN",
                        (CollUtil.isNotEmpty(badVmSNs) ? "槽位 " + badVmSNs + " 存在残留容器(需 stop); " : "")
                                + lastBoxError);
                return DeviceSlotAcquireResultEnum.NEED_QUEUE;
            }
            triedVmSNs.add(freeVmSN);
            aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_START_ATTEMPT, AiboxTraceRecorder.RESULT_INFO,
                    "attempt=" + attempt + "/" + POWER_ON_MAX_ATTEMPTS + ", vmSN=" + freeVmSN
                            + ", phoneSN=" + device.getConIdx());
            try {
                powerOnDevice(device, freeVmSN);
                // 清理 boxPending 失败不能把已经开成功的设备判成失败（Redis 抖动不应影响开机结果）
                clearBoxPendingQuietly(deviceId, deviceIp, nodeIp);
                // 用 device.getDeviceCode() 而不是 freeVmSN：doPowerOn 走幂等分支时
                // 实际占用的槽位是盒子回查到的那个（可能与请求槽位不同）。
                log.info("盒子 {} 同 box RUNNING {} 台 < {}, 已开机本设备, 占用 vmSN={} (phoneSN={}), deviceId={}",
                        nodeIp, onlineCount, MAX_RUNNING_PER_BOX, device.getDeviceCode(), device.getConIdx(), deviceId);
                aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_START_OK, AiboxTraceRecorder.RESULT_OK,
                        "vmSN=" + device.getDeviceCode() + ", phoneSN=" + device.getConIdx()
                                + ", running=" + onlineCount + "/" + MAX_RUNNING_PER_BOX);
                clearSlotErrorQuietly(device);
                return DeviceSlotAcquireResultEnum.READY;
            } catch (Exception e) {
                lastBoxError = e.getMessage();
                if (e instanceof BoxBusyException) {
                    // 盒子忙 = 排队，不是失败：盒子是单线程模型，换槽位重发只会再被拒
                    log.info("盒子 {} 忙碌, 本设备转入排队等待, deviceId={}, vmSN={}", nodeIp, deviceId, freeVmSN);
                    aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_POWER_ON_BOX_BUSY, AiboxTraceRecorder.RESULT_QUEUE,
                            "reason=boxTaskBlocking, vmSN=" + freeVmSN);
                    recordSlotErrorQuietly(device, "boxTaskBlocking", lastBoxError);
                    return DeviceSlotAcquireResultEnum.NEED_QUEUE;
                }
                if (e instanceof BoxPhoneConfigMissingException) {
                    // 盒子配置里没有这个 phone：换槽位、换机、容器切换都会被同样拒绝，
                    // 空转重试只会拖慢失败判定，还可能顺手关掉同盒子的正常设备 → 直接判失败。
                    log.error("盒子 {} 上找不到该设备的 phone 配置, 换槽位重试无意义, 直接判失败; "
                                    + "请核对设备档案 conIdx={} 与盒子实际配置, deviceId={}",
                            nodeIp, device.getConIdx(), deviceId);
                    aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_FAILURE, AiboxTraceRecorder.RESULT_FAIL,
                            "reason=phoneConfigMissing, phoneSN=" + device.getConIdx());
                    recordSlotErrorQuietly(device, "phoneConfigMissing", lastBoxError);
                    return DeviceSlotAcquireResultEnum.FAILURE;
                }
                // 僵尸容器：盒子明确要求"先 stop 再 start"，而 info 里该槽位没有 phone 归属。
                // 只换槽位永远不会自愈（本次广州现场 vmSN=1/3 就是这种状态：info 显示空闲、
                // start 却报 container is already running，试完两个"空闲"槽位后整盒无限排队）。
                // 处理：重读实况确认无主 → stop 该容器 → 用同一槽位重开。
                if (e instanceof BoxZombieContainerException) {
                    DeviceSlotAcquireResultEnum recovered =
                            recoverZombieSlot(device, deviceId, nodeIp, deviceIp, freeVmSN);
                    if (recovered != null) {
                        return recovered;
                    }
                    markBadSlotQuietly(nodeIp, freeVmSN);
                    log.error("盒子 {} 槽位 {} 残留容器清理失败, 标记坏槽位 10 分钟, deviceId={}, boxMsg={}",
                            nodeIp, freeVmSN, deviceId, e.getMessage());
                    aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_QUEUE, AiboxTraceRecorder.RESULT_QUEUE,
                            "reason=zombieContainer, vmSN=" + freeVmSN + ", action=markBadSlot");
                    continue;
                }
                // 盒子拒绝时回包里可能指明了"本 phone 的配置绑在哪个运行中的容器上"
                String busyVmSN = parseBusyVmSN(e.getMessage());
                log.warn("设备开机被盒子拒绝, 重读盒子实况换槽位重试({}/{}), deviceId={}, vmSN={}, boxBusyVmSN={}",
                        attempt, POWER_ON_MAX_ATTEMPTS, deviceId, freeVmSN, busyVmSN, e);
                aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_START_REJECT, "RETRY",
                        "vmSN=" + freeVmSN + ", boxBusyVmSN=" + busyVmSN + ", msg=" + e.getMessage());
                // 退避一下，等盒子 info 列表追上刚发的 start 指令
                sleepQuietly(BOX_LIST_RETRY_INTERVAL_MS);
                // 重读实况：既刷新空闲槽位，也复核设备是不是其实已经开起来了
                List<DeviceVo> fresh = readBoxDevices(nodeIp, deviceId);
                if (fresh == null) {
                    aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_FAILURE, AiboxTraceRecorder.RESULT_FAIL,
                            "reason=boxSnapshotUnavailableAfterReject");
                    return DeviceSlotAcquireResultEnum.FAILURE;
                }
                DeviceVo selfNow = fresh.stream()
                        .filter(d -> Objects.equals(d.getConIdx(), device.getConIdx()))
                        .filter(MobileDeviceServiceImpl::isUpOrRunning)
                        .findFirst().orElse(null);
                if (selfNow != null) {
                    markDeviceOnline(device, selfNow.getContainerId(), selfNow);
                    log.info("设备按 phoneSN={} 复核已 RUNNING, 槽位抢占直接返回 READY, 实际槽位={}, deviceId={}",
                            device.getConIdx(), selfNow.getContainerId(), deviceId);
                    aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_START_ADOPTED, AiboxTraceRecorder.RESULT_OK,
                            "by=phoneSNRecheck, vmSN=" + selfNow.getContainerId());
                    return DeviceSlotAcquireResultEnum.READY;
                }
                snapshot = fresh;
                // 盒子指名了"本 phone 的配置绑在哪个容器上"（config is used with running vm sn:X）：
                // 只有容器 X 能开起来，继续试其它空闲槽位必然被同样拒绝 —— 这正是
                // "明明有空闲卡槽却一直排队、最后报抢占超时"的主因。
                if (busyVmSN != null) {
                    aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_SWITCH_START, AiboxTraceRecorder.RESULT_INFO,
                            "targetVmSN=" + busyVmSN + ", fromVmSN=" + freeVmSN + ", reason=phoneConfigPinned");
                    DeviceSlotAcquireResultEnum switched =
                            switchToContainer(device, deviceId, nodeIp, deviceIp, busyVmSN, fresh);
                    if (switched != null) {
                        return switched;
                    }
                    // 绑定的容器本次也没起来（容器正被别的流程短暂占用 / 盒子短暂拒绝）：
                    // 交给排队，由槽位释放事件或下一轮扫描重试，不再空转其它槽位。
                    log.info("盒子 {} 指名 phone 配置绑定的容器 {}, 本次未能开机, 转排队等待, deviceId={}",
                            nodeIp, busyVmSN, deviceId);
                    aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_QUEUE, AiboxTraceRecorder.RESULT_QUEUE,
                            "reason=configPinnedStartFailed, vmSN=" + busyVmSN + ", lastBoxError=" + lastBoxError);
                    recordSlotErrorQuietly(device, "configPinnedStartFailed",
                            "phone 配置绑定在容器 " + busyVmSN + "，本次开机失败: " + lastBoxError);
                    return DeviceSlotAcquireResultEnum.NEED_QUEUE;
                }
            }
        }
        // 所有空闲槽位都被盒子拒绝：转排队，并把盒子最后一次拒绝原文落 Redis
        aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_QUEUE, AiboxTraceRecorder.RESULT_QUEUE,
                "reason=startRetriesExhausted, attempts=" + POWER_ON_MAX_ATTEMPTS
                        + ", tried=" + triedVmSNs + ", lastBoxError=" + lastBoxError);
        recordSlotErrorQuietly(device, "startRetriesExhausted", lastBoxError);
        return DeviceSlotAcquireResultEnum.NEED_QUEUE;
    }

    /**
     * 清理僵尸容器并复用该槽位开机。
     * <p>
     * 安全性：info 里该 vmSN 必须没有 RUNNING 的 phone 归属才会 stop —— 有归属说明容器
     * 属于某台正常设备（或 info 滞后），此时绝不误停，交回调用方走换槽位/换容器逻辑。
     *
     * @return READY=已用该槽位开起来；null=没恢复（调用方标记坏槽位并继续/排队）
     */
    private DeviceSlotAcquireResultEnum recoverZombieSlot(MobileDevice device, String deviceId, String nodeIp,
                                                          String deviceIp, String vmSN) {
        // 1) 重读实况，确认槽位确实无主（不能凭上一次快照就 stop 别人的容器）
        List<DeviceVo> fresh = readBoxDevices(nodeIp, deviceId);
        if (fresh == null) {
            aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_FAILURE, AiboxTraceRecorder.RESULT_FAIL,
                    "reason=boxSnapshotUnavailableBeforeStop, vmSN=" + vmSN);
            return null;
        }
        DeviceVo owner = fresh.stream()
                .filter(MobileDeviceServiceImpl::isUpOrRunning)
                .filter(d -> vmSN.equals(d.getContainerId()))
                .findFirst().orElse(null);
        if (owner != null) {
            aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_SWAP_SKIP, AiboxTraceRecorder.RESULT_SKIP,
                    "reason=zombieSlotOwned, vmSN=" + vmSN + ", ownerPhoneSN=" + owner.getConIdx());
            return null;
        }
        // 2) info 滞后：本 phone 可能其实已经起来了，直接认领，避免误停
        DeviceVo selfNow = fresh.stream()
                .filter(d -> Objects.equals(d.getConIdx(), device.getConIdx()))
                .filter(MobileDeviceServiceImpl::isUpOrRunning)
                .findFirst().orElse(null);
        if (selfNow != null) {
            markDeviceOnline(device, selfNow.getContainerId(), selfNow);
            aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_START_ADOPTED, AiboxTraceRecorder.RESULT_OK,
                    "by=phoneSNBeforeZombieStop, vmSN=" + selfNow.getContainerId());
            return DeviceSlotAcquireResultEnum.READY;
        }
        // 3) stop 残留容器
        aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_POWER_OFF_REQ, AiboxTraceRecorder.RESULT_INFO,
                "action=stopZombie, vmSN=" + vmSN);
        try {
            stopBoxContainer(nodeIp, vmSN);
        } catch (Exception stopEx) {
            log.error("盒子 {} 槽位 {} 残留容器 stop 失败, deviceId={}", nodeIp, vmSN, deviceId, stopEx);
            aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_POWER_OFF_FAIL, AiboxTraceRecorder.RESULT_FAIL,
                    "vmSN=" + vmSN + ", msg=" + stopEx.getMessage());
            recordSlotErrorQuietly(device, "zombieStopFailed",
                    "槽位 " + vmSN + " 残留容器 stop 失败, 需要人工处理: " + stopEx.getMessage());
            return null;
        }
        aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_POWER_OFF_OK, AiboxTraceRecorder.RESULT_OK,
                "vmSN=" + vmSN);
        // 4) 等盒子把该槽位刷成非 RUNNING（stop 是异步的，info 有滞后窗口）
        for (int i = 0; i < BOX_ENDPOINT_SYNC_MAX_ATTEMPTS; i++) {
            sleepQuietly(BOX_LIST_RETRY_INTERVAL_MS * 2);
            List<DeviceVo> after = readBoxDevices(nodeIp, deviceId);
            if (after == null) {
                continue;
            }
            boolean stillRunning = after.stream()
                    .filter(MobileDeviceServiceImpl::isUpOrRunning)
                    .anyMatch(d -> vmSN.equals(d.getContainerId()));
            if (!stillRunning) {
                break;
            }
        }
        // 5) 用同一槽位重新开机
        try {
            powerOnDevice(device, vmSN);
            clearBoxPendingQuietly(deviceId, deviceIp, nodeIp);
            clearSlotErrorQuietly(device);
            clearBadSlotQuietly(nodeIp, vmSN);
            log.info("盒子 {} 槽位 {} 残留容器已 stop 并重新开机成功, deviceId={}, phoneSN={}",
                    nodeIp, vmSN, deviceId, device.getConIdx());
            aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_START_OK, AiboxTraceRecorder.RESULT_OK,
                    "vmSN=" + vmSN + ", after=stopZombie");
            return DeviceSlotAcquireResultEnum.READY;
        } catch (Exception startEx) {
            log.error("盒子 {} 槽位 {} 残留容器已 stop, 但重新开机仍失败, deviceId={}",
                    nodeIp, vmSN, deviceId, startEx);
            aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_START_REJECT, "RETRY",
                    "vmSN=" + vmSN + ", after=stopZombie, msg=" + startEx.getMessage());
            recordSlotErrorQuietly(device, "zombieRestartFailed",
                    "槽位 " + vmSN + " 残留容器已 stop, 但重新开机失败: " + startEx.getMessage());
            return null;
        }
    }

    /** 标记坏槽位（清理失败），10 分钟内不再尝试。Redis 异常只 warn。 */
    private void markBadSlotQuietly(String nodeIp, String vmSN) {
        if (StrUtil.isBlank(nodeIp) || StrUtil.isBlank(vmSN)) {
            return;
        }
        try {
            String key = BAD_SLOT_KEY_PREFIX + nodeIp;
            redisTemplate.opsForSet().add(key, vmSN);
            redisTemplate.expire(key, BAD_SLOT_TTL_SECONDS, TimeUnit.SECONDS);
        } catch (Exception e) {
            log.warn("标记坏槽位失败(不影响排队), nodeIp={}, vmSN={}", nodeIp, vmSN, e);
        }
    }

    /** 读取坏槽位集合；Redis 异常按"无坏槽位"降级。 */
    private Set<String> loadBadSlotsQuietly(String nodeIp) {
        if (StrUtil.isBlank(nodeIp)) {
            return Collections.emptySet();
        }
        try {
            // RedisTemplate<String, Object> 的 members 返回 Set<Object>，这里统一转成字符串
            Set<Object> members = redisTemplate.opsForSet().members(BAD_SLOT_KEY_PREFIX + nodeIp);
            if (members == null || members.isEmpty()) {
                return Collections.emptySet();
            }
            Set<String> result = new LinkedHashSet<>(members.size());
            for (Object member : members) {
                if (member != null) {
                    result.add(String.valueOf(member));
                }
            }
            return result;
        } catch (Exception e) {
            log.warn("读取坏槽位失败(按无坏槽位处理), nodeIp={}", nodeIp, e);
            return Collections.emptySet();
        }
    }

    /** 清理坏槽位标记（僵尸容器已成功恢复）。 */
    private void clearBadSlotQuietly(String nodeIp, String vmSN) {
        if (StrUtil.isBlank(nodeIp) || StrUtil.isBlank(vmSN)) {
            return;
        }
        try {
            redisTemplate.opsForSet().remove(BAD_SLOT_KEY_PREFIX + nodeIp, vmSN);
        } catch (Exception e) {
            log.warn("清理坏槽位失败(有 TTL 自动过期), nodeIp={}, vmSN={}", nodeIp, vmSN, e);
        }
    }

    /**
     * 容器切换：把本 phone 换到盒子指定的容器上开起来。
     * <p>
     * 盒子拒绝 start 时回 {@code "phone sn:58, config is used with running vm sn:2"}，
     * 意思是"phone 58 的配置绑在容器 2 上"——这个 phone 只能跑在容器 2，
     * 别的容器开不起来。要腾出容器 2，得把它上面跑的那台（空闲的）关掉：
     * 这正是盒子 IaaS 层开放接口里"容器切换"的两步 —— {@code stop(vmSN)} + {@code start(vmSN, phoneSN)}。
     * <p>
     * 容器上的那台正在执行任务 → 真的腾不出槽位 → NEED_QUEUE（前端提示"该节点设备都在执行任务"），
     * 这也正是用户唯一应该看到的提示。
     *
     * @param targetVmSN 盒子指定的容器号
     * @param fresh      最新盒子实况
     * @return READY=已开起来；NEED_QUEUE=容器被占且占着的设备在忙；
     *         null=本次没成功（交回调用方继续换容器重试）
     */
    private DeviceSlotAcquireResultEnum switchToContainer(MobileDevice device, String deviceId, String nodeIp,
                                                          String deviceIp, String targetVmSN, List<DeviceVo> fresh) {
        DeviceVo owner = fresh.stream()
                .filter(MobileDeviceServiceImpl::isUpOrRunning)
                .filter(d -> targetVmSN.equals(d.getContainerId()))
                .findFirst().orElse(null);
        if (owner == null) {
            // 实况里容器 X 没有主人（可能刚被别的流程停掉了）→ 直接占用 X
            aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_SWITCH_EVICT, AiboxTraceRecorder.RESULT_INFO,
                    "action=useFreeContainer, vmSN=" + targetVmSN);
            try {
                powerOnDevice(device, targetVmSN);
                clearBoxPendingQuietly(deviceId, deviceIp, nodeIp);
                log.info("盒子 {} 容器 {} 已空闲, 直接开机本设备, deviceId={}", nodeIp, targetVmSN, deviceId);
                aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_START_OK, AiboxTraceRecorder.RESULT_OK,
                        "vmSN=" + targetVmSN);
                clearSlotErrorQuietly(device);
                return DeviceSlotAcquireResultEnum.READY;
            } catch (Exception e) {
                if (e instanceof BoxBusyException) {
                    // 盒子忙 = 排队，不是失败：继续换容器重试只会再被拒（单线程模型）
                    log.info("盒子 {} 忙碌, 容器 {} 开机转入排队等待, deviceId={}", nodeIp, targetVmSN, deviceId);
                    aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_POWER_ON_BOX_BUSY, AiboxTraceRecorder.RESULT_QUEUE,
                            "reason=boxTaskBlocking, vmSN=" + targetVmSN);
                    recordSlotErrorQuietly(device, "boxTaskBlocking", e.getMessage());
                    return DeviceSlotAcquireResultEnum.NEED_QUEUE;
                }
                log.warn("盒子 {} 容器 {} 开机失败, 继续重试, deviceId={}", nodeIp, targetVmSN, deviceId, e);
                aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_SWITCH_FAIL, AiboxTraceRecorder.RESULT_SKIP,
                        "stage=startOnFreeContainer, vmSN=" + targetVmSN + ", msg=" + e.getMessage());
                return null;
            }
        }
        if (Objects.equals(owner.getConIdx(), device.getConIdx())) {
            // 容器 X 上跑的就是本 phone → 幂等成功
            markDeviceOnline(device, targetVmSN, owner);
            log.info("设备按 phoneSN={} 判定已在容器 {} 上运行, 槽位抢占返回 READY, deviceId={}",
                    device.getConIdx(), targetVmSN, deviceId);
            aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_SELF_RUNNING, AiboxTraceRecorder.RESULT_OK,
                    "by=containerOwner, vmSN=" + targetVmSN);
            clearSlotErrorQuietly(device);
            return DeviceSlotAcquireResultEnum.READY;
        }
        MobileDevice ownerDb = findDbDeviceByPhone(nodeIp, owner.getConIdx());
        String ownerIp = owner.getDeviceIp();
        if (ownerDb != null && StrUtil.isNotBlank(ownerDb.getDeviceIp())) {
            ownerIp = ownerDb.getDeviceIp();
        }
        if (!isIdleDevice(ownerIp)) {
            // 容器 X 上的设备正在执行任务 → 真的没槽位了，提示用户排队
            log.info("盒子 {} 容器 {} 上的设备({}) 正在执行任务, 无槽位可用, deviceId={}",
                    nodeIp, targetVmSN, ownerIp, deviceId);
            aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_QUEUE, AiboxTraceRecorder.RESULT_QUEUE,
                    "reason=containerOwnerBusy, vmSN=" + targetVmSN
                            + ", ownerPhoneSN=" + owner.getConIdx() + ", ownerIp=" + ownerIp);
            recordSlotErrorQuietly(device, "containerOwnerBusy",
                    "容器 " + targetVmSN + " 被 phoneSN=" + owner.getConIdx() + "(" + ownerIp + ") 占用且正在执行任务");
            return DeviceSlotAcquireResultEnum.NEED_QUEUE;
        }
        // 容器 X 上的设备空闲 → 关掉它，把本 phone 起到同一个容器（容器切换）
        aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_SWITCH_EVICT, AiboxTraceRecorder.RESULT_INFO,
                "action=evictIdleOwner, ownerId=" + (ownerDb == null ? "unrecorded" : ownerDb.getId())
                        + ", ownerPhoneSN=" + owner.getConIdx() + ", ownerIp=" + ownerIp
                        + ", vmSN=" + targetVmSN);
        try {
            if (ownerDb != null) {
                powerOffDevice(ownerDb, targetVmSN);
            } else {
                // DB 里没有这台设备的记录：只停盒子侧的容器
                stopBoxContainer(nodeIp, targetVmSN);
            }
        } catch (Exception e) {
            log.error("容器切换: 关闭容器 {} 上的空闲设备失败, deviceId={}", targetVmSN, deviceId, e);
            aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_SWITCH_FAIL, AiboxTraceRecorder.RESULT_SKIP,
                    "stage=stopOwner, vmSN=" + targetVmSN + ", msg=" + e.getMessage());
            return null;
        }
        try {
            powerOnDevice(device, targetVmSN);
        } catch (Exception e) {
            log.error("容器切换: 容器 {} 上开机本设备失败, 回滚被换出的设备, deviceId={}", targetVmSN, deviceId, e);
            // 本机没开起来就必须把刚关掉的设备恢复，否则"开一台、关一台"，用户看到的是别人的设备被关机
            restoreEvictedDevice(ownerDb, nodeIp, targetVmSN, deviceId);
            // 已经动过别人的设备了，不再换下一个槽位重试（避免连续换出多台），交给排队重试；
            // 但若是 phone 配置缺失，排队永远不会成功，直接判失败。
            aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_SWITCH_FAIL,
                    e instanceof BoxPhoneConfigMissingException
                            ? AiboxTraceRecorder.RESULT_FAIL : AiboxTraceRecorder.RESULT_QUEUE,
                    "stage=startSelf, vmSN=" + targetVmSN + ", msg=" + e.getMessage());
            recordSlotErrorQuietly(device, "containerSwitchFailed", e.getMessage());
            return e instanceof BoxPhoneConfigMissingException
                    ? DeviceSlotAcquireResultEnum.FAILURE
                    : DeviceSlotAcquireResultEnum.NEED_QUEUE;
        }
        clearBoxPendingQuietly(deviceId, deviceIp, nodeIp);
        log.info("盒子 {} 容器切换完成: 已关闭空闲设备({}) 并把本设备开到容器 {}, deviceId={}",
                nodeIp, ownerIp, targetVmSN, deviceId);
        aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_SWITCH_OK, AiboxTraceRecorder.RESULT_OK,
                "evictedId=" + (ownerDb == null ? "unrecorded" : ownerDb.getId())
                        + ", evictedIp=" + ownerIp + ", vmSN=" + targetVmSN);
        clearSlotErrorQuietly(device);
        return DeviceSlotAcquireResultEnum.READY;
    }

    /**
     * 按 phoneSN(conIdx) 找 DB 里的设备记录。
     * <p>
     * phoneSN 是盒子侧稳定的主键（容器重启只会换 IP，不会换 phoneSN），
     * 所以定位"容器上跑的是哪台设备"时用它，而不是会漂移的 deviceIp。
     */
    private MobileDevice findDbDeviceByPhone(String nodeIp, Integer conIdx) {
        if (conIdx == null) {
            return null;
        }
        List<MobileDevice> devices = this.list(new LambdaQueryWrapper<MobileDevice>()
                .eq(MobileDevice::getConIdx, conIdx));
        if (CollUtil.isEmpty(devices)) {
            return null;
        }
        return devices.stream()
                .filter(d -> Objects.equals(d.getNodeIp(), nodeIp))
                .findFirst()
                .orElse(devices.get(0));
    }

    /**
     * 只对盒子下发 stop（没有对应的 DB 设备记录时用）。
     */
    private void stopBoxContainer(String nodeIp, String slotVmSN) {
        AIBOXOperation op = AIBOXOperation.builder()
                .opType(AIBoxOpType.STOP)
                .vmSN(slotVmSN)
                .build();
        AIBoxResp resp;
        try {
            resp = (AIBoxResp) aiBoxL02Client.optAI_BOXDevice(op, nodeIp);
        } catch (Exception e) {
            throw new BoxCommandException("stop container RPC failed: nodeIp=" + nodeIp
                    + ", slotVmSN=" + slotVmSN, e);
        }
        if (resp == null || !resp.isSuccess()) {
            throw new BoxCommandException("stop container failed: nodeIp=" + nodeIp
                    + ", slotVmSN=" + slotVmSN
                    + ", code=" + (resp == null ? "null" : resp.getCode())
                    + ", boxMsg=" + (resp == null ? "null" : resp.getInfo()));
        }
        boxSnapshotProvider.invalidate(nodeIp);
    }

    /**
     * 从盒子的拒绝回包里解析出"被占用的容器号"。
     * <p>
     * 回包形如 {@code "phone sn:58, config is used with running vm sn:2"}，
     * 解析出 {@code 2}，据此决定是换容器重试还是做容器切换。
     *
     * @return 容器号；回包里没指明时返回 null
     */
    private static String parseBusyVmSN(String message) {
        if (StrUtil.isBlank(message)) {
            return null;
        }
        Matcher matcher = BOX_BUSY_VM_SN_PATTERN.matcher(message);
        if (!matcher.find()) {
            return null;
        }
        return matcher.group(1);
    }

    /**
     * 换机：关闭同盒子上一个空闲设备腾出容器，再把本设备开起来。
     * <p>
     * 只有"所有 RUNNING 设备都在执行任务"时才真的腾不出槽位 → NEED_QUEUE，
     * 前端据此提示"该节点设备都在执行任务"；此时用户看到的提示与盒子真实状态一致。
     */
    private DeviceSlotAcquireResultEnum swapPowerOn(MobileDevice device, String deviceId, String nodeIp,
                                                     String deviceIp, List<DeviceVo> boxDevices) {
        List<DeviceVo> runningDevices = boxDevices.stream()
                .filter(MobileDeviceServiceImpl::isUpOrRunning)
                .toList();
        List<String> runningIps = runningDevices.stream()
                .map(DeviceVo::getDeviceIp)
                .filter(StrUtil::isNotBlank)
                .toList();
        if (CollUtil.isEmpty(runningIps)) {
            log.info("盒子 {} RUNNING 列表为空, 任务保留队列, deviceId={}", nodeIp, deviceId);
            aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_QUEUE, AiboxTraceRecorder.RESULT_QUEUE,
                    "reason=noRunningIp, running=" + runningDevices.size());
            recordSlotErrorQuietly(device, "noRunningIp",
                    "盒子 RUNNING 列表为空, running=" + runningDevices.size());
            return DeviceSlotAcquireResultEnum.NEED_QUEUE;
        }
        aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_SWAP_START, AiboxTraceRecorder.RESULT_INFO,
                "running=" + runningDevices.size() + ", runningIps=" + String.join(",", runningIps));

        List<MobileDevice> sameBoxRunning = this.list(
                new LambdaQueryWrapper<MobileDevice>()
                        .eq(MobileDevice::getNodeIp, nodeIp)
                        .in(MobileDevice::getDeviceIp, runningIps));

        for (MobileDevice runningDevice : sameBoxRunning) {
            if (Objects.equals(runningDevice.getId(), device.getId())) {
                continue;
            }
            String idleIp = runningDevice.getDeviceIp();
            if (StrUtil.isBlank(idleIp) || !isIdleDevice(idleIp)) {
                aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_SWAP_SKIP, AiboxTraceRecorder.RESULT_SKIP,
                        "id=" + runningDevice.getId() + ", ip=" + idleIp
                                + ", reason=" + (StrUtil.isBlank(idleIp) ? "blankIp" : "busy"));
                continue;
            }

            // 分布式锁: 防止多实例重复换同一台空闲设备
            String lockKey = ACQUIRE_LOCK_KEY + idleIp;
            Boolean locked = redisTemplate.opsForValue()
                    .setIfAbsent(lockKey, "1", ACQUIRE_LOCK_TTL_SECONDS, TimeUnit.SECONDS);
            if (!Boolean.TRUE.equals(locked)) {
                log.debug("空闲设备 {} 抢占锁被占用, 跳过, deviceId={}", idleIp, deviceId);
                aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_SWAP_SKIP, AiboxTraceRecorder.RESULT_SKIP,
                        "id=" + runningDevice.getId() + ", ip=" + idleIp + ", reason=locked");
                continue;
            }

            // 修复：原先直接用 runningDevice.getDeviceCode() 作为 freedVmSN，但 deviceCode 是设备历史值，
            // 不一定与盒子当前实际占用的 vmSN 一致。这里从 boxDevices 中查找 idleDevice
            // 当前真正占用的 vmSN（DeviceVo.containerId），关闭这个 vmSN 上的设备并
            // 在新设备启动时复用同一个 vmSN 槽位。
            String freedVmSN = boxDevices.stream()
                    .filter(d -> Objects.equals(d.getDeviceIp(), idleIp))
                    .filter(MobileDeviceServiceImpl::isUpOrRunning)
                    .map(DeviceVo::getContainerId)
                    .filter(StrUtil::isNotBlank)
                    .findFirst()
                    .orElse(runningDevice.getDeviceCode());
            aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_SWAP_EVICT, AiboxTraceRecorder.RESULT_INFO,
                    "action=evict, evictedId=" + runningDevice.getId() + ", evictedIp=" + idleIp
                            + ", evictedPhoneSN=" + runningDevice.getConIdx()
                            + ", vmSN=" + freedVmSN
                            + ", vmSNFrom=" + (freedVmSN.equals(runningDevice.getDeviceCode()) ? "dbDeviceCode" : "boxSnapshot"));
            try {
                powerOffDevice(runningDevice, freedVmSN);
            } catch (Exception e) {
                log.error("关闭空闲设备失败, deviceId={}, 尝试下一个, idle={}", runningDevice.getId(), idleIp, e);
                aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_SWAP_FAIL, AiboxTraceRecorder.RESULT_SKIP,
                        "stage=stopEvicted, evictedId=" + runningDevice.getId()
                                + ", vmSN=" + freedVmSN + ", msg=" + e.getMessage());
                redisTemplate.delete(lockKey);
                continue;
            }
            try {
                powerOnDevice(device, freedVmSN);
            } catch (Exception e) {
                // 换机是"牺牲别人的设备换自己开机"，本机没开起来就必须立刻把被关的设备恢复，
                // 并且到此为止：曾经这里只 continue，会继续关下一台，目标机一直起不来就把
                // 该盒子上的空闲设备一台台全关光（复测现场：开 1 台 → 其余 4 台全被关机）。
                log.error("开机本设备失败, 回滚被换出的设备并停止换机, deviceId={}, freedVmSN={}, evicted={}",
                        deviceId, freedVmSN, runningDevice.getId(), e);
                aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_SWAP_FAIL,
                        e instanceof BoxPhoneConfigMissingException
                                ? AiboxTraceRecorder.RESULT_FAIL : AiboxTraceRecorder.RESULT_QUEUE,
                        "stage=startSelf, vmSN=" + freedVmSN
                                + ", evictedId=" + runningDevice.getId() + ", msg=" + e.getMessage());
                restoreEvictedDevice(runningDevice, nodeIp, freedVmSN, deviceId);
                try {
                    redisTemplate.delete(lockKey);
                } catch (Exception ex) {
                    log.warn("释放抢占锁失败(锁有 TTL 自动过期), deviceId={}, lockKey={}", deviceId, lockKey, ex);
                }
                // phone 配置缺失时排队重试永远不会成功，直接判失败让任务尽快落 FAIL
                return e instanceof BoxPhoneConfigMissingException
                        ? DeviceSlotAcquireResultEnum.FAILURE
                        : DeviceSlotAcquireResultEnum.NEED_QUEUE;
            }
            clearBoxPendingQuietly(deviceId, deviceIp, nodeIp);
            try {
                redisTemplate.delete(lockKey);
            } catch (Exception e) {
                log.warn("释放抢占锁失败(锁有 TTL 自动过期), deviceId={}, lockKey={}", deviceId, lockKey, e);
            }
            log.info("盒子 {} 带宽已满, 已关闭空闲设备 {} 释放槽位 vmSN={}, 已开机本设备, deviceId={}",
                    nodeIp, idleIp, freedVmSN, deviceId);
            aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_SWAP_OK, AiboxTraceRecorder.RESULT_OK,
                    "evictedId=" + runningDevice.getId() + ", evictedIp=" + idleIp
                            + ", vmSN=" + freedVmSN);
            return DeviceSlotAcquireResultEnum.READY;
        }

        // 真的没有槽位：所有 RUNNING 设备都在执行任务，一个都关不掉
        log.info("盒子 {} 上 {} 台 RUNNING 设备均忙, 设备 {} 需排队, deviceId={}",
                nodeIp, runningDevices.size(), deviceIp, deviceId);
        aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_QUEUE, AiboxTraceRecorder.RESULT_QUEUE,
                "reason=allRunningBusy, running=" + runningDevices.size()
                        + ", candidateFromDb=" + sameBoxRunning.size());
        recordSlotErrorQuietly(device, "allRunningBusy",
                "同盒 " + runningDevices.size() + " 台 RUNNING 设备均在执行任务");
        return DeviceSlotAcquireResultEnum.NEED_QUEUE;
    }

    /**
     * 回滚"换机"：把被换出（已关机）的设备重新开回原容器。
     * <p>
     * 换机的语义是"牺牲一台空闲设备让本设备开机"，本机没开起来时被换出的设备必须恢复，
     * 否则用户看到的就是"点了一台开机，盒子上别的设备被关机"。
     * 回滚失败只记录日志：这属于盒子单线程忙导致的偶发失败，交给后续对账/人工兜底，
     * 不影响本次调用给用户的结论（排队重试）。
     *
     * @param evictedDb 被换出的设备（DB 记录），为 null 时只能记录日志
     * @param nodeIp    盒子 IP
     * @param vmSN      被换出设备原本占用的容器号
     * @param deviceId  本次要开机的设备 ID（仅用于日志关联）
     */
    private void restoreEvictedDevice(MobileDevice evictedDb, String nodeIp, String vmSN, String deviceId) {
        if (evictedDb == null) {
            log.warn("换机回滚跳过: 被换出的设备在库内无记录, 需人工恢复, nodeIp={}, vmSN={}, deviceId={}",
                    nodeIp, vmSN, deviceId);
            aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_ROLLBACK, AiboxTraceRecorder.RESULT_SKIP,
                    "reason=evictedDeviceUnrecorded, vmSN=" + vmSN);
            return;
        }
        try {
            powerOnDevice(evictedDb, vmSN);
            log.warn("换机回滚成功: 被换出的设备已重新开机, deviceId={}, evicted={}, vmSN={}, nodeIp={}",
                    deviceId, evictedDb.getId(), vmSN, nodeIp);
            aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_ROLLBACK, AiboxTraceRecorder.RESULT_OK,
                    "evictedId=" + evictedDb.getId() + ", vmSN=" + vmSN);
        } catch (Exception e) {
            log.error("换机回滚失败: 被换出的设备仍为关机态, 需人工/对账处理, deviceId={}, evicted={}, vmSN={}, nodeIp={}",
                    deviceId, evictedDb.getId(), vmSN, nodeIp, e);
            aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_ROLLBACK, AiboxTraceRecorder.RESULT_FAIL,
                    "evictedId=" + evictedDb.getId() + ", vmSN=" + vmSN + ", msg=" + e.getMessage());
        }
    }

    /**
     * 抢盒子级槽位锁（带等待）。
     * <p>
     * 抢不到锁说明同一盒子上正有另一个开机流程在跑，临界区只有一两次盒子 RPC，很短；
     * 这里最多等 {@link #ACQUIRE_BOX_LOCK_WAIT_MS}：等到了就继续正常开机，
     * 等不到才让调用方排队（而不是直接判失败）。
     * <p>
     * Redis 抖动时降级为无锁执行（沿用旧行为），不因为锁服务不可用就把开机判死。
     *
     * @return true=已持锁；false=等待超时未抢到
     */
    private boolean acquireBoxLock(String boxLockKey, String nodeIp, String deviceId) {
        long deadline = System.currentTimeMillis() + ACQUIRE_BOX_LOCK_WAIT_MS;
        while (true) {
            Boolean locked;
            try {
                locked = redisTemplate.opsForValue()
                        .setIfAbsent(boxLockKey, "1", ACQUIRE_BOX_LOCK_TTL_SECONDS, TimeUnit.SECONDS);
            } catch (Exception e) {
                log.warn("获取盒子槽位锁失败, 降级为无锁执行, deviceId={}, nodeIp={}", deviceId, nodeIp, e);
                return true;
            }
            if (Boolean.TRUE.equals(locked)) {
                return true;
            }
            if (System.currentTimeMillis() >= deadline) {
                return false;
            }
            sleepQuietly(ACQUIRE_BOX_LOCK_WAIT_INTERVAL_MS);
        }
    }

    /**
     * 释放盒子级槽位锁（TTL 只是进程崩溃时的兜底，正常路径主动删）。
     */
    private void releaseBoxLock(String boxLockKey, String deviceId) {
        try {
            redisTemplate.delete(boxLockKey);
        } catch (Exception e) {
            log.warn("释放盒子槽位锁失败(锁有 TTL 自动过期), deviceId={}, lockKey={}", deviceId, boxLockKey, e);
        }
    }

    /**
     * 读盒子实况设备列表（失败自动重试）。
     *
     * @return 设备列表（盒子回了但列表为空时返回空列表）；重试后仍读不出来返回 null
     */
    private List<DeviceVo> readBoxDevices(String nodeIp, String deviceId) {
        List<DeviceVo> result = null;
        for (int attempt = 1; attempt <= BOX_LIST_MAX_ATTEMPTS; attempt++) {
            try {
                List<DeviceVo> list = aiBoxL02Client.devices_AiBox(nodeIp, AIBOXOperation.builder()
                        .opType(AIBoxOpType.INFO).status("all").build());
                if (CollUtil.isNotEmpty(list)) {
                    return list;
                }
                result = Collections.emptyList();
                log.warn("盒子实况列表为空, 重试({}/{}), deviceId={}, nodeIp={}",
                        attempt, BOX_LIST_MAX_ATTEMPTS, deviceId, nodeIp);
            } catch (Exception e) {
                log.warn("盒子实况列表获取失败, 重试({}/{}), deviceId={}, nodeIp={}",
                        attempt, BOX_LIST_MAX_ATTEMPTS, deviceId, nodeIp, e);
            }
            if (attempt < BOX_LIST_MAX_ATTEMPTS) {
                sleepQuietly(BOX_LIST_RETRY_INTERVAL_MS);
            }
        }
        return result;
    }

    /**
     * 静默等待（中断时恢复中断标志，不向上抛）。
     */
    private void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * 根据盒子当前 RUNNING 设备占用情况选择第一个空闲 vmSN。
     */
    private static String findFreeVmSN(List<DeviceVo> boxDevices) {
        return findFreeVmSN(boxDevices, null);
    }

    /**
     * 根据盒子当前 RUNNING 设备占用情况选择第一个空闲 vmSN。
     *
     * @param boxDevices 盒子实况设备列表
     * @param excludeVmSN 需要跳过的 vmSN：重试时避开刚被盒子拒绝的那个容器（快照没变的话
     *                   重试同一个容器只会再被拒一次）
     * @return 空闲 vmSN；0-4 都被占用时返回 null
     */
    private static String findFreeVmSN(List<DeviceVo> boxDevices, String excludeVmSN) {
        return findFreeVmSN(boxDevices, excludeVmSN, null);
    }

    /**
     * @param extraUsedVmSNs 额外视为"已占用"的槽位（本批次已分配、但盒子快照尚未体现的）
     */
    private static String findFreeVmSN(List<DeviceVo> boxDevices, String excludeVmSN, Set<String> extraUsedVmSNs) {
        Set<String> usedVmSNs = boxDevices.stream()
                .filter(MobileDeviceServiceImpl::isUpOrRunning)
                .map(DeviceVo::getContainerId)
                .filter(StrUtil::isNotBlank)
                .collect(Collectors.toSet());
        if (CollUtil.isNotEmpty(extraUsedVmSNs)) {
            usedVmSNs.addAll(extraUsedVmSNs);
        }
        for (int i = 0; i < MAX_RUNNING_PER_BOX; i++) {
            String candidate = String.valueOf(i);
            if (!usedVmSNs.contains(candidate) && !candidate.equals(excludeVmSN)) {
                return candidate;
            }
        }
        return null;
    }

    /**
     * 把盒子 RUNNING 容器拼成 {@code phoneSN:vmSN@ip} 的紧凑串，用于开机/换机轨迹快照。
     */
    private static String describeBoxSlots(List<DeviceVo> boxDevices) {
        if (CollUtil.isEmpty(boxDevices)) {
            return "";
        }
        return boxDevices.stream()
                .filter(MobileDeviceServiceImpl::isUpOrRunning)
                .map(d -> d.getConIdx() + ":" + d.getContainerId() + "@" + d.getDeviceIp())
                .collect(Collectors.joining(","));
    }

    /**
     * 读盒子实况（支持同一请求内的快照复用）。
     * <p>盒子 info 是全量列表且开销大，批量操作时同一 nodeIp 只查一次；
     * 单台调用（cache 为 null）保持"每次现查"的原语义。
     */
    private List<DeviceVo> loadBoxSnapshot(String nodeIp, Map<String, List<DeviceVo>> cache) {
        if (cache == null) {
            List<DeviceVo> list = aiBoxL02Client.devices_AiBox(nodeIp, AIBOXOperation.builder()
                    .opType(AIBoxOpType.INFO).status("all").build());
            return list == null ? Collections.emptyList() : list;
        }
        return cache.computeIfAbsent(nodeIp, k -> {
            List<DeviceVo> list = aiBoxL02Client.devices_AiBox(k, AIBOXOperation.builder()
                    .opType(AIBoxOpType.INFO).status("all").build());
            return list == null ? Collections.emptyList() : list;
        });
    }

    /**
     * 从盒子侧拉回本设备（按 phoneSN / conIdx 定位）的真实 vmSN / wsPort / deviceIp 并写回 DB。
     * <p>
     * 用途：开机 / 关机 / 自动抢占等任何"应该把 DB deviceCode 与盒子实占对齐"的时机都必须调一次，
     * 否则 {@code device.deviceCode} 永远是"上次成功开机时的快照"，与盒子侧实际占用的 vmSN 失同步，
     * 后续 ARM 命令以错误 deviceCode 寻址会落到别的槽位（参考 hotfix 2026-09-08 修复的根因）。
     * <p>
     * 容错：盒子侧查询失败不抛错，只记 warn，由下次操作再校正。
     *
     * @param device 入参 device（按 conIdx 定位；会被原地更新并按需 updateById）
     */
    private void syncDeviceFromBox(MobileDevice device) {
        syncDeviceFromBox(device, true);
    }

    /**
     * 从盒子侧拉回本设备（按 phoneSN / conIdx 定位）的真实 vmSN / wsPort / deviceIp 并写回 DB。
     * <p>
     * 用途：开机 / 关机 / 自动抢占等任何"应该把 DB deviceCode 与盒子实占对齐"的时机都必须调一次，
     * 否则 {@code device.deviceCode} 永远是"上次成功开机时的快照"，与盒子侧实际占用的 vmSN 失同步，
     * 后续 ARM 命令以错误 deviceCode 寻址会落到别的槽位（参考 hotfix 2026-09-08 修复的根因）。
     * <p>
     * 容错：盒子侧查询失败不抛错，只记 warn，由下次操作再校正。
     *
     * @param device            入参 device（按 conIdx 定位；会被原地更新并按需写库）
     * @param correctDeviceCode 是否允许用盒子侧 containerId 校正 deviceCode。
     *                          doPowerOn 刚把本次 slotVmSN 权威落盘后应传 false：盒子 info
     *                          列表相对 start 指令有滞后窗口，此刻读回的 containerId 可能为空
     *                          或为上一时代旧值，允许校正反而会把刚落盘的正确值覆盖掉。
     */
    private void syncDeviceFromBox(MobileDevice device, boolean correctDeviceCode) {
        if (device == null
                || StrUtil.isBlank(device.getNodeIp())
                || device.getConIdx() == null) {
            return;
        }
        try {
            List<DeviceVo> boxDevices = aiBoxL02Client.devices_AiBox(
                    device.getNodeIp(),
                    AIBOXOperation.builder().opType(AIBoxOpType.INFO).status("all").build());
            if (CollUtil.isEmpty(boxDevices)) {
                return;
            }
            DeviceVo self = boxDevices.stream()
                    .filter(d -> Objects.equals(d.getConIdx(), device.getConIdx()))
                    .findFirst().orElse(null);
            if (self == null) {
                return;
            }
            // 逐字段判定变更，最终只 set 真正变化的字段：
            // 整实体 updateById 会把并发期间其他路径已修正的字段用旧快照覆盖（lost update）。
            String boxVmSN = self.getContainerId();
            boolean codeDirty = false;
            // 仅当盒子侧条目处于 RUNNING 时才用其 containerId 校正 deviceCode：
            // 停机条目的 containerId 可能为空、也可能残留上一时代的旧槽位值，
            // 用它"校正"只会把刚落盘的正确值覆盖回去。
            if (correctDeviceCode && isUpOrRunning(self)
                    && StrUtil.isNotBlank(boxVmSN)
                    && !boxVmSN.equals(device.getDeviceCode())) {
                log.info("syncDeviceFromBox 校正 deviceCode, deviceId={}, phoneSN={}, old={}, new={}",
                        device.getId(), device.getConIdx(), device.getDeviceCode(), boxVmSN);
                device.setDeviceCode(boxVmSN);
                codeDirty = true;
            }
            boolean wsDirty = false;
            // 原实现 Integer.equals(String) 恒为 false，wsPort 每次都被误判为 dirty，
            // 顺带触发整实体 updateById —— 这里统一按字符串比较。
            if (self.getWsPort() != null && self.getWsPort() > 0
                    && !String.valueOf(self.getWsPort()).equals(device.getWsPort())) {
                log.info("syncDeviceFromBox 校正 wsPort, deviceId={}, phoneSN={}, old={}, new={}",
                        device.getId(), device.getConIdx(), device.getWsPort(), self.getWsPort());
                device.setWsPort(String.valueOf(self.getWsPort()));
                wsDirty = true;
            }
            boolean ipDirty = false;
            if (isDeviceIpAddress(self.getDeviceIp())
                    && !self.getDeviceIp().equals(device.getDeviceIp())) {
                log.info("syncDeviceFromBox 校正 deviceIp, deviceId={}, phoneSN={}, old={}, new={}",
                        device.getId(), device.getConIdx(), device.getDeviceIp(), self.getDeviceIp());
                device.setDeviceIp(self.getDeviceIp());
                ipDirty = true;
            }
            // MAC 以盒子 API 返回为准：ADB / docker 侧取到的是容器网卡地址，不是设备物理 MAC。
            // 与 IP 同一时机写库，避免库里长期保留错误 MAC。
            boolean macDirty = false;
            String boxMac = self.getDeviceMac();
            if (StrUtil.isNotBlank(boxMac) && !boxMac.equals(device.getDeviceMac())) {
                log.info("syncDeviceFromBox 校正 deviceMac, deviceId={}, phoneSN={}, old={}, new={}",
                        device.getId(), device.getConIdx(), device.getDeviceMac(), boxMac);
                device.setDeviceMac(boxMac);
                macDirty = true;
            }
            if (codeDirty || wsDirty || ipDirty || macDirty) {
                LambdaUpdateWrapper<MobileDevice> upd = Wrappers.lambdaUpdate(MobileDevice.class)
                        .eq(MobileDevice::getId, device.getId());
                if (codeDirty) {
                    upd.set(MobileDevice::getDeviceCode, device.getDeviceCode());
                }
                if (wsDirty) {
                    upd.set(MobileDevice::getWsPort, device.getWsPort());
                }
                if (ipDirty) {
                    upd.set(MobileDevice::getDeviceIp, device.getDeviceIp());
                }
                if (macDirty) {
                    upd.set(MobileDevice::getDeviceMac, device.getDeviceMac());
                }
                this.update(upd);
            }
        } catch (Exception e) {
            log.warn("syncDeviceFromBox 异常, deviceId={}, phoneSN={}",
                    device.getId(), device.getConIdx(), e);
        }
    }

    /**
     * 判定盒子侧设备是否 RUNNING/Up
     */
    private static boolean isUpOrRunning(DeviceVo vo) {
        if (vo == null) {
            return false;
        }
        String status = vo.getStatus();
        if (StrUtil.isBlank(status)) {
            return false;
        }
        return status.contains("Up") || status.toUpperCase().contains("RUNNING");
    }

    // 已按节点 + phoneSN 匹配。停机时只修正无效旧地址，保留原有状态、绑定和有效地址。
    static void repairOfflineBoxIp(MobileDevice existing, DeviceVo snapshot) {
        if ("STOPPED".equalsIgnoreCase(snapshot.getStatus())
                && existing.getConIdx() != null && existing.getConIdx().equals(snapshot.getConIdx())
                && !isDeviceIpAddress(existing.getDeviceIp()) && isDeviceIpAddress(snapshot.getDeviceIp())) {
            existing.setDeviceIp(snapshot.getDeviceIp());
        }
    }

    private static boolean isDeviceIpAddress(String ip) {
        return StrUtil.isNotBlank(ip) && (Validator.isIpv4(ip) || Validator.isIpv6(ip));
    }

    /**
     * 槽位同步的过滤口径。
     * <p>
     * AIBOX 与真机一律入库：AIBOX 的停机/空槽位不返回 IP，但槽位本身必须存在
     * （投屏矩阵按槽位展示与操作，缺一条就少一台设备）；真机由 {@code conn_ip} 寻址，
     * 不按 {@code device_ip} 校验。其余芯片仅「非空且非法」的 IP 跳过，
     * 避免把 {@code 1}/{@code 67} 这类脏值当地址入库。
     */
    static boolean isSlotSyncSkipped(ArmChipEnum chip, String deviceIp) {
        if (chip == ArmChipEnum.REAL_MOBILE || chip == ArmChipEnum.AIBOX_L02) {
            return false;
        }
        return StrUtil.isNotBlank(deviceIp) && !isDeviceIpAddress(deviceIp);
    }

    /**
     * 用盒子快照里的地址覆盖实体的 {@code deviceIp}，仅接受合法 IPv4/IPv6。
     * <p>
     * 空值与 {@code 1}/{@code 67} 这类脏值一律忽略：新建槽位保持 {@code null}，
     * 已有槽位保留库里原来的有效地址，不会被快照清空。
     */
    static void applySnapshotDeviceIp(MobileDevice entity, String snapshotIp) {
        if (isDeviceIpAddress(snapshotIp)) {
            entity.setDeviceIp(snapshotIp);
        }
    }

    /**
     * 把准备阶段异常包装成给前端的失败原因文案。
     * <p>
     * 优先用 i18n key {@code error.device.operation.prepare.failed} 解析（命中 bundle 即得到本地化文案）；
     * 若 key 解析抛 {@link NoSuchMessageException}（mobile/admin bundle 未同步、缓存陈旧、locale 不匹配 等），
     * 回退到 {@code 异常类名 + ": " + 异常消息}，
     * 避免让 raw {@code "No message found under code '...' for locale '...'"} 通过 Feign 直接吐给前端。
     *
     * @param prepareOrSubmit 准备阶段异常
     * @return 给前端的失败原因文案（i18n key 或 fallback 文本）
     */
    private static String safePrepareFailedMessage(Throwable prepareOrSubmit) {
        String raw = prepareOrSubmit == null ? null : prepareOrSubmit.getMessage();
        try {
            return I18nUtils.getMessage("error.device.operation.prepare.failed", raw);
        } catch (Exception i18nEx) {
            log.warn("i18n key 'error.device.operation.prepare.failed' 解析失败, 回退到原始异常信息: {}",
                    i18nEx.getMessage());
            if (prepareOrSubmit == null) {
                return "UnknownError";
            }
            String name = prepareOrSubmit.getClass().getSimpleName();
            return raw == null || raw.isBlank() ? name : name + ": " + raw;
        }
    }

    /**
     * 判定设备是否空闲（既无 task 也无 boxPending）。
     * <p>
     * Redis 不可用时按"不空闲"处理：宁可让用户排队，也不能因为查不到任务状态
     * 就把一台正在跑任务的设备关掉。
     */
    private boolean isIdleDevice(String deviceIp) {
        if (StrUtil.isBlank(deviceIp)) {
            return false;
        }
        try {
            boolean hasTask = Boolean.TRUE.equals(redisTemplate.hasKey(TASK_EXECUTING_KEY + deviceIp));
            boolean hasBoxPending = Boolean.TRUE.equals(redisTemplate.hasKey(BOX_PENDING_KEY + deviceIp));
            return !hasTask && !hasBoxPending;
        } catch (Exception e) {
            log.warn("查询设备忙闲状态失败, 按忙碌处理, deviceIp={}", deviceIp, e);
            return false;
        }
    }

    /**
     * 清理 boxPending 单 key 与 Set 元素
     */
    private void clearBoxPending(String deviceIp, String nodeIp) {
        if (StrUtil.isNotBlank(deviceIp)) {
            redisTemplate.delete(BOX_PENDING_KEY + deviceIp);
        }
        if (StrUtil.isNotBlank(nodeIp) && StrUtil.isNotBlank(deviceIp)) {
            redisTemplate.opsForSet().remove(BOX_PENDING_SET_KEY + nodeIp, deviceIp);
        }
    }

    /**
     * 清理 boxPending（不抛异常）。
     * <p>
     * 清理失败不能把已经开成功的设备判成失败 —— Redis 抖动不应影响开机结果。
     */
    private void clearBoxPendingQuietly(String deviceId, String deviceIp, String nodeIp) {
        try {
            clearBoxPending(deviceIp, nodeIp);
        } catch (Exception e) {
            log.warn("清理 boxPending 失败(不影响开机结果), deviceId={}, deviceIp={}", deviceId, deviceIp, e);
        }
    }

    /**
     * 记录最近一次槽位抢占失败的原因（Redis，供排队提示与排障）。
     * <p>只是展示用途：任何异常都不能影响调度主流程，因此整体兜住。</p>
     *
     * @param device    设备
     * @param reason    失败环节（如 noFreeVmSN / startRetriesExhausted / boxTaskBlocking）
     * @param boxMessage 盒子返回的原始报文（可能为空）
     */
    private void recordSlotErrorQuietly(MobileDevice device, String reason, String boxMessage) {
        if (device == null || device.getId() == null) {
            return;
        }
        try {
            String text = "time=" + System.currentTimeMillis()
                    + " | reason=" + StrUtil.nullToEmpty(reason)
                    + " | boxMsg=" + StrUtil.nullToEmpty(boxMessage);
            redisTemplate.opsForValue().set(SLOT_ERROR_KEY_PREFIX + device.getId(),
                    StrUtil.maxLength(text, 1000), SLOT_ERROR_TTL_SECONDS, TimeUnit.SECONDS);
        } catch (Exception e) {
            log.warn("记录槽位抢占失败原因失败(不影响主流程), deviceId={}", device.getId(), e);
        }
    }

    /**
     * 开机成功后清理槽位抢占失败原因，避免排队页面继续展示过期报错。
     */
    private void clearSlotErrorQuietly(MobileDevice device) {
        if (device == null || device.getId() == null) {
            return;
        }
        try {
            redisTemplate.delete(SLOT_ERROR_KEY_PREFIX + device.getId());
        } catch (Exception e) {
            log.warn("清理槽位抢占失败原因失败(不影响主流程), deviceId={}", device.getId(), e);
        }
    }

    private void powerOnDevice(MobileDevice device, String slotVmSN) {
        doPowerOn(device, slotVmSN, true);
    }

    /**
     * 批量开机用：start 成功也**不写 ONLINE**（盒子的 ip 要几分钟才回填，
     * 期间写 ONLINE 会让任务连到空/旧 IP），由批次进度承接 started/waitingIp/online。
     */
    private void powerOnDeviceDeferredOnline(MobileDevice device, String slotVmSN) {
        doPowerOn(device, slotVmSN, false);
    }

    /**
     * 执行开机操作并同步等待响应：
     * <ol>
     *     <li>调用盒子 start 接口，拿到 {@link AIBoxResp}</li>
     *     <li>若 {@link AIBoxResp#isSuccess()} 为 true，更新设备状态为 ONLINE</li>
     *     <li>若返回失败，先回查盒子实况：本 phone 已经在某个 vmSN 上运行 →
     *         按幂等成功处理（落库 ONLINE + 实际槽位），不抛异常</li>
     *     <li>确实未运行且响应失败 / 网络异常，抛 {@link BoxCommandException}，
     *         由调用方（如 {@link #acquireDeviceSlot(String)}）走 NEED_QUEUE 路径</li>
     * </ol>
     */
    /** 兼容既有单台路径与单测（反射按二参签名调用）：默认 start 成功后落 ONLINE。 */
    private void doPowerOn(MobileDevice device, String slotVmSN) {
        doPowerOn(device, slotVmSN, true);
    }

    private void doPowerOn(MobileDevice device, String slotVmSN, boolean markOnline) {
        // 中间态：容器冷启动可能阻塞数十秒，期间 DB 仍是 OFFLINE。
        // 登记 STARTING 让前端显示"开机中 Ns"而不是无限加载；无论成功失败都在 finally 清除。
        powerStateTracker.markStarting(device.getId());
        try {
            doPowerOnInternal(device, slotVmSN, markOnline);
        } finally {
            powerStateTracker.clear(device.getId());
        }
    }

    private void doPowerOnInternal(MobileDevice device, String slotVmSN, boolean markOnline) {
        AIBOXOperation op = AIBOXOperation.builder()
                .opType(AIBoxOpType.START)
                .phoneSN(device.getConIdx() != null ? device.getConIdx().toString() : null)
                .vmSN(slotVmSN)
                .build();
        long blockingDeadline = 0L;
        aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_POWER_ON_REQ, AiboxTraceRecorder.RESULT_INFO,
                "phoneSN=" + device.getConIdx() + ", vmSN=" + slotVmSN + ", nodeIp=" + device.getNodeIp());
        while (true) {
            AIBoxResp resp;
            try {
                // opType=AIBoxOpType.START，optAI_BOXDevice 必定返回 AIBoxResp（见 AiBoxL02Client 注释）。
                resp = (AIBoxResp) aiBoxL02Client.optAI_BOXDevice(op, device.getNodeIp());
            } catch (Exception e) {
                if (isTimeoutException(e)) {
                    // 超时 ≠ 失败：盒子按 phoneSN 管容器生命周期，此时 start 大概率仍在执行
                    // （冷启动超过 readTimeout 时必然出现），绝不能换槽重发（会撞 already running）
                    // ——轮询 info 等本机 RUNNING 后按盒子实况认领实际槽位。
                    log.warn("设备开机 RPC 超时, 转轮询认领, deviceId={}, phoneSN={}, slotVmSN={}",
                            device.getId(), device.getConIdx(), slotVmSN);
                    aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_POWER_ON_TIMEOUT, AiboxTraceRecorder.RESULT_INFO,
                            "action=pollAdopt, vmSN=" + slotVmSN);
                    DeviceVo adopted = awaitPhoneRunning(device);
                    if (adopted != null) {
                        if (markOnline) {
                            markDeviceOnline(device, adopted.getContainerId(), adopted);
                        }
                        aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_START_ADOPTED, AiboxTraceRecorder.RESULT_OK,
                                "after=rpcTimeout, vmSN=" + adopted.getContainerId());
                        return;
                    }
                    aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_POWER_ON_FAIL, AiboxTraceRecorder.RESULT_FAIL,
                            "reason=rpcTimeoutAndNeverRunning, vmSN=" + slotVmSN);
                } else {
                    aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_POWER_ON_FAIL, AiboxTraceRecorder.RESULT_FAIL,
                            "reason=rpcError, vmSN=" + slotVmSN + ", msg=" + e.getMessage());
                }
                log.error("设备开机 RPC 异常, deviceId={}, phoneSN={}, slotVmSN={}",
                        device.getId(), device.getConIdx(), slotVmSN, e);
                throw new BoxCommandException("powerOn RPC failed: deviceId=" + device.getId()
                        + ", phoneSN=" + device.getConIdx() + ", slotVmSN=" + slotVmSN, e);
            }
            if (resp != null && resp.isSuccess()) {
                aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_POWER_ON_OK, AiboxTraceRecorder.RESULT_OK,
                        "vmSN=" + slotVmSN);
                if (markOnline) {
                    markDeviceOnline(device, slotVmSN);
                    // 开机成功后必须按 phoneSN 校准一次 deviceIp/wsPort：
                    // 容器重启后 IP 可能变化（新录入设备首次开机更是从空变成实际 IP），
                    // 而任务执行（phones_run）用的是库里的 deviceIp —— 只在"缺 IP 或端口"时回查，
                    // 会让漂移后的旧 IP 一直被沿用，任务连到一台不存在/已换主的设备上。
                    calibrateEndpointAfterPowerOn(device);
                }
                // 盒子容器已变化，丢弃写前快照，后续投屏/对账读取拿到的是启动后的实况。
                boxSnapshotProvider.invalidate(device.getNodeIp());
                log.info("设备已开机, deviceId={}, phoneSN={}, slotVmSN={}",
                        device.getId(), device.getConIdx(), slotVmSN);
                return;
            }
            String boxMsg = resp == null ? null : resp.getInfo();
            // 盒子对"该 phone 的配置已绑在正在运行的 vmSN 上"的 start 请求会直接拒绝，
            // 回包形如 code=-1 / "phone sn:58, config is used with running vm sn:2" ——
            // 此时设备其实已经在那个 vmSN 上跑着（刷新盒子列表可见）。
            // 因此这里先回查盒子实况：本 phone 已在运行 → 按幂等成功落库，不抛异常。
            DeviceVo runningDevice = findRunningDeviceOfPhone(device);
            if (runningDevice != null) {
                log.warn("开机被盒子拒绝但回查显示设备已在运行, 按幂等成功处理, deviceId={}, phoneSN={}, 请求槽位={}, 实际运行槽位={}",
                        device.getId(), device.getConIdx(), slotVmSN, runningDevice.getContainerId());
                if (markOnline) {
                    markDeviceOnline(device, runningDevice.getContainerId(), runningDevice);
                }
                aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_POWER_ON_OK, AiboxTraceRecorder.RESULT_OK,
                        "idempotent, requestedVmSN=" + slotVmSN
                                + ", actualVmSN=" + runningDevice.getContainerId() + ", boxMsg=" + boxMsg);
                return;
            }
            if (boxMsg != null && boxMsg.contains("already running")) {
                // 盒子明确说"容器还在跑，必须先 stop"：这是残留容器（僵尸），
                // 轮询 info 永远不会变成 RUNNING，只会白等 90 秒并占着盒子锁。
                // 直接抛出标记异常，由槽位抢占层 stop 后重用该槽位（广州现场 vmSN=1/3）。
                String lowerBoxMsg = boxMsg.toLowerCase();
                if (lowerBoxMsg.contains("need stop vm frist") || lowerBoxMsg.contains("need stop vm first")) {
                    log.warn("设备开机遇到残留容器(需先 stop), 转槽位清理, deviceId={}, phoneSN={}, slotVmSN={}, boxMsg={}",
                            device.getId(), device.getConIdx(), slotVmSN, boxMsg);
                    aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_POWER_ON_FAIL, AiboxTraceRecorder.RESULT_FAIL,
                            "reason=zombieContainer, vmSN=" + slotVmSN + ", boxMsg=" + boxMsg);
                    throw new BoxZombieContainerException("powerOn zombie container: deviceId="
                            + device.getId() + ", phoneSN=" + device.getConIdx()
                            + ", slotVmSN=" + slotVmSN + ", boxMsg=" + boxMsg);
                }
                // 同 phoneSN 的启动已在进行（前次超时/并发遗留）：info 有滞后窗口，
                // 单次回查看不到 RUNNING 不代表失败——轮询等待认领实际槽位。
                log.info("设备开机已在进行(already running), 转轮询认领, deviceId={}, phoneSN={}",
                        device.getId(), device.getConIdx());
                aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_POWER_ON_TIMEOUT, AiboxTraceRecorder.RESULT_INFO,
                        "action=pollAdopt, reason=alreadyRunning, vmSN=" + slotVmSN);
                DeviceVo adopted = awaitPhoneRunning(device);
                if (adopted != null) {
                    if (markOnline) {
                        markDeviceOnline(device, adopted.getContainerId(), adopted);
                    }
                    aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_START_ADOPTED, AiboxTraceRecorder.RESULT_OK,
                            "after=alreadyRunning, vmSN=" + adopted.getContainerId());
                    return;
                }
                aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_POWER_ON_FAIL, AiboxTraceRecorder.RESULT_FAIL,
                        "reason=alreadyRunningButNeverRunning, vmSN=" + slotVmSN);
                throw new BoxCommandException("powerOn already-running but never RUNNING: deviceId="
                        + device.getId() + ", phoneSN=" + device.getConIdx()
                        + ", slotVmSN=" + slotVmSN + ", boxMsg=" + boxMsg, null);
            }
            if (boxMsg != null && boxMsg.contains("config not find phoneSN")) {
                // 盒子配置里没有这个 phone（设备档案 conIdx 与盒子实际配置不一致：换盒/重装/配置丢失）。
                // 与槽位无关，重试/换槽/换机都会同样被拒，标记为不可重试的硬失败。
                aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_POWER_ON_FAIL, AiboxTraceRecorder.RESULT_FAIL,
                        "reason=phoneConfigMissing, phoneSN=" + device.getConIdx() + ", boxMsg=" + boxMsg);
                throw new BoxPhoneConfigMissingException("powerOn phone config missing: deviceId="
                        + device.getId() + ", phoneSN=" + device.getConIdx()
                        + ", slotVmSN=" + slotVmSN + ", boxMsg=" + boxMsg);
            }
            if (boxMsg != null && boxMsg.contains("task is blocking")) {
                // 批量异步路径（markOnline=false）：不在这里阻塞 60s 重试。
                // 盒子忙代表本次 start 未执行，直接抛 BoxBusyException 让上层记 queued 并立即释放租约，
                // 由前端进度看到"盒子正在执行其他任务"后重新排队。
                if (!markOnline) {
                    throw new BoxBusyException("powerOn box busy: deviceId=" + device.getId()
                            + ", phoneSN=" + device.getConIdx() + ", slotVmSN=" + slotVmSN
                            + ", boxMsg=" + boxMsg);
                }
                // 盒子单线程忙碌：本次 start 被直接拒绝（并没有执行），同 (phoneSN, vmSN) 参数退避重试，
                // 绝不换槽——换了只会再被拒，且在"无空闲容器"路径上还会白白换掉别人正在跑的设备。
                long now = System.currentTimeMillis();
                if (blockingDeadline == 0L) {
                    blockingDeadline = now + BOX_BLOCKING_WAIT_TIMEOUT_MILLIS;
                    aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_POWER_ON_BOX_BUSY, AiboxTraceRecorder.RESULT_INFO,
                            "action=waitRetry, waitMs=" + BOX_BLOCKING_WAIT_TIMEOUT_MILLIS + ", vmSN=" + slotVmSN);
                }
                if (now < blockingDeadline) {
                    log.info("盒子任务阻塞(单线程忙), 等待后同参数重试, deviceId={}, phoneSN={}, slotVmSN={}, 剩余等待={}ms",
                            device.getId(), device.getConIdx(), slotVmSN, blockingDeadline - now);
                    sleepQuietly(BOX_BOOT_POLL_INTERVAL_MILLIS);
                    continue;
                }
                // 等到上限仍忙：这不是"开机失败"（盒子从未执行 start），交给上层按排队处理，
                // 避免把它当失败后去换机/换容器，把关机的代价转嫁给同盒子其它正常在线的设备。
                log.warn("盒子任务阻塞等待超时({}ms), 转排队, deviceId={}, phoneSN={}, slotVmSN={}",
                        BOX_BLOCKING_WAIT_TIMEOUT_MILLIS, device.getId(), device.getConIdx(), slotVmSN);
                aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_POWER_ON_BOX_BUSY, AiboxTraceRecorder.RESULT_QUEUE,
                        "reason=blockingWaitTimeout, waitMs=" + BOX_BLOCKING_WAIT_TIMEOUT_MILLIS + ", vmSN=" + slotVmSN);
                throw new BoxBusyException("powerOn box busy: deviceId=" + device.getId()
                        + ", phoneSN=" + device.getConIdx() + ", slotVmSN=" + slotVmSN
                        + ", boxMsg=" + boxMsg);
            }
            aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_POWER_ON_FAIL, AiboxTraceRecorder.RESULT_FAIL,
                    "reason=boxRejected, vmSN=" + slotVmSN + ", code=" + (resp == null ? "null" : resp.getCode())
                            + ", boxMsg=" + boxMsg);
            log.error("设备开机失败(响应非成功), deviceId={}, phoneSN={}, slotVmSN={}, code={}, boxMsg={}",
                    device.getId(), device.getConIdx(), slotVmSN,
                    resp == null ? "null" : resp.getCode(), boxMsg);
            throw new BoxCommandException("powerOn failed: deviceId=" + device.getId()
                    + ", phoneSN=" + device.getConIdx() + ", slotVmSN=" + slotVmSN
                    + ", code=" + (resp == null ? "null" : resp.getCode())
                    + ", boxMsg=" + boxMsg, null);
        }
    }

    /**
     * 开机成功后按 phoneSN 回读盒子实况，把本次实际使用的 deviceIp / wsPort / 容器号落库。
     * <p>
     * 只认 {@code isUpOrRunning} 的条目：start 刚返回时 info 列表可能还没反映新容器，
     * 拿停机条目上的旧 IP 去"校正"反而是错的。因此允许短暂重试，仍拿不到就保留旧值并告警，
     * 绝不因为校准失败影响开机结果（下一次抢占 / 刷新还会再校正）。
     */
    private void calibrateEndpointAfterPowerOn(MobileDevice device) {
        for (int attempt = 1; attempt <= BOX_ENDPOINT_SYNC_MAX_ATTEMPTS; attempt++) {
            DeviceVo self = findRunningDeviceOfPhone(device);
            if (self != null && StrUtil.isNotBlank(self.getDeviceIp())) {
                // knownSelf 非空时 markDeviceOnline 会同步 deviceIp/wsPort，
                // 并以实况 containerId 作为 deviceCode（本次 slotVmSN 未必等于实况槽位）。
                markDeviceOnline(device, self.getContainerId(), self);
                log.info("开机后已校准设备接入信息, deviceId={}, phoneSN={}, deviceIp={}, wsPort={}, 实际槽位={}",
                        device.getId(), device.getConIdx(), device.getDeviceIp(), device.getWsPort(),
                        self.getContainerId());
                return;
            }
            if (attempt < BOX_ENDPOINT_SYNC_MAX_ATTEMPTS) {
                sleepQuietly(BOX_ENDPOINT_SYNC_RETRY_INTERVAL_MILLIS);
            }
        }
        log.warn("开机后未能从盒子回读到有效 deviceIp, 保留库中原值, deviceId={}, phoneSN={}, deviceIp={}",
                device.getId(), device.getConIdx(), device.getDeviceIp());
    }

    /**
     * 轮询盒子实况，等待本机（按 phoneSN/conIdx 定位）进入 RUNNING，
     * 命中则以盒子实况的 containerId 为权威槽位（可能与请求的 slotVmSN 不同，以实况为准）。
     *
     * @return 本机在盒子实况中的条目；轮询超时仍未 RUNNING 返回 null
     */
    private DeviceVo awaitPhoneRunning(MobileDevice device) {
        long deadline = System.currentTimeMillis() + BOX_BOOT_POLL_TIMEOUT_MILLIS;
        while (System.currentTimeMillis() < deadline) {
            sleepQuietly(BOX_BOOT_POLL_INTERVAL_MILLIS);
            List<DeviceVo> boxDevices;
            try {
                boxDevices = aiBoxL02Client.devices_AiBox(device.getNodeIp(),
                        AIBOXOperation.builder().opType(AIBoxOpType.INFO).status("all").build());
            } catch (Exception e) {
                log.warn("开机认领轮询 info 失败, deviceId={}, 继续等待", device.getId(), e);
                continue;
            }
            if (CollUtil.isEmpty(boxDevices)) {
                continue;
            }
            DeviceVo self = boxDevices.stream()
                    .filter(d -> Objects.equals(d.getConIdx(), device.getConIdx()))
                    .findFirst().orElse(null);
            if (self != null && isUpOrRunning(self) && StrUtil.isNotBlank(self.getContainerId())) {
                log.info("开机认领成功, deviceId={}, phoneSN={}, 实际 vmSN={}",
                        device.getId(), device.getConIdx(), self.getContainerId());
                return self;
            }
        }
        log.warn("开机认领轮询超时({}ms), 本机仍未 RUNNING, deviceId={}, phoneSN={}",
                BOX_BOOT_POLL_TIMEOUT_MILLIS, device.getId(), device.getConIdx());
        return null;
    }

    /** 判断异常链中是否包含网络超时（超时 ≠ 盒子执行失败）。 */
    private static boolean isTimeoutException(Throwable e) {
        while (e != null) {
            if (e instanceof java.net.SocketTimeoutException) {
                return true;
            }
            e = e.getCause();
        }
        return false;
    }

    /**
     * 回查盒子实况：查本 phone（conIdx）当前是否已经在某个 vmSN 上运行。
     * <p>用于开机被盒子拒绝时的兜底判定：盒子拒绝的原因若是"配置已绑在正在运行的 vmSN 上"，
     * 设备其实是开着的（刷新盒子列表可见），此时应按幂等成功处理，而不是抛失败。
     * <p>按 conIdx（phoneSN）定位而不是 deviceIp：容器每次重启盒子都会换 IP，
     * deviceIp 只是快照，用它匹配会漏判。
     *
     * @param device 设备
     * @return 本 phone 正在运行的实况条目；未运行 / 查询失败 / 参数缺失时返回 null
     */
    private DeviceVo findRunningDeviceOfPhone(MobileDevice device) {
        if (device == null || StrUtil.isBlank(device.getNodeIp()) || device.getConIdx() == null) {
            return null;
        }
        try {
            List<DeviceVo> boxDevices = aiBoxL02Client.devices_AiBox(device.getNodeIp(), AIBOXOperation.builder()
                    .opType(AIBoxOpType.INFO).status("all").build());
            if (CollUtil.isEmpty(boxDevices)) {
                return null;
            }
            return boxDevices.stream()
                    .filter(d -> Objects.equals(d.getConIdx(), device.getConIdx()))
                    .filter(MobileDeviceServiceImpl::isUpOrRunning)
                    .filter(d -> StrUtil.isNotBlank(d.getContainerId()))
                    .findFirst()
                    .orElse(null);
        } catch (Exception e) {
            log.warn("回查盒子实况失败, deviceId={}, phoneSN={}", device.getId(), device.getConIdx(), e);
            return null;
        }
    }

    /**
     * 把设备落盘为"已开机"，并以 actualVmSN 作为本次实际占用槽位的权威值。
     *
     * @param device     设备
     * @param actualVmSN 实际占用槽位；为空时只更新状态，不动 deviceCode
     */
    private void markDeviceOnline(MobileDevice device, String actualVmSN) {
        markDeviceOnline(device, actualVmSN, null);
    }

    /**
     * 把设备落盘为"已开机"，并以 actualVmSN 作为本次实际占用槽位的权威值。
     * <p>
     * 不再额外发起 info 请求回填 wsPort/deviceIp：
     * <ul>
     *     <li>刚发完 start 时盒子列表尚未反映新容器，读回的条目也没有有效 wsPort/deviceIp，
     *         这一次调用纯属浪费（盒子资源有限）</li>
     *     <li>需要校正时由调用方传入已拿到的实况条目 {@code knownSelf}，零额外调用</li>
     * </ul>
     *
     * @param device     设备
     * @param actualVmSN 实际占用槽位；为空时只更新状态，不动 deviceCode
     * @param knownSelf  调用方已从盒子实况拿到的本机条目；非空时用它同步 wsPort/deviceIp
     */
    private void markDeviceOnline(MobileDevice device, String actualVmSN, DeviceVo knownSelf) {
        device.setDeviceStatus(DeviceStateEnum.ONLINE.name());
        // 开机成功即把"本次实际使用的槽位"落盘 —— 这是唯一可靠的权威值：
        // start 响应成功 ≠ 盒子 info 列表已反映新容器（containerId 可能仍为空或滞后），
        // 只依赖 syncDeviceFromBox 读回的话，读不到就永远停在上一时代的旧槽位。
        if (StrUtil.isNotBlank(actualVmSN)) {
            device.setDeviceCode(actualVmSN);
        }
        Integer knownWsPort = null;
        String knownDeviceIp = null;
        if (knownSelf != null) {
            if (knownSelf.getWsPort() != null && knownSelf.getWsPort() > 0
                    && !String.valueOf(knownSelf.getWsPort()).equals(device.getWsPort())) {
                knownWsPort = knownSelf.getWsPort();
                device.setWsPort(String.valueOf(knownWsPort));
            }
            if (isDeviceIpAddress(knownSelf.getDeviceIp())
                    && !knownSelf.getDeviceIp().equals(device.getDeviceIp())) {
                knownDeviceIp = knownSelf.getDeviceIp();
                device.setDeviceIp(knownDeviceIp);
            }
        }
        // 只写 deviceCode/deviceStatus 两个字段：整实体 updateById 会把并发期间其他路径
        // 已修正的 wsPort/deviceIp 等用旧快照覆盖（lost update）。
        this.update(Wrappers.lambdaUpdate(MobileDevice.class)
                .set(StrUtil.isNotBlank(actualVmSN), MobileDevice::getDeviceCode, actualVmSN)
                .set(knownWsPort != null, MobileDevice::getWsPort, knownWsPort == null ? null : String.valueOf(knownWsPort))
                .set(knownDeviceIp != null, MobileDevice::getDeviceIp, knownDeviceIp)
                .set(MobileDevice::getDeviceStatus, DeviceStateEnum.ONLINE.name())
                .eq(MobileDevice::getId, device.getId()));

        // 已按盒子实况校准 deviceIp / 槽位 → 板卡注册内容可能变化，按快照 diff 推一次。
        // 未变化（IP 与上次注册一致）时只读一次 Redis 快照，不产生 RPA 请求。
        if (knownSelf != null) {
            syncBoardRegistrationAfterBoot(device);
        }
    }

    /**
     * 开机（或换容器）校准完成后同步板卡注册。
     * <p>
     * 注册是整板覆盖，失败不影响开机结果：任务下发前还有「400 未绑定板卡」兜底补注册。
     */
    private void syncBoardRegistrationAfterBoot(MobileDevice device) {
        if (device == null || device.getNodeId() == null || rpaBoardRegistrationService == null) {
            return;
        }
        try {
            rpaBoardRegistrationService.syncNodeIfChanged(device.getNodeId());
        } catch (Exception e) {
            log.warn("开机后同步板卡注册失败, deviceId={}, nodeId={}", device.getId(), device.getNodeId(), e);
        }
    }

    @Override
    public void powerOffDevice(String deviceId) {
        MobileDevice device = this.getById(deviceId);
        if (device == null) {
            log.warn("设备不存在, powerOffDevice deviceId={}", deviceId);
            return;
        }
        powerOffDevice(device);
    }

    /**
     * 读盒子实况里处于 RUNNING/Up 状态的设备 IP 集合，供准入侧复核"占槽记录是否虚占"。
     * <p>只发一次 INFO 请求、不做重试：准入是快速路径，盒子抖动时返回 null 让调用方保守排队，
     * 由下一轮扫描或槽位释放事件再试。
     *
     * @return 运行中设备 IP 集合；盒子不可达/回包异常时返回 null
     */
    @Override
    public Set<String> listRunningDeviceIpsOnBox(String nodeIp) {
        if (StrUtil.isBlank(nodeIp)) {
            return Collections.emptySet();
        }
        try {
            List<DeviceVo> list = aiBoxL02Client.devices_AiBox(nodeIp, AIBOXOperation.builder()
                    .opType(AIBoxOpType.INFO).status("all").build());
            if (CollUtil.isEmpty(list)) {
                return Collections.emptySet();
            }
            return list.stream()
                    .filter(MobileDeviceServiceImpl::isUpOrRunning)
                    .map(DeviceVo::getDeviceIp)
                    .filter(StrUtil::isNotBlank)
                    .collect(Collectors.toCollection(LinkedHashSet::new));
        } catch (Exception e) {
            log.warn("读取盒子运行中设备失败, 准入侧保守排队, nodeIp={}", nodeIp, e);
            return null;
        }
    }

    private void powerOffDevice(MobileDevice device) {
        doPowerOff(device, device.getDeviceCode());
    }

    private void powerOffDevice(MobileDevice device, String slotVmSN) {
        doPowerOff(device, slotVmSN);
    }

    /**
     * 执行关机操作并同步等待响应（同 {@link #doPowerOn} 的检查语义）：
     * <ol>
     *     <li>调用盒子 stop 接口，拿到 {@link AIBoxResp}</li>
     *     <li>若 {@link AIBoxResp#isSuccess()} 为 true，更新设备状态为 OFFLINE</li>
     *     <li>否则抛 {@link BoxCommandException}</li>
     * </ol>
     */
    private void doPowerOff(MobileDevice device, String slotVmSN) {
        // 中间态：stop 同样可能阻塞（盒子单任务模型），期间 DB 仍是 ONLINE。
        // 登记 STOPPING 让前端显示"关机中 Ns"；无论成功失败都在 finally 清除。
        powerStateTracker.markStopping(device.getId());
        try {
            doPowerOffInternal(device, slotVmSN);
        } finally {
            powerStateTracker.clear(device.getId());
        }
    }

    private void doPowerOffInternal(MobileDevice device, String slotVmSN) {
        // 盒子 stop 接口只认 vmSN（容器号）：IaaS 层开放接口里 SHUTDOWN/RESTART 均按 vmSN 操作、
        // phoneSN 留空。这里保持一致，只带 vmSN —— 带一个可能已经过期的 phoneSN 反而可能被盒子判不匹配。
        AIBOXOperation op = AIBOXOperation.builder()
                .opType(AIBoxOpType.STOP)
                .vmSN(slotVmSN)
                .build();
        AIBoxResp resp;
        aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_POWER_OFF_REQ, AiboxTraceRecorder.RESULT_INFO,
                "phoneSN=" + device.getConIdx() + ", vmSN=" + slotVmSN + ", nodeIp=" + device.getNodeIp());
        try {
            // opType=AIBoxOpType.STOP，optAI_BOXDevice 必定返回 AIBoxResp（见 AiBoxL02Client 注释）。
            resp = (AIBoxResp) aiBoxL02Client.optAI_BOXDevice(op, device.getNodeIp());
        } catch (Exception e) {
            aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_POWER_OFF_FAIL, AiboxTraceRecorder.RESULT_FAIL,
                    "reason=rpcError, vmSN=" + slotVmSN + ", msg=" + e.getMessage());
            log.error("设备关机 RPC 异常, deviceId={}, phoneSN={}, slotVmSN={}",
                    device.getId(), device.getConIdx(), slotVmSN, e);
            throw new BoxCommandException("powerOff RPC failed: deviceId=" + device.getId()
                    + ", phoneSN=" + device.getConIdx() + ", slotVmSN=" + slotVmSN, e);
        }
        if (resp == null || !resp.isSuccess()) {
            aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_POWER_OFF_FAIL, AiboxTraceRecorder.RESULT_FAIL,
                    "reason=boxRejected, vmSN=" + slotVmSN
                            + ", code=" + (resp == null ? "null" : resp.getCode())
                            + ", boxMsg=" + (resp == null ? null : resp.getInfo()));
            log.error("设备关机失败(响应非成功), deviceId={}, phoneSN={}, slotVmSN={}, code={}",
                    device.getId(), device.getConIdx(), slotVmSN,
                    resp == null ? "null" : resp.getCode());
            throw new BoxCommandException("powerOff failed: deviceId=" + device.getId()
                    + ", phoneSN=" + device.getConIdx() + ", slotVmSN=" + slotVmSN
                    + ", code=" + (resp == null ? "null" : resp.getCode()));
        }
        aiboxTraceRecorder.record(AiboxTraceRecorder.STAGE_POWER_OFF_OK, AiboxTraceRecorder.RESULT_OK,
                "vmSN=" + slotVmSN);
        device.setDeviceStatus(DeviceStateEnum.OFFLINE.name());
        // 关机只落状态：deviceCode 保留"最后已知槽位"（停机后盒子 containerId 通常为空、
        // 无从校正），下次开机由 resolveAiboxOperation / doPowerOn 重新解析并落盘新槽位。
        // 同样只用条件 set，避免整实体 updateById 的 lost update。
        this.update(Wrappers.lambdaUpdate(MobileDevice.class)
                .set(MobileDevice::getDeviceStatus, DeviceStateEnum.OFFLINE.name())
                .eq(MobileDevice::getId, device.getId()));
        // 关机后不再回查盒子实况（盒子资源有限，批量关机时每台省一次全量列表查询）：
        // 停机条目非 RUNNING，containerId 可能为空或残留旧值，wsPort/deviceIp 也不会给出
        // 有效新值，这次回查基本是空转；下次开机由 resolveAiboxOperation/doPowerOn 重新解析并落盘。
        // 但必须失效快照：容器已停，不能让 2s 内的投屏同步读到停止前的 RUNNING 快照。
        boxSnapshotProvider.invalidate(device.getNodeIp());
        log.info("设备已关机, deviceId={}, phoneSN={}, slotVmSN={}", device.getId(), device.getConIdx(), slotVmSN);
    }

    /**
     * 百度盒子开关机/换机指令的失败标记。
     * 用于 {@link #acquireDeviceSlot(String)} 这类调度决策方能区分"盒子调用未成功"
     * 与"其他业务异常"，从而正确返回 {@link DeviceSlotAcquireResultEnum#NEED_QUEUE}。
     */
    private static class BoxCommandException extends RuntimeException {
        BoxCommandException(String message) {
            super(message);
        }

        BoxCommandException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /**
     * 盒子单线程忙碌（{@code task is blocking}）等待超时的标记。
     * <p>
     * 语义是"这次开机排队了"，不是"开机失败"：start 从未被执行，所以既不该换槽重试
     * （换槽只会再被拒），也不该换机/换容器（那要关掉同盒子正常在线的设备）。
     */
    private static class BoxBusyException extends BoxCommandException {
        BoxBusyException(String message) {
            super(message);
        }
    }

    /**
     * 盒子侧没有该 phone 的配置（回包 {@code config not find phoneSN}）。
     * <p>
     * 这是设备档案与盒子配置不一致（换盒 / 重装 / 盒子配置丢失 / 手工改过 conIdx），不是槽位竞争：
     * 换槽位、换机、容器切换都必然同样被拒，只会白白关掉同盒子上正常在线的设备。
     * 因此作为"硬失败"直接上报，调度侧据此尽快把任务置 FAIL，而不是无限排队重试。
     */
    private static class BoxPhoneConfigMissingException extends BoxCommandException {
        BoxPhoneConfigMissingException(String message) {
            super(message);
        }
    }

    /**
     * 盒子回 {@code container is already running, need stop vm frist}：槽位上有残留容器，
     * 必须先 stop 才能复用。
     * <p>
     * 与"start 已在进行（info 滞后）"不同，这种情况轮询 info 永远不会变成 RUNNING，
     * 只会白等 90 秒并占着盒子锁，因此单独标记，由槽位抢占层 stop 后重用该槽位。
     */
    private static class BoxZombieContainerException extends BoxCommandException {
        BoxZombieContainerException(String message) {
            super(message);
        }
    }


    @Override
    public Page<DeviceCategorySummaryDTO> selectDeviceCategoryPage(Page<DeviceCategorySummaryDTO> page, SelectDeviceCategoryPageParam param) {
        // 查询所有符合条件的设备
        LambdaQueryWrapper<MobileDevice> wrapper = new LambdaQueryWrapper<>();

        if (CollUtil.isNotEmpty(param.getDeviceCategories())) {
            wrapper.in(MobileDevice::getDeviceCategory, param.getDeviceCategories());
        }
        if (CollUtil.isNotEmpty(param.getDeviceStates())) {
            wrapper.in(MobileDevice::getDeviceStatus, param.getDeviceStates());
        }
        if (StrUtil.isNotBlank(param.getArmId())) {
            wrapper.eq(MobileDevice::getArmId, param.getArmId());
        }
        if (StrUtil.isNotBlank(param.getChip())) {
            wrapper.apply("arm_id IN (SELECT id FROM arm_server WHERE chip_code = {0})", param.getChip());
        }
        if (StrUtil.isNotBlank(param.getSearch())) {
            wrapper.and(w -> w.like(MobileDevice::getDeviceCode, param.getSearch())
                    .or().like(MobileDevice::getDeviceIp, param.getSearch())
                    .or().like(MobileDevice::getBrand, param.getSearch()));
        }
        wrapper.isNotNull(MobileDevice::getBrand);
        List<MobileDevice> allDevices = this.list(wrapper);

        // 按类别分组统计
        Map<String, List<MobileDevice>> categoryGroups = allDevices.stream()
                .collect(Collectors.groupingBy(d -> StrUtil.isNotBlank(d.getBrand()) ? d.getBrand().toLowerCase() : ""));

        // 构建汇总列表
        List<DeviceCategorySummaryDTO> summaryList = categoryGroups.entrySet().stream()
                .map(entry -> {
                    String category = entry.getKey();
                    List<MobileDevice> devices = entry.getValue();

                    long totalCount = devices.size();
                    long onlineCount = devices.stream()
                            .filter(d -> DeviceStateEnum.ONLINE.name().equals(d.getDeviceStatus()))
                            .count();
                    long offlineCount = devices.stream()
                            .filter(d -> DeviceStateEnum.OFFLINE.name().equals(d.getDeviceStatus()))
                            .count();

                    // 查询绑定状态
                    List<Long> deviceIds = devices.stream()
                            .map(MobileDevice::getId)
                            .collect(Collectors.toList());

                    long boundCount = 0;
                    long unboundCount = 0;
                    if (CollUtil.isNotEmpty(deviceIds)) {
                        List<DeviceOrg> bindings = deviceOrgMapper.selectList(
                                new LambdaQueryWrapper<DeviceOrg>()
                                        .in(DeviceOrg::getDeviceId, deviceIds));
                        Set<Long> boundDeviceIds = bindings.stream()
                                .map(DeviceOrg::getDeviceId)
                                .collect(Collectors.toSet());
                        boundCount = boundDeviceIds.size();
                        unboundCount = totalCount - boundCount;
                    }

                    return DeviceCategorySummaryDTO.builder()
                            .deviceCategory(category)
                            .totalCount(totalCount)
                            .onlineCount(onlineCount)
                            .offlineCount(offlineCount)
                            .boundCount(boundCount)
                            .unboundCount(unboundCount)
                            .build();
                })
                .sorted(Comparator.comparing(DeviceCategorySummaryDTO::getTotalCount).reversed())
                .collect(Collectors.toList());

        // 手动分页
        long current = page.getCurrent();
        long size = page.getSize();
        long total = summaryList.size();

        int start = (int) ((current - 1) * size);
        int end = (int) Math.min(start + size, total);

        List<DeviceCategorySummaryDTO> pageRecords = start >= total
                ? new ArrayList<>()
                : summaryList.subList(start, end);

        page.setRecords(pageRecords);
        page.setTotal(total);

        return page;
    }
}

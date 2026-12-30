package cn.callfans.admin.social.controller.device;

import cn.callfans.admin.mobile.controller.app.req.UploadAppReq;
import cn.callfans.admin.social.controller.device.req.*;
import cn.callfans.commons.constants.MobilePantJobResult;
import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.commons.core.domain.entity.SysUser;
import cn.callfans.commons.core.domain.entity.SysUsers;
import cn.callfans.commons.core.domain.model.LoginUser;
import cn.callfans.commons.enums.ArmChipEnum;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.commons.utils.DeviceMessageUtils;
import cn.callfans.commons.utils.ImageDataUriUtils;
import cn.callfans.commons.utils.SecurityUtils;
import cn.callfans.commons.utils.XapkParserUtils;
import cn.callfans.commons.utils.bean.PropertyUtils;
import cn.callfans.framework.file.FileDownloadService;
import cn.callfans.mobile.api.entities.ApkUploadRecord;
import cn.callfans.mobile.api.entities.ArmServer;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.enums.UploadStatusEnum;
import cn.callfans.mobile.api.service.app.IApkUploadRecordService;
import cn.callfans.mobile.api.service.app.dto.SelectAPKDTO;
import cn.callfans.mobile.api.service.app.util.ApkObjectNameUtil;
import cn.callfans.mobile.api.service.arm.IArmServerService;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.mobile.api.service.device.dto.AiboxAdbdRestartResultVO;
import cn.callfans.mobile.api.service.device.dto.AiboxBatchView;
import cn.callfans.mobile.api.service.device.dto.DevicePowerStatusVO;
import cn.callfans.mobile.api.service.device.dto.PageMobileDeviceDTO;
import cn.callfans.mobile.api.service.device.dto.PageUnusedDeviceDTO;
import cn.callfans.mobile.api.service.device.enums.MobileFunctionEnum;
import cn.callfans.mobile.api.service.device.param.FunctionMobileParam;
import cn.callfans.mobile.api.service.device.param.SelectMobileListPageParam;
import cn.callfans.mobile.api.service.device.param.SelectUnusedDeviceParam;
import cn.callfans.mobile.api.service.device.param.UpdateMobileDeviceParam;
import cn.callfans.mobile.server.impl.device.PowerStateTracker;
import cn.callfans.mobile.server.impl.device.cloud.*;
import cn.callfans.mobile.server.impl.device.cloud.vo.*;
import cn.callfans.mobile.server.impl.forest.BoxSnapshotProvider;
import cn.callfans.mobile.server.impl.forest.client.AiBoxL02Client;
import cn.callfans.mobile.server.impl.forest.client.vo.DeviceVo;
import cn.callfans.social.api.config.api.comfyui.device.AppInfo;
import cn.callfans.social.api.config.api.dto.device.GetUnusedMobileDTO;
import cn.callfans.social.api.config.api.dto.device.MobilePageDTO;
import cn.callfans.social.api.config.api.dto.device.MobileUpdDTO;
import cn.callfans.social.api.config.api.entities.*;
import cn.callfans.social.api.config.api.enums.*;
import cn.callfans.social.api.config.api.repository.AccountRepository;
import cn.callfans.social.api.config.api.repository.MobileNetworkAssRepository;
import cn.callfans.social.api.config.api.repository.MobileNetworkRepository;
import cn.callfans.social.api.config.api.repository.SystemTaskLogRepository;
import cn.callfans.social.api.config.api.service.IApplicationManagementService;
import cn.callfans.social.api.config.api.service.IMobileSuiteOrgService;
import cn.callfans.social.api.config.api.service.IMobileSuiteService;
import cn.callfans.social.api.config.api.service.ISystemTaskService;
import cn.callfans.social.api.config.api.vo.app.ApplicationManagementVO;
import cn.callfans.social.api.config.api.vo.device.ApkInfoResp;
import cn.callfans.social.api.config.api.vo.device.GetUnusedMobileResp;
import cn.callfans.social.api.config.api.vo.device.UploadAppResp;
import cn.callfans.social.api.config.api.vo.suite.DeviceSuiteVo;
import cn.callfans.social.api.config.api.vo.suite.SuiteDetailVo;
import cn.callfans.social.api.config.server.comfyui.client.DeviceAppClient;
import cn.callfans.social.api.config.server.event.DeviceOnlineEvent;
import cn.callfans.social.api.config.server.event.task.LoopTaskStatusEvent;
import cn.callfans.social.api.config.server.event.task.TaskStatusEventSource;
import cn.callfans.social.api.config.server.impl.task.TaskTimeoutGuardService;
import cn.callfans.commons.local.ISysUserService;
import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.net.NetUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import com.alibaba.fastjson.JSON;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.gy.android.cmd.*;
import com.gy.android.cmdexec.ExecResult;
import com.gy.android.cmdexec.local.ExecLocal;
import com.gy.event.ApplicationDelayEventPublisher;
import com.gy.oss.OssUtil;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.MessageSource;
import org.springframework.context.NoSuchMessageException;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.Collectors;


/**
 * 云手机相关 前端控制器
 *
 * @創建人： Harman/Kardon
 * @創建時間：2024年07月18日 16:56
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@RestController
@RequestMapping("/social/device")
public class MobileController {

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private cn.callfans.admin.lite.cluster.LiteClusterDeviceService liteClusterDevices;

    private String rejectSharedDeviceIds(java.util.Collection<?> ids) {
        if (liteClusterDevices == null || ids == null || ids.isEmpty()) return null;
        java.util.List<String> shared = liteClusterDevices.sharedIdsAmong(ids);
        return shared.isEmpty() ? null : "共享设备不支持该操作：" + String.join(",", shared);
    }

    private static final Logger logger = LoggerFactory.getLogger(MobileController.class);

    @Value("${callfans.mobile.direct-app}")
    private String apk_repo_path;

    /**
     * 安装包存放的桶，与 MCC 上传、云机安装、删除三处同源。
     * <p>
     * 桶名要符合 S3 规范（小写字母、数字、{@code .}、{@code -}），不能带斜杠；
     * 老的 {@code mobile.app.direct-file-path} 配的是路径（形如 {@code /direct-app/}），
     * 当桶名用会被 MinIO 客户端拒掉，这里保留兜底但默认取合法的桶名。
     */
    @Value("${mobile.app.apk-bucket:${mobile.app.direct-file-path:apk-bucket}}")
    private String apkBucket;

    /**
     * 安装包在桶内的对象前缀，可为空
     */
    @Value("${mobile.app.apk-object-prefix:}")
    private String apkObjectPrefix;

    private static final String CACHE_PREFIX = "apk_info:";

    @Value("${mobile.screen-cup-out-path:/home/swift/screen-cup}")
    private String screenCupOutPath;

    @Resource
    private RedisTemplate<String, ApkInfoResp> redisTemplate;

    @Resource
    private IMobileDeviceService mobileDeviceService;
    @Resource
    private IApkUploadRecordService apkUploadRecordService;
    @Resource
    private IMobileSuiteService mobileSuiteService;
    @Resource
    private IMobileSuiteOrgService orgService;
    @Resource
    private FileDownloadService fileDownloadService;
    @Resource
    private IApplicationManagementService appService;
    @Resource
    private AccountRepository accountRepository;
    @Resource
    private OssUtil minioClient;
    @Resource
    private ISysUserService ssoClient;

    @Resource
    private SystemTaskLogRepository systemTaskLogRepository;

    @Resource
    private ISystemTaskService systemTaskService;

    @Resource
    private ApplicationDelayEventPublisher applicationDelayEventPublisher;

    /**
     * 任务超时兜底服务（方案 D）：RPA 回调到达时取消超时兜底，避免重复处理。
     */
    @Resource
    private TaskTimeoutGuardService taskTimeoutGuardService;

    /**
     * 设备人工调度禁用缓存服务：/device/page 携带 projectId 时批量回填 manuallyDisabled 标识。
     */
    @Resource
    private cn.callfans.social.api.config.server.impl.dispatch.DeviceDisableCacheService deviceDisableCacheService;

    @Resource
    private ApplicationEventPublisher applicationEventPublisher;

    @Resource
    private CloudPhoneScreenService cloudPhoneScreenService;

    @Resource
    private CloudPhoneAlbumScreenshotService cloudPhoneAlbumScreenshotService;

    @Resource
    private CloudPhoneCatalogService cloudPhoneCatalogService;

    @Resource
    private CloudPhoneQueryService cloudPhoneQueryService;

    @Resource
    private CloudAdbSessionViewService cloudAdbSessionViewService;

    @Resource
    private CloudPhoneScriptService cloudPhoneScriptService;

    @Resource
    private CloudFilePushService cloudFilePushService;

    @Resource
    private MobileNetworkAssRepository mobileNetworkAssRepository;

    @Resource
    private MobileNetworkRepository mobileNetworkRepository;

    @Resource
    private MessageSource messageSource;

    @Resource
    private DeviceAppClient deviceAppClient;
    @Resource
    private ISysUserService userService;

    /**
     * 通用调度线程池（来自 framework/ThreadPoolConfig#scheduledExecutorService）。
     * 用于"开关机失败时的 org 状态延迟对账"，与业务接口响应解耦。
     */
    @Resource(name = "scheduledExecutorService")
    private ScheduledExecutorService scheduledExecutorService;

    /**
     * 盒子实况快照入口：失败对账会按设备逐台回查，同一盒子 2s 内复用一次 info，
     * 避免一次批量失败对账打 N 次整机列表查询（盒子资源有限）。
     */
    @Resource
    private BoxSnapshotProvider boxSnapshotProvider;

    /**
     * 开关机进行中状态（Redis 中间态）：/power-status 读取它与 DB 状态合并后返回。
     */
    @Resource
    private PowerStateTracker powerStateTracker;

    /**
     * 用于在失败对账时按 {@code MobileDevice.armId} 查出所属 ARM 板卡的 {@code chipCode}，
     * 以判定该设备是否属于 AIBOX_L02。{@link MobileDevice} 自身不带 chip 字段，必须经
     * {@link cn.callfans.mobile.api.entities.ArmServer} 间接获取。
     */
    @Resource
    private IArmServerService armServerService;

    @Value("${callfans.package.claw:callfans}")
    private String callfansPackageName;
    @Value("${callfans.package.claw.path:/opt/apk/callclaw.apk}")
    private String callfansApkPath;

    /**
     * 开关机失败路径是否启动 org 状态延迟对账（覆盖 controller 的乐观写入错状态）。
     * 默认开启；可临时关闭以排查或回退。
     */
    @Value("${callfans.aibox.org-reconcile-on-fail:true}")
    private Boolean aiboxOrgReconcileOnFail;

    /**
     * 对账任务延迟毫秒数；默认 2000ms。
     * 留出盒子的"重启/开机"产生真实状态变更的窗口，避免读到陈旧快照。
     */
    @Value("${callfans.aibox.org-reconcile-delay-ms:2000}")
    private Long aiboxOrgReconcileDelayMs;

    private String getMessage(String key) {
        Locale locale = LocaleContextHolder.getLocale();
        try {
            return messageSource.getMessage(key, null, key, locale);
        } catch (NoSuchMessageException e) {
            logger.warn("Message key '{}' not found for locale '{}'", key, locale);
            return key; // 返回key作为默认值
        }
    }

    /**
     * RPA任务上传任务关联图片（base64 方式，已废弃，请使用 {@link #deviceTaskUploadPicByFile}）
     *
     * @param picReq 任务截图上传请求参数
     * @param rpaTaskId RPA任务ID
     * @return 更新结果
     * @deprecated 改用文件流接口 {@code POST /social/device/task/upload/file/{rpaTaskId}}
     */
//    @Deprecated
//    @PostMapping("/task/upload/{rpaTaskId}")
//    public AjaxResult<String> deviceTaskUploadPic(@RequestBody UploadTaskPicReq picReq, @PathVariable String rpaTaskId) {
//        return AjaxResult.success(systemTaskLogRepository.updateTaskScreenshotPics(UploadDevicePicBO.builder().files(picReq.getFiles()).rpaJobId(rpaTaskId).build()));
//    }

    /**
     * RPA任务上传任务截图（文件流方式）
     *
     * @param files     截图文件列表
     * @param rpaTaskId RPA任务ID
     * @return 本次上传的截图列表：file 资源地址、fileName 原始文件名、fileOriginalName OSS 对象名
     */
    @PostMapping("/task/upload/{rpaTaskId}")
    public AjaxResult<List<UploadDevicePicBO.UploadTaskPic>> deviceTaskUploadPicByFile(@RequestParam("files") List<MultipartFile> files,
                                                                                       @PathVariable String rpaTaskId) {
        return AjaxResult.success(systemTaskLogRepository.uploadTaskPicsByFile(files, rpaTaskId));
    }

    /**
     * RPA任务上传任务关联文档
     *
     * @param documents 任务文档列表
     * @param rpaTaskId RPA任务ID
     * @return 上传后的文档列表：file 资源地址、fileName 文档原名、fileOriginalName OSS 对象名
     */
    @PostMapping("/task/doc/upload/{rpaTaskId}")
    public AjaxResult<List<UploadDevicePicBO.UploadTaskDocument>> deviceTaskUploadDoc(@RequestParam("documents") List<MultipartFile> documents, @PathVariable String rpaTaskId) {
        return AjaxResult.success(systemTaskLogRepository.updateTaskScreenshotDocs(documents, rpaTaskId));
    }

    /**
     * RPA任务上传任务相关JSON内容
     * <p>请求体为原始 JSON 字符串，重复上送覆盖为最新内容。</p>
     *
     * @param jsonContent JSON 字符串内容
     * @param rpaTaskId   RPA任务ID
     * @return 本次上传的 JSON 字符串
     */
    @PostMapping("/task/json/upload/{rpaTaskId}")
    public AjaxResult<String> deviceTaskUploadJson(@RequestBody String jsonContent, @PathVariable String rpaTaskId) {
        return AjaxResult.success(systemTaskLogRepository.uploadTaskJsonContent(jsonContent, rpaTaskId));
    }

    /**
     * RPA任务上传AI任务关联图片
     *
     * @param pushReq AI任务日志推送请求参数
     * @return 上传结果
     */
    @PostMapping("/task/ai_log/push")
    public AjaxResult<String> deviceTaskUploadAiLog(@ModelAttribute TaskAIInfoPushReq pushReq) {
        systemTaskLogRepository.uploadAiInfoByRpaTaskId(PropertyUtils.toBean(pushReq, TaskAIInfoPushBO.class));
        return AjaxResult.success();
    }

    /**
     * RPA 任务状态/结果回调（RPA 平台无 token，匿名访问，SecurityConfig + JwtFilter 双放行）。
     * <p>
     * RPA 任务执行完成后回调本接口，社媒侧按 rpaJobId 查出仍处于中间态的任务日志，
     * 发布 {@link LoopTaskStatusEvent} 复用 SyncTaskStatusListen 完整终态链路
     * （轮询确认终态 → SystemTaskLog/SystemTask/DispatchJobTask 三表状态联动 →
     * 设备池释放/风控熔断/事件收敛等副作用）。
     * <p>
     * 幂等：已处于终态（SUCCESS/FAIL/CANCEL/TIMEOUT）的任务日志直接跳过，
     * 避免与正在轮询的监听线程重复处理（重复回调/回调与轮询并发均安全）。
     *
     * @param req 回调请求（rpaJobId 必填，state 可选；不传 state 时由监听链路轮询 RPA 确认）
     */
    @PostMapping("/task/callback")
    public AjaxResult<?> rpaTaskCallback(@RequestBody RpaTaskCallbackReq req) {
        String rpaJobId = req.getRpaJobId();
        if (StrUtil.isBlank(rpaJobId)) {
            return AjaxResult.error("rpaJobId 不能为空");
        }
        logger.info("收到 RPA 任务回调, rpaJobId={}, state={}, endTime={}", rpaJobId, req.getState(), req.getEndTime());
        // 结束时间归一化为秒级时间戳（兼容毫秒入参）
        Long endTime = req.getEndTime() == null ? null
                : (req.getEndTime() > 9999999999L ? req.getEndTime() / 1000 : req.getEndTime());
        // 查该作业下仍处于中间态的任务日志（终态的已处理完，幂等跳过）
        List<SystemTaskLog> activeLogs = systemTaskLogRepository.getService().list(
                new LambdaQueryWrapper<SystemTaskLog>()
                        .eq(SystemTaskLog::getRpaJobId, rpaJobId)
                        .in(SystemTaskLog::getTaskStatus,
                                TaskStatusEnum.BE_EXECUTED,
                                TaskStatusEnum.IN_EXECUTION,
                                TaskStatusEnum.IN_QUEUE));
        if (CollUtil.isEmpty(activeLogs)) {
            logger.info("RPA 回调: 无中间态任务需要处理, rpaJobId={}", rpaJobId);
            return AjaxResult.success();
        }
        int published = 0;
        for (SystemTaskLog taskLog : activeLogs) {
            SystemTask systemTask = systemTaskService.getById(taskLog.getSystemTaskId());
            if (systemTask == null) {
                logger.warn("RPA 回调: 关联 SystemTask 不存在, systemTaskId={}, rpaJobId={}",
                        taskLog.getSystemTaskId(), rpaJobId);
                continue;
            }
            // ★ 方案 D：取消超时兜底（回调已到达，不再需要兜底）
            taskTimeoutGuardService.cancel(taskLog.getId());
            // 发布任务状态同步事件，复用 SyncTaskStatusListen 终态处理链路
            // ★ 方案 D：透传 req.getState()，让监听方跳过 while+sleep 轮询直接处理
            // ★ 通知 userId 取 taskLog.creatorId（任务创建人），否则终态通知因 userId=null 被跳过
            applicationDelayEventPublisher.publishEvent(
                    new LoopTaskStatusEvent(new TaskStatusEventSource(systemTask, taskLog,
                            parseCreatorId(taskLog.getCreatorId()), endTime, req.getState())));
            published++;
        }
        logger.info("RPA 回调处理完成, rpaJobId={}, 中间态任务数={}, 已发布同步事件数={}, callbackState={}",
                rpaJobId, activeLogs.size(), published, req.getState());
        return AjaxResult.success();
    }

    /**
     * 更新设备信息
     *
     * @param mobileInfoReq 设备信息修改请求参数
     * @return 设备ID
     */
    @PutMapping("/modify")
    public AjaxResult modifyDeviceInfo(@Valid @RequestBody ModifyMobileInfoReq mobileInfoReq) {
        logger.info("开始更新设备信息, req:{}", JSON.toJSONString(mobileInfoReq));
        String reject = rejectSharedDeviceIds(java.util.List.of(mobileInfoReq.getDeviceId()));
        if (reject != null) return AjaxResult.error(reject);
        mobileDeviceService.modifyDeviceInfo(MobileDevice.builder().id(Long.valueOf(mobileInfoReq.getDeviceId()))
                .deviceAliases(mobileInfoReq.getDeviceAliases()).build());
        accountRepository.getService().update(Wrappers.lambdaUpdate(Account.class)
                .set(Account::getDeviceAliases, mobileInfoReq.getDeviceAliases())
                .eq(Account::getDeviceId, mobileInfoReq.getDeviceId()));
        orgService.update(Wrappers.lambdaUpdate(MobileSuiteOrg.class)
                .set(MobileSuiteOrg::getDeviceAliases, mobileInfoReq.getDeviceAliases())
                .eq(MobileSuiteOrg::getDeviceId, mobileInfoReq.getDeviceId()));
        logger.info("更新设备信息结束：deviceId: {}", mobileInfoReq.getDeviceId());
        return AjaxResult.success(mobileInfoReq.getDeviceId());
    }

    /**
     * 社交媒体设备分页信息查询
     *
     * @param dto 设备分页查询请求参数
     * @return 设备分页结果
     */
//    @DataScope
    @GetMapping("/page")
    public AjaxResult page(MobilePageDTO dto) {
        logger.info("开始查询设备分组信息，参数：{}", JSON.toJSONString(dto));
        IPage<DeviceSuiteVo> deviceSuiteVoIPage = new Page<>();
        SelectMobileListPageParam pageParam = PropertyUtils.copy(dto, SelectMobileListPageParam.class);
        Map<Long, Integer> deviceSortOrderMap;

        // 前端直接传了设备 id 集合时，优先使用，绕过 suiteId/suiteName 解析路径，避免被覆盖
        boolean deviceIdsSpecified = dto.getDeviceIds() != null && !dto.getDeviceIds().isEmpty();
        if (deviceIdsSpecified) {
            pageParam.setDeviceIds(dto.getDeviceIds());
        }
        // 集群共享设备来源节点筛选：先解析出来源节点对应的共享设备 id，再走 deviceIds 白名单
        if (liteClusterDevices != null && StrUtil.isNotBlank(dto.getSharedSourceNode())) {
            List<String> sharedIds = liteClusterDevices.sharedDeviceIdsBySource(dto.getSharedSourceNode());
            if (sharedIds.isEmpty()) return AjaxResult.success(deviceSuiteVoIPage);
            if (deviceIdsSpecified) {
                List<String> keep = dto.getDeviceIds().stream().filter(sharedIds::contains).toList();
                if (keep.isEmpty()) return AjaxResult.success(deviceSuiteVoIPage);
                pageParam.setDeviceIds(keep);
            } else {
                pageParam.setDeviceIds(sharedIds);
            }
            // 共享来源筛选已写入 deviceIds 白名单，后续 suiteIds/suiteName 分支不得再覆盖
            deviceIdsSpecified = true;
        }

        if (Objects.isNull(dto.getSuiteIds()) && StrUtil.isNotBlank(dto.getSuiteId())) {
            dto.setSuiteIds(List.of(dto.getSuiteId()));
        }

        if (StrUtil.isNotBlank(dto.getPhoneUser())) {
            SysUsers sysUsers = new SysUsers();
            sysUsers.setKeyword(dto.getPhoneUser());
            List<SysUser> sysUserList = userService.selectUser(sysUsers);
            if (ObjectUtil.isNotEmpty(sysUserList)) {
                List<String> userIds = sysUserList.stream().map(SysUser::getUserId).map(String::valueOf).toList();
                if (CollUtil.isEmpty(userIds)) {
                    logger.info("未找到匹配的用户，返回空结果");
                    return AjaxResult.success(deviceSuiteVoIPage);
                }
                pageParam.setOrgUserIds(userIds);
            } else {
                logger.warn("获取用户信息失败，返回空结果");
                return AjaxResult.success(deviceSuiteVoIPage);
            }
        }

        pageParam.setDeviceStates(dto.getDeviceStatuses());

        // 显式兜底 copy:server 是 List<String>,BeanUtil.toBean 在某些 Hutool 版本下
        // 对 List 字段可能漏拷,显式 setServer 防御。XML 通过 foreach 真多查询 OR。
        pageParam.setServer(dto.getServer());

        if (CollUtil.isNotEmpty(dto.getSuiteIds()) && !deviceIdsSpecified) {
            List<Long> allDeviceIds = new ArrayList<>();
            deviceSortOrderMap = new HashMap<>();
            for (String suiteId : dto.getSuiteIds()) {
                SuiteDetailVo byId = mobileSuiteService.getSuiteDetail(suiteId, dto.getDeviceStatuses());
                if (Objects.nonNull(byId) && CollUtil.isNotEmpty(byId.getSuiteOrgs())) {
                    for (SuiteDetailVo.SuiteOrg org : byId.getSuiteOrgs()) {
                        Long deviceId = Long.parseLong(org.getDeviceId());
                        allDeviceIds.add(deviceId);
                        deviceSortOrderMap.putIfAbsent(deviceId, org.getSortOrder() != null ? org.getSortOrder() : 0);
                    }
                }
            }
            allDeviceIds = allDeviceIds.stream().distinct().toList();
            if (CollUtil.isEmpty(allDeviceIds)) {
                logger.info("未找到匹配的套件 ID 组，返回空结果");
                return AjaxResult.success(deviceSuiteVoIPage);
            }
            pageParam.setDeviceIds(allDeviceIds.stream().map(String::valueOf).toList());
        } else {
            deviceSortOrderMap = null;
            if (!deviceIdsSpecified && StrUtil.isNotBlank(dto.getSuiteName())) {
                List<MobileSuiteOrg> suites = mobileSuiteService.list(dto.getSuiteName(), dto.getDeviceStatuses());
                if (ObjectUtil.isEmpty(suites)) {
                    logger.info("未找到匹配的套件，返回空结果");
                    return AjaxResult.success(deviceSuiteVoIPage);
                }
                pageParam.setDeviceIds(suites.stream().map(MobileSuiteOrg::getDeviceId).map(String::valueOf).toList());
            }
        }

        if (StrUtil.isNotBlank(dto.getDeviceIdx())) {
            pageParam.setDeviceIdx(dto.getDeviceIdx());
        }

        // 确保排序字段被正确传递
        if (StrUtil.isNotBlank(dto.getSortType())) {
            pageParam.setSortType(dto.getSortType());
        }

        // 确保设备锁ID集合被正确传递
        if (CollUtil.isNotEmpty(dto.getLockIds())) {
            pageParam.setLockIds(dto.getLockIds());
        }

        Page<PageMobileDeviceDTO> page = new Page<>(dto.getCurrent(), dto.getSize());
        IPage<PageMobileDeviceDTO> pageMobileDeviceDTOPage = mobileDeviceService.selectMobilePage(page, pageParam);

        if (pageMobileDeviceDTOPage.getSize() == 0) {
            logger.info("查询结果为空，返回空结果");
            return AjaxResult.success(deviceSuiteVoIPage);
        }

        // ===== 批量预加载所有关联数据，消除 N+1 查询（并行加载） =====
        List<PageMobileDeviceDTO> records = pageMobileDeviceDTOPage.getRecords();
        List<String> deviceIdStrs = records.stream().map(d -> String.valueOf(d.getId())).toList();
        List<String> deviceIps = records.stream().map(PageMobileDeviceDTO::getDeviceIp)
                .filter(Objects::nonNull).distinct().toList();

        // 并行加载三个独立数据源
        CompletableFuture<Map<String, MobileDevice>> devFuture = CompletableFuture.supplyAsync(() -> {
            try {
                List<MobileDevice> list = mobileDeviceService.listByIds(deviceIdStrs);
                return list.stream().filter(d -> d.getId() != null)
                        .collect(Collectors.toMap(d -> String.valueOf(d.getId()), d -> d, (a, b) -> a));
            } catch (Exception e) {
                logger.warn("批量查询设备信息失败", e);
                return Collections.emptyMap();
            }
        });

        CompletableFuture<Map<String, List<Account>>> accFuture = CompletableFuture.supplyAsync(() -> {
            if (CollUtil.isEmpty(deviceIdStrs)) return Collections.emptyMap();
            try {
                List<Account> allAccounts = accountRepository.getService().list(
                        new LambdaQueryWrapper<Account>().in(Account::getDeviceId, deviceIdStrs));
                return allAccounts.stream().filter(a -> a.getDeviceId() != null)
                        .collect(Collectors.groupingBy(Account::getDeviceId));
            } catch (Exception e) {
                logger.warn("批量查询账号信息失败", e);
                return Collections.emptyMap();
            }
        });

        CompletableFuture<NetworkPreloadData> netFuture = CompletableFuture.supplyAsync(() -> {
            NetworkPreloadData data = new NetworkPreloadData();

            // networkAss by phoneIp
            if (CollUtil.isNotEmpty(deviceIps)) {
                List<MobileNetworkAssociation> assList = mobileNetworkAssRepository.getService().list(
                        new LambdaQueryWrapper<MobileNetworkAssociation>().in(MobileNetworkAssociation::getPhoneIp, deviceIps));
                data.networkAssByIpMap = assList.stream()
                        .filter(a -> a.getPhoneIp() != null)
                        .collect(Collectors.toMap(MobileNetworkAssociation::getPhoneIp, d -> d, (a, b) -> a));
            }

            // network by networkId
            Set<Long> nids = data.networkAssByIpMap.values().stream()
                    .map(MobileNetworkAssociation::getNetworkId).filter(Objects::nonNull).collect(Collectors.toSet());
            if (CollUtil.isNotEmpty(nids)) {
                List<MobileNetwork> list = mobileNetworkRepository.getService().list(
                        new LambdaQueryWrapper<MobileNetwork>().in(MobileNetwork::getId, nids));
                data.networkMap = list.stream()
                        .collect(Collectors.toMap(MobileNetwork::getId, d -> d, (a, b) -> a));
            }

            // networkAss by phoneId
            if (CollUtil.isNotEmpty(deviceIdStrs)) {
                List<MobileNetworkAssociation> allAss = mobileNetworkAssRepository.getService().list(
                        new LambdaQueryWrapper<MobileNetworkAssociation>().in(MobileNetworkAssociation::getPhoneId, deviceIdStrs));
                data.networkAssByPhoneId = allAss.stream().filter(a -> a.getPhoneId() != null)
                        .collect(Collectors.groupingBy(MobileNetworkAssociation::getPhoneId));
            }

            // active networks & bind counts
            Set<Long> allNids = data.networkAssByPhoneId.values().stream()
                    .flatMap(Collection::stream).map(MobileNetworkAssociation::getNetworkId)
                    .filter(Objects::nonNull).collect(Collectors.toSet());
            if (CollUtil.isNotEmpty(allNids)) {
                List<MobileNetwork> activeNets = mobileNetworkRepository.getService().list(
                        new LambdaQueryWrapper<MobileNetwork>().in(MobileNetwork::getId, allNids)
                                .eq(MobileNetwork::getOperationStatus, Boolean.TRUE.toString()));
                data.activeNetworkIdSet = activeNets.stream().map(MobileNetwork::getId).collect(Collectors.toSet());

                if (!data.activeNetworkIdSet.isEmpty()) {
                    List<MobileNetworkAssociation> assForActive = mobileNetworkAssRepository.getService().list(
                            new LambdaQueryWrapper<MobileNetworkAssociation>()
                                    .in(MobileNetworkAssociation::getNetworkId, data.activeNetworkIdSet));
                    data.activeNetworkBindCount = assForActive.stream().filter(a -> a.getNetworkId() != null)
                            .collect(Collectors.groupingBy(MobileNetworkAssociation::getNetworkId, Collectors.counting()));
                }
            }

            // networkAss grouped by networkId
            data.networkAssByNetworkId = data.networkAssByPhoneId.values().stream()
                    .flatMap(Collection::stream).filter(a -> a.getNetworkId() != null)
                    .collect(Collectors.groupingBy(MobileNetworkAssociation::getNetworkId));

            return data;
        });

        CompletableFuture.allOf(devFuture, accFuture, netFuture).join();
        Map<String, MobileDevice> mobileDeviceMap = devFuture.getNow(Collections.emptyMap());
        Map<String, List<Account>> accountsByDeviceId = accFuture.getNow(Collections.emptyMap());
        NetworkPreloadData netData = netFuture.getNow(new NetworkPreloadData());

        // ===== 遍历处理（纯内存计算，无 IO） =====
        List<MobileDevice> devicesToUpdate = new ArrayList<>();

        for (PageMobileDeviceDTO device : records) {
            String did = String.valueOf(device.getId());

            MobileNetworkAssociation networkAssByIp = netData.networkAssByIpMap.get(device.getDeviceIp());
            MobileNetwork mobileNetwork = null;
            if (networkAssByIp != null && networkAssByIp.getNetworkId() != null) {
                mobileNetwork = netData.networkMap.get(networkAssByIp.getNetworkId());
            }

            // 计算 networkBindCount
            long networkBindCount = netData.networkAssByPhoneId.getOrDefault(did, List.of()).stream()
                    .map(MobileNetworkAssociation::getNetworkId).filter(Objects::nonNull)
                    .filter(netData.activeNetworkIdSet::contains).distinct()
                    .mapToLong(nid -> netData.activeNetworkBindCount.getOrDefault(nid, 0L)).sum();

            // 关联状态
            MobileDevice existingDevice = mobileDeviceMap.get(did);
            String bind = existingDevice != null ? existingDevice.getIsBindAccount() : "UNUSED";

            MobileDevice mobileDevice = new MobileDevice();
            BeanUtil.copyProperties(device, mobileDevice);

            if ("UNUSED".equals(bind) && networkBindCount == 0) {
                mobileDevice.setRelationStatus(NewDeviceStatus.UNUSED.toString());
            }

            long deleteNetworkCount = mobileNetworkAssRepository.countDeletedByPhoneId(did);
            if (deleteNetworkCount != 0 || "UNBINDING".equals(bind)) {
                mobileDevice.setRelationStatus(NewDeviceStatus.TOBEREFESHED.toString());
            }

            if (Boolean.TRUE.equals(device.getDeployed()) && "BINDING".equals(bind) && networkBindCount != 0) {
                mobileDevice.setRelationStatus(NewDeviceStatus.INUSE.toString());
            } else if ("BINDING".equals(bind) && deleteNetworkCount == 0) {
                mobileDevice.setRelationStatus(NewDeviceStatus.UNUSED.toString());
            } else if ("UNUSED".equals(bind) && deleteNetworkCount != 0) {
                mobileDevice.setRelationStatus(NewDeviceStatus.UNUSED.toString());
            }

            // 查找同网络的 peer 关联
            String proxyRiskColor = null;
            String proxyRiskStatus = null;
            String proxyRiskTip = null;

            if (mobileNetwork != null && mobileNetwork.getId() != null
                    && netData.activeNetworkIdSet.contains(mobileNetwork.getId())) {
                List<MobileNetworkAssociation> peers = netData.networkAssByNetworkId.get(mobileNetwork.getId());
                MobileNetworkAssociation peer = CollUtil.isNotEmpty(peers) ? peers.get(0) : null;

                if (peer != null && peer.getPhoneId() != null) {
                    List<Account> peerAccounts = accountsByDeviceId.getOrDefault(peer.getPhoneId(), List.of())
                            .stream().filter(a -> !"-".equals(a.getDeviceId())).toList();
                    boolean hasDisabled = ObjectUtil.isNotEmpty(peerAccounts) &&
                            peerAccounts.stream().anyMatch(a -> RiskLevel.DISABLE.toString().equals(a.getRiskLevel()));

                    String proxyIp = mobileNetwork.getIp();
                    if (hasDisabled) {
                        proxyRiskColor = "black";
                        proxyRiskTip = messageSource.getMessage("device.risk.proxy.banned",
                                new Object[]{proxyIp}, LocaleContextHolder.getLocale());
                        proxyRiskStatus = RiskLevel.DISABLE.toString();
                        device.setRiskTip(proxyRiskTip);
                    } else if (networkBindCount == 0) {
                        proxyRiskColor = "gray";
                        proxyRiskTip = messageSource.getMessage("device.risk.proxy.unused",
                                null, LocaleContextHolder.getLocale());
                        proxyRiskStatus = RiskLevel.UNUSED.toString();
                        device.setRiskTip(proxyRiskTip);
                    } else if (networkBindCount == 1) {
                        proxyRiskColor = "green";
                        proxyRiskTip = messageSource.getMessage("device.risk.proxy.safe",
                                new Object[]{proxyIp}, LocaleContextHolder.getLocale());
                        proxyRiskStatus = RiskLevel.NONE.toString();
                        device.setRiskTip(proxyRiskTip);
                    } else if (networkBindCount <= 3) {
                        proxyRiskColor = "yellow";
                        proxyRiskTip = messageSource.getMessage("device.risk.proxy.yellow",
                                new Object[]{proxyIp}, LocaleContextHolder.getLocale());
                        proxyRiskStatus = RiskLevel.LOW.toString();
                        device.setRiskTip(proxyRiskTip);
                    } else {
                        proxyRiskColor = "red";
                        proxyRiskTip = messageSource.getMessage("device.risk.proxy.red",
                                new Object[]{proxyIp}, LocaleContextHolder.getLocale());
                        proxyRiskStatus = RiskLevel.HIGH.toString();
                        device.setRiskTip(proxyRiskTip);
                    }
                }
            }

            // 账号风险
            List<Account> deviceAccounts = accountsByDeviceId.getOrDefault(did, List.of());
            String accountRiskColor = null;
            String accountRiskStatus = null;
            String currentRiskTip = device.getRiskTip();

            if (CollUtil.isNotEmpty(deviceAccounts)) {
                boolean hasBlack = false, hasRed = false, hasYellow = false, hasGreen = false, hasGray = false;
                List<String> blackApps = new ArrayList<>(), redApps = new ArrayList<>(), yellowApps = new ArrayList<>(),
                        greenApps = new ArrayList<>(), grayApps = new ArrayList<>();

                for (Account a : deviceAccounts) {
                    String rl = a.getRiskLevel(), nn = a.getAppName();
                    if (RiskLevel.DISABLE.name().equals(rl)) {
                        hasBlack = true; if (nn != null && !nn.isEmpty()) blackApps.add(nn);
                    } else if (RiskLevel.HIGH.name().equals(rl)) {
                        hasRed = true; if (nn != null && !nn.isEmpty()) redApps.add(nn);
                    } else if (RiskLevel.LOW.name().equals(rl)) {
                        hasYellow = true; if (nn != null && !nn.isEmpty()) yellowApps.add(nn);
                    } else if (RiskLevel.NONE.name().equals(rl)) {
                        hasGreen = true; if (nn != null && !nn.isEmpty()) greenApps.add(nn);
                    } else if (RiskLevel.UNUSED.name().equals(rl)) {
                        hasGray = true; if (nn != null && !nn.isEmpty()) grayApps.add(nn);
                    }
                }

                if (hasBlack) {
                    accountRiskColor = "black";
                    accountRiskStatus = RiskLevel.DISABLE.toString();
                    currentRiskTip = messageSource.getMessage("device.risk.account.banned",
                            new Object[]{String.join("、", blackApps)}, LocaleContextHolder.getLocale());
                } else if (hasRed) {
                    accountRiskColor = "red";
                    accountRiskStatus = RiskLevel.HIGH.toString();
                    currentRiskTip = messageSource.getMessage("device.risk.account.red",
                            new Object[]{String.join("、", redApps)}, LocaleContextHolder.getLocale());
                } else if (hasYellow) {
                    accountRiskColor = "yellow";
                    accountRiskStatus = RiskLevel.LOW.toString();
                    currentRiskTip = messageSource.getMessage("device.risk.account.yellow",
                            new Object[]{String.join("、", yellowApps)}, LocaleContextHolder.getLocale());
                } else if (hasGreen) {
                    accountRiskColor = "green";
                    accountRiskStatus = RiskLevel.NONE.toString();
                    currentRiskTip = messageSource.getMessage("device.risk.account.safe",
                            new Object[]{String.join("、", greenApps)}, LocaleContextHolder.getLocale());
                } else if (hasGray) {
                    accountRiskColor = "gray";
                    accountRiskStatus = RiskLevel.UNUSED.toString();
                    currentRiskTip = messageSource.getMessage("device.risk.account.unused",
                            new Object[]{String.join("、", grayApps)}, LocaleContextHolder.getLocale());
                }
            }

            // 合并代理风险与账号风险
            if (accountRiskColor != null) {
                Map<String, Integer> priority = new HashMap<>();
                priority.put("black", 5);
                priority.put("red", 4);
                priority.put("yellow", 3);
                priority.put("green", 2);
                priority.put("gray", 1);
                if (priority.getOrDefault(proxyRiskColor, 0) > priority.getOrDefault(accountRiskColor, 0)
                        && proxyRiskTip != null) {
                    device.setRiskColor(proxyRiskColor);
                    device.setRiskTip(proxyRiskTip);
                    mobileDevice.setRiskStatus(proxyRiskStatus);
                } else {
                    device.setRiskColor(accountRiskColor);
                    device.setRiskTip(currentRiskTip);
                    mobileDevice.setRiskStatus(accountRiskStatus);
                }
            } else if (proxyRiskColor != null) {
                device.setRiskColor(proxyRiskColor);
                device.setRiskTip(proxyRiskTip);
                mobileDevice.setRiskStatus(proxyRiskStatus);
            } else {
                device.setRiskColor("gray");
                device.setRiskTip(getMessage("device.risk.proxy.unused"));
                mobileDevice.setRiskStatus(RiskLevel.UNUSED.toString());
            }

            // 比较已存值，收集待更新（共享设备影子行由集群同步维护，这里不回写本地状态）
            if (existingDevice != null && !"CLUSTER_SHARED".equalsIgnoreCase(device.getAssetSource())) {
                if (!Objects.equals(mobileDevice.getRiskStatus(), existingDevice.getRiskStatus())
                        || !Objects.equals(mobileDevice.getRelationStatus(), existingDevice.getRelationStatus())) {
                    devicesToUpdate.add(mobileDevice);
                }
            }
        }

        // 批量更新
        if (CollUtil.isNotEmpty(devicesToUpdate)) {
            try {
                mobileDeviceService.updateBatchById(devicesToUpdate);
            } catch (Exception e) {
                logger.warn("批量更新设备状态失败，逐个重试", e);
                for (MobileDevice d : devicesToUpdate) {
                    try { mobileDeviceService.updateById(d); }
                    catch (Exception ex) { logger.error("更新设备 {} 状态失败", d.getId(), ex); }
                }
            }
        }

        deviceSuiteVoIPage.setPages(pageMobileDeviceDTOPage.getPages());
        deviceSuiteVoIPage.setCurrent(pageMobileDeviceDTOPage.getCurrent());
        deviceSuiteVoIPage.setSize(pageMobileDeviceDTOPage.getSize());
        deviceSuiteVoIPage.setTotal(pageMobileDeviceDTOPage.getTotal());
        List<DeviceSuiteVo> suiteRecords = mobileSuiteService.batchGetDeviceSuite(records, SecurityUtils.getLoginUser().getToken());
        // 人工调度禁用标识：合并全局 Set + 项目级 Set 批量回填。
        // projectId 非空：全局 || 项目命中都算人工禁用；
        // projectId 为空：仅全局命中算人工禁用（全局禁用跨项目，设备列表页也应展示）。
        if (CollUtil.isNotEmpty(suiteRecords)) {
            try {
                Set<String> disabledIds = new HashSet<>();
                disabledIds.addAll(deviceDisableCacheService.getGlobalDisabledDeviceIds());
                if (dto.getProjectId() != null) {
                    disabledIds.addAll(deviceDisableCacheService.getManualDisabledDeviceIds(dto.getProjectId()));
                }
                if (CollUtil.isNotEmpty(disabledIds)) {
                    for (DeviceSuiteVo vo : suiteRecords) {
                        vo.setManuallyDisabled(disabledIds.contains(vo.getDeviceId()));
                    }
                }
            } catch (Exception e) {
                logger.warn("回填人工调度禁用标识失败, projectId={}", dto.getProjectId(), e);
            }
        }
        if (deviceSortOrderMap != null && !suiteRecords.isEmpty()) {
            suiteRecords.sort(Comparator.comparingInt(r -> deviceSortOrderMap.getOrDefault(Long.valueOf(r.getDeviceId()), Integer.MAX_VALUE)));
        }
        if (liteClusterDevices != null && CollUtil.isNotEmpty(suiteRecords)) {
            try {
                List<Long> ids = suiteRecords.stream().map(DeviceSuiteVo::getDeviceId)
                        .filter(StrUtil::isNotBlank).map(Long::parseLong).toList();
                Map<Long, cn.callfans.admin.lite.cluster.LiteClusterDeviceService.SharedInfo> sharedMap =
                        liteClusterDevices.sharedInfoByIds(ids);
                for (DeviceSuiteVo vo : suiteRecords) {
                    Long did = null;
                    try { did = Long.parseLong(vo.getDeviceId()); } catch (Exception ignored) { }
                    cn.callfans.admin.lite.cluster.LiteClusterDeviceService.SharedInfo info =
                            did == null ? null : sharedMap.get(did);
                    if (info != null) {
                        vo.setShared(true);
                        vo.setSharedSourceNode(info.ownerNodeName());
                        vo.setSharedConnectionType(info.connectionType());
                        vo.setSharedLastHeartbeat(info.lastSeenAt());
                        vo.setServer(info.ownerNodeName());
                        // 共享设备不归属本机账号/分组/用户，管理字段留空
                        vo.setPhoneUsers(List.of());
                        vo.setSuiteName(List.of());
                        vo.setDeviceGroup(List.of());
                    }
                }
            } catch (Exception e) {
                logger.debug("回填共享设备来源节点信息失败：{}", e.toString());
            }
        }
        deviceSuiteVoIPage.setRecords(suiteRecords);
        logger.info("查询设备分组信息结束，共查询到 {} 条记录", pageMobileDeviceDTOPage.getTotal());
        return AjaxResult.success(deviceSuiteVoIPage);
    }

    static class NetworkPreloadData {
        Map<String, MobileNetworkAssociation> networkAssByIpMap = Collections.emptyMap();
        Map<Long, MobileNetwork> networkMap = Collections.emptyMap();
        Map<String, List<MobileNetworkAssociation>> networkAssByPhoneId = Collections.emptyMap();
        Set<Long> activeNetworkIdSet = Collections.emptySet();
        Map<Long, Long> activeNetworkBindCount = Collections.emptyMap();
        Map<Long, List<MobileNetworkAssociation>> networkAssByNetworkId = Collections.emptyMap();
    }

    /**
     * 社交媒体操作设备执行手机更多功能及开关机
     *
     * @param updDTO 设备更新请求参数
     * @return 操作结果
     * @throws IOException IO异常
     */
    @PatchMapping("/update")
    public AjaxResult update(@Valid @RequestBody MobileUpdDTO updDTO) throws IOException {
        logger.info("开始更新云手机设备运行状态");
        String reject = rejectSharedDeviceIds(updDTO.getDeviceIds());
        if (reject != null) return AjaxResult.error(reject);
        MobileFunctionEnum convert = MobileFunctionEnum.convert(updDTO.getOperation());
        String apkPath = null;
        if (Objects.nonNull(convert)) {
            // 若不为空，怎执行功能操作
            MobileUpdDTO.LocationReqVo locationReqVo = updDTO.getLocationReqVo();
            mobileDeviceService.mobileFunction(FunctionMobileParam.builder()
                    .operation(convert)
                    .apkInfo(FunctionMobileParam.InstallApkInfo.builder()
                            .appId(updDTO.getFilePathId()).filePath(apkPath) // 安装包信息
                            .build())
                    .deviceIds(updDTO.getDeviceIds()).ratioValue(RatioOptionEnum.convert(updDTO.getRatioValue()).getContent()) // 分辨率
                    .locationReqVo(null != locationReqVo ? FunctionMobileParam.LocationReqVo.builder() // 经纬度信息
                            .emu_location_alt(locationReqVo.getEmu_location_alt())
                            .emu_location_lon(locationReqVo.getEmu_location_lon())
                            .emu_location_lat(locationReqVo.getEmu_location_lat())
                            .build() : null)
                    .build());
            logger.info("更新云手机设备信息结束");
            return  AjaxResult.success();
        } else {
            // 1. 加载设备行 + ARM 板卡 chipCode（AIBOX_L02 判定用）
            List<MobileDevice> allDevices = CollUtil.isNotEmpty(updDTO.getDeviceIds())
                    ? mobileDeviceService.listByIds(updDTO.getDeviceIds()) : Collections.emptyList();
            Set<Long> armIds = allDevices.stream()
                    .map(MobileDevice::getArmId).filter(Objects::nonNull).collect(Collectors.toSet());
            Map<Long, ArmChipEnum> chipByArmId = new HashMap<>();
            for (Long armId : armIds) {
                try {
                    ArmServer arm = armServerService.getById(armId);
                    if (arm != null && arm.getChipCode() != null) {
                        chipByArmId.put(armId, arm.getChipCode());
                    }
                } catch (Exception e) {
                    logger.warn("查 ARM 板卡失败, armId={}: {}", armId, e.getMessage());
                }
            }

            // 2. 拆分子集：仅 AIBOX_L02 OFFLINE + POWER_ON 走换机路径
            AiboxOfflinePartition partition = partitionAiboxOfflinePowerOn(
                    updDTO.getOperation(), updDTO.getDeviceIds(), allDevices, chipByArmId);

            // 3. 换机路径（AIBOX OFFLINE POWER_ON）：异步受理，立即返回批次号（T-019）
            //    盒子 start 成功时 ip 仍为空（实测约 3 分钟才回填），同步等待只会把页面卡住；
            //    进度由 GET /power-batch/{batchId} 轮询，success++ 只发生在盒子回 code=0 时。
            List<String> aiboxOfflineIds = partition.aiboxOfflineIds();
            String aiboxBatchId = CollUtil.isEmpty(aiboxOfflineIds)
                    ? "" : mobileDeviceService.submitPowerOnBatch(aiboxOfflineIds);
            if (StrUtil.isNotBlank(aiboxBatchId)) {
                scheduleAiboxBatchOrgSync(aiboxBatchId);
            }

            // 4. 既有路径（其余子集）；remainingIds 为空时跳过调用
            MobilePantJobResult<List<String>, List<String>, String> existingResult;
            if (CollUtil.isEmpty(partition.remainingIds())) {
                existingResult = new MobilePantJobResult<>();
                existingResult.setFailIds(new ArrayList<>());
                existingResult.setSuccessIds(new ArrayList<>());
                existingResult.setEx(null);
            } else {
                UpdateMobileDeviceParam deviceParam = new UpdateMobileDeviceParam()
                        .setDeviceIds(partition.remainingIds())
                        .setOperation(updDTO.getOperation());
                existingResult = mobileDeviceService.updateMobileDeviceByIds(deviceParam);
            }

            // 5. 既有路径结果（AIBOX 子集已异步受理，不走 synC 结果合并）
            List<String> mergedSuccessIds = new ArrayList<>(existingResult.getSuccessIds());
            List<String> mergedFailIds = new ArrayList<>(existingResult.getFailIds());
            String mergedEx = existingResult.getEx();
            MobilePantJobResult<List<String>, List<String>, String> mergedResult = new MobilePantJobResult<>();
            mergedResult.setSuccessIds(mergedSuccessIds);
            mergedResult.setFailIds(mergedFailIds);
            mergedResult.setEx(mergedEx);

            // 6. 按既有路径结果写 org 状态 + 发上线事件
            // AIBOX 子集已异步受理：其真实结果由批次进度承担（GET /power-batch/{batchId}），
            // 这里不再做乐观写入，避免"start 尚未回包就写 ONLINE / 失败"。
            switch (updDTO.getOperation()) {
                case "RESTART", "POWER_ON" -> {
                    if (CollUtil.isNotEmpty(mergedSuccessIds)) {
                        orgService.update(Wrappers.lambdaUpdate(MobileSuiteOrg.class)
                                .in(MobileSuiteOrg::getDeviceId, mergedSuccessIds)
                                .set(MobileSuiteOrg::getDeviceState, DeviceStateEnum.ONLINE));
                        applicationEventPublisher.publishEvent(new DeviceOnlineEvent(mergedSuccessIds));
                    }
                    // 失败设备显式写回 OFFLINE，关闭"乐观 ONLINE 错状态"窗口
                    if (CollUtil.isNotEmpty(mergedFailIds)) {
                        orgService.update(Wrappers.lambdaUpdate(MobileSuiteOrg.class)
                                .in(MobileSuiteOrg::getDeviceId, mergedFailIds)
                                .set(MobileSuiteOrg::getDeviceState, DeviceStateEnum.OFFLINE));
                    }
                }
                case "SHUTDOWN" -> {
                    if (CollUtil.isNotEmpty(mergedSuccessIds)) {
                        orgService.update(Wrappers.lambdaUpdate(MobileSuiteOrg.class)
                                .in(MobileSuiteOrg::getDeviceId, mergedSuccessIds)
                                .set(MobileSuiteOrg::getDeviceState, DeviceStateEnum.OFFLINE));
                    }
                    if (CollUtil.isNotEmpty(mergedFailIds)) {
                        orgService.update(Wrappers.lambdaUpdate(MobileSuiteOrg.class)
                                .in(MobileSuiteOrg::getDeviceId, mergedFailIds)
                                .set(MobileSuiteOrg::getDeviceState, DeviceStateEnum.OFFLINE));
                    }
                }
                default -> {
                    throw new BusinessException("更多功能，敬请期待");
                }
            }

            // 7. 响应：AIBOX 子集返回批次号（前端轮询进度），既有路径维持原响应结构
            Map<String, Object> batchData = new LinkedHashMap<>();
            if (StrUtil.isNotBlank(aiboxBatchId)) {
                batchData.put("batchId", aiboxBatchId);
                batchData.put("total", aiboxOfflineIds.size());
                batchData.put("deviceIds", aiboxOfflineIds);
            }
            if (!mergedFailIds.isEmpty()) {
                scheduleAiboxOrgStateReconcile(existingResult.getFailIds());
                String detail = buildBatchPowerOnDetail(messageSource, mergedFailIds, Collections.emptyMap(),
                        StrUtil.isBlank(mergedEx) ? null : resolveOperationFailureMessage(messageSource, mergedEx));
                String resultMessage = getMessage("device.operation.result")
                        + StrUtil.format(getMessage("device.operation.detail"),
                        mergedFailIds.size(), mergedSuccessIds.size(), detail);
                return StrUtil.isNotBlank(aiboxBatchId)
                        ? AjaxResult.warn(resultMessage, batchData)
                        : AjaxResult.warn(resultMessage);
            }
            logger.info("更新云手机设备运行状态结束");
            return StrUtil.isNotBlank(aiboxBatchId)
                    ? AjaxResult.success(batchData)
                    : AjaxResult.success(mergedResult);
        }
    }

    /**
     * 异步批次的 org 状态 / 上线事件同步：每 5s 读一次批次进度，把新变成 online 的设备写
     * ONLINE 并推 {@link DeviceOnlineEvent}（补发代理），failed 的写 OFFLINE；
     * 批次结束或超过 6 分钟自动取消。避免"start 未回包就乐观写 ONLINE"。
     */
    private void scheduleAiboxBatchOrgSync(String batchId) {
        final Set<String> onlineDone = ConcurrentHashMap.newKeySet();
        final Set<String> offlineDone = ConcurrentHashMap.newKeySet();
        final ScheduledFuture<?>[] holder = new ScheduledFuture<?>[1];
        final long maxPolls = 72L;
        final long[] polls = {0L};
        holder[0] = scheduledExecutorService.scheduleWithFixedDelay(() -> {
            try {
                AiboxBatchView view = mobileDeviceService.getPowerBatch(batchId);
                if (view == null || AiboxBatchView.STATUS_UNKNOWN.equals(view.getStatus())) {
                    cancelQuietly(holder);
                    return;
                }
                List<String> newlyOnline = new ArrayList<>();
                List<String> newlyOffline = new ArrayList<>();
                for (AiboxBatchView.Device device : view.getDevices()) {
                    String id = device.getDeviceId();
                    if (StrUtil.isBlank(id)) {
                        continue;
                    }
                    if (AiboxBatchView.STATE_ONLINE.equals(device.getState())) {
                        if (onlineDone.add(id)) {
                            newlyOnline.add(id);
                        }
                    } else if (AiboxBatchView.STATE_FAILED.equals(device.getState())
                            || AiboxBatchView.STATE_QUEUED.equals(device.getState())) {
                        if (offlineDone.add(id)) {
                            newlyOffline.add(id);
                        }
                    }
                }
                if (CollUtil.isNotEmpty(newlyOnline)) {
                    orgService.update(Wrappers.lambdaUpdate(MobileSuiteOrg.class)
                            .in(MobileSuiteOrg::getDeviceId, newlyOnline)
                            .set(MobileSuiteOrg::getDeviceState, DeviceStateEnum.ONLINE));
                    applicationEventPublisher.publishEvent(new DeviceOnlineEvent(newlyOnline));
                }
                if (CollUtil.isNotEmpty(newlyOffline)) {
                    orgService.update(Wrappers.lambdaUpdate(MobileSuiteOrg.class)
                            .in(MobileSuiteOrg::getDeviceId, newlyOffline)
                            .set(MobileSuiteOrg::getDeviceState, DeviceStateEnum.OFFLINE));
                }
                polls[0]++;
                if (!AiboxBatchView.STATUS_RUNNING.equals(view.getStatus()) || polls[0] >= maxPolls) {
                    cancelQuietly(holder);
                }
            } catch (Exception e) {
                logger.warn("AIBOX 批次 org 状态同步异常, batchId={}", batchId, e);
            }
        }, 5L, 5L, TimeUnit.SECONDS);
    }

    private static void cancelQuietly(ScheduledFuture<?>[] holder) {
        ScheduledFuture<?> future = holder[0];
        if (future != null) {
            future.cancel(false);
        }
    }

    /**
     * 批量开机进度（T-019，只读，不触发任何 start/stop）。
     * <p>盒子的 {@code start success} 不代表设备可用（实测 ip 要几分钟才回填），
     * 因此进度里区分 {@code started / waitingIp / online}；{@code success++} 只发生在盒子回 {@code code=0}，
     * 失败原因码 {@code reason} 与盒子原文 {@code boxMsg} 一并返回。</p>
     *
     * @param batchId 批次号（{@code PATCH /social/device/update} 返回）
     * @return 批次进度快照；批次过期/非法时 {@code status=unknown}
     */
    @GetMapping("/power-batch/{batchId}")
    public AjaxResult<AiboxBatchView> powerBatch(@PathVariable("batchId") String batchId) {
        return AjaxResult.success(mobileDeviceService.getPowerBatch(batchId));
    }

    /**
     * 把 service 层写入的 ex 解析为最终给前端的失败原因文案。
     * <p>
     * 旧实现只做"老中文 → 新 i18n key"的子串映射，导致 service 层用 i18n key 设的 ex
     * （如"当前芯片已满载，没有可用的 vmSN"）会全部走 fallback 成"未知错误"或被默认 ex 掩盖成
     * "设备正在处理其他指令"。新规则：
     * <ol>
     *     <li>ex 为空 → fallback 国际化通用错误</li>
     *     <li>ex 命中老映射 → 仍然走老映射（兼容早期 service 返回裸中文文案）</li>
     *     <li>ex 不匹配 → 直接透传给前端（service 已经用 i18n 解析过）</li>
     * </ol>
     * <p>
     * 抽成 package-private 静态方法以便单元测试直接覆盖。
     *
     * @param messageSource   Spring i18n 源（用于 legacy 映射）
     * @param exceptionMessage service 层写入的 ex（已 i18n 解析或裸中文）
     * @return 给前端的最终文案
     */
    static String resolveOperationFailureMessage(MessageSource messageSource, String exceptionMessage) {
        if (StrUtil.isBlank(exceptionMessage)) {
            return DeviceMessageUtils.sanitize(safeGetMessage(messageSource, "device.operation.unknown.error"));
        }

        // 兼容老 service 返回的中文短语的子串映射
        Map<String, String> legacyExceptionMappings = Map.ofEntries(
                Map.entry("失败设备正在处理其他指令中,请稍后再试...", "device.operation.busy"),
                Map.entry("设备信息为空", "device.info.empty"),
                Map.entry("设备不在线，无法安装", "device.offline.install.failed"),
                Map.entry("设备卸载应用失败", "device.uninstall.failed"),
                Map.entry("设备重置失败", "device.reset.failed"),
                Map.entry("设备正在处理其他指令", "device.operation.conflict"),
                Map.entry("设备连接超时", "device.connection.timeout"),
                Map.entry("设备未响应", "device.no.response"),
                Map.entry("操作失败", "device.operation.failed"),
                // service 端用 i18n key 写入 ex 时,也走 safeGetMessage 把 key 翻成本地化文案
                Map.entry("error.device.operation.prepare.failed", "error.device.operation.prepare.failed"),
                Map.entry("error.device.aibox.slot.not.found", "error.device.aibox.slot.not.found")
        );
        // 按 key 长度倒序匹配：先匹配更具体的（更长的）子串，避免"失败设备正在处理其他指令中,请稍后再试..."
        // 被 "设备正在处理其他指令" 这种更短、但语义更宽泛的 key 抢先命中。
        for (Map.Entry<String, String> entry : legacyExceptionMappings.entrySet().stream()
                .sorted(Comparator.comparingInt((Map.Entry<String, String> e) -> e.getKey().length()).reversed())
                .collect(Collectors.toList())) {
            if (exceptionMessage.contains(entry.getKey()) ||
                    exceptionMessage.toLowerCase().contains(entry.getKey().toLowerCase())) {
                return DeviceMessageUtils.sanitize(safeGetMessage(messageSource, entry.getValue()));
            }
        }

        // service 已经用 I18nUtils.getMessage(...) 解析过，直接透传即可（设备形态术语统一为“设备”）
        return DeviceMessageUtils.sanitize(exceptionMessage);
    }

    private static String safeGetMessage(MessageSource messageSource, String key) {
        try {
            return messageSource.getMessage(key, null, key, LocaleContextHolder.getLocale());
        } catch (NoSuchMessageException e) {
            return key;
        }
    }

    /**
     * 批量开机原因码 → i18n 文案分支。
     * <p>service 层给出的是细粒度原因码（{@code boxLockWaitTimeout} / {@code phoneConfigMissing} …），
     * 前端只需要"哪一类原因"，因此按语义归并成 6 个分支，避免 5 种语言各维护 20+ 个键。
     */
    private static final Map<String, String> BATCH_REASON_BUCKET = Map.ofEntries(
            Map.entry("boxLockWaitTimeout", "timeout"),
            Map.entry("batchTimeout", "timeout"),
            Map.entry("slotProbeTimeout", "timeout"),
            Map.entry("startRetriesExhausted", "timeout"),
            Map.entry("boxTaskBlocking", "boxBusy"),
            Map.entry("freeSlotButStartFailed", "boxBusy"),
            Map.entry("containerOwnerBusy", "boxBusy"),
            Map.entry("allRunningBusy", "boxBusy"),
            Map.entry("noFreeVmSN", "noSlot"),
            Map.entry("noRunningIp", "noSlot"),
            Map.entry("boxSnapshotUnavailable", "boxUnreachable"),
            Map.entry("phoneConfigMissing", "configMissing"),
            Map.entry("configPinnedStartFailed", "configMissing"),
            Map.entry("containerSwitchFailed", "configMissing"),
            Map.entry("zombieStopFailed", "configMissing"),
            Map.entry("zombieRestartFailed", "configMissing"),
            Map.entry("failure", "unknown"),
            Map.entry("needQueue", "unknown"),
            Map.entry("submitFailed", "unknown"),
            Map.entry("deviceNotFound", "unknown"));

    /**
     * 把"失败设备 + 原因码"汇总成去重后的原因文案，供 {@code device.operation.detail} 填充。
     * <p>同一分支的多台设备合并成一条并标注台数，不同分支用分号分隔；
     * 原因码缺失时按 unknown 处理，i18n 键缺失时回退到调用方给的兜底文案。
     *
     * @param messageSource   Spring i18n 源
     * @param failIds         失败设备 ID（决定总条数与统计）
     * @param reasons         deviceId → 原因码；value 为空串表示已开机（调用方不应放入 failIds）
     * @param fallbackMessage i18n 键缺失时的兜底文案（可为 null）
     * @return 去重后的原因摘要；无失败设备时返回兜底文案或通用错误
     */
    static String buildBatchPowerOnDetail(MessageSource messageSource, Collection<String> failIds,
                                          Map<String, String> reasons, String fallbackMessage) {
        Map<String, Integer> buckets = new LinkedHashMap<>();
        if (failIds != null) {
            for (String id : failIds) {
                String code = reasons == null ? null : reasons.get(id);
                String bucket = BATCH_REASON_BUCKET.getOrDefault(StrUtil.blankToDefault(code, "unknown"), "unknown");
                buckets.merge(bucket, 1, Integer::sum);
            }
        }
        if (buckets.isEmpty()) {
            return StrUtil.isNotBlank(fallbackMessage)
                    ? fallbackMessage
                    : safeGetMessage(messageSource, "device.operation.unknown.error");
        }
        List<String> parts = new ArrayList<>(buckets.size());
        for (Map.Entry<String, Integer> entry : buckets.entrySet()) {
            String key = "device.batch.power.reason." + entry.getKey();
            String text = safeGetMessage(messageSource, key);
            if (text.equals(key) && StrUtil.isNotBlank(fallbackMessage)) {
                text = fallbackMessage;
            }
            parts.add(text + "(" + entry.getValue() + ")");
        }
        return String.join("; ", parts);
    }

    /**
     * AIBOX OFFLINE+POWER_ON 子集切分结果。
     *
     * @param aiboxOfflineIds 需走 acquireDeviceSlot 换机路径的 deviceId 列表（AIBOX_L02 OFFLINE + POWER_ON）
     * @param remainingIds    走 updateMobileDeviceByIds 既有路径的 deviceId 列表（其余）
     */
    record AiboxOfflinePartition(List<String> aiboxOfflineIds, List<String> remainingIds) { }

    /**
     * 切分设备 ID 列表：仅 AIBOX_L02 OFFLINE + POWER_ON 进入换机子集，其余进入既有路径子集。
     * <p>
     * 不可串行叠加：同一 deviceId 不能既被 {@link IMobileDeviceService#acquireDeviceSlot(String)}
     * 又被 {@link IMobileDeviceService#updateMobileDeviceByIds} 处理，否则会双重开机。
     * <p>
     * 边界条件：非 POWER_ON 操作、AIBOX ONLINE、AIBOX SHUTDOWN、非 AIBOX、未知 deviceId、
     * 非数字 deviceId、armId 查不到 chipCode —— 全部归入 remainingIds
     * （让既有路径的报错逻辑统一兜底，避免散落异常处理）。
     */
    static AiboxOfflinePartition partitionAiboxOfflinePowerOn(
            String operation,
            List<String> deviceIds,
            List<MobileDevice> devices,
            Map<Long, ArmChipEnum> chipByArmId) {
        List<String> aiboxOffline = new ArrayList<>();
        List<String> remaining = CollUtil.isNotEmpty(deviceIds)
                ? new ArrayList<>(deviceIds) : new ArrayList<>();
        if (!"POWER_ON".equals(operation) || CollUtil.isEmpty(deviceIds) || CollUtil.isEmpty(devices)) {
            return new AiboxOfflinePartition(aiboxOffline, remaining);
        }
        Map<Long, MobileDevice> deviceById = devices.stream()
                .filter(d -> d.getId() != null)
                .collect(Collectors.toMap(MobileDevice::getId, d -> d, (a, b) -> a));
        for (String idStr : deviceIds) {
            Long id;
            try {
                id = Long.parseLong(idStr);
            } catch (NumberFormatException nfe) {
                continue; // 让既有路径报"设备信息为空"
            }
            MobileDevice d = deviceById.get(id);
            if (d == null) {
                continue; // 让既有路径报"设备信息为空"
            }
            ArmChipEnum chip = d.getArmId() == null ? null : chipByArmId.get(d.getArmId());
            boolean isAiboxL02 = ArmChipEnum.AIBOX_L02.equals(chip);
            boolean isOffline = !DeviceStateEnum.ONLINE.name().equals(d.getDeviceStatus());
            if (isAiboxL02 && isOffline) {
                aiboxOffline.add(idStr);
            }
        }
        remaining.removeAll(aiboxOffline);
        return new AiboxOfflinePartition(aiboxOffline, remaining);
    }

    /**
     * 失败路径调度延迟对账：覆盖接口线程里的乐观写入，
     * 把失败的 AIBOX_L02 设备按盒子实时设备列表回写到真实状态。
     * <p>
     * 两类失败都会进入：既有路径的同步失败（resolve fail / lock occupied /
     * RESTART-while-offline 等），以及批量开机返回的原因码非空的设备（T-018）。
     */
    private void scheduleAiboxOrgStateReconcile(Collection<String> failIds) {
        if (!Boolean.TRUE.equals(aiboxOrgReconcileOnFail) || CollUtil.isEmpty(failIds)) {
            return;
        }
        // 拷贝一份到 List，避免外层共享可变集合
        final List<String> snapshot = new ArrayList<>(failIds);
        final long delayMs = (aiboxOrgReconcileDelayMs == null || aiboxOrgReconcileDelayMs < 0)
                ? 2000L : aiboxOrgReconcileDelayMs;
        scheduledExecutorService.schedule(() -> {
            try {
                reconcileAiboxOrgStateByBox(snapshot);
            } catch (Exception e) {
                logger.warn("AIBOX org 状态对账调度异常, failIds={}", snapshot, e);
            }
        }, delayMs, TimeUnit.MILLISECONDS);
    }

    /**
     * 对每个失败 deviceId：
     * <ol>
     *   <li>读取 {@link MobileDevice}，仅处理 {@link ArmChipEnum#AIBOX_L02} 设备</li>
     *   <li>通过 {@link AiBoxL02Client#devices_AiBox} 取回节点设备列表，按 conIdx 匹配</li>
     *   <li>根据盒子实时 status (Up/RUNNING) → {@link DeviceStateEnum#ONLINE}，否则 OFFLINE</li>
     *   <li>把 {@link MobileSuiteOrg#setDeviceState} 覆写到正确状态</li>
     * </ol>
     * 任一步骤异常都吞掉，仅写日志，避免对账自身反咬接口响应。
     */
    private void reconcileAiboxOrgStateByBox(Collection<String> failIds) {
        if (CollUtil.isEmpty(failIds)) {
            return;
        }

        // 1. 一次性把 failId 聚合 → MobileDevice 列表
        List<Long> deviceIds = new ArrayList<>();
        for (String s : failIds) {
            try {
                deviceIds.add(Long.parseLong(s));
            } catch (NumberFormatException nfe) {
                logger.warn("org 对账跳过非法 deviceId={}", s);
            }
        }
        if (deviceIds.isEmpty()) {
            return;
        }

        List<String> deviceIdStrs = deviceIds.stream().map(String::valueOf).collect(Collectors.toList());
        Map<Long, MobileDevice> deviceMap;
        try {
            List<MobileDevice> devices = mobileDeviceService.listByIds(deviceIdStrs);
            deviceMap = devices.stream()
                    .filter(d -> d.getId() != null)
                    .collect(Collectors.toMap(MobileDevice::getId, d -> d, (a, b) -> a));
        } catch (Exception e) {
            logger.warn("org 对账批量查设备失败, failIds={}: {}", deviceIdStrs, e.getMessage());
            return;
        }
        if (deviceMap.isEmpty()) {
            return;
        }

        // 2. 找出所有涉及到的 armId，查 chipCode 以判定 AIBOX_L02（MobileDevice 无 chip 字段）
        Set<Long> armIds = deviceMap.values().stream()
                .map(MobileDevice::getArmId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, ArmChipEnum> chipMap = new HashMap<>();
        for (Long armId : armIds) {
            try {
                ArmServer arm = armServerService.getById(armId);
                if (arm != null && arm.getChipCode() != null) {
                    chipMap.put(armId, arm.getChipCode());
                }
            } catch (Exception e) {
                logger.warn("org 对账查 ARM 失败, armId={}: {}", armId, e.getMessage());
            }
        }

        // 3. 逐个对账：仅 AIBOX_L02 走盒子真实对账
        for (Map.Entry<Long, MobileDevice> entry : deviceMap.entrySet()) {
            Long deviceId = entry.getKey();
            MobileDevice device = entry.getValue();
            ArmChipEnum chip = chipMap.get(device.getArmId());
            if (chip == null || !ArmChipEnum.AIBOX_L02.equals(chip)) {
                continue;
            }
            DeviceStateEnum realState;
            try {
                List<DeviceVo> boxDevices = boxSnapshotProvider.getOrNull(device.getNodeIp());
                if (boxDevices == null) {
                    boxDevices = Collections.emptyList();
                }
                final Integer targetConIdx = device.getConIdx();
                DeviceVo target = boxDevices.stream()
                        .filter(d -> Objects.equals(d.getConIdx(), targetConIdx))
                        .findFirst().orElse(null);
                realState = isAiboxDeviceRunning(target) ? DeviceStateEnum.ONLINE : DeviceStateEnum.OFFLINE;
            } catch (Exception e) {
                logger.warn("org 对账查询盒子失败, deviceId={}, nodeIp={}: {}",
                        deviceId, device.getNodeIp(), e.getMessage());
                continue;
            }
            try {
                orgService.update(Wrappers.lambdaUpdate(MobileSuiteOrg.class)
                        .eq(MobileSuiteOrg::getDeviceId, deviceId)
                        .set(MobileSuiteOrg::getDeviceState, realState));
                logger.info("AIBOX org 失败对账完成, deviceId={}, realState={}", deviceId, realState);
            } catch (Exception e) {
                logger.warn("org 对账覆写失败, deviceId={}, targetState={}: {}",
                        deviceId, realState, e.getMessage());
            }
        }
    }

    /**
     * 复制自 {@code MobileDeviceServiceImpl.isUpOrRunning} 的最小判定，
     * 状态字段含 {@code Up}/{@code RUNNING} 即视为运行中。admin 模块拿不到 service 私有静态方法，
     * 故此处独立实现一份以保持 controller 自治。
     */
    private static boolean isAiboxDeviceRunning(DeviceVo vo) {
        if (vo == null) {
            return false;
        }
        String status = vo.getStatus();
        if (StrUtil.isBlank(status)) {
            return false;
        }
        return status.contains("Up") || status.toUpperCase().contains("RUNNING");
    }


    /**
     * 社交媒体安装包上传
     *
     * @param file 上传的安装包文件（apk/xapk）
     * @param uploadAppReq 安装包上传请求参数
     * @return 上传结果
     * @throws IOException IO异常
     */
    @PostMapping("/upload")
    public AjaxResult<UploadAppResp> apkUpload(@RequestParam("file") MultipartFile file, UploadAppReq uploadAppReq) throws IOException {
        logger.info("开始上传安装包, appName:{}, version:{}, package:{}",
                uploadAppReq.getAppName(), uploadAppReq.getAppVersion(), uploadAppReq.getPackageName());

        String originalFilename = file.getOriginalFilename();
        if (originalFilename == null || originalFilename.isEmpty()) {
            logger.error("上传文件缺少原始文件名");
            return  AjaxResult.error("上传失败：无效文件");
        }

        int lastDotIndex = originalFilename.lastIndexOf('.');
        if (lastDotIndex < 0 || lastDotIndex == originalFilename.length() - 1) {
            logger.error("文件扩展名缺失或非法");
            return  AjaxResult.error("请上传正确的安卓安装包");
        }


        String extension = originalFilename.substring(lastDotIndex + 1).toLowerCase();

        if ("apk".equals(extension)) {
            SelectAPKDTO record = apkUploadRecordService.getUploadRecord(null, uploadAppReq.getAppVersion(),
                    uploadAppReq.getPackageName(), uploadAppReq.getAppName());
            if (record != null) {
                logger.info("上传应用已存在相关安装包，packageName：【{}】，apkVersion: 【{}】, apkName: [{}]", uploadAppReq.getPackageName(),
                        uploadAppReq.getAppVersion(), uploadAppReq.getAppName());
                return  AjaxResult.success(UploadAppResp.builder().filePathId(record.getFilePathId().toString()).build());
            }
            try (InputStream inputStream = file.getInputStream()) {
                // 对象名唯一化：原始文件名会撞车（不同应用都叫 app.apk），后缀保持不变，安装脚本按后缀分流
                String fileName = ApkObjectNameUtil.uniqueObjectName(originalFilename);
                String objectName = ApkObjectNameUtil.objectName(apkObjectPrefix, fileName);
                minioClient.uploadFile(apkBucket, objectName, inputStream);
                ApkUploadRecord uploadRecord = buildAndSaveUploadRecord(objectName, fileName, uploadAppReq.getAppName(),
                        uploadAppReq.getPackageName(), uploadAppReq.getAppVersion(),
                        uploadAppReq.getAppIcon(), uploadAppReq.getSize().toString());
                logger.info("上传安装包完成，ResultResp:[{}]", JSON.toJSONString(uploadRecord));
                return  AjaxResult.success(UploadAppResp.builder().filePathId(String.valueOf(uploadRecord.getId())).build());
            }

        } else if ("xapk".equals(extension)) {
            try (InputStream inputStream = file.getInputStream()) {
                XapkParserUtils parser = new XapkParserUtils(inputStream);
                String appIcon = parser.getIcon();
                String appName = parser.getAppName();
                String appVersion = parser.getVersionName();
                Long size = parser.getSize();
                String packageName = parser.getPackageName();

                SelectAPKDTO record = apkUploadRecordService.getUploadRecord(null, appVersion,
                        packageName, appName);
                if (record != null) {
                    logger.info("上传应用已存在相关安装包，packageName：【{}】，apkVersion: 【{}】, apkName: [{}]", packageName,
                            appVersion, appName);
                    return  AjaxResult.success(UploadAppResp.builder().filePathId(record.getFilePathId().toString()).appIcon(appIcon).build());
                }

                String fileName = ApkObjectNameUtil.uniqueObjectName(originalFilename);
                String objectName = ApkObjectNameUtil.objectName(apkObjectPrefix, fileName);
                minioClient.uploadFile(apkBucket, objectName, file.getInputStream());
                ApkUploadRecord uploadRecord = buildAndSaveUploadRecord(objectName, fileName, appName,
                        packageName, appVersion, appIcon, size.toString());
                logger.info("上传安装包完成，ResultResp:[{}]", JSON.toJSONString(uploadRecord));
                return  AjaxResult.success(UploadAppResp.builder().filePathId(String.valueOf(uploadRecord.getId())).appIcon(appIcon).build());
            }
        } else {
            logger.error("不支持的文件格式: {}", extension);
            return  AjaxResult.error("请上传正确安卓安装包");
        }
    }

    /**
     * 保存安装包上传记录。
     * <p>
     * {@code apk_file_path} 存对象存储里的对象名（存储坐标），安装时再解析成可下载地址；
     * {@code app_full_name} 存纯文件名（不带对象前缀），本地安装脚本按这个名字落盘。
     *
     * @param objectName 对象名（带对象前缀）
     * @param fileName   文件名（不带对象前缀）
     * @param appName    应用名
     * @param pkgName    包名
     * @param version    版本号
     * @param icon       应用图标
     * @param sizeStr    包大小
     * @return 上传记录
     */
    private ApkUploadRecord buildAndSaveUploadRecord(String objectName, String fileName, String appName,
                                                     String pkgName, String version,
                                                     String icon, String sizeStr) {
        ApkUploadRecord record = new ApkUploadRecord();
        record.setId(IdWorker.getId());
        record.setAppName(appName);
        record.setAppFullName(fileName);
        record.setPackageName(pkgName);
        record.setApkVersion(version);
        // 图标统一归一化成合法 data URI（历史数据里有裸 base64、MIME 与实际格式不符的情况）
        record.setAppIcon(ImageDataUriUtils.toDataUri(icon));
        record.setPackageSize(sizeStr);
        record.setUploadStatus(UploadStatusEnum.SUCC.name());
        // apk_file_path 存对象存储里的对象名（存储坐标），安装时再解析成可下载地址
        record.setApkFilePath(objectName);
        record.setUploadTime(new Date());
        apkUploadRecordService.save(record);
        return record;
    }


    /**
     * 截图到电脑（SCREENSHOT_TO_COMPUTER 操作）
     *
     * @param updDTO 仅支持 SCREENSHOT_TO_COMPUTER（截图到电脑）
     * @param response HTTP响应对象
     * @return 截图文件字节数组
     * @throws IOException IO异常
     */
    @PostMapping("/screenCap")
    public ResponseEntity<byte[]> screenCap(@RequestBody MobileUpdDTO updDTO, HttpServletResponse response) throws IOException {
        logger.info("开始云手机设备截屏到电脑");
        String sharedReject = rejectSharedDeviceIds(updDTO.getDeviceIds());
        if (sharedReject != null) {
            return new ResponseEntity<>(sharedReject.getBytes(java.nio.charset.StandardCharsets.UTF_8), HttpStatus.BAD_REQUEST);
        }
        MobileFunctionEnum convert = MobileFunctionEnum.convert(updDTO.getOperation());
        if (Objects.isNull(convert) || !MobileFunctionEnum.SCREENSHOT_TO_COMPUTER.equals(convert)) {
            logger.error("不支持的操作");
            return new ResponseEntity<>(HttpStatus.BAD_REQUEST);
        }

        // 若不为空，则执行功能操作
        mobileDeviceService.mobileFunction(FunctionMobileParam.builder()
                .operation(convert)
                .deviceIds(updDTO.getDeviceIds())
                .screenCupOutPath(screenCupOutPath)
                .build());
        List<String> list = updDTO.getDeviceIds().stream().map(deviceId -> StrUtil.format("{}/{}", screenCupOutPath, deviceId)).toList();
        logger.info("云手机设备截屏到电脑结束");

        return fileDownloadService.downloadMultipleFiles(list);
    }

    /**
     * 重启 AIBOX 设备容器内的 adbd（5555 端口）。
     * <p>
     * 任务执行中 5555 端口异常时使用：SSH 登录盒子，在对应 LXC 容器内
     * {@code stop adbd; start adbd}，并探测 5555 是否恢复监听。
     * 重启后平台侧旧的 adb 连接会失效，任务链路下一次 adb connect 会自动重建。
     *
     * @param req 设备ID集合 / 设备IP集合（至少传一个）
     * @return 每台设备的执行结果
     */
    @PostMapping("/adbd/restart")
    public AjaxResult<List<AiboxAdbdRestartResultVO>> restartAiboxAdbd(@Valid @RequestBody AiboxAdbdRestartReq req) {
        if (CollUtil.isEmpty(req.getDeviceIds()) && CollUtil.isEmpty(req.getDeviceIps())) {
            return AjaxResult.error("设备ID与设备IP不能同时为空");
        }
        String sharedReject = rejectSharedDeviceIds(req.getDeviceIds());
        if (sharedReject != null) {
            return AjaxResult.error(sharedReject);
        }
        logger.info("开始重启 AIBOX 容器 adbd（5555）：{}", JSON.toJSONString(req));
        List<AiboxAdbdRestartResultVO> results = mobileDeviceService.restartAiboxAdbd(req.getDeviceIds(), req.getDeviceIps());
        logger.info("AIBOX 容器 adbd 重启结束：{}", JSON.toJSONString(results));
        return AjaxResult.success(results);
    }

    /**
     * 获取应用列表
     *
     * @param deviceName 设备地址(格式 ip:port，如 172.25.14.2:5555)
     * @return 应用信息列表
     * @throws IOException IO异常
     * @throws InterruptedException 中断异常
     */
    @GetMapping("/appList/{deviceName}")
    public AjaxResult<List<ApkInfoResp>> appList(@PathVariable("deviceName") String deviceName) throws IOException, InterruptedException {

        logger.info("获取应用列表 : {}", deviceName);
        if (!NetUtil.isOpen(NetUtil.createAddress(deviceName, 5555), 1000)) {
            logger.info("{}, 网络或端口不通，请排查", deviceName);
            return AjaxResult.success();
        }
        String prot = appService.buildAndInitDefaultApp(deviceName);
        List<AppInfo> appInfos;
        try {
            appInfos = deviceAppClient.getAppInfos(deviceName, prot);
        }catch (Exception e) {
            logger.error(e.getMessage());
            return AjaxResult.success(); /*AjaxResult.error("请开启无障碍权限");*/
        }

        // 查出用户安装的应用，不包含系统应用
        logger.info("查看设备中所有应用");

        if (CollUtil.isEmpty(appInfos)) {
            logger.warn(" adb 返回的清单列表为空");
            return AjaxResult.success();
        }
        List<ApkInfoResp> apkInfos = new ArrayList<>();
        for (AppInfo packageInfo : appInfos) {
            Object cacheObj = redisTemplate.opsForValue().get(CACHE_PREFIX + packageInfo.getPackageName());
            if (Objects.nonNull(cacheObj)) {
                logger.info("优先查询缓存,若存在则不再重新解析 apk：{}", CACHE_PREFIX + packageInfo.getPackageName());
                ApkInfoResp cacheApkInfo;
                if (cacheObj instanceof ApkInfoResp) {
                    cacheApkInfo = (ApkInfoResp) cacheObj;
                } else {
                    String jsonStr = JSON.toJSONString(cacheObj);
                    cacheApkInfo = JSON.parseObject(jsonStr, ApkInfoResp.class);
                }
                apkInfos.add(cacheApkInfo);
                continue;
            }
            // 请求 deviceIp:8080/app/infos
            logger.info("优先查询缓存，若存在则不再重新解析 apk");
            ApkInfoResp apkInfoResp = new ApkInfoResp();
            apkInfoResp.setApkName(packageInfo.getAppName());
            apkInfoResp.setPackageName(packageInfo.getPackageName());
            apkInfoResp.setActivityName(packageInfo.getMainActivityCls());
            apkInfoResp.setLogo(packageInfo.getIcon());
            apkInfos.add(apkInfoResp);
            redisTemplate.opsForValue().set(CACHE_PREFIX + packageInfo.getPackageName(), apkInfoResp);
        }
        return AjaxResult.success(apkInfos);
    }


    /**
     * 打开应用
     *
     * @param openAppReq 打开应用请求参数
     * @return 操作结果
     * @throws IOException IO异常
     * @throws InterruptedException 中断异常
     */
    @PostMapping("/openApp")
    public AjaxResult openApp(@Valid @RequestBody OpenAppReq openAppReq) throws IOException, InterruptedException {

        List<String> deviceNames = openAppReq.getDeviceNames();

        for (String deviceName : deviceNames) {

            ExecResult openAppResult = ExecLocal.execCommand(new AppOpenCmd(deviceName, openAppReq.getPackageName(), openAppReq.getActivityName()));

            if (!openAppResult.getStates()) {
                logger.error("设备[{}]启动应用[{}]时发生异常,package:[{}]", deviceName, openAppReq.getActivityName(), openAppReq.getPackageName());
                logger.error("失败原因:{}", openAppResult.getResult());
            }
        }

        return  AjaxResult.success("正在打开");
    }

    /**
     * 返回上一步
     *
     * @param gobackReq 返回上一步请求参数
     * @return 操作结果
     * @throws IOException IO异常
     * @throws InterruptedException 中断异常
     */
    @PostMapping("/goBack")
    public AjaxResult goBack(@Valid @RequestBody GoBackReq gobackReq) throws IOException, InterruptedException {

        List<String> deviceNames = gobackReq.getDeviceNames();

        for (String deviceName : deviceNames) {

            ExecResult openAppResult = ExecLocal.execCommand(new GoBackCmd(deviceName));

            if (!openAppResult.getStates()) {
                logger.error("设备[{}]返回上一步失败", deviceName);
                logger.error("失败原因:{}", openAppResult.getResult());
            }
        }

        return  AjaxResult.success("返回上一步");
    }

    /**
     * 回到主页面
     *
     * @param goHomeReq 回到主页面请求参数
     * @return 操作结果
     * @throws IOException IO异常
     * @throws InterruptedException 中断异常
     */
    @PostMapping("/goHome")
    public AjaxResult goHome(@Valid @RequestBody GoHomeReq goHomeReq) throws IOException, InterruptedException {

        List<String> deviceNames = goHomeReq.getDeviceNames();

        for (String deviceName : deviceNames) {

            ExecResult openAppResult = ExecLocal.execCommand(new GoHomeCmd(deviceName));

            if (!openAppResult.getStates()) {
                logger.error("设备[{}]回到主页面失败", deviceName);
                logger.error("失败原因:{}", openAppResult.getResult());
            }
        }

        return  AjaxResult.success("回到主页面");
    }

    /**
     * 打开多任务窗口
     *
     * @param multitask 打开多任务窗口请求参数
     * @return 操作结果
     * @throws IOException IO异常
     * @throws InterruptedException 中断异常
     */
    @PostMapping("/multitask")
    public AjaxResult multitask(@Valid @RequestBody MultitaskReq multitask) throws IOException, InterruptedException {

        List<String> deviceNames = multitask.getDeviceNames();

        for (String deviceName : deviceNames) {

            ExecResult openAppResult = ExecLocal.execCommand(new GoMultitaskCmd(deviceName));

            if (!openAppResult.getStates()) {
                logger.error("设备[{}]打开多任务窗口失败", deviceName);
                logger.error("失败原因:{}", openAppResult.getResult());
            }
        }

        return  AjaxResult.success("打开多任务窗口");
    }

    /**
     * 清理加速
     *
     * @param clearSpeed 清理加速请求参数
     * @return 操作结果
     * @throws IOException IO异常
     * @throws InterruptedException 中断异常
     */
    @PostMapping("/clearSpeed")
    public AjaxResult clearSpeed(@Valid @RequestBody ClearSpeedReq clearSpeed) throws IOException, InterruptedException {

        List<String> deviceNames = clearSpeed.getDeviceNames();

        logger.info("正在这几台设备清理加速，请稍后...{}", deviceNames);

        for (String deviceName : deviceNames) {

            ExecResult activityApps = ExecLocal.execCommand(new DumpsysActivityCmd(deviceName));
            if (!activityApps.getStates()) {
                logger.warn("查询设备[{}]后台任务失败", deviceName);
                continue;
            }
            List<String> activities = activityApps.getLineResult();
            if (CollUtil.isEmpty(activities)) {
                logger.warn("设备[{}]后台没有正在运行的任务", deviceName);
                continue;
            }
            for (String activity : activities) {
                logger.info("设备[{}]中活跃的应用[{}]", deviceName, activity);
                if (StrUtil.contains(activity, "null")) {
                    logger.info("跳过空包：[{}]", activity);
                    continue;
                }
                String packageName = activity.split(StrUtil.COLON)[1];
                ExecResult appStopForce = ExecLocal.execCommand(new AppStopForceCmd(deviceName, packageName));

                if (!appStopForce.getStates()) {
                    logger.error("设备[{}]中的应用任务[{}]强制关闭失败", deviceName, packageName);
                    logger.error("失败原因:{}", appStopForce.getResult());
                }

                ExecResult openAppResult = ExecLocal.execCommand(new ClearSystemCacheCmd(deviceName, packageName));
                if (!openAppResult.getStates()) {
                    logger.error("设备[{}]中的应用任务[{}]清理加速失败", deviceName, packageName);
                    logger.error("失败原因:{}", openAppResult.getResult());
                }
            }

            logger.info("清理加速完成，回到主页面");

            ExecLocal.execCommand(new GoHomeCmd(deviceName));

        }

        return  AjaxResult.success("清理加速");
    }

    /**
     * 获取绑定设备
     *
     * @param unusedMobileDTO 未使用设备查询请求参数
     * @return 未绑定设备列表
     */
    @GetMapping("/unused/get")
    public AjaxResult<Page<GetUnusedMobileResp>> unused(GetUnusedMobileDTO unusedMobileDTO) {
        logger.info("开始获取未使用的设备信息");
        ApplicationManagementVO app = appService.getAppById(unusedMobileDTO.getAppId());
        if (null == app)  AjaxResult.error("应用不存在");
        SelectUnusedDeviceParam copy = PropertyUtils.copy(unusedMobileDTO, SelectUnusedDeviceParam.class);
        LoginUser loginUser = SecurityUtils.getLoginUser();
        if (StrUtil.isNotBlank(app.getApplicationName())) {
            copy.setAppType(app.getApplicationName().toUpperCase(Locale.ROOT));
        }
        copy.setUserId(loginUser.getUserId().toString()).setIsAdmin(loginUser.isAdmin());
        Page<PageUnusedDeviceDTO> pageServiceResponse = mobileDeviceService.selectUnusedMobile(copy);
        Page<GetUnusedMobileResp> bean = PropertyUtils.toBean(pageServiceResponse, GetUnusedMobileResp.class);
        logger.info("JSON: [{}]", JSON.toJSONString(bean));
        Page<GetUnusedMobileResp> result = new Page<>();
        result.setRecords(bean.getRecords());
        result.setTotal(bean.getTotal());
        return AjaxResult.success(result);
    }

    /**
     * 查看单个设备下是否在执行任务
     *
     * @param deviceId 设备ID
     * @return 检查结果
     */
    @GetMapping("/open/{deviceId}")
    @PreAuthorize("@deviceTaskCacheAspect.deviceInUsedCheck(#deviceId)")
    public AjaxResult opeDeviceCheck(@PathVariable("deviceId") String deviceId) {
        return  AjaxResult.success(Boolean.TRUE);
    }


    /**
     * 刷新设备投屏
     *
     * @param screenReq 刷新服务入参
     * @return data 为 {@code Map<设备ID(String), 本次投屏使用的 deviceIp>}，AIBOX_L02 同步校正后的最新 IP 在此处返回给前端使用
     */
    @PutMapping("/refresh")
    public AjaxResult refresh(@Valid @RequestBody RefreshScreenReq screenReq) {
        logger.info("开始重启设备投屏服务：{}", JSON.toJSONString(screenReq));
        String sharedReject = rejectSharedDeviceIds(screenReq.getDeviceIds());
        if (sharedReject != null) {
            return AjaxResult.error(sharedReject);
        }
        Map<String, String> deviceIpMap = mobileDeviceService.refreshScreen(screenReq.getDeviceIds(), screenReq.getIsRestart());
        if (deviceIpMap == null) {
            logger.error("服务重启失败");
            return AjaxResult.error();
        }
        logger.info("重启设备投屏服务结束，deviceIpMap={}", JSON.toJSONString(deviceIpMap));
        return AjaxResult.success(deviceIpMap);
    }

    /**
     * 获取设备详情
     *
     * @param deviceId 设备ID
     * @return 设备详情
     */
    @GetMapping("/detail/{deviceId}")
    public AjaxResult detail(@PathVariable("deviceId") String deviceId) {

        Page<PageMobileDeviceDTO> page = new Page<>(1, 1);
        SelectMobileListPageParam pageParam = new SelectMobileListPageParam();
        pageParam.setDeviceIds(Collections.singletonList(String.valueOf(deviceId)));
        IPage<PageMobileDeviceDTO> pageMobileDeviceDTOPage = mobileDeviceService.selectMobilePage(page, pageParam);
        if (!pageMobileDeviceDTOPage.getRecords().isEmpty()) {
            PageMobileDeviceDTO dto = pageMobileDeviceDTOPage.getRecords().get(0);
            dto.setWorkState(resolveDeviceWorkState(deviceId));
            return  AjaxResult.success(dto);
        }
        return  AjaxResult.success();
    }

    /**
     * 设备开关机实时状态（只读，供前端轮询）。
     * <p>
     * 解决的问题：AIBOX 容器冷启动慢，开关机请求可能阻塞数十秒，期间 DB 的
     * {@code device_status} 仍是旧值，前端只能一直显示投屏加载中，用户无法判断
     * 盒子是否真的在启动，于是反复点击加重盒子负担。
     * <p>
     * 本接口把 Redis 里的开关机中间态与 DB 状态合并返回：
     * <ul>
     *     <li>有中间态 → {@code powerState=STARTING/STOPPING}、{@code inProgress=true}、
     *         带 {@code elapsedSeconds}，前端可显示"开机中 12s"</li>
     *     <li>超过 {@code overtime} 阈值 → {@code overtime=true}，前端提示"启动较慢，请稍候"，
     *         而不是让用户误以为失败</li>
     *     <li>无中间态 → 回落 DB 状态（ONLINE/OFFLINE）</li>
     * </ul>
     * 只读 Redis + DB，不访问盒子，可安全高频轮询。
     *
     * @param deviceIds 设备 ID 列表，支持 {@code ?deviceIds=1,2,3} 或 {@code ?deviceIds=1&deviceIds=2}
     * @return 每台设备的实时电源状态；不存在的设备 ID 直接跳过
     */
    @GetMapping("/power-status")
    public AjaxResult<List<DevicePowerStatusVO>> powerStatus(
            @RequestParam(value = "deviceIds", required = false) List<String> deviceIds) {
        if (CollUtil.isEmpty(deviceIds)) {
            return AjaxResult.success(Collections.emptyList());
        }
        // 超过该秒数仍未结束，视为"比预期慢"（容器冷启动通常 30~60s）
        final long overtimeSeconds = 180L;

        List<Long> ids = new ArrayList<>(deviceIds.size());
        for (String deviceId : deviceIds) {
            try {
                ids.add(Long.valueOf(deviceId));
            } catch (Exception e) {
                logger.warn("power-status 忽略非法 deviceId: {}", deviceId);
            }
        }
        if (ids.isEmpty()) {
            return AjaxResult.success(Collections.emptyList());
        }

        Map<Long, String> dbStatusMap = new HashMap<>();
        for (MobileDevice device : mobileDeviceService.listByIds(ids)) {
            dbStatusMap.put(device.getId(), device.getDeviceStatus());
        }

        List<DevicePowerStatusVO> result = new ArrayList<>(ids.size());
        for (Long id : ids) {
            String dbStatus = dbStatusMap.get(id);
            if (dbStatus == null) {
                // 设备不存在（已删除 / 非法 ID），跳过而不是返回误导性的 OFFLINE
                continue;
            }
            DevicePowerStatusVO vo = new DevicePowerStatusVO();
            vo.setDeviceId(String.valueOf(id));
            vo.setDeviceStatus(dbStatus);
            PowerStateTracker.Progress progress = powerStateTracker.get(id);
            if (progress != null) {
                long elapsed = progress.elapsedSeconds();
                vo.setPowerState(progress.phase());
                vo.setInProgress(Boolean.TRUE);
                vo.setElapsedSeconds(elapsed);
                vo.setOvertime(elapsed >= overtimeSeconds);
            } else {
                vo.setPowerState(dbStatus);
                vo.setInProgress(Boolean.FALSE);
                vo.setOvertime(Boolean.FALSE);
            }
            result.add(vo);
        }
        return AjaxResult.success(result);
    }

    /**
     * 计算设备工作状态：检查 social_system_task_log 是否存在
     * task_status IN (BE_EXECUTED, IN_EXECUTION) 的任务，
     * 有则 busy，无则 idle。
     * <p>
     * 失败兜底返回 idle（不抛错阻断详情接口）。
     */
    private String resolveDeviceWorkState(String deviceId) {
        if (StrUtil.isBlank(deviceId)) {
            return "idle";
        }
        try {
            long active = systemTaskLogRepository.getService().count(
                    new LambdaQueryWrapper<SystemTaskLog>()
                            .eq(SystemTaskLog::getDeviceId, deviceId)
                            .in(SystemTaskLog::getTaskStatus,
                                    TaskStatusEnum.BE_EXECUTED,
                                    TaskStatusEnum.IN_EXECUTION));
            return active > 0 ? "busy" : "idle";
        } catch (Exception e) {
            logger.warn("查询设备工作状态异常, deviceId={}", deviceId, e);
            return "idle";
        }
    }

    /**
     * 把 SystemTaskLog.creatorId（String，MyBatis-Plus INSERT 自动填充）安全转换为 Long，
     * 作为任务终态通知的目标 userId。creatorId 为空或非数字时返回 null（通知链路会兜底跳过）。
     */
    private static Long parseCreatorId(String creatorId) {
        if (StrUtil.isBlank(creatorId)) {
            return null;
        }
        try {
            return Long.valueOf(creatorId);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * 查询风控设备数量
     *
     * @return 被风控标记为禁用（黑名单）的设备数量
     */
    @GetMapping("/risk/count")
    public AjaxResult<String> riskCount() {
        List<MobileDevice> mobileDevices = mobileDeviceService.listDevice();
        String count = "0";
        if (ObjectUtil.isNotEmpty(mobileDevices)) {
            List<Long> deviceIds = mobileDevices.stream().map(MobileDevice::getId).toList();
            List<Account> accounts = accountRepository.list(new LambdaQueryWrapper<Account>().in(Account::getDeviceId, deviceIds));
            if (ObjectUtil.isNotEmpty(accounts)) {
                List<Account> list = accounts.stream().filter(account -> RiskLevel.DISABLE.toString().equals(account.getRiskLevel())).toList();
                count = String.valueOf(list.size());
            }
        }
        return AjaxResult.success(null,count);
    }

    /**
     * 云机投屏连接凭证（单控 / 群控统一接口）。
     * <p>
     * 云机画面在云平台容器内，这里由后端向云平台申请一次性连接凭证并透传给前端，
     * 前端用 WebRTC SDK 建连；AK/SK 不会出现在响应里。凭证为一次性，断线重连需要重新申请。
     * <p>
     * 不传从控就是单控（{@code followerGroups} 为空数组），传了从控就是群控：
     * 主控走一路 WebRTC，从控按信令地址分组走纯 WebSocket 控制连接。
     * <p>
     * 云机没开机（已关机 / 已离线）不算错误：直接返回空凭证（{@code main} 为空），
     * 不抛异常。
     *
     * @param req 投屏连接凭证请求参数
     * @return 投屏连接凭证
     */
    @PostMapping({"/cloud/connection-ticket", "/cloud/connection-ticket/"})
    public AjaxResult<CloudScreenTicketVO> cloudConnectionTicket(@Valid @RequestBody CloudConnectionTicketReq req) {
        return AjaxResult.success(cloudPhoneScreenService.issueTicket(req.getDeviceIds(), req.getDurationMs()));
    }

    /**
     * 云机实时截图预览地址。
     * <p>
     * 返回的地址已包含令牌，前端直接 GET 取图；地址不要落库、不要打印日志。
     *
     * @param req 截图预览请求参数
     * @return 各云机的预览地址
     */
    @PostMapping({"/cloud/screenshot-token", "/cloud/screenshot-token/"})
    public AjaxResult<CloudPreviewVO> cloudScreenshotToken(@Valid @RequestBody CloudPreviewReq req) {
        return AjaxResult.success(cloudPhoneScreenService.issuePreview(req.getDeviceIds(), req.getDurationMs()));
    }

    /**
     * 云机截图并存进云机相册。
     * <p>
     * 平台的截图接口只把画面缓存到平台侧、给一个临时地址，云机本地并不落文件，
     * 相册里看不到；这个接口改为在云机里自己执行 {@code screencap}，
     * 把 PNG 写进 {@code /sdcard/DCIM/Camera} 并触发一次媒体扫描，
     * 相册应用就能刷出这张图。
     *
     * @param req 截图入相册请求参数
     * @return 每台云机的截图结果
     */
    @PostMapping({"/cloud/screenshot/album", "/cloud/screenshot/album/"})
    public AjaxResult<List<CloudAlbumScreenshotVO>> cloudAlbumScreenshot(
            @Valid @RequestBody CloudPhoneAlbumScreenshotReq req) {
        return AjaxResult.success(cloudPhoneAlbumScreenshotService.screenshot(req.getDeviceIds(),
                req.getDirectory(), req.getTimeoutMs()));
    }

    /**
     * 云机镜像列表。
     * <p>
     * 一键新机弹窗的「镜像」下拉框数据源，镜像用「名称 + 标签」引用，
     * 选中后把 {@code displayName}（形如 {@code gms:gms.A14.20261028.4}）
     * 原样回传给 {@code /mcc/api/device/new} 的 {@code image}。
     *
     * @return 镜像列表
     */
    @GetMapping({"/cloud/image/list", "/cloud/image/list/"})
    public AjaxResult<List<CloudImageVO>> cloudImageList() {
        return AjaxResult.success(cloudPhoneCatalogService.listImages());
    }

    /**
     * 云机品牌机型列表。
     * <p>
     * 一键新机弹窗的「品牌 / 机型」两级下拉框数据源：品牌是机型所属的品牌，
     * 机型带品牌机型编号，一键新机时把这个编号回传到 {@code category}。
     *
     * @param brand 品牌字典值，为空表示查全部品牌
     * @return 品牌机型列表
     */
    @GetMapping({"/cloud/model/list", "/cloud/model/list/"})
    public AjaxResult<List<CloudPhoneBrandVO>> cloudModelList(@RequestParam(required = false) String brand) {
        return AjaxResult.success(cloudPhoneCatalogService.listBrands(brand));
    }

    /**
     * 云机列表查询。
     * <p>
     * 由后端调用云 IaaS 开放平台的 {@code POST /open-api/phone/query}，
     * 返回当前租户的云机资产与最新运行画像：运行状态、在线状态、容器 IP、
     * 机型与镜像、CPU / 内存 / 存储 / 流量、前台应用等。
     * <p>
     * 请求体结构与平台接口完全一致：
     * <pre>
     * {
     *   "scroller": { "cursor": { "id": "7348591029384756" }, "size": 200 },
     *   "status": 2,
     *   "online": true,
     *   "boardCode": "B6AUNQXQYQMI"
     * }
     * </pre>
     * 平台是键集分页：首次查询 {@code scroller.cursor} 传 null，
     * 之后把响应里的 {@code nextCursor} 原样放进 {@code scroller.cursor} 继续拉下一批，
     * 筛选条件必须保持不变。
     * <p>
     * 结果里同时带上了本地的设备编号（{@code mobile_device.id}）与 ADB 连接地址：
     * 平台侧只有云机编号，业务侧的操作都认设备编号，这里把两边的编号对上，
     * 调用方不用再查一次设备表。
     * <p>
     * 平台 AK/SK 只在后端参与签名，不会出现在响应里。
     *
     * @param req 云机查询请求参数
     * @return 本批云机与下一页游标
     */
    @PostMapping({"/cloud/phone/query", "/cloud/phone/query/"})
    public AjaxResult<CloudPhoneQueryVO> cloudPhoneQuery(@RequestBody CloudPhoneQueryReq req) {
        CloudPhoneQueryReq.Scroller scroller = req.getScroller();
        return AjaxResult.success(cloudPhoneQueryService.query(
                scroller == null ? null : scroller.getCursor(),
                scroller == null ? null : scroller.getSize(),
                req.getStatus(),
                req.getPhoneType(),
                req.getOnline(),
                req.getBoardCode()));
    }

    /**
     * 云机执行脚本。
     * <p>
     * 由后端调用云 IaaS 开放平台的 {@code POST /open-api/phone/script}：
     * 平台给运行中的云机创建异步 Shell 脚本任务，受理后再轮询
     * {@code POST /open-api/task/info}，把脚本的退出码和输出一起返回。
     * <p>
     * 平台只认云机编号，这里对外统一用我们自己的设备编号
     * （{@code mobile_device.id}），后端负责换算成云机编号；
     * 不是云机的设备直接报错，不会提交给平台。
     * <p>
     * 平台侧规则：脚本最大 65536 字节、不能含 NUL；
     * {@code timeoutMs} 缺省 60000，到时限会强制终止脚本进程组（退出码 137）；
     * 只有退出码为 0 才算成功。脚本在云机里以 root 身份执行，不要在脚本里写密钥。
     *
     * @param req 脚本执行请求参数
     * @return 每台云机的任务信息，就是平台 {@code POST /open-api/task/info}
     *         返回的那条任务（状态、消息、退出码、输出、时间），另外带上我们的设备编号
     */
    @PostMapping({"/cloud/phone/script", "/cloud/phone/script/"})
    public AjaxResult<List<CloudScriptResultVO>> cloudPhoneScript(@Valid @RequestBody CloudPhoneScriptReq req) {
        return AjaxResult.success(cloudPhoneScriptService.execute(
                req.getDeviceIds(), req.getScript(), req.getTimeoutMs()));
    }

    /**
     * 查询云机脚本任务的执行结果。
     * <p>
     * 脚本执行接口会等任务跑完再返回，但如果脚本跑得比等待时间还长
     * （返回里带任务编号、提示「还没有结束」），用这个接口再查一次，
     * 对应平台的 {@code POST /open-api/task/info}。
     *
     * @param taskId 任务编号
     * @return 脚本执行结果（退出码、输出、成功与否）
     */
    @GetMapping({"/cloud/task/info", "/cloud/task/info/"})
    public AjaxResult<CloudScriptResultVO> cloudTaskInfo(@RequestParam(value = "taskId") String taskId) {
        return AjaxResult.success(cloudPhoneScriptService.queryTask(taskId));
    }

    /**
     * 上传文件到云机。
     * <p>
     * 完整闭环：文件先传进云平台的租户网盘（命中秒传时不用再传），
     * 再由平台把文件推进云机，返回每台云机的推送结果。
     * <p>
     * 平台只认云机编号，这里对外统一用我们自己的设备编号
     * （{@code mobile_device.id}）；不是云机的设备直接报错，不会提交给平台。
     * <p>
     * 平台侧规则：目标路径必须以 {@code /sdcard/} 开头，不能有空路径段、
     * 点路径段与控制字符；单次最多受理 100 台云机；推送是异步任务，
     * 受理后轮询 {@code POST /open-api/task/info} 才知道成没成。
     *
     * @param deviceIds   设备编号集合（mobile_device.id）
     * @param file        待上传的文件
     * @param destination 云机里的目标路径，缺省 {@code /sdcard/文件名}
     * @param tenantPath  平台租户网盘里的存放路径，缺省自动生成
     * @return 每台云机的推送结果
     */
    @PostMapping({"/cloud/phone/file/upload", "/cloud/phone/file/upload/"})
    public AjaxResult<List<CloudFilePushResultVO>> cloudPhoneFileUpload(
            @RequestParam("deviceIds") List<String> deviceIds,
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "destination", required = false) String destination,
            @RequestParam(value = "tenantPath", required = false) String tenantPath) {
        return AjaxResult.success(cloudFilePushService.uploadAndPush(deviceIds, file, destination, tenantPath));
    }

    /**
     * 把平台上已有的文件推送到云机（不重复上传）。
     * <p>
     * 文件来源三选一：租户文件编号（{@code fileTid}）、租户网盘路径
     * （{@code tenantPath}）、公网可下载地址（{@code url}），
     * 分别对应平台的 {@code /open-api/phone/file/push}、
     * {@code push-path}、{@code push-url}。
     *
     * @param req 推送请求参数
     * @return 每台云机的推送结果
     */
    @PostMapping({"/cloud/phone/file/push", "/cloud/phone/file/push/"})
    public AjaxResult<List<CloudFilePushResultVO>> cloudPhoneFilePush(@Valid @RequestBody CloudPhoneFilePushReq req) {
        return AjaxResult.success(cloudFilePushService.pushExisting(req.getDeviceIds(), req.getFileTid(),
                req.getTenantPath(), req.getUrl(), req.getDestination()));
    }

    /**
     * 删除云机里的文件。
     * <p>
     * 走平台的 {@code /open-api/phone/file/delete}：每台云机一个删除任务，
     * 删完会核验文件确实不存在。只删普通文件，目录会被平台拒绝。
     *
     * @param req 删除请求参数
     * @return 每台云机的删除结果
     */
    @PostMapping({"/cloud/phone/file/delete", "/cloud/phone/file/delete/"})
    public AjaxResult<List<CloudFileDeleteResultVO>> cloudPhoneFileDelete(@Valid @RequestBody CloudPhoneFileDeleteReq req) {
        return AjaxResult.success(cloudFilePushService.deleteFiles(req.getDeviceIds(), req.getDestinations()));
    }

    /**
     * 查询云平台当前的 ADB 会话。
     * <p>
     * 租户的 ADB 并发额度有限（控制台顶部的「租户并发 5/5」就是这个额度），
     * 额度被残留会话占满时平台会返回 {@code HTTP 409 ADB 并发额度已用完}，
     * 之后怎么重试都建不出通道。这个接口把会话都列出来，
     * 让人看清<b>额度被谁占着</b>、哪几条是可以安全回收的残留
     * （{@code reclaimable=true} 表示传输离线、没人使用，可以回收）。
     *
     * @param phoneCode 云机业务编号，为空表示查全部
     * @return 会话列表
     */
    @GetMapping({"/cloud/adb/sessions", "/cloud/adb/sessions/"})
    public AjaxResult<List<CloudAdbSessionVO>> cloudAdbSessions(
            @RequestParam(value = "phoneCode", required = false) String phoneCode) {
        return AjaxResult.success(cloudAdbSessionViewService.listSessions(phoneCode));
    }

    /**
     * 回收没人使用的残留 ADB 会话，释放租户的并发额度。
     * <p>
     * 规则与保活任务内部一致：传输在线的（有人正用）不动、刚创建不久的不动，
     * 其余（离线且超过宽限期）才作废，避免把别的实例正在用的通道拆掉。
     *
     * @param phoneCode 云机业务编号，为空表示回收整个租户的
     * @return 回收掉的会话数量
     */
    @PostMapping({"/cloud/adb/sessions/cleanup", "/cloud/adb/sessions/cleanup/"})
    public AjaxResult<Map<String, Object>> cloudAdbSessionCleanup(
            @RequestParam(value = "phoneCode", required = false) String phoneCode) {
        int released = cloudAdbSessionViewService.reclaimStaleSessions(phoneCode);
        Map<String, Object> data = new HashMap<>();
        data.put("released", released);
        return AjaxResult.success(data);
    }
}

package cn.callfans.admin.social.controller.admin.account;

import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.commons.enums.BusinessCode;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.commons.utils.AccountOPTUtils;
import cn.callfans.commons.utils.EmptyUtil;
import cn.callfans.commons.utils.SecurityUtils;
import cn.callfans.framework.cache.RedisUtil;
import cn.callfans.framework.job.CallfansJobService;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.enums.DeviceStateEnum;
import cn.callfans.mobile.api.service.arm.IArmServerService;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.mobile.api.service.device.dto.BindingMobileDTO;
import cn.callfans.mobile.api.service.device.dto.PageMobileDeviceDTO;
import cn.callfans.mobile.api.service.device.param.BindingDeviceParam;
import cn.callfans.mobile.api.service.notice.INoticeCenterService;
import cn.callfans.mobile.api.service.notice.param.NoticeReportParam;
import org.springframework.beans.factory.ObjectProvider;
import cn.callfans.social.api.config.api.dataobject.BaseDTO;
import cn.callfans.social.api.config.api.dto.account.*;
import cn.callfans.social.api.config.api.dto.device.UnOrBindDeviceDTO;
import cn.callfans.social.api.config.api.dto.forest.body.JobResultBody;
import cn.callfans.social.api.config.api.dto.forest.body.RunJobBody;
import cn.callfans.social.api.config.api.dto.plan.PlanPageDTO;
import cn.callfans.social.api.config.api.entities.*;
import cn.callfans.social.api.config.api.enums.AppAreaEnum;
import cn.callfans.social.api.config.api.enums.AppTypeEnum;
import cn.callfans.social.api.config.api.enums.LoginStatusEnum;
import cn.callfans.social.api.config.api.enums.MobileTaskCategory;
import cn.callfans.social.api.config.api.enums.ProjectStatusEnum;
import cn.callfans.social.api.config.api.enums.RiskLevel;
import cn.callfans.social.api.config.api.repository.*;
import cn.callfans.social.api.config.api.service.IApplicationManagementService;
import cn.callfans.social.api.config.api.service.account.AccountAdminService;
import cn.callfans.social.api.config.api.service.datacenter.DataCenterCoreService;
import cn.callfans.social.api.config.api.vo.*;
import cn.callfans.social.api.config.api.vo.account.AccountBindDeviceVO;
import cn.callfans.social.api.config.api.vo.account.AccountDeviceAccountVO;
import cn.callfans.social.api.config.api.vo.account.AccountDeviceInfoVO;
import cn.callfans.social.api.config.api.vo.account.AccountNumVO;
import cn.callfans.social.api.config.api.vo.account.reverseVO;
import cn.callfans.social.api.config.api.vo.app.ApplicationManagementVO;
import cn.callfans.social.api.config.api.vo.plan.PlanPageVo;
import cn.callfans.social.api.config.server.event.AccountCollectionSwitchEvent;
import cn.callfans.social.api.config.server.event.DeviceAccountBoundEvent;
import cn.callfans.social.api.config.server.event.DeviceAccountUnboundEvent;
import cn.callfans.social.api.config.server.forest.RpaClient;
import cn.callfans.social.api.config.server.forest.vo.rpa.AccountInfoVo;
import cn.callfans.social.api.config.server.forest.vo.rpa.JobResultVo;
import cn.callfans.social.api.config.server.forest.vo.rpa.RunProcessVo;
import cn.callfans.social.api.config.server.listener.AccountExcelListener;
import cn.callfans.social.api.config.server.listener.excel.model.AccountExcelModel;
import cn.callfans.social.api.config.server.listener.excel.model.ExcelLineResult;
import cn.callfans.social.api.config.server.listener.excel.utils.ExcelUtil;
import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.io.resource.ResourceUtil;
import cn.hutool.core.lang.Validator;
import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.alibaba.excel.util.StringUtils;
import com.alibaba.fastjson.JSON;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.toolkit.ChainWrappers;
import com.gy.queue.DelayQueue;
import jakarta.annotation.Resource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.time.Duration;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 应用账号管理
 *
 * @author zhuyk
 * @since 2024-05-06
 */
@RestController
@RequestMapping("/social/account")
public class AccountController {

    private static final Logger log = LoggerFactory.getLogger(AccountController.class);

    /**
     * 按设备批量查询账号时 {@code deviceIds} 的单次上限（文档要求至少支持 200 个）
     */
    private static final int DEVICE_QUERY_MAX_SIZE = 200;

    @Resource
    private AccountAdminService accountAdminService;

    @Resource
    private ObjectProvider<INoticeCenterService> noticeCenterServiceProvider;
    @Resource
    private UploadRecordsRepository uploadMangerService;
    @Resource
    private AccountRepository accountRepository;
    @Resource
    private AccountSuiteRepository accountSuiteRepository;
    @Resource
    private IApplicationManagementService applicationManagementService;
    @Resource
    private AccountProfileRepository accountProfileRepository;

    @Resource
    private IArmServerService armServerService;

    @Resource
    private RpaClient rpaClient;

    @Resource
    private RedisUtil redisUtil;

    @Resource
    private IMobileDeviceService mobileDeviceService;

    @Resource
    private SystemPlanRepository planRepository;
    @Resource
    private SystemPlanRelRepository planRelRepository;

    @Resource
    private MeasurePointDataRepository measurePointDataRepository;

    @Resource
    private MeasureHotPostDataRepository measureHotPostDataRepository;

    @Resource
    private SystemTaskScheduleRepository taskScheduleRepository;

    @Resource
    private CallfansJobService callfansJobService;

    @Resource
    private MessageSource messageSource;
    @Resource
    private DataCenterCoreService dataCenterCoreService;
    @Resource
    private ApplicationEventPublisher eventPublisher;

    @Resource
    private MobileNetworkRepository mobileNetworkRepository;

    @Resource
    private MobileNetworkAssRepository mobileNetworkAssRepository;

    @Resource
    private MobileSuiteRepository suiteRepository;
    @Resource
    private DynamicFormRepository dynamicFormRepository;
    @Resource
    private ApplicationManagementRepository applicationManagementRepository;

    @Resource
    private DispatchDevicePoolRepository dispatchDevicePoolRepository;

    @Resource
    private DispatchProjectRepository dispatchProjectRepository;

    private DelayQueue<String> delayQueue = new DelayQueue<>(1024, true);
    private DelayQueue<String> delayQueueAsync = new DelayQueue<>(1024);

    /**
     * 通过 Excel 导入账号信息
     *
     * @param file 上传的 Excel 文件
     * @param appId 应用id
     * @return 导入结果
     */
    @PreAuthorize("@ss.hasPermi('account:import')")
    @PostMapping("/import/xlsx")
    public AjaxResult accountUploadForExcel(@RequestParam("file") MultipartFile file, @RequestParam(value = "appId") String appId) {
        log.info("开始导入社交媒体账号模板信息");
        if (StrUtil.isEmpty(appId)) {
            String message = messageSource.getMessage("account.import.app.id.required",
                    null, "应用ID不可为空", LocaleContextHolder.getLocale());
            return AjaxResult.error(message);
        }
        String originalFilename = file.getOriginalFilename();
        if (!Objects.requireNonNull(originalFilename).endsWith(".xlsx")) {
            log.info("上传文件格式错误");
            String message = messageSource.getMessage("account.import.file.format.error",
                    null, "上传文件格式错误", LocaleContextHolder.getLocale());
            return AjaxResult.error(BusinessCode.PARAM_MESSAGE_ERROR, message);
        }
        ApplicationManagement byId = applicationManagementService.getById(appId);
        if (Objects.isNull(byId)) {
            String message = messageSource.getMessage("account.import.app.not.exists",
                    null, "应用不存在", LocaleContextHolder.getLocale());
            return AjaxResult.error(message);
        }
        List<AccountDTO> dtos = new ArrayList<>();

        // 修改这部分：增加容错处理
        List<ExcelLineResult<AccountExcelModel>> resultList = null;
        try {
            resultList = ExcelUtil.read(file, AccountExcelModel.class, model -> {
                // 处理每一行数据的回调
            }, uploadMangerService, accountRepository, byId.getApplicationName());
        } catch (Exception e) {
            // 模板表头不对必须直接报错：宽松模式按列下标映射，缺列会静默错位（例如把「验证密钥」读成「设备IP」）
            if (AccountExcelListener.isHeaderMismatch(e)) {
                log.warn("账号导入模板表头不一致，拒绝导入: {}", e.getMessage());
                String message = messageSource.getMessage("account.import.file.format.error",
                        null, "上传文件格式错误", LocaleContextHolder.getLocale());
                return AjaxResult.error(BusinessCode.PARAM_MESSAGE_ERROR, message);
            }
            log.warn("Excel读取出现异常，尝试使用宽松模式读取: {}", e.getMessage());
        }

        // 如果标准读取失败，尝试其他方式读取
        if (null == resultList) {
            // 尝试不进行严格表头校验的方式
            try {
                // 这里可能需要修改ExcelUtil类或创建一个新的读取方法
                resultList = ExcelUtil.readWithoutHeaderValidation(file, AccountExcelModel.class, model -> {
                    // 处理每一行数据的回调
                }, uploadMangerService, accountRepository, byId.getApplicationName());

                if (resultList == null || resultList.isEmpty()) {
                    String message = messageSource.getMessage("account.import.no.valid.data",
                            null, "文件中没有有效的数据", LocaleContextHolder.getLocale());
                    return AjaxResult.error(BusinessCode.INVALIDAT_DATA, message);
                }
            } catch (Exception ex) {
                log.error("Excel文件读取失败", ex);
                String message = messageSource.getMessage("account.import.file.read.error",
                        null, "文件读取失败，请确认文件格式正确", LocaleContextHolder.getLocale());
                return AjaxResult.error(BusinessCode.INVALIDAT_DATA, message);
            }
        }

        // 检查target中是否有重复的设备序号和设备IP
        checkDuplicateDeviceIdxAndIp(resultList);

        // 新增：检查账号重复和 IP 格式校验
        checkDuplicateAccountAndValidateIp(resultList);

        for (ExcelLineResult<AccountExcelModel> model : resultList) {
            log.info("即将落库账号数据：{}", JSON.toJSONString(model));
            if (StrUtil.isNotBlank(model.getBizError()) || !model.getState()) continue;
            if (StrUtil.isNotBlank(model.getTarget().getNickName()) && model.getTarget().getNickName().contains("example")) continue;
            AccountExcelModel target = model.getTarget();
            AccountDTO dto = new AccountDTO();
            dto.setId(IdUtil.getSnowflakeNextId());
            dto.setTwiceCheck(target.getTwiceCheck());
            dto.setRemark(target.getRemark());
            dto.setVerifiedKey(target.getVerifiedKey());
            dto.setVerifiedLink(target.getVerifiedLink());
            dto.setArea(target.getArea());
            dto.setNickName(target.getNickName());
            dto.setAppAccount(target.getAccount());
            dto.setAccountPasswd(target.getAccountPasswd());
            dto.setAppId(byId.getId());
            dto.setAppName(byId.getApplicationName());
            dto.setEmailAddr(target.getEmailAddr());
            dto.setEmailPasswd(target.getEmailPasswd());
            if (AppTypeEnum.YOUTUBE.name().equals(dto.getAppName()) &&
                    StringUtils.isEmpty(dto.getAccountPasswd()) && StringUtils.isEmpty(dto.getAppAccount())) {
                // youtube 账号及密码可为空，若为空则赋值邮箱名和密码
                dto.setAppAccount(dto.getEmailAddr());
                dto.setAccountPasswd(dto.getEmailPasswd());
            }
            dto.setCreatorId(SecurityUtils.getUserId().toString());
            dto.setUpdatorId(dto.getCreatorId());
            dto.setLoginStatus(LoginStatusEnum.NOT_LOGIN);
//            if (StrUtil.isNotBlank(dto.getDeviceIdx()) && dtos.stream().anyMatch(entity -> StrUtil.isNotBlank(entity.getDeviceIdx())
//                    && entity.getDeviceIdx().equals(dto.getDeviceIdx()))) {
//            } /*else if (StrUtil.isNotBlank(target.getDeviceIdx())) {*/
                // 优先通过设备序号查找设备
//                MobileDevice device = mobileDeviceService.getDeviceByDeviceIdx(BindingMobileDTO.builder()
//                        .deviceIdx(target.getDeviceIdx()).deviceNo(target.getDeviceIdx()).build());
//                if (Objects.nonNull(device)) {
//                    if (StrUtil.isNotBlank(target.getDeviceIp())) {
//                        if (!device.getDeviceIp().equals(target.getDeviceIp())) {
//                            String message = messageSource.getMessage("account.import.device.ip.inconsistent",
//                                    new Object[]{target.getDeviceIp(), device.getDeviceIp()},
//                                    "设备IP" + target.getDeviceIp() + "与设备序号对应的设备IP" + device.getDeviceIp() + "不一致",
//                                    LocaleContextHolder.getLocale());
//                            throw new BusinessException(message);
//                        }
//                        // 检查该设备IP是否已在当前导入列表中使用
//                        String deviceIp = device.getDeviceIp();
//                        boolean ipAlreadyUsed = dtos.stream()
//                                .anyMatch(x -> StrUtil.isNotBlank(x.getDeviceIp()) && x.getDeviceIp().equals(deviceIp));
//                        if (ipAlreadyUsed) {
//                            String message = messageSource.getMessage("account.import.device.ip.already.used",
//                                    new Object[]{deviceIp},
//                                    "设备IP " + deviceIp + " 在当前导入过程中已被其他账号使用",
//                                    LocaleContextHolder.getLocale());
//                            throw new BusinessException(message);
//                        }
//                    }
//                    dto.setDeviceId(device.getId().toString());
//                    dto.setDeviceIp(device.getDeviceIp());
//                    dto.setDevicePort(device.getDevicePort());
//                    dto.setNodeIp(device.getNodeIp());
//                    dto.setArmId(device.getArmId().toString());
//                    dto.setNodeId(device.getNodeId());
//                    BindingMobileDTO bindingMobileDTO = mobileDeviceService.bindingByDeviceId(BindingDeviceParam.builder()
//                            .accountId(dto.getAppAccount()).appId(dto.getAppId()).appType(dto.getAppName()).deviceId(dto.getDeviceId()).build());
//                    if (Objects.nonNull(bindingMobileDTO)) {
//                        Account oldOne = accountRepository.getOne(Wrappers.lambdaQuery(Account.class).eq(Account::getDeviceId, dto.getDeviceId())
//                                .eq(Account::getAppName, dto.getAppName()));
//                        if (Objects.nonNull(oldOne)) {
////                            accountRepository.unbindAccount(oldOne);
//                            String message = messageSource.getMessage("account.import.device.already.bound",
//                                    new Object[]{device.getDeviceIp()},
//                                    "该设备" + device.getDeviceIp() + "已绑定账号",
//                                    LocaleContextHolder.getLocale());
//                            throw new BusinessException(message);
//                        }
//                    }
//                }
            /*}*/ if (StrUtil.isNotBlank(target.getDeviceIp())) {
                // 检查该设备IP是否已在当前导入列表中使用
                boolean ipAlreadyUsed = dtos.stream()
                        .anyMatch(x -> StrUtil.isNotBlank(x.getDeviceIp()) && x.getDeviceIp().equals(target.getDeviceIp()));
                if (ipAlreadyUsed) {
                    String message = messageSource.getMessage("account.import.device.ip.already.used",
                            new Object[]{target.getDeviceIp()},
                            "设备IP " + target.getDeviceIp() + " 在当前导入过程中已被其他账号使用",
                            LocaleContextHolder.getLocale());
                    throw new BusinessException(message);
                }

                // 如果没有设备序号但有设备IP，则通过设备IP查找设备
                MobileDevice device = mobileDeviceService.getDeviceByIp(target.getDeviceIp());
                if (Objects.nonNull(device)) {
                    dto.setDeviceId(device.getId().toString());
                    dto.setDeviceIp(device.getDeviceIp());
                    dto.setDevicePort(device.getDevicePort());
                    dto.setDeviceIdx(device.getDeviceIdx());
                    dto.setNodeIp(device.getNodeIp());
                    dto.setArmId(device.getArmId().toString());
                    dto.setNodeId(device.getNodeId());
                    BindingMobileDTO bindingMobileDTO = mobileDeviceService.bindingByDeviceId(BindingDeviceParam.builder()
                            .accountId(dto.getAppAccount()).appId(dto.getAppId()).appType(dto.getAppName()).deviceId(dto.getDeviceId()).build());
                    if (Objects.nonNull(bindingMobileDTO)) {
                        Account oldOne = accountRepository.getOne(Wrappers.lambdaQuery(Account.class).eq(Account::getDeviceId, dto.getDeviceId())
                                .eq(Account::getAppName, dto.getAppName()));
                        if (Objects.nonNull(oldOne)) {
                            String message = messageSource.getMessage("account.import.device.already.bound",
                                    new Object[]{device.getDeviceIp()},
                                    "该设备" + device.getDeviceIp() + "已绑定账号",
                                    LocaleContextHolder.getLocale());
                            throw new BusinessException(message);
                        }
                    }
                } else {
                    String message = messageSource.getMessage("account.import.device.ip.not.exists",
                            new Object[]{target.getDeviceIp()},
                            "设备" + target.getDeviceIp() + "不存在,请检查后重试",
                            LocaleContextHolder.getLocale());
                    throw new BusinessException(message);
                }
            }
            // 修改结束
            dtos.add(dto);
        }
        if (!dtos.isEmpty() && accountAdminService.accountUpload(dtos)) {
            log.info("账号批量保存完毕");
//            accountAdminService.delayQueue(dtos);
            dtos.forEach(dto -> {
                // 发布设备绑定事件，触发重启任务创建
                eventPublisher.publishEvent(new DeviceAccountBoundEvent(dto.getDeviceId(), dto.getId().toString(), dto.getDeviceIp()));
            });
        }
        List<String> list = resultList.stream().map(ExcelLineResult::getBizError).filter(StrUtil::isNotBlank).toList();
        reportBatchImport(dtos.size(), list.size());
        if (!list.isEmpty()) {
            log.info("发现错误信息，errorMsg:{}", JSON.toJSONString(list));
            String message = messageSource.getMessage("account.import.ignored.duplicate.count",
                    new Object[]{list.size()},
                    LocaleContextHolder.getLocale());
            return AjaxResult.success(message, null);
        }
        return AjaxResult.success();
    }

    private void reportBatchImport(int count, int failCount) {
        try {
            Long userId = SecurityUtils.getUserId();
            String uid = userId == null ? "1" : String.valueOf(userId);
            boolean partial = failCount > 0;
            NoticeReportParam param = new NoticeReportParam();
            String batchId = java.util.UUID.randomUUID().toString();
            param.setEventId("n6-import-" + batchId);
            param.setNoticeType("N6");
            param.setPhase("open");
            param.setStage(partial ? 3 : 2);
            param.setLevel(partial ? "AMBER" : "NEUTRAL");
            param.setTitle(partial ? "账号批量导入完成，" + failCount + " 个失败" : "账号批量导入完成");
            param.setImpactText("成功导入 " + count + " 个账号"
                    + (partial ? "，失败 " + failCount + " 个" : ""));
            param.setActionText(partial ? "查看失败清单" : "查看账号");
            param.setBizType("batch");
            param.setBizId(batchId);
            param.setAggregationKey("N6:batch:BATCH_IMPORT:" + batchId);
            param.setReasonCode(partial ? "BATCH_PARTIAL_FAILED" : "BATCH_FINISHED");
            param.setBizLink("/Account");
            param.setBadge(partial);
            param.setTargetUserIds(List.of(uid));
            noticeCenterServiceProvider.getObject().report(param);
        } catch (Exception e) {
            log.warn("N6 批量导入完成通知失败", e);
        }
    }


    /**
     * 检查账号重复和 IP 格式校验
     *
     * @param resultList Excel 解析结果列表
     */
    private void checkDuplicateAccountAndValidateIp(List<ExcelLineResult<AccountExcelModel>> resultList) {
        // 用于检测账号重复的 Map，key 为账号，value 为首次出现的行号
        Map<String, Integer> accountLineMap = new HashMap<>();

        // IP 正则表达式（IPv4）
        Pattern ipPattern = Pattern.compile("^((25[0-5]|2[0-4][0-9]|[01]?[0-9][0-9]?)\\.){3}(25[0-5]|2[0-4][0-9]|[01]?[0-9][0-9]?)$");

        // 字段长度限制定义
        final int ACCOUNT_MAX_LENGTH = 100;
        final int ACCOUNT_PASSWD_MAX_LENGTH = 100;
        final int EMAIL_ADDR_MAX_LENGTH = 100;
        final int EMAIL_PASSWD_MAX_LENGTH = 100;
        final int VERIFIED_LINK_MAX_LENGTH = 380;
        final int VERIFIED_KEY_MAX_LENGTH = 255;
        final int TWICE_CHECK_MAX_LENGTH = 80;

        // 收集所有待导入的账号，用于批量查询数据库中是否已存在
        Set<String> importAccounts = new HashSet<>();
        for (ExcelLineResult<AccountExcelModel> model : resultList) {
            if (StrUtil.isNotBlank(model.getBizError()) || !model.getState()) continue;
            if (StrUtil.isNotBlank(model.getTarget().getNickName()) && model.getTarget().getNickName().contains("example")) continue;
            if (StrUtil.isNotBlank(model.getTarget().getAccount())) {
                importAccounts.add(model.getTarget().getAccount());
            }
        }

        // 批量查询数据库中已存在的账号
        Set<String> existingAccounts = new HashSet<>();
        if (!importAccounts.isEmpty()) {
            List<Account> existingAccountList = accountRepository.list(
                    Wrappers.lambdaQuery(Account.class).in(Account::getAppAccount, importAccounts)
            );
            existingAccounts = existingAccountList.stream()
                    .map(Account::getAppAccount)
                    .collect(Collectors.toSet());
        }

        // 遍历所有有效数据行
        for (int i = 0; i < resultList.size(); i++) {
            ExcelLineResult<AccountExcelModel> model = resultList.get(i);
            if (StrUtil.isNotBlank(model.getBizError()) || !model.getState()) continue;
            if (StrUtil.isNotBlank(model.getTarget().getNickName()) && model.getTarget().getNickName().contains("example:")) continue;
            AccountExcelModel target = model.getTarget();
            int lineNum = i + 2; // 行号从 2 开始（第 1 行是表头）

            // 检查字段长度和必填项
            checkFieldLength(target, lineNum, ACCOUNT_MAX_LENGTH, ACCOUNT_PASSWD_MAX_LENGTH,
                    EMAIL_ADDR_MAX_LENGTH, EMAIL_PASSWD_MAX_LENGTH,
                    VERIFIED_LINK_MAX_LENGTH, VERIFIED_KEY_MAX_LENGTH, TWICE_CHECK_MAX_LENGTH);

            // 检查账号是否与已处理的行重复，或数据库中已存在
            if (StrUtil.isNotBlank(target.getAccount())) {
                String account = target.getAccount();

                // 检查数据库中是否已存在
                if (existingAccounts.contains(account)) {
                    String message = messageSource.getMessage("account.import.account.already.exists",
                            new Object[]{lineNum, account},
                            LocaleContextHolder.getLocale());
                    throw new BusinessException(message);
                }

                // 检查 Excel 内部是否重复
                Integer firstLineNum = accountLineMap.get(account);
                if (firstLineNum != null) {
                    String message = messageSource.getMessage("account.import.duplicate.account",
                            new Object[]{lineNum, account, firstLineNum},
                            LocaleContextHolder.getLocale());
                    throw new BusinessException(message);
                }
                accountLineMap.put(account, lineNum);
            }

            // 校验设备 IP 格式
            if (StrUtil.isNotBlank(target.getDeviceIp())) {
                if (!ipPattern.matcher(target.getDeviceIp()).matches()) {
                    String message = String.format("第%d 行的设备 IP 格式不正确：%s", lineNum, target.getDeviceIp());
                    throw new BusinessException(message);
                }
            }
        }
    }

    /**
     * 检查字段长度和必填项
     *
     * @param target                 目标数据
     * @param lineNum                行号
     * @param accountMaxLength       账号最大长度
     * @param accountPasswdMaxLength 账号密码最大长度
     * @param emailAddrMaxLength     邮箱地址最大长度
     * @param emailPasswdMaxLength   邮箱密码最大长度
     * @param verifiedLinkMaxLength  验证连接最大长度
     * @param verifiedKeyMaxLength   验证密钥最大长度
     * @param twiceCheckMaxLength    二次验证最大长度
     */
    private void checkFieldLength(AccountExcelModel target, int lineNum,
                                  int accountMaxLength, int accountPasswdMaxLength,
                                  int emailAddrMaxLength, int emailPasswdMaxLength,
                                  int verifiedLinkMaxLength, int verifiedKeyMaxLength,
                                  int twiceCheckMaxLength) {
        // 检查账号字段长度
        if (StrUtil.isNotBlank(target.getAccount()) && target.getAccount().length() > accountMaxLength) {
            String message = String.format("第%d 行：账号字段输入长度超出最大限制%d个字符（当前：%d）",
                    lineNum, accountMaxLength, target.getAccount().length());
            throw new BusinessException(message);
        }

        // 检查账号密码字段长度
        if (StrUtil.isNotBlank(target.getAccountPasswd()) && target.getAccountPasswd().length() > accountPasswdMaxLength) {
            String message = String.format("第%d 行：账号密码字段输入长度超出最大限制%d个字符（当前：%d）",
                    lineNum, accountPasswdMaxLength, target.getAccountPasswd().length());
            throw new BusinessException(message);
        }

        // 邮箱地址/邮箱密码非必填。
        if (StrUtil.isNotBlank(target.getEmailAddr()) && target.getEmailAddr().length() > emailAddrMaxLength) {
            String message = String.format("第%d 行：邮箱字段输入长度超出最大限制%d个字符（当前：%d）",
                    lineNum, emailAddrMaxLength, target.getEmailAddr().length());
            throw new BusinessException(message);
        }
        validateEmail(target.getEmailAddr(), "第" + lineNum + "行：");

        if (StrUtil.isNotBlank(target.getEmailPasswd()) && target.getEmailPasswd().length() > emailPasswdMaxLength) {
            String message = String.format("第%d 行：邮箱密码字段输入长度超出最大限制%d个字符（当前：%d）",
                    lineNum, emailPasswdMaxLength, target.getEmailPasswd().length());
            throw new BusinessException(message);
        }

        // 检查验证连接字段长度（DB: verified_link varchar(380)）
        if (StrUtil.isNotBlank(target.getVerifiedLink()) && target.getVerifiedLink().length() > verifiedLinkMaxLength) {
            String message = String.format("第%d 行：验证连接字段输入长度超出最大限制%d个字符（当前：%d）",
                    lineNum, verifiedLinkMaxLength, target.getVerifiedLink().length());
            throw new BusinessException(message);
        }

        // 检查验证密钥字段长度（DB: verified_key varchar(255)）
        if (StrUtil.isNotBlank(target.getVerifiedKey()) && target.getVerifiedKey().length() > verifiedKeyMaxLength) {
            String message = String.format("第%d 行：验证密钥字段输入长度超出最大限制%d个字符（当前：%d）",
                    lineNum, verifiedKeyMaxLength, target.getVerifiedKey().length());
            throw new BusinessException(message);
        }

        // 检查二次验证字段长度（DB: twice_check varchar(80)）
        if (StrUtil.isNotBlank(target.getTwiceCheck()) && target.getTwiceCheck().length() > twiceCheckMaxLength) {
            String message = String.format("第%d 行：二次验证字段输入长度超出最大限制%d个字符（当前：%d）",
                    lineNum, twiceCheckMaxLength, target.getTwiceCheck().length());
            throw new BusinessException(message);
        }
    }


    /**
     * 检查target中是否有重复的设备序号和设备IP
     *
     * @param resultList Excel解析结果列表
     */
    private void checkDuplicateDeviceIdxAndIp(List<ExcelLineResult<AccountExcelModel>> resultList) {
        Set<String> deviceIdxSet = new HashSet<>();
        Set<String> deviceIpSet = new HashSet<>();

        for (ExcelLineResult<AccountExcelModel> model : resultList) {
            if (StrUtil.isNotBlank(model.getBizError()) || !model.getState()) continue;
            if (StrUtil.isNotBlank(model.getTarget().getNickName()) && model.getTarget().getNickName().contains("example")) continue;
            AccountExcelModel target = model.getTarget();
            if ((StrUtil.isNotBlank(target.getNickName()) && target.getNickName().contains("example"))|| !model.getState()) continue;

            // 检查设备IP是否重复
            if (StrUtil.isNotBlank(target.getDeviceIp())) {
                if (deviceIpSet.contains(target.getDeviceIp())) {
                    String message = messageSource.getMessage("account.import.duplicate.device.ip",
                            new Object[]{target.getDeviceIp()},
                            "Excel中存在重复的设备IP: " + target.getDeviceIp(),
                            LocaleContextHolder.getLocale());
                    throw new BusinessException(message);
                }
                deviceIpSet.add(target.getDeviceIp());
            }
        }
    }


    /**
     * 账号更新
     *
     * @param dto 账号更新参数
     * @return 操作结果
     */
    @PostMapping("/update")
    @PreAuthorize("@ss.hasPermi('account:edit')")
    public AjaxResult update(@RequestBody AccountUpdateDTO dto) {
        validateEmail(dto.getEmailAddr(), "");
        validateEmail(dto.getSafeEmailAddr(), "");
        return AjaxResult.success(accountRepository.addOrUpdateAccount(dto));
    }

    private void validateEmail(String email, String context) {
        if (StrUtil.isNotBlank(email) && !Validator.isEmail(email)) {
            String message = messageSource.getMessage("user.email.not.valid", null, LocaleContextHolder.getLocale());
            throw new BusinessException(context + message);
        }
    }

    /**
     * 账号主页保存
     *
     * @param dto 账号主页保存参数
     * @return 操作结果
     */
    @PostMapping("/homepage/save")
    @PreAuthorize("@ss.hasPermi('account:update')")
    public AjaxResult homepageUpdate(@RequestBody AccountHomePageSaveDTO dto) {
        log.info("开始更新账号主页信息，req:{}", JSON.toJSONString(dto));

        Account account = accountRepository.getById(dto.getId());
        if (Objects.isNull(account)) {
            log.error("查询无果，accountId：{}", dto.getId());
            String message = messageSource.getMessage("account.detail.not.exists",
                    null, "账号不存在", LocaleContextHolder.getLocale());
            return AjaxResult.error(BusinessCode.PARAM_ERROR, message);
        }

        AccountProfile accountProfile = accountProfileRepository.getOne(Wrappers.lambdaQuery(AccountProfile.class).eq(AccountProfile::getAppAccount, account.getAppAccount()));

        AccountProfile accountProfileNew = dto.toEntity(() -> {
            AccountProfile ap = new AccountProfile();
            ap.setSex(dto.getSex());
            ap.setBirthday(dto.getBirthday());
            ap.setCompany(dto.getCompany());
            ap.setPost(dto.getPost());
            ap.setCountry(dto.getCountry());
            ap.setLocation(dto.getLocation());
            ap.setInterested(dto.getInterested());
            return ap;
        });
        accountProfileNew.setAppAccount(account.getAppAccount());
        if (Objects.nonNull(accountProfile)) {
            accountProfileNew.setId(accountProfile.getId());
        }

        accountProfileRepository.saveOrUpdate(accountProfileNew);

        RunJobBody runJobBody = new RunJobBody();
        runJobBody.setJob_name("更新账号个人主页信息" + account.getAppAccount());
        AppTypeEnum convert = AppTypeEnum.convert(account.getAppName());
        if (convert.isSupported()) return AjaxResult.error("不支持的应用");
        runJobBody.setProcess_id(convert.getScript()[3]);
        runJobBody.setPhones_run(Arrays.asList(account.getDeviceIp() + ":5555"));


        // 个人信息
        RunJobBody.BaseInfo baseInfo = new RunJobBody.BaseInfo();
        baseInfo.setCompany(accountProfileNew.getCompany());
        baseInfo.setWork(accountProfileNew.getPost());
        baseInfo.setCountry(accountProfileNew.getCountry());
        baseInfo.setLocation(accountProfileNew.getLocation());
        baseInfo.setHome(accountProfileNew.getLocation());

        runJobBody.addVar(var -> var.id("")
                .name("baseinfo").cuser(account.getAppAccount())
                .scope("flow").value(JSONUtil.toJsonStr(baseInfo))
                .visible("yes").dataType("string")
                .job_editable(true).exec()
        );

        delayQueueAsync.write("", Duration.ofMillis(500), (wrapper) -> rpaClient.runProcess(runJobBody));

        log.info("账号信息变更成功");
        return AjaxResult.success();
    }

    /**
     * 获取账号详情
     *
     * @param accountId 账号主键
     * @return 账号详情信息
     */
    @GetMapping("/detail/{accountId}")
    @PreAuthorize("@ss.hasPermi('account:detail')")
    public AjaxResult<AccountDetailVO> detail(@PathVariable String accountId) {
        log.info("开始获取账号详情：{}", accountId);
        Account account = accountRepository.getById(accountId);
        if (Objects.isNull(account)) return AjaxResult.success();
        AccountDetailVO accountDetailVO = BaseDTO.convert2Dto(account, AccountDetailVO.class);
        accountDetailVO.setAppName(account.getAppName());
        if (StrUtil.isBlank(accountDetailVO.getNickName())) {
            accountDetailVO.setNickName(account.getAppAccount());
        }
        // 查分组（一个账号可属于多个分组）
        List<MobileSuite> suites = suiteRepository.getSuitesByAccId(Long.valueOf(accountId));
        accountDetailVO.setSuiteId(suites.stream().map(suite -> String.valueOf(suite.getId())).toList());
        accountDetailVO.setSuiteName(suites.stream().map(MobileSuite::getSuiteName)
                .filter(Objects::nonNull).toList());
        log.info("获取账号详情结束：{}", JSON.toJSONString(accountDetailVO));
        return AjaxResult.success(accountDetailVO);
    }

    /**
     * 账号列表查询
     *
     * @param accountQueryDTO 账号查询条件
     * @return 账号分页结果
     */
//    @DataScope
    @PostMapping("/list")
    @PreAuthorize("@ss.hasPermi('account:list')")
    public AjaxResult<IPage<AccountVO>> accountList(@RequestBody @Validated AccountQueryDTO accountQueryDTO) {
        IPage<AccountVO> accountVoIPage = accountAdminService.accountList(accountQueryDTO);
        return AjaxResult.success(accountVoIPage);
    }

    /**
     * 按设备 ID 批量 + 应用 ID 查询绑定的账号（登录任务回填用）。
     * <p>
     * 投屏矩阵「执行任务」弹窗选登录任务时，按所选设备回填账号 / 密码 / 2FA 密钥。
     * 只返回当前用户数据权限内的账号；无命中/无权限的设备不出现在结果里，全部未命中返回空数组。
     * 不做 {@code @PreAuthorize} 权限码校验——该弹窗位于矩阵页，用户未必有 {@code account:list}；
     * 数据权限在 service 内按 {@code accountList} 同口径过滤。
     *
     * @param dto deviceIds + appId
     * @return 命中的设备账号记录
     */
    @PostMapping("/device/list")
    public AjaxResult<List<AccountDeviceAccountVO>> accountListByDevice(@RequestBody AccountDeviceQueryDTO dto) {
        if (dto == null) {
            return AjaxResult.error(BusinessCode.PARAM_MESSAGE_ERROR, "请求参数不能为空");
        }
        if (CollUtil.isEmpty(dto.getDeviceIds())) {
            return AjaxResult.error(BusinessCode.PARAM_MESSAGE_ERROR, "deviceIds 不能为空");
        }
        if (dto.getDeviceIds().size() > DEVICE_QUERY_MAX_SIZE) {
            return AjaxResult.error(BusinessCode.PARAM_MESSAGE_ERROR,
                    "deviceIds 单次最多 " + DEVICE_QUERY_MAX_SIZE + " 个");
        }
        if (StrUtil.isBlank(dto.getAppId())) {
            return AjaxResult.error(BusinessCode.PARAM_MESSAGE_ERROR, "appId 不能为空");
        }
        try {
            Long.parseLong(dto.getAppId().trim());
        } catch (NumberFormatException e) {
            return AjaxResult.error(BusinessCode.PARAM_MESSAGE_ERROR, "appId 格式错误");
        }
        return AjaxResult.success(accountAdminService.accountListByDevice(dto));
    }

    /**
     * 获取账号分组信息
     *
     * @param accountId 账号id
     * @return 账号分组集合
     */
    @GetMapping("/group/{accountId}")
    public AjaxResult<List<AccountGroupVO>> findAccountGroup(@PathVariable String accountId) {
        return AjaxResult.success(dataCenterCoreService.listAccountGroupById(accountId));
    }

    /**
     * 已废弃-执行流程脚本
     *
     * @return
     */
    @PostMapping("/run/process")
    @Deprecated
    public RunProcessVo<AccountInfoVo> runProcessVo() {

        RunProcessVo<AccountInfoVo> accountInfoVoRunProcessVo = new RunProcessVo<>();
        AccountInfoVo accountInfoVo = new AccountInfoVo();
        accountInfoVo.setName("ddasd");
        accountInfoVo.setUser_name("dsad");
        accountInfoVo.setLocation("dasd");
        accountInfoVo.setGender("dasd");
        accountInfoVo.setBirthday("dad");
        accountInfoVo.setImage_base_info("afsdsd");

        accountInfoVoRunProcessVo.setData(accountInfoVo);
        accountInfoVoRunProcessVo.setMsg("dasd");


        return accountInfoVoRunProcessVo;


    }

    /**
     * 账号个人中心查询
     *
     * @param accountId 账号id
     * @return 账号个人详情信息
     */
    @GetMapping("/{accountId}")
    public AjaxResult<AccountDetailDTO> personalHomepage(@PathVariable String accountId) {

        Account account = accountRepository.getById(accountId);

        if (Objects.isNull(account)) {
            String message = messageSource.getMessage("account.detail.not.exists",
                    null, "账号不存在", LocaleContextHolder.getLocale());
            return AjaxResult.error(message);
        }
        RunJobBody runJobBody = new RunJobBody();
        runJobBody.setJob_name("获取社交账号详情_" + accountId);
        AppTypeEnum appName = AppTypeEnum.convert(account.getAppName());
        if (appName == null) return AjaxResult.error("不支持的应用类型");
        runJobBody.setProcess_id(appName.getScript()[2]);
        runJobBody.setInterval(0);
        runJobBody.setPhones_run(Arrays.asList(account.getProxyIp() + ":" + account.getDevicePort()));
        runJobBody.addVar(var -> var.id("")
                .name("").cuser("")
                .scope("").value("")
                .visible("").dataType("")
                .job_editable(true).exec()
        );

        RunProcessVo<AccountInfoVo> runProcess = rpaClient.runProcess(runJobBody);

        if (!runProcess.getSuccess()) {
            log.error("RPC 脚本执行失败 {}", runProcess.getMsg());
            return AjaxResult.error(runProcess.getMsg());
        }

        AtomicReference<AccountInfoVo> result = new AtomicReference<>();

        delayQueue.write("", Duration.ofMillis(500), (item) -> {
            AccountInfoVo extracted = extracted(delayQueue, runProcess.getData().getJob_id(), item, 3);
            result.set(extracted);
        });

        AccountInfoVo accountInfoVo = result.get();

        AccountDetailDTO accountDetailDTO = BaseDTO.convert2Dto(account, AccountDetailDTO.class);

        if (Objects.isNull(accountInfoVo)) {
            log.error("RPA未返回账号信息");

            AccountProfile accountProfile = accountProfileRepository.getOne(Wrappers.lambdaQuery(AccountProfile.class).eq(AccountProfile::getAppAccount, account.getAppAccount()));

            if (Objects.nonNull(accountProfile)) {

                accountDetailDTO.setSex(accountProfile.getSex());
                accountDetailDTO.setBirthday(accountProfile.getBirthday());
                accountDetailDTO.setCompany(accountProfile.getCompany());
                accountDetailDTO.setLocation(accountProfile.getLocation());
                accountDetailDTO.setCountry(accountProfile.getCountry());
                accountDetailDTO.setPost(accountProfile.getPost());
                accountDetailDTO.setInterested(accountProfile.getInterested());
            }
        } else {
            account.setAvatar(accountInfoVo.getImage_base_info());

            ChainWrappers.lambdaUpdateChain(accountRepository.getMapper())
                    .eq(Account::getId, accountId)
                    .set(Account::getAvatar, account.getAvatar())
                    .update();


            AccountProfile accountProfile = new AccountProfile();
            accountProfile.setSex(accountInfoVo.getGender());
            accountProfile.setBirthday(LocalDate.parse(accountInfoVo.getBirthday()));
            accountProfile.setCompany(accountInfoVo.getCompany());
            accountProfile.setLocation(accountInfoVo.getLocation());

            accountProfileRepository.saveOrUpdate(accountProfile);

            accountDetailDTO.setSex(accountInfoVo.getGender());
            accountDetailDTO.setBirthday(LocalDate.parse(accountInfoVo.getBirthday()));
            accountDetailDTO.setCompany(accountInfoVo.getCompany());
            accountDetailDTO.setLocation(accountInfoVo.getLocation());
            accountDetailDTO.setName(accountInfoVo.getName());
            accountDetailDTO.setUser_name(accountInfoVo.getUser_name());
            accountDetailDTO.setImage_base_info(accountInfoVo.getImage_base_info());
            accountDetailDTO.setHomepageUrl(accountInfoVo.getHomepageUrl());
            accountDetailDTO.setEducation(accountInfoVo.getEducation());
            accountDetailDTO.setHometown(accountInfoVo.getHometown());
            accountDetailDTO.setBio(accountInfoVo.getBio());
            accountDetailDTO.setFriendCount(accountInfoVo.getFriendCount());
            accountDetailDTO.setLikePageCount(accountInfoVo.getLikePageCount());
            accountDetailDTO.setFollowingPageCount(accountInfoVo.getFollowingPageCount());

        }


        return AjaxResult.success(accountDetailDTO);
    }


    /**
     * 提取数据
     *
     * @param delayQueue
     * @param jobId
     * @param wrapper
     * @param retry
     * @return
     */
    private AccountInfoVo extracted(DelayQueue<String> delayQueue, String jobId, DelayQueue.DataWrapper<String> wrapper, int retry) {

        JobResultBody jobResultBody = new JobResultBody();
        jobResultBody.setExecute_type(JobResultBody.ExecuteType.SYNC.getValue());
        jobResultBody.setJob_id(jobId);


        JobResultVo<AccountInfoVo> jobResult = rpaClient.getJobResult(jobResultBody);

        System.out.println("retry = " + retry);

        if (retry > 0) {
            --retry;
            // 未查到结果，继续入列等待
            int finalRetry = retry;
            if (jobResult.waiting()) {
                delayQueue.write(wrapper.getData(), wrapper.getExpire(), (item) -> extracted(delayQueue, jobId, item, finalRetry));
            }
        }

        if (!RunProcessVo.State.SUCCESSFUL.equals(jobResult.getState())) {
            log.error("获取 RPA 脚本执行结果失败: {}", jobResult.getMsg());
            return null;
        }

        return jobResult.getData();
    }


    /**
     * 批量登录
     *
     * @param batchDTO 批量登录参数（账号id列表）
     * @return 操作结果
     */
    @PreAuthorize("@ss.hasPermi('account:login:batch')")
    @PutMapping("/login/batch")
    public AjaxResult loginBatch(@RequestBody LoginBatchDTO batchDTO) {
        log.info("开始批量登录账户");
        if (null != batchDTO.getAppAccountIds() && batchDTO.getAppAccountIds().isEmpty()) {
            log.error("账户信息不可为空");
            String message = messageSource.getMessage("account.login.batch.empty",
                    null, "账户信息不可为空", LocaleContextHolder.getLocale());
            return AjaxResult.error(BusinessCode.PARAM_MESSAGE_ERROR, message);
        }
        List<AccountDTO> dtos = new ArrayList<>();
        batchDTO.getAppAccountIds().forEach(appAccountId -> {
            Account account = accountRepository.getService().getById(appAccountId);
            if (null == account) {
                log.error("账户信息不存在，accountId: {}", appAccountId);
                return;
            }
            account.setUpdatorId(SecurityUtils.getUserId().toString());
            account.setFailedReason(null);
            account.setLoginStatus(cn.callfans.commons.enums.LoginStatusEnum.BE_LOGIN);
            if (accountRepository.getService().updateById(account)) {
                log.info("账号状态更变成功");
                dtos.add(BaseDTO.convert2Dto(account, AccountDTO.class));
            }
        });
        accountAdminService.delayQueue(dtos);
        log.info("批量登录账户结束,任务执行中");
        return AjaxResult.success();
    }

    /**
     * RPA 登录作业终态回调（RPA 平台无 token，匿名访问，SecurityConfig + JwtFilter 双放行）。
     * <p>
     * 登录作业通过 {@code callback_url} 变量把本地址下发给 RPA；RPA 登录结束后回调，
     * 平台按 {@code rpaJobId} 定位仍处于「登录中」的账号并落库终态。
     * <p>
     * 幂等：只更新 {@code login_status = BE_LOGIN} 的记录，重复回调与回调/轮询并发都安全。
     * 无论 jobId 是否存在都返回成功，避免向无 token 的调用方泄露内部状态。
     *
     * @param dto 回调请求（rpaJobId 必填）
     * @return 处理结果
     */
    @PostMapping("/login/callback")
    public AjaxResult<Void> loginStatusCallback(@RequestBody LoginStatusCallbackDTO dto) {
        if (dto == null || StrUtil.isBlank(dto.getRpaJobId())) {
            log.warn("RPA 登录回调：rpaJobId 为空");
            return AjaxResult.error(BusinessCode.PARAM_MESSAGE_ERROR, "rpaJobId 不能为空");
        }
        log.info("收到 RPA 登录回调, rpaJobId={}, state={}, endTime={}",
                dto.getRpaJobId(), dto.getState(), dto.getEndTime());
        accountAdminService.loginStatusCallback(dto);
        return AjaxResult.success();
    }

    /**
     * 账户重新登录
     *
     * @param accountId 账号id
     * @return 操作结果
     */
    @PreAuthorize("@ss.hasPermi('account:login:again')")
    @PutMapping("/login/again/{accountId}")
    public AjaxResult loginAgain(@PathVariable String accountId) {
        log.info("開始做賬號重新登錄, accountId:[{}]", accountId);
        Account account = accountRepository.getById(accountId);
        if (Objects.isNull(account)) {
            log.error("賬號信息不存在");
            String message = messageSource.getMessage("account.login.not.exists",
                    null, "账号信息不存在", LocaleContextHolder.getLocale());
            return AjaxResult.error(BusinessCode.PARAM_ERROR, message);
        }
        account.setUpdatorId(SecurityUtils.getUserId().toString());
        account.setFailedReason(null);
        account.setLoginStatus(cn.callfans.commons.enums.LoginStatusEnum.BE_LOGIN);
        if (accountRepository.getService().updateById(account) && !accountAdminService.loginAgain(account)) {
            log.error("rpa賬戶重新登錄任務執行失敗");
            String message = messageSource.getMessage("account.login.rpa.failed",
                    null, "rpa账户重新登录任务执行失败", LocaleContextHolder.getLocale());
            account.setLoginStatus(cn.callfans.commons.enums.LoginStatusEnum.LOGIN_FAILE);
            accountRepository.updateById(account);
            return AjaxResult.error(BusinessCode.OTHER_SERVER_ERROR, message);
        }
        return AjaxResult.success();
    }

    /**
     * 批量删除账户信息
     *
     * @param dto 批量删除参数
     * @return 操作结果
     */
    @PreAuthorize("@ss.hasPermi('account:del')")
    @DeleteMapping("/del")
//    // @Transactional(propagation = Propagation.REQUIRED, isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public AjaxResult delAccounts(@RequestBody AccountDelDTO dto) {
        accountAdminService.delAccounts(dto);
        return AjaxResult.success();
    }


    /**
     * 账号绑定或解绑设备
     *
     * @param unbindDeviceDTO 账号与设备绑定/解绑参数
     * @return 操作结果
     */
    @PutMapping("/bind")
    public AjaxResult unbinding(@RequestBody UnOrBindDeviceDTO unbindDeviceDTO) {
        log.info("开始解绑设备:[{}]", JSON.toJSONString(unbindDeviceDTO));
        List<Account> accounts = accountRepository.getService().listByIds(unbindDeviceDTO.getAccountIds());
        if (Objects.isNull(accounts)) {
            String message = messageSource.getMessage("account.binding.not.exists",
                    null, "账号信息不存在", LocaleContextHolder.getLocale());
            return AjaxResult.error(message);
        }
        switch (unbindDeviceDTO.getBind()) {
            case BINDING -> {
                BindingDeviceParam param = new BindingDeviceParam();
                for (Account byId : accounts) {
                    String oldDeviceId = byId.getDeviceId();
                    param.setAppId(byId.getAppId());
                    param.setAppType(byId.getAppName());
                    param.setAccountId(byId.getAppAccount());
                    param.setDeviceId(unbindDeviceDTO.getDeviceId());
                    param.setOrgId(unbindDeviceDTO.getOrgId());
                    BindingMobileDTO deviceAccountOrgServiceResponse = mobileDeviceService.bindingByDeviceId(param);
                    if (StrUtil.isNotBlank(unbindDeviceDTO.getOrgId())) {
                        Account oldOne = accountRepository.getOne(Wrappers.lambdaQuery(Account.class)
                                .eq(Account::getDeviceId, unbindDeviceDTO.getDeviceId())
                                .eq(Account::getAppName, byId.getAppName()));
                        log.info("原绑定账号信息为：{}", JSON.toJSONString(oldOne));
                        if (Objects.nonNull(oldOne)) {
                            accountRepository.unbindAccount(oldOne);
                            List<SystemPlanRel> rels = planRelRepository.list(Wrappers.lambdaQuery(SystemPlanRel.class).eq(SystemPlanRel::getTargetId, byId.getId()));
                            rels.forEach(rel -> rel.setTargetValue(byId.getAppAccount().concat("/-")));
                            planRelRepository.updateBatch(rels);
                            log.info("解绑完成");
                        }
                    }

                    // 先将原设备的绑定关系设置为UNBINDING
                    if (StrUtil.isNotBlank(oldDeviceId) && !oldDeviceId.equals(unbindDeviceDTO.getDeviceId())) {
                        Boolean unbindServiceResponse = mobileDeviceService.unbindByDeviceId(oldDeviceId, byId.getAppAccount());
                        if (!unbindServiceResponse) {
                            log.error("解绑原设备[{}]失败:", oldDeviceId);
                            return AjaxResult.error();
                        }

                        PageMobileDeviceDTO oldDeviceDTO = mobileDeviceService.selectMobileById(oldDeviceId);
                        if (ObjectUtil.isNotEmpty(oldDeviceDTO)) {
                            MobileDevice oldDeviceBean = BeanUtil.toBean(oldDeviceDTO, MobileDevice.class);
                            oldDeviceBean.setIsBindAccount("UNBINDING");
                            mobileDeviceService.updateById(oldDeviceBean);
                            log.info("原设备[{}]状态已更新为UNBINDING", oldDeviceId);
                        }
                    }
                    byId.setDeviceId(deviceAccountOrgServiceResponse.getDeviceId().toString());
                    byId.setDeviceIp(deviceAccountOrgServiceResponse.getDeviceIp());
                    byId.setDeviceIdx(deviceAccountOrgServiceResponse.getDeviceIdx());
                    byId.setDeviceAliases(deviceAccountOrgServiceResponse.getDeviceAliases());
                    byId.setDevicePort(deviceAccountOrgServiceResponse.getDevicePort());
                    byId.setNodeId(deviceAccountOrgServiceResponse.getNodeId().toString());
                    byId.setArmId(deviceAccountOrgServiceResponse.getArmId().toString());
                    accountRepository.updateById(byId);
                    List<SystemPlanRel> rels = planRelRepository.list(Wrappers.lambdaQuery(SystemPlanRel.class).eq(SystemPlanRel::getTargetId, byId.getId()));
                    rels.forEach(rel -> rel.setTargetValue(byId.getAppAccount().concat("/").concat(byId.getDeviceIp())));
                    planRelRepository.updateBatch(rels);
                    log.info("绑定完成");

                    // 发布设备绑定事件，触发重启任务创建
                    eventPublisher.publishEvent(new DeviceAccountBoundEvent(byId.getDeviceId(), byId.getId().toString(), deviceAccountOrgServiceResponse.getDeviceIp()));

                    // 将新设备的绑定关系设置为BINDING
                    PageMobileDeviceDTO pageMobileDeviceDTO = mobileDeviceService.selectMobileById(unbindDeviceDTO.getDeviceId());
                    if (ObjectUtil.isNotEmpty(pageMobileDeviceDTO)) {
                        MobileDevice bean = BeanUtil.toBean(pageMobileDeviceDTO, MobileDevice.class);
                        bean.setIsBindAccount("BINDING");
                        mobileDeviceService.updateById(bean);
                        log.info("新设备[{}]状态已更新为BINDING", unbindDeviceDTO.getDeviceId());
                    }


                }

            }
            case UNBINDING -> {
                // 查所有执行中/配置中/已暂停（R29）的项目
                List<DispatchProject> activeProjects = dispatchProjectRepository.getService().list(
                        new LambdaQueryWrapper<DispatchProject>()
                                .in(DispatchProject::getProjectStatus, ProjectStatusEnum.EXECUTING,
                                        ProjectStatusEnum.CONFIGURING, ProjectStatusEnum.PAUSED));
                for (Account byId : accounts) {
                    String deviceId = byId.getDeviceId();
                    Boolean bindServiceResponse = mobileDeviceService.unbindByDeviceId(deviceId, byId.getAppAccount());
                    if (!bindServiceResponse) return AjaxResult.error();
                    accountRepository.unbindAccount(byId);
                    List<SystemPlanRel> rels = planRelRepository.list(Wrappers.lambdaQuery(SystemPlanRel.class).eq(SystemPlanRel::getTargetId, byId.getId()));
                    rels.forEach(rel -> rel.setTargetValue(byId.getAppAccount().concat("/-")));
                    planRelRepository.updateBatch(rels);
                    log.info("解绑完成");

                    // 从执行中/配置中的项目设备池移除该设备
                    if (StrUtil.isNotBlank(deviceId) && CollUtil.isNotEmpty(activeProjects)) {
                        List<String> activeProjectIds = activeProjects.stream()
                                .map(p -> String.valueOf(p.getId()))
                                .toList();
                        dispatchDevicePoolRepository.getService().remove(
                                new LambdaQueryWrapper<DispatchDevicePool>()
                                        .eq(DispatchDevicePool::getDeviceId, deviceId)
                                        .in(DispatchDevicePool::getProjectId, activeProjectIds));
                        log.info("解绑移除设备池记录: deviceId={}, projects={}", deviceId, activeProjectIds);
                    }

                    // 发布设备解绑事件，触发重启任务销毁检查
                    eventPublisher.publishEvent(new DeviceAccountUnboundEvent(unbindDeviceDTO.getDeviceId(), byId.getAppAccount()));
                    // 关闭数据采集计划
                    eventPublisher.publishEvent(new AccountCollectionSwitchEvent(String.valueOf(byId.getId()), false, null));
                    PageMobileDeviceDTO pageMobileDeviceDTO = mobileDeviceService.selectMobileById(deviceId);
                    if (ObjectUtil.isNotEmpty(pageMobileDeviceDTO)) {
                        MobileDevice bean = BeanUtil.toBean(pageMobileDeviceDTO, MobileDevice.class);
                        bean.setIsBindAccount("UNBINDING");
                        mobileDeviceService.updateById(bean);
                    }
                }

            }
        }
        return AjaxResult.success();
    }

    /**
     * 根据id账号信息
     *
     * @param id 主键id
     * @return 结果
     */
    @GetMapping("/user/{id}")
    public AjaxResult<AccountUserInfoDataVO> getAccountUserInfoById(@PathVariable("id") Long id) {

        // 查询最新的数据
        List<MeasurePointData> measurePointDatum = measurePointDataRepository.list(new LambdaQueryWrapper<MeasurePointData>()
                .eq(MeasurePointData::getAccountId, id)
                .orderByDesc(MeasurePointData::getStatisticalDate));

        // 按账号和测点分组
        Map<Long, Map<String, MeasurePointData>> accountToPointDataMap = measurePointDatum.stream()
                .collect(Collectors.groupingBy(
                        MeasurePointData::getAccountId,
                        Collectors.toMap(
                                MeasurePointData::getPoint,
                                data -> data,
                                (existing, replacement) -> existing.getStatisticalDate().isAfter(replacement.getStatisticalDate()) ? existing : replacement
                        )
                ));

        // 提取每个账号的最后日期的每一个测点的数据
        List<MeasurePointData> lastMeasurePointData = accountToPointDataMap.values().stream()
                .flatMap(map -> map.values().stream())
                .toList();
        if (EmptyUtil.isNullOrEmpty(lastMeasurePointData)) {
            return AjaxResult.success(new AccountUserInfoDataVO());
        }

        Account account = accountRepository.getById(id);
        if (EmptyUtil.isNullOrEmpty(account)) {
            return null;
        }

        AccountUserInfoDataVO accountUserInfoDataVO = new AccountUserInfoDataVO();
        for (MeasurePointData measurePointData : lastMeasurePointData) {
            if (measurePointData.getPoint().equals("fans")) {
                accountUserInfoDataVO.setTotalFans(measurePointData.getPointValue());
            }
            if (measurePointData.getPoint().equals("likes")) {
                accountUserInfoDataVO.setTotalLikes(measurePointData.getPointValue());
            }
            if (measurePointData.getPoint().equals("shares")) {
                accountUserInfoDataVO.setTotalShare(measurePointData.getPointValue());
            }
            if (measurePointData.getPoint().equals("comments")) {
                accountUserInfoDataVO.setTotalComments(measurePointData.getPointValue());
            }
            if (measurePointData.getPoint().equals("postViews")) {
                accountUserInfoDataVO.setTotalVideoViewing(measurePointData.getPointValue());
            }
            if (measurePointData.getPoint().equals("profileViews")) {
                accountUserInfoDataVO.setTotalVisits(measurePointData.getPointValue());
            }
            if (measurePointData.getPoint().equals("posts")) {
                accountUserInfoDataVO.setTotalVideoPosted(measurePointData.getPointValue());
            }
            if (measurePointData.getPoint().equals("flowing")) {
                accountUserInfoDataVO.setTotalFollows(measurePointData.getPointValue());
            }
        }
        return AjaxResult.success(accountUserInfoDataVO);
    }


    /**
     * 账号加入公用计划
     *
     * @param joinPlanDto 加入计划参数
     * @return 操作结果
     */
    @PostMapping("/join")
    public AjaxResult join(@RequestBody AccountJoinPlanDTO joinPlanDto) {
        log.info("账号加入公用计划，req: [{}]", JSON.toJSONString(joinPlanDto));
        planRepository.addOrUpdatePlanRel(joinPlanDto);
        log.info("账号加入公用计划结束");
        return AjaxResult.success();
    }

    /**
     * 批量加入计划
     *
     * @param joinPlanDto 批量加入计划参数
     * @return 操作结果
     */
    @PostMapping("/batch/join")
    public AjaxResult join(@RequestBody AccountBatchJoinPlanDTO joinPlanDto) {
        log.info("批量加入公用计划，req: [{}]", JSON.toJSONString(joinPlanDto));
        planRepository.batchAddPlanRel(joinPlanDto);
        log.info("批量加入公用计划结束");
        return AjaxResult.success();
    }

    /**
     * 退出计划
     *
     * @param quitPlanDTO 退出计划参数（关系id列表）
     * @return 操作结果
     */
    @DeleteMapping("/quit")
    public AjaxResult<?> quit(@RequestBody AccountQuitPlanDTO quitPlanDTO) {
        log.info("开始退出计划：{}", JSON.toJSONString(quitPlanDTO));
        planRepository.quitPlan(quitPlanDTO.getRltIds());
        log.info("退出计划完成");
        return AjaxResult.success();
    }


    /**
     * 账号下查询计划列表
     *
     * @param pageDto 计划查询参数
     * @return 计划分页列表
     */
    @GetMapping("/plan/page")
    public AjaxResult<IPage<PlanPageVo>> page(PlanPageDTO pageDto) {
        log.info("查询账号下关联计划，req:{}", JSON.toJSONString(pageDto));
        if (StrUtil.isEmpty(pageDto.getAccountId())) {
            String message = messageSource.getMessage("account.plan.account.required",
                    null, "账号信息必填", LocaleContextHolder.getLocale());
            return AjaxResult.error(message);
        }
        IPage<PlanPageVo> planPageVoIPage = planRepository.accountPlanPage(pageDto);
        log.info("查询账号下关联计划结束");
        return AjaxResult.success(planPageVoIPage);
    }


    /**
     * 获取一次性校验码
     *
     * @param twiceCheck 二次验证密钥
     * @return OTP密钥
     */
    @GetMapping("/sec/{code}")
    public AjaxResult<String> getTwiceOPT(@PathVariable("code") String twiceCheck) {
        return AjaxResult.success(AccountOPTUtils.getOTPSecret(twiceCheck));
    }

    /**
     * 新增备注
     *
     * @param dto 新增备注参数
     * @return 结果
     */
    @PostMapping("/remark")
    public AjaxResult<?> addRemark(@RequestBody AccountRemarkDTO dto) {
        Account account = accountRepository.getById(dto.getAccountId());
        if (ObjectUtil.isEmpty(account)) {
            return AjaxResult.error("账号不存在");
        }
        account.setRemark(dto.getRemark());
        accountRepository.getService().updateById(account);
        return AjaxResult.success();
    }

    /**
     * 根据设备id查询账号信息
     *
     * @param deviceId 设备id
     * @return 结果
     */
    @GetMapping("/device/{deviceId}")
    public AjaxResult<List<AccountDeviceInfoVO>> getAccountInfoByDeviceId(@PathVariable("deviceId") String deviceId) {
        List<Account> accounts = accountRepository.list(new LambdaQueryWrapper<Account>().eq(Account::getDeviceId, deviceId));
        if (EmptyUtil.isNullOrEmpty(accounts)) {
            return AjaxResult.success(new ArrayList<>());
        }
        ArrayList<AccountDeviceInfoVO> accountDeviceInfoVOS = new ArrayList<>();
        for (Account account : accounts) {
            AccountDeviceInfoVO accountDeviceInfoVO = new AccountDeviceInfoVO();
            accountDeviceInfoVO.setAccountId(String.valueOf(account.getId()));
            accountDeviceInfoVO.setUserAccount(account.getAppAccount());
            accountDeviceInfoVO.setAppId(String.valueOf(account.getAppId()));
            accountDeviceInfoVO.setAccountNickname(account.getNickName());
            ApplicationManagementVO app = applicationManagementService.getAppById(String.valueOf(account.getAppId()));
            if (app != null) {
                accountDeviceInfoVO.setAppLogo(app.getLogoPath());
            }
            if (RiskLevel.DISABLE.name().equals(account.getRiskLevel())) {
                accountDeviceInfoVO.setColor("black");
            } else if (RiskLevel.LOW.name().equals(account.getRiskLevel())) {
                accountDeviceInfoVO.setColor("yellow");
            } else if (RiskLevel.HIGH.name().equals(account.getRiskLevel())) {
                accountDeviceInfoVO.setColor("red");
            } else if (RiskLevel.NONE.name().equals(account.getRiskLevel())) {
                accountDeviceInfoVO.setColor("green");
            } else if (RiskLevel.UNUSED.name().equals(account.getRiskLevel())) {
                accountDeviceInfoVO.setColor("gray");
            }
            accountDeviceInfoVOS.add(accountDeviceInfoVO);
        }
        return AjaxResult.success(accountDeviceInfoVOS);
    }


    /**
     * 校验账号和设备（含区域匹配、绑定一致性、代理冲突等）
     *
     * @param accountCheckDTO 账号与设备/代理校验参数
     * @return 校验结果
     */
    @PostMapping("/check")
    public AjaxResult<?> checkAccountAndDevice(@RequestBody AccountCheckDTO accountCheckDTO) {
        if (Objects.isNull(accountCheckDTO)) {
            String message = messageSource.getMessage("account.check.param.error",
                    null, "参数错误", LocaleContextHolder.getLocale());
            return AjaxResult.error(BusinessCode.BUSINESS_ERROR, message);
        }

        ArrayList<String> allMessages = new ArrayList<>();
        ArrayList<String> rebindMessages = new ArrayList<>();

        for (DeviceEnableDTO dto : accountCheckDTO.getDeviceEnables()) {

            String deviceIdParam = dto.getDeviceId();
            PageMobileDeviceDTO pageMobileDeviceDTO = mobileDeviceService.selectMobileById(deviceIdParam);
            String netOperator = AppAreaEnum.DEFAULT.name();
            if (ObjectUtil.isNotEmpty(pageMobileDeviceDTO)) {
                netOperator = pageMobileDeviceDTO.getArmArea();
            }
            // 兼容旧数据中文（国内/国外）与新枚举值（CN/OVERSEAS）
            String netOperatorArea = normalizeAppArea(netOperator);

            if (ObjectUtil.isNotEmpty(dto.getAccountIds())) {
                // 查询账号
                List<Account> accounts = accountRepository.getService().listByIds(dto.getAccountIds());

                // 过滤出未绑定到当前设备的账号（已绑定到当前设备的账号不需要校验）
                List<Account> needCheckAccounts = accounts.stream()
                        .filter(account -> !dto.getDeviceId().equals(account.getDeviceId()))
                        .toList();

                // 只对未绑定到当前设备的账号进行区域匹配校验
                for (Account account : needCheckAccounts) {
                    ApplicationManagement management = applicationManagementService.getById(account.getAppId());
                    if (ObjectUtil.isNotEmpty(management)) {
                        if (!normalizeAppArea(management.getAppArea()).equals(netOperatorArea)) {
                            String currentLang = LocaleContextHolder.getLocale().getLanguage();
                            boolean isEnglish = Locale.ENGLISH.getLanguage().equals(currentLang);
                            boolean isTraditionalChinese = "zh".equals(currentLang)
                                    && "TW".equals(LocaleContextHolder.getLocale().getCountry());

                            String appAreaDisplay = messageSource.getMessage(
                                    "account.area." + normalizeAppArea(management.getAppArea()),
                                    new Object[]{},
                                    management.getAppArea(),
                                    LocaleContextHolder.getLocale());

                            String netOperatorDisplay = messageSource.getMessage(
                                    "account.area." + netOperatorArea,
                                    new Object[]{},
                                    netOperator,
                                    LocaleContextHolder.getLocale());

                            String message = messageSource.getMessage("account.check.area.mismatch",
                                    new Object[]{appAreaDisplay, account.getAppAccount(), netOperatorDisplay, pageMobileDeviceDTO.getDeviceIp()},
                                    LocaleContextHolder.getLocale());
                            return AjaxResult.error(BusinessCode.BUSINESS_ERROR, message);
                        }
                    }
                }

                accounts = accounts.stream().filter(account -> !"-".equals(account.getDeviceId())).toList();

                // 校验账号是否绑定了该设备，如绑定收集异常信息
                for (Account account : accounts) {
                    if (account.getDeviceId().equals(dto.getDeviceId())) {
                        continue;
                    }
                    // 只有【账号绑定了其他设备】 → 才提示换绑
                    if (StrUtil.isNotBlank(account.getDeviceId())) {
                        String deviceIp = account.getDeviceIp();
                        String rebindMessage = messageSource.getMessage("account.check.rebind.message",
                                new Object[]{account.getAppAccount(), deviceIp, dto.getDeviceIp()},
                                LocaleContextHolder.getLocale());
                        rebindMessages.add(rebindMessage);
                    }
                }

                // 同一应用下的账号，必须绑定同一台设备
                Map<Long, List<Account>> appAccountMap = accounts.stream()
                        .filter(account -> StrUtil.isNotBlank(account.getDeviceId()))
                        .collect(Collectors.groupingBy(Account::getAppId));

                for (Map.Entry<Long, List<Account>> entry : appAccountMap.entrySet()) {
                    List<Account> appAccounts = entry.getValue();
                    Set<String> deviceIds = appAccounts.stream()
                            .map(Account::getDeviceId)
                            .collect(Collectors.toSet());

                    if (deviceIds.size() > 1) {
                        String appName = appAccounts.get(0).getAppName();
                        String message = messageSource.getMessage("account.check.same.app.device",
                                new Object[]{appName},
                                LocaleContextHolder.getLocale());
                        return AjaxResult.error(BusinessCode.BUSINESS_ERROR, message);
                    }
                }
            }

            if (ObjectUtil.isNotEmpty(dto.getProxyId())) {

                if (ObjectUtil.isNotEmpty(pageMobileDeviceDTO)) {
                    if (DeviceStateEnum.OFFLINE.toString().equals(pageMobileDeviceDTO.getDeviceStatus())) {
                        String message = messageSource.getMessage("device.offline",
                                null, "设备已离线,请开机后重试", LocaleContextHolder.getLocale());
                        return AjaxResult.error(BusinessCode.PROMPT, message);
                    }
                }

                MobileNetwork network = mobileNetworkRepository.getService().getOne(new LambdaQueryWrapper<MobileNetwork>()
                        .eq(MobileNetwork::getId, dto.getProxyId()));
                if (ObjectUtil.isNotEmpty(network)) {
                    // 查询设备本身已绑定的代理 ID
                    MobileNetworkAssociation existingAssociation = mobileNetworkAssRepository.getService().getOne(
                            new LambdaQueryWrapper<MobileNetworkAssociation>()
                                    .eq(MobileNetworkAssociation::getPhoneId, dto.getDeviceId())
                    );
                    String existingProxyId = existingAssociation != null ? String.valueOf(existingAssociation.getNetworkId()) : null;

                    // 如果设备已经绑定了该代理，则跳过后续校验
                    boolean isSameProxy = dto.getProxyId().equals(existingProxyId);

                    if (!isSameProxy) {

                        // 根据地区判断是中国还是外国
                        String area = network.getArea();
                        Boolean isChina = checkAreaIsChina(area);

                        if ("CN".equals(netOperatorArea) && !Boolean.TRUE.equals(isChina)) {
                            String message = messageSource.getMessage("account.check.domestic.proxy.restriction",
                                    new Object[]{pageMobileDeviceDTO.getDeviceIp(), area, network.getIp()},
                                    LocaleContextHolder.getLocale());
                            return AjaxResult.error(BusinessCode.BUSINESS_ERROR, message);
                        }

                        if ("OVERSEAS".equals(netOperatorArea) && Boolean.TRUE.equals(isChina)) {
                            String message = messageSource.getMessage("account.check.foreign.proxy.restriction",
                                    new Object[]{pageMobileDeviceDTO.getDeviceIp(), area, network.getIp()},
                                    LocaleContextHolder.getLocale());
                            return AjaxResult.error(BusinessCode.BUSINESS_ERROR, message);
                        }

                        MobileNetwork mobileNetwork = mobileNetworkRepository.getService().getOne(new LambdaQueryWrapper<MobileNetwork>()
                                .eq(MobileNetwork::getId, dto.getProxyId())
                                .eq(MobileNetwork::getOperationStatus, Boolean.TRUE.toString()));

                        if (ObjectUtil.isNotEmpty(mobileNetwork)) {
                            long count = mobileNetworkAssRepository.getService().count(new LambdaQueryWrapper<MobileNetworkAssociation>()
                                    .eq(MobileNetworkAssociation::getNetworkId, mobileNetwork.getId())
                                    .ne(MobileNetworkAssociation::getPhoneId, dto.getDeviceId()));
                            if (count >= 3) {
                                String message = messageSource.getMessage("account.check.proxy.usage.limit",
                                        null,
                                        LocaleContextHolder.getLocale());
                                return AjaxResult.error(BusinessCode.PROMPT, message);
                            }
                        }
                    }
                }

            }

        }

        if (!rebindMessages.isEmpty()) {
            String errorMsg = String.join(System.lineSeparator(), rebindMessages);
            return AjaxResult.error(BusinessCode.PROMPT, errorMsg);
        }

        if (!allMessages.isEmpty()) {
            String errorMsg = String.join(System.lineSeparator(), allMessages);
            return AjaxResult.error(BusinessCode.PROMPT, errorMsg);
        }


        return AjaxResult.success();
    }

    /**
     * 区域归一化：统一由 {@link AppAreaEnum} 兼容旧数据中文（国内/国外）与枚举值（CN/OVERSEAS）。
     */
    private String normalizeAppArea(String area) {
        return AppAreaEnum.normalize(area);
    }

    private Boolean checkAreaIsChina(String area) {
        if (StrUtil.isBlank(area)) {
            return false;
        }

        // 代理地区可能是国家级别的「中国 / 中国大陆 / China」，省市区 JSON 里只有省市名称，需先直接识别
        String trimmed = area.trim();
        String normalized = normalizeAreaName(trimmed);
        String lower = normalized.toLowerCase(Locale.ROOT);
        if ("中国".equals(normalized)
                || "中国大陆".equals(normalized)
                || "中华人民共和国".equals(normalized)
                || "china".equals(lower)
                || "mainland china".equals(lower)
                || "cn".equals(lower)) {
            return true;
        }

        try {
            String jsonContent = ResourceUtil.readUtf8Str("province_city_complete.json");
            JSONObject jsonData = JSONUtil.parseObj(jsonContent);
            JSONArray provinces = jsonData.getJSONArray("provinces");

            boolean isChinaArea = false;
            for (int i = 0; i < provinces.size(); i++) {
                JSONObject province = provinces.getJSONObject(i);
                String provinceName = province.getStr("provinceName");

                // 直接匹配省份/直辖市（支持模糊匹配，去除"市"、"省"等后缀）
                if (normalizeAreaName(area).equals(normalizeAreaName(provinceName))) {
                    isChinaArea = true;
                    break;
                }

                // 匹配城市
                JSONArray cities = province.getJSONArray("cities");
                for (int j = 0; j < cities.size(); j++) {
                    JSONObject city = cities.getJSONObject(j);
                    String cityName = city.getStr("cityName");
                    if (normalizeAreaName(area).equals(normalizeAreaName(cityName))) {
                        isChinaArea = true;
                        break;
                    }
                }

                if (isChinaArea) {
                    break;
                }
            }

            if (!isChinaArea) {
                log.warn("网络代理地区 [{}] 不是中国大陆地区", area);
                return false;
            } else {
                log.info("网络代理地区 [{}] 验证通过", area);
                return true;
            }

        } catch (Exception e) {
            log.error("读取省市区 JSON 文件失败", e);
            log.warn("无法校验地区信息，请检查 province_city_complete.json 文件是否存在");
        }
        return true;
    }

    /**
     * 标准化地区名称，去除"省"、"市"等后缀，支持模糊匹配
     *
     * @param areaName 原始地区名
     * @return 标准化后的名称
     */
    private String normalizeAreaName(String areaName) {
        if (StrUtil.isBlank(areaName)) {
            return "";
        }
        // 去除空格
        areaName = areaName.trim();
        // 去除省级后缀（包括少数民族自治区的特殊后缀）
        areaName = areaName.replaceAll("(省|市|自治区|壮族自治区|回族自治区|维吾尔自治区)$", "");
        return areaName;
    }

    /**
     * 查询已绑定的设备的账号
     *
     * @return 已绑定到设备的账号列表（按deviceId去重）
     */
    @GetMapping("/device-total")
    public AjaxResult<List<Account>> findDeviceNum() {
        List<Account> accounts = accountRepository.getService().list();
        if (ObjectUtil.isEmpty(accounts)) {
            return AjaxResult.success(List.of());
        }
        // 过滤设备 id 为空或为"-"的记录，根据 deviceId 去重
        List<Account> accountList = accounts.stream()
                .filter(account -> ObjectUtil.isNotEmpty(account.getDeviceId())
                        && !"-".equals(account.getDeviceId()))
                .collect(Collectors.toMap(
                        Account::getDeviceId,
                        account -> account,
                        (existing, replacement) -> existing
                ))
                .values()
                .stream()
                .toList();
        return AjaxResult.success(null, accountList);
    }


    /**
     * 查询账号数量和被绑定的账号数量
     *
     * @return 账号统计数据（总数、已使用、待用、风控数量）
     */
    @GetMapping("/account-total")
    public AjaxResult<AccountNumVO> findAccountNum() {
        // 与用户端 /workstation/matrix/stats 保持同一口径：
        // 全部未删除账号；deviceId 非空且不为 "-" 视为已绑定/已使用；
        // HIGH / DISABLE 都计入异常（风控）。
        List<Account> accounts = accountRepository.getService().list(
                Wrappers.lambdaQuery(Account.class)
                        .eq(Account::getDeleted, 0)
        );

        AccountNumVO accountNumVO = new AccountNumVO();
        if (ObjectUtil.isEmpty(accounts)) {
            return AjaxResult.success(null, accountNumVO);
        }

        List<Account> boundAccounts = accounts.stream()
                .filter(account -> ObjectUtil.isNotEmpty(account.getDeviceId())
                        && !"-".equals(account.getDeviceId()))
                .toList();
        long riskCount = accounts.stream()
                .filter(account -> RiskLevel.HIGH.toString().equals(account.getRiskLevel())
                        || RiskLevel.DISABLE.toString().equals(account.getRiskLevel()))
                .count();

        accountNumVO.setAccountTotalNum(accounts.size());
        accountNumVO.setAccountUsedNum(boundAccounts.size());
        accountNumVO.setAccountWaitNum(accounts.size() - boundAccounts.size());
        accountNumVO.setAccountRiskNum((int) riskCount);
        return AjaxResult.success(null, accountNumVO);
    }

    /**
     * 获取账号绑定的设备和代理
     *
     * @param accountBindDeviceDTO 账号id列表
     * @return 账号绑定的设备id及代理id
     */
    @PostMapping("/bind-account")
    public AjaxResult<AccountBindDeviceVO> getBindAccount(@RequestBody AccountBindDeviceDTO accountBindDeviceDTO) {
        AccountBindDeviceVO accountBindDeviceVO = new AccountBindDeviceVO();
        List<Account> accounts = accountRepository.list(new LambdaQueryWrapper<Account>().in(Account::getId, accountBindDeviceDTO.getAccountIds()));
        if (ObjectUtil.isNotEmpty(accounts)) {
            List<Account> accountList = accounts.stream()
                    .filter(account -> ObjectUtil.isNotEmpty(account.getDeviceId())
                            && !"-".equals(account.getDeviceId()))
                    .toList();
            List<String> deviceIds = accountList.stream().map(Account::getDeviceId).toList();
            accountBindDeviceVO.setDeviceIds(deviceIds);

            // 获取绑定的代理
            List<MobileNetworkAssociation> mobileNetworkAssociations = mobileNetworkAssRepository.getService().list(new LambdaQueryWrapper<MobileNetworkAssociation>().in(MobileNetworkAssociation::getPhoneId, deviceIds));
            if (ObjectUtil.isNotEmpty(mobileNetworkAssociations)) {
                List<String> networkIds = mobileNetworkAssociations.stream().map(MobileNetworkAssociation::getNetworkId).map(String::valueOf).toList();
                accountBindDeviceVO.setProxyIds(networkIds);
            }
        }
        return AjaxResult.success(accountBindDeviceVO);
    }

    /**
     * 反向查询分页
     *
     * @param dto 反向查询参数
     * @return 反向查询结果
     */
    @PostMapping("/reverse")
    public AjaxResult<reverseVO> reverse(@RequestBody ReverseDTO dto) {
        reverseVO vo = accountAdminService.reverse(dto);
        return AjaxResult.success(vo);
    }

    /**
     * 锁定账号
     *
     * @param dto 账号锁定参数
     * @return 操作结果
     */
    @PostMapping("/lock")
    public AjaxResult<?> lockAccount(@RequestBody AccountLockDTO dto) {
        accountAdminService.lockAccount(dto);
        return AjaxResult.success();
    }

    /**
     * 查询风控设备数
     *
     * @return 风控账号数量
     */
    @GetMapping("/risk-device-total")
    public AjaxResult<String> findRiskDeviceNum() {
        List<Account> accounts = accountRepository.list(new LambdaQueryWrapper<Account>().eq(Account::getRiskLevel, RiskLevel.DISABLE));
        return AjaxResult.success(null, String.valueOf(accounts.size()));
    }

    /**
     * 批量解绑账号
     *
     * @param dto 批量解绑参数
     * @return 操作结果
     */
    @PostMapping("/batch/unbind")
    public AjaxResult<?> batchUnbind(@RequestBody AccountBatchUnbindDTO dto) {
        accountAdminService.batchUnbind(dto);
        return AjaxResult.success();
    }

    /**
     * 批量解绑账号/代理
     *
     * @param dto 批量解绑参数
     * @return 操作结果
     */
    @PostMapping("/batch-unbind")
    public AjaxResult<?> batchUnbindByProxyOrAccount(@RequestBody BatchUnbindDTO dto) {
        accountAdminService.batchUnbindByProxyOrAccount(dto);
        return AjaxResult.success();
    }

    /**
     * 新增账号标签
     *
     * @param dto 账号标签参数
     * @return 新增结果
     */
    @PostMapping("/add-tag")
    public AjaxResult<String> addTag(@RequestBody AccountTagDTO dto) {
        String result = accountAdminService.addTag(dto);
        return AjaxResult.success(result);
    }

    /**
     * 账号绑定标签
     *
     * @param dto 账号标签更新参数
     * @return 操作结果
     */
    @PostMapping("/bind-tag")
    public AjaxResult<?> editTag(@RequestBody AccountTagUpdateDTO dto) {
        accountAdminService.editTag(dto);
        return AjaxResult.success();
    }

    /**
     * 删除账号标签
     *
     * @param dto 账号标签删除参数
     * @return 操作结果
     */
    @PostMapping("/del-tag")
    public AjaxResult<?> delTag(@RequestBody AccountTagDelDTO dto) {
        accountAdminService.delTag(dto);
        return AjaxResult.success();
    }

    /**
     * 查询标签列表
     *
     * @param dto 标签查询参数
     * @return 标签列表
     */
    @PostMapping("/tag-list")
    public AjaxResult<List<AccountTagVO>> queryTags(@RequestBody AccountTagQueryDTO dto) {
        List<AccountTagVO> tags = accountAdminService.queryTags(dto);
        return AjaxResult.success(tags);
    }

    /**
     * 数据采集开关（开启/关闭账号的数据采集脚本）
     *
     * @param dto 采集开关参数
     * @return 操作结果
     */
    @PostMapping("/collection-switch")
    public AjaxResult<?> collectionSwitch(@RequestBody AccountCollectionSwitchDTO dto) {
        Account account = accountRepository.getById(dto.getAccountId());
        if (!Objects.isNull(account)) {
            if (Objects.isNull(account.getDeviceId()) || "-".equals(account.getDeviceId())) {
                return AjaxResult.error("该账号未绑定设备");
            }
            ApplicationManagement byId = applicationManagementRepository.getById(account.getAppId());
            DynamicForm one = dynamicFormRepository.getOne(Wrappers.lambdaQuery(DynamicForm.class)
                    .eq(DynamicForm::getApplicationManagementId, byId.getId())
                    .eq(DynamicForm::getProgramCategory, MobileTaskCategory.COLLECT)
                    .orderByDesc(DynamicForm::getUpdateTime));
            if (dto.getIsOpen() && Objects.isNull(one)) {
                return AjaxResult.error("未配置数据采集脚本信息");
            }
            eventPublisher.publishEvent(new AccountCollectionSwitchEvent(dto.getAccountId(), dto.getIsOpen(), Objects.nonNull(one)?String.valueOf(one.getId()):null));
        }

        return AjaxResult.success();
    }


}

package cn.callfans.social.api.config.server.impl;




import cn.callfans.social.api.config.server.event.task.AccountInfoTaskStatusEventSource;
import cn.callfans.social.api.config.server.event.task.LoopAccountInfoTaskStatusEvent;
import cn.callfans.social.api.config.server.forest.RpaClient;
import cn.callfans.social.api.config.api.dto.forest.body.RunJobBody;
import cn.callfans.social.api.config.server.forest.vo.rpa.AccountInfoVo;
import cn.callfans.social.api.config.server.forest.vo.rpa.RunProcessVo;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.commons.utils.EmptyUtil;
import cn.callfans.commons.utils.RegexUtils;
import cn.callfans.commons.utils.URI;
import cn.callfans.social.api.config.api.dto.account.AccountUserInfoDTO;
import cn.callfans.social.api.config.api.dto.account.AccountUserInfoUpdateDTO;
import cn.callfans.social.api.config.api.vo.AccountUserInfoVO;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.social.api.config.api.entities.*;
import cn.callfans.social.api.config.server.mapper.AccountUserInfoMapper;
import cn.callfans.social.api.config.server.producer.SyncTaskProducer;
import cn.callfans.social.api.config.api.service.*;
import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.gy.android.cmd.ConnectCmd;
import com.gy.android.cmd.FileCpCmd;
import com.gy.android.cmdexec.ExecResult;
import com.gy.android.cmdexec.local.ExecLocal;
import com.gy.event.ApplicationDelayEventPublisher;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.URL;
import java.net.URLConnection;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service
@DS(DB.CS)

@Slf4j
public class AccountUserInfoServiceImpl extends ServiceImpl<AccountUserInfoMapper, AccountUserInfo> implements IAccountUserInfoService {

    @Resource
    private RpaClient rpaClient;

    @Resource
    private IApplicationManagementService applicationManagementService;

    @Resource
    private IAccountInfoService accountInformationSynService;

    @Resource
    private IAccountService accountService;

    @Resource
    private ApplicationDelayEventPublisher applicationDelayEventPublisher;

    @Resource
    private SyncTaskProducer syncTaskProducer;

    @Resource
    private MessageSource messageSource;

    private static final String PORT = "5555";

    enum TaskProgramIdEnum {
        TIKTOK(new String[]{"信息同步", "信息修改"}, new String[]{"97e03d18-b7aa-11ef-8543-0000054c5638", "e2aa885a-9731-11ef-9c78-0000054c5638"}, "tiktok"),
        FACEBOOK(new String[]{"信息同步", "信息修改"}, new String[]{"6a2171e6-37a6-11f0-b3e3-0000054c5638", "08111366-9a7b-11ef-ba3e-0000054c5638"}, "facebook"),
        TWITTER(new String[]{"信息同步", "信息修改"}, new String[]{"94a46b2c-28c5-11f0-856d-0000054c5638", "96fb8364-9a6e-11ef-bd97-0000054c5638"}, "twitter"),
        YOUTUBE(new String[]{"信息同步", "信息修改"}, new String[]{"9fb81dcc-37a2-11f0-9543-0000054c5638", "b8a012a2-9a7f-11ef-b3bc-0000054c5638"}, "youtube"),
        INS(new String[]{"信息同步", "信息修改"}, new String[]{"f6e8ff00-2582-11f0-a366-0000054c5638", "759235fe-2bba-11f0-8413-0000054c5638"}, "ins"),
        TIKTOK_HOT_POST(new String[]{"热帖同步", "null"}, new String[]{"349cffd2-02de-11f0-be10-0000054c5638", "null"}, "tiktok"),

        ;
        private final String[] content;
        private final String[] id;
        private final String name;

        TaskProgramIdEnum(String[] content, String[] id, String name) {
            this.content = content;
            this.id = id;
            this.name = name;
        }
    }

    private static final String TIKTOK_APPID = "1866687481668411393";
    private static final String INS_APPID = "1876806174763102210";
    private static final String X_APPID = "1869588401498497026";
    private static final String FACEBOOK_APPID = "1866860992886112257";
    private static final String YOUTUBE_APPID = "1874008788655390721";

    /**
     * 用户信息同步
     *
     * @param accountUserInfoDTO 请求参数
     * @return 结果
     */
    @Override
    public void syncUserInfo(AccountUserInfoDTO accountUserInfoDTO) {
        // 查询应用
        ApplicationManagement applicationManagement = applicationManagementService.getById(accountUserInfoDTO.getAppId());
        if (EmptyUtil.isNullOrEmpty(applicationManagement)) {
            String message = messageSource.getMessage("application.not.exists",
                    null, "应用不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        // 查询账号
        Account account = accountService.getById(accountUserInfoDTO.getAccountId());
        if (EmptyUtil.isNullOrEmpty(account)) {
            String message = messageSource.getMessage("account.not.exists",
                    null, "账号不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        AccountInfo accountInfo = new AccountInfo();
        RunJobBody runJobBody = new RunJobBody();
        if (accountUserInfoDTO.getAppId().equals(TIKTOK_APPID) && EmptyUtil.isNullOrEmpty(accountUserInfoDTO.getSyncType())) {
            // 执行脚本参数
            runJobBody.setJob_name(TaskProgramIdEnum.TIKTOK.name + TaskProgramIdEnum.TIKTOK.content[0]);
            runJobBody.setProcess_id(TaskProgramIdEnum.TIKTOK.id[0]);
            runJobBody.setInterval(0);
            runJobBody.setPhones_run(Collections.singletonList(account.getDeviceIp() + StrUtil.COLON + PORT));
            // 设置任务类型
            accountInfo.setTaskType(TaskProgramIdEnum.TIKTOK.content[0]);
            // 设置任务名称
            accountInfo.setTitle(accountUserInfoDTO.getAppAccount() + TaskProgramIdEnum.TIKTOK.content[0]);
        } else if (accountUserInfoDTO.getAppId().equals(INS_APPID)) {
            // 执行脚本参数
            runJobBody.setJob_name(TaskProgramIdEnum.INS.name + TaskProgramIdEnum.INS.content[0]);
            runJobBody.setProcess_id(TaskProgramIdEnum.INS.id[0]);
            runJobBody.setInterval(0);
            runJobBody.setPhones_run(Collections.singletonList(account.getDeviceIp() + StrUtil.COLON + PORT));
            // 设置任务类型
            accountInfo.setTaskType(TaskProgramIdEnum.INS.content[0]);
            // 设置任务名称
            accountInfo.setTitle(accountUserInfoDTO.getAppAccount() + TaskProgramIdEnum.INS.content[0]);
        } else if (accountUserInfoDTO.getAppId().equals(X_APPID)) {
            // 执行脚本参数
            runJobBody.setJob_name(TaskProgramIdEnum.TWITTER.name + TaskProgramIdEnum.TWITTER.content[0]);
            runJobBody.setProcess_id(TaskProgramIdEnum.TWITTER.id[0]);
            runJobBody.setInterval(0);
            runJobBody.setPhones_run(Collections.singletonList(account.getDeviceIp() + StrUtil.COLON + PORT));
            // 设置任务类型
            accountInfo.setTaskType(TaskProgramIdEnum.TWITTER.content[0]);
            // 设置任务名称
            accountInfo.setTitle(accountUserInfoDTO.getAppAccount() + TaskProgramIdEnum.TWITTER.content[0]);
        } else if (accountUserInfoDTO.getAppId().equals(YOUTUBE_APPID)) {
            // 执行脚本参数
            runJobBody.setJob_name(TaskProgramIdEnum.YOUTUBE.name + TaskProgramIdEnum.YOUTUBE.content[0]);
            runJobBody.setProcess_id(TaskProgramIdEnum.YOUTUBE.id[0]);
            runJobBody.setInterval(0);
            runJobBody.setPhones_run(Collections.singletonList(account.getDeviceIp() + StrUtil.COLON + PORT));
            // 设置任务类型
            accountInfo.setTaskType(TaskProgramIdEnum.YOUTUBE.content[0]);
            // 设置任务名称
            accountInfo.setTitle(accountUserInfoDTO.getAppAccount() + TaskProgramIdEnum.YOUTUBE.content[0]);
        } else if (accountUserInfoDTO.getAppId().equals(FACEBOOK_APPID)){
            // 执行脚本参数
            runJobBody.setJob_name(TaskProgramIdEnum.FACEBOOK.name + TaskProgramIdEnum.FACEBOOK.content[0]);
            runJobBody.setProcess_id(TaskProgramIdEnum.FACEBOOK.id[0]);
            runJobBody.setInterval(0);
            runJobBody.setPhones_run(Collections.singletonList(account.getDeviceIp() + StrUtil.COLON + PORT));
            // 设置任务类型
            accountInfo.setTaskType(TaskProgramIdEnum.FACEBOOK.content[0]);
            // 设置任务名称
            accountInfo.setTitle(accountUserInfoDTO.getAppAccount() + TaskProgramIdEnum.FACEBOOK.content[0]);
        }else if (accountUserInfoDTO.getSyncType().equals(TaskProgramIdEnum.TIKTOK_HOT_POST.content[0])){
            // 执行脚本参数
            runJobBody.setJob_name(TaskProgramIdEnum.TIKTOK_HOT_POST.name + TaskProgramIdEnum.TIKTOK_HOT_POST.content[0]);
            runJobBody.setProcess_id(TaskProgramIdEnum.TIKTOK_HOT_POST.id[0]);
            runJobBody.setInterval(0);
            runJobBody.setPhones_run(Collections.singletonList(account.getDeviceIp() + StrUtil.COLON + PORT));
            // 设置任务类型
            accountInfo.setTaskType(TaskProgramIdEnum.TIKTOK_HOT_POST.content[0]);
            // 设置任务名称
            accountInfo.setTitle(accountUserInfoDTO.getAppAccount() + TaskProgramIdEnum.TIKTOK_HOT_POST.content[0]);
        }

        // 设置应用类型
        accountInfo.setApplicationType(applicationManagement.getApplicationName().toUpperCase());
        // 设置批次号
        accountInfo.setBatches(UUID.randomUUID().toString());
        // 设置设备ip
        accountInfo.setDeviceIp(account.getDeviceIp());
        // 设置设备编号
        accountInfo.setDeviceNum(account.getDeviceIdx());

        // 设置任务状态为待执行
        accountInfo.setTaskStatus(TaskStatusEnum.BE_EXECUTED);

        // 设置账号名称
        accountInfo.setAccountName(accountUserInfoDTO.getAppAccount());
        // 设置设备别名
        accountInfo.setDeviceAliases(account.getDeviceAliases());

        // 保存任务记录
        accountInformationSynService.save(accountInfo);

        // 查询用户信息
        AccountUserInfo accountUserInfo = this.getOne(new LambdaQueryWrapper<AccountUserInfo>().eq(AccountUserInfo::getAccountId, accountUserInfoDTO.getAccountId()));
        if (Objects.isNull(accountUserInfo)) {
            accountUserInfo = new AccountUserInfo();
            accountUserInfo.setAccountId(accountUserInfoDTO.getAccountId());
            this.save(accountUserInfo);
        }

        // 入队列
        addQueue(accountInfo, accountUserInfo, runJobBody, accountUserInfoDTO);

    }

    private void addQueue(AccountInfo accountInfo, AccountUserInfo accountUserInfo, RunJobBody runJobBody, AccountUserInfoDTO accountUserInfoDTO) {
        syncTaskProducer.sendTaskMessage(accountInfo, accountUserInfo, runJobBody, accountUserInfoDTO);
    }




    /**
     * @param accountUserInfoUpdateDTO 请求参数
     */
    @Override
    public void updateAccountInfo(AccountUserInfoUpdateDTO accountUserInfoUpdateDTO) {
        // 查询应用
        ApplicationManagement applicationManagement = applicationManagementService.getById(accountUserInfoUpdateDTO.getAppId());
        if (EmptyUtil.isNullOrEmpty(applicationManagement)) {
            String message = messageSource.getMessage("application.not.exists",
                    null, "应用不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        // 查询用户
        List<AccountUserInfo> accountUserInfos = this.list(new LambdaQueryWrapper<AccountUserInfo>().eq(AccountUserInfo::getAppName, applicationManagement.getApplicationName()));
        if (EmptyUtil.isNotNullOrEmpty(accountUserInfos)) {
            // 账号名称重复抛异常
            accountUserInfos.forEach(accountUserInfo -> {
                if (EmptyUtil.isNotNullOrEmpty(accountUserInfo.getUserName())) {
                    if (accountUserInfo.getUserName().equals(accountUserInfoUpdateDTO.getUserName())
                            && !accountUserInfo.getId().equals(accountUserInfoUpdateDTO.getId())
                            && accountUserInfo.getAppName().equals(applicationManagement.getApplicationName())) {
                        String message = messageSource.getMessage("user.name.duplicate",
                                null, "用户名称重复", LocaleContextHolder.getLocale());
                        throw new BusinessException(message);
                    }
                }
            });
        }

        // 账号绑定设备情况 走脚本
        if (EmptyUtil.isNotNullOrEmpty(accountUserInfoUpdateDTO.getDeviceId())) {
            // 查询账号
            Account account = accountService.getById(accountUserInfoUpdateDTO.getAccountId());
            if (EmptyUtil.isNullOrEmpty(account)) {
                String message = messageSource.getMessage("account.not.exists",
                        null, "账号不存在", LocaleContextHolder.getLocale());
                throw new BusinessException(message);
            }

            // 执行脚本参数
            RunJobBody runJobBody = new RunJobBody();
            if (applicationManagement.getId().toString().equals(TIKTOK_APPID)) {
                // 设置功能id
                runJobBody.setProcess_id(TaskProgramIdEnum.TIKTOK.id[1]);
                // 设置功能名称
                runJobBody.setJob_name(TaskProgramIdEnum.TIKTOK.content[1]);
            } else if (applicationManagement.getId().toString().equals(FACEBOOK_APPID)) {
                // 设置功能id
                runJobBody.setProcess_id(TaskProgramIdEnum.FACEBOOK.id[1]);
                // 设置功能名称
                runJobBody.setJob_name(TaskProgramIdEnum.FACEBOOK.content[1]);
            } else if (applicationManagement.getId().toString().equals(X_APPID)) {
                // 设置功能id
                runJobBody.setProcess_id(TaskProgramIdEnum.TWITTER.id[1]);
                // 设置功能名称
                runJobBody.setJob_name(TaskProgramIdEnum.TWITTER.content[1]);
            } else if (applicationManagement.getId().toString().equals(YOUTUBE_APPID)) {
                // 设置功能id
                runJobBody.setProcess_id(TaskProgramIdEnum.YOUTUBE.id[1]);
                // 设置功能名称
                runJobBody.setJob_name(TaskProgramIdEnum.YOUTUBE.content[1]);
            } else {
                // 设置功能id
                runJobBody.setProcess_id(TaskProgramIdEnum.INS.id[1]);
                // 设置功能名称
                runJobBody.setJob_name(TaskProgramIdEnum.INS.content[1]);
            }

            runJobBody.setInterval(0);
            runJobBody.setPhones_run(Collections.singletonList(account.getDeviceIp() + StrUtil.COLON + PORT));


            AccountUserInfo accountUserInfo = new AccountUserInfo();
            if (EmptyUtil.isNotNullOrEmpty(accountUserInfoUpdateDTO.getUserName())) {
                // 用户名称
                runJobBody.addVar(var -> var.id("")
                        .name("username")
                        .cuser("")
                        .scope("flow")
                        .value(accountUserInfoUpdateDTO.getUserName())
                        .visible("yes")
                        .dataType("string")
                        .job_editable(true)
                        .exec());

                // 设置用户名称
                accountUserInfo.setUserName(accountUserInfoUpdateDTO.getUserName());
            }

            if (EmptyUtil.isNotNullOrEmpty(accountUserInfoUpdateDTO.getNickName())) {
                // 昵称
                runJobBody.addVar(var -> var.id("")
                        .name("nickName")
                        .cuser("")
                        .scope("flow")
                        .value(accountUserInfoUpdateDTO.getNickName())
                        .visible("yes")
                        .dataType("string")
                        .job_editable(true)
                        .exec());

                // 设置昵称
                accountUserInfo.setNickName(accountUserInfoUpdateDTO.getNickName());
            }

            if (EmptyUtil.isNotNullOrEmpty(accountUserInfoUpdateDTO.getProfile())) {
                // 简介
                runJobBody.addVar(var -> var.id("")
                        .name("profile")
                        .cuser("")
                        .scope("flow")
                        .value(accountUserInfoUpdateDTO.getProfile())
                        .visible("yes")
                        .dataType("string")
                        .job_editable(true)
                        .exec());

                // 设置简介
                accountUserInfo.setProfile(accountUserInfoUpdateDTO.getProfile());
            }

            if (EmptyUtil.isNotNullOrEmpty(accountUserInfoUpdateDTO.getAccountType())) {
                // 账号类型
                runJobBody.addVar(var -> var.id("")
                        .name("accountType")
                        .cuser("")
                        .scope("flow")
                        .value(accountUserInfoUpdateDTO.getAccountType().toString())
                        .visible("yes")
                        .dataType("int")
                        .job_editable(true)
                        .exec());

                // 设置账号类型
                accountUserInfo.setAccountType(accountUserInfoUpdateDTO.getAccountType());
            }

            if (EmptyUtil.isNotNullOrEmpty(accountUserInfoUpdateDTO.getLocation())) {
                // 所在地
                runJobBody.addVar(var -> var.id("")
                        .name("location")
                        .cuser("")
                        .scope("flow")
                        .value(accountUserInfoUpdateDTO.getLocation())
                        .visible("yes")
                        .dataType("string")
                        .job_editable(true)
                        .exec());

                // 设置所在地
                accountUserInfo.setLocation(accountUserInfoUpdateDTO.getLocation());
            }

            if (EmptyUtil.isNotNullOrEmpty(accountUserInfoUpdateDTO.getEMail())) {
                // 电子邮箱
                runJobBody.addVar(var -> var.id("")
                        .name("email")
                        .cuser("")
                        .scope("flow")
                        .value(accountUserInfoUpdateDTO.getEMail())
                        .visible("yes")
                        .dataType("string")
                        .job_editable(true)
                        .exec());

                // 设置电子邮箱
                accountUserInfo.setEMail(accountUserInfoUpdateDTO.getEMail());
            }

            // 上传图像则推送到手机
            if (EmptyUtil.isNotNullOrEmpty(accountUserInfoUpdateDTO.getImageUrl())) {
                try {
                    String fileUrl = accountUserInfoUpdateDTO.getImageUrl();
                    URL url = new URL(fileUrl);
                    URLConnection connection = url.openConnection();
                    InputStream inputStream = connection.getInputStream();
                    // https://10.0.2.100:9090/comfyui/view?filename=ComfyUI_00810_.png&type=output
                    String fileName = RegexUtils.extractBetween(fileUrl, "filename=", "&");
                    FileOutputStream fileOutputStream = new FileOutputStream("/mnt/data/social-media/" + fileName);
                    byte[] buffer = new byte[1024];
                    int len;
                    while ((len = inputStream.read(buffer)) != -1) {
                        fileOutputStream.write(buffer, 0, len);
                    }
                    fileOutputStream.close();
                    inputStream.close();

                } catch (Exception e) {
                    e.printStackTrace();
                }

                // 上传多媒体文件到 android 设备
                try {
                    List<String> medias = StrUtil.split(accountUserInfoUpdateDTO.getImageUrl(), StrUtil.COMMA);
                    if (EmptyUtil.isNotNullOrEmpty(medias)) {
                        ExecResult connectResult = ExecLocal.execCommand(new ConnectCmd(account.getDeviceIp()));
                        log.warn("connect 执行结果: {}", connectResult.getResult());
                        for (String media : medias) {
                            String pathByUrl = URI.getFilenameByUrl(media);
//                          picSet.add(StrUtil.subAfter(pathByUrl, "/", true));
                            log.info("推送图片到手机 media:{}, pathByUrl:{}", media, pathByUrl);
                            ExecResult execResult = ExecLocal.execCommand(new FileCpCmd(account.getDeviceIp() + StrUtil.COLON + PORT, StrUtil.concat(true, "/mnt/data/social-media/", pathByUrl), "/storage/emulated/0/Pictures"));
                            log.warn("cp 执行结果: {}", execResult.getResult());
                        }
                    }
                } catch (Exception e) {
                    log.error("账号：{}，ip：{} ; 无法上传多媒体文件到 android 设备", account.getDeviceIp());

                    log.error("原因：", e);
                }

                // 头像
                runJobBody.addVar(var -> var.id("")
                        .name("image")
                        .cuser("")
                        .scope("flow")
                        .value(accountUserInfoUpdateDTO.getImageUrl())
                        .visible("yes")
                        .dataType("string")
                        .job_editable(true)
                        .exec());

                // 设置头像
                accountUserInfo.setImageUrl(accountUserInfoUpdateDTO.getImageUrl());
            }

            // 频道网站
            if (EmptyUtil.isNotNullOrEmpty(accountUserInfoUpdateDTO.getChannelUrl())) {
                runJobBody.addVar(var -> var.id("")
                        .name("channelUrl")
                        .cuser("")
                        .scope("flow")
                        .value(accountUserInfoUpdateDTO.getChannelUrl())
                        .visible("yes")
                        .dataType("string")
                        .job_editable(true)
                        .exec());

                // 设置频道网站
                accountUserInfo.setChannelUrl(accountUserInfoUpdateDTO.getChannelUrl());
            }

            // 国家地区
            if (EmptyUtil.isNotNullOrEmpty(accountUserInfoUpdateDTO.getAddress())) {
                runJobBody.addVar(var -> var.id("")
                        .name("address")
                        .cuser("")
                        .scope("flow")
                        .value(accountUserInfoUpdateDTO.getAddress())
                        .visible("yes")
                        .dataType("string")
                        .job_editable(true)
                        .exec());

                // 设置国家地区
                accountUserInfo.setAddress(accountUserInfoUpdateDTO.getAddress());
            }

            // 性别
            if (EmptyUtil.isNotNullOrEmpty(accountUserInfoUpdateDTO.getGender())) {
                runJobBody.addVar(var -> var.id("")
                        .name("gender")
                        .cuser("")
                        .scope("flow")
                        .value(accountUserInfoUpdateDTO.getGender())
                        .visible("yes")
                        .dataType("string")
                        .job_editable(true)
                        .exec());

                // 设置性别
                accountUserInfo.setGender(accountUserInfoUpdateDTO.getGender());
            }

            // 出生日期
            if (EmptyUtil.isNotNullOrEmpty(accountUserInfoUpdateDTO.getBirthday())) {
                runJobBody.addVar(var -> var.id("")
                        .name("birthday")
                        .cuser("")
                        .scope("flow")
                        .value(accountUserInfoUpdateDTO.getBirthday())
                        .visible("yes")
                        .dataType("string")
                        .job_editable(true)
                        .exec());

                // 设置出生日期
                accountUserInfo.setBirthday(accountUserInfoUpdateDTO.getBirthday());
            }

            // 兴趣爱好
            if (EmptyUtil.isNotNullOrEmpty(accountUserInfoUpdateDTO.getInterest())) {
                runJobBody.addVar(var -> var.id("")
                        .name("interest")
                        .cuser("")
                        .scope("flow")
                        .value(accountUserInfoUpdateDTO.getInterest())
                        .visible("yes")
                        .dataType("string")
                        .job_editable(true)
                        .exec());

                // 设置兴趣
                accountUserInfo.setInterest(accountUserInfoUpdateDTO.getInterest());
            }

            // 设置加入日期
            if (EmptyUtil.isNotNullOrEmpty(accountUserInfoUpdateDTO.getAccessionDate())) {
                runJobBody.addVar(var -> var.id("")
                        .name("accessionDate")
                        .cuser("")
                        .scope("flow")
                        .value(accountUserInfoUpdateDTO.getAccessionDate())
                        .visible("yes")
                        .dataType("string")
                        .job_editable(true)
                        .exec());

                // 设置加入日期
                accountUserInfo.setAccessionDate(accountUserInfoUpdateDTO.getAccessionDate());
            }

            // 网站链接
            if (EmptyUtil.isNotNullOrEmpty(accountUserInfoUpdateDTO.getWebSiteLink())) {
                runJobBody.addVar(var -> var.id("")
                        .name("webSiteLink")
                        .cuser("")
                        .scope("flow")
                        .value(accountUserInfoUpdateDTO.getWebSiteLink())
                        .visible("yes")
                        .dataType("string")
                        .job_editable(true)
                        .exec());

                // 设置网站链接
                accountUserInfo.setWebSiteLink(accountUserInfoUpdateDTO.getWebSiteLink());
            }

            // 修改用户信息
            accountUserInfo.setId(accountUserInfoUpdateDTO.getId());
            // 设置账号id
            accountUserInfo.setAccountId(accountUserInfoUpdateDTO.getAccountId());
            // 设置应用名称
            accountUserInfo.setAppName(applicationManagement.getApplicationName());
            this.saveOrUpdate(accountUserInfo);

            // 执行脚本
            RunProcessVo<AccountInfoVo> RunProcessVo = rpaClient.runProcess(runJobBody);

            AccountInfo accountInfo = new AccountInfo();
            // 设置应用类型
            accountInfo.setApplicationType(applicationManagement.getApplicationName().toUpperCase());
            // 设置批次号
            accountInfo.setBatches(UUID.randomUUID().toString());
            // 设置设备ip
            accountInfo.setDeviceIp(account.getDeviceIp());
            // 设置设备编号
            accountInfo.setDeviceNum(account.getDeviceIdx());
            // 设置jobId
            accountInfo.setJobId(RunProcessVo.getJob_id());
            // 设置任务状态为执行中
            accountInfo.setTaskStatus(TaskStatusEnum.IN_EXECUTION);
            // 设置任务类型
            accountInfo.setTaskType(TaskProgramIdEnum.TIKTOK.content[1]);
            // 设置任务名称
            accountInfo.setTitle(accountUserInfoUpdateDTO.getAppAccount() + TaskProgramIdEnum.TIKTOK.content[1]);
            // 设置账号名称
            accountInfo.setAccountName(accountUserInfoUpdateDTO.getAppAccount());
            // 设置设备别名
            accountInfo.setDeviceAliases(account.getDeviceAliases());

            // 保存任务记录
            accountInformationSynService.save(accountInfo);

            // 修改任务状态
            applicationDelayEventPublisher.publishEvent(new LoopAccountInfoTaskStatusEvent(new AccountInfoTaskStatusEventSource(accountInfo, accountUserInfoUpdateDTO.getId())));
        } else {
            // 没有绑定设备id，直接修改账号信息，不走脚本
            AccountUserInfo accountUserInfo = new AccountUserInfo();
            // 设置id
            if (EmptyUtil.isNotNullOrEmpty(accountUserInfoUpdateDTO.getId())) {
                accountUserInfo.setId(accountUserInfoUpdateDTO.getId());
            }
            if (EmptyUtil.isNotNullOrEmpty(accountUserInfoUpdateDTO.getUserName())) {
                // 设置用户名称
                accountUserInfo.setUserName(accountUserInfoUpdateDTO.getUserName());
            }
            if (EmptyUtil.isNotNullOrEmpty(accountUserInfoUpdateDTO.getNickName())) {
                // 设置昵称
                accountUserInfo.setNickName(accountUserInfoUpdateDTO.getNickName());
            }
            if (EmptyUtil.isNotNullOrEmpty(accountUserInfoUpdateDTO.getProfile())) {
                // 设置简介
                accountUserInfo.setProfile(accountUserInfoUpdateDTO.getProfile());
            }
            if (EmptyUtil.isNotNullOrEmpty(accountUserInfoUpdateDTO.getAccountType())) {
                // 设置账号类型
                accountUserInfo.setAccountType(accountUserInfoUpdateDTO.getAccountType());
            }
            if (EmptyUtil.isNotNullOrEmpty(accountUserInfoUpdateDTO.getLocation())) {
                // 设置地点
                accountUserInfo.setLocation(accountUserInfoUpdateDTO.getLocation());
            }
            if (EmptyUtil.isNotNullOrEmpty(accountUserInfoUpdateDTO.getEMail())) {
                // 设置电子邮箱
                accountUserInfo.setEMail(accountUserInfoUpdateDTO.getEMail());
            }
            if (EmptyUtil.isNotNullOrEmpty(accountUserInfoUpdateDTO.getImageUrl())) {
                // 设置图片地址
                accountUserInfo.setImageUrl(accountUserInfoUpdateDTO.getImageUrl());
            }
            if (EmptyUtil.isNotNullOrEmpty(accountUserInfoUpdateDTO.getGender())) {
                // 设置性别
                accountUserInfo.setGender(accountUserInfoUpdateDTO.getGender());
            }
            if (EmptyUtil.isNotNullOrEmpty(accountUserInfoUpdateDTO.getBirthday())) {
                // 设置出生日期
                accountUserInfo.setBirthday(accountUserInfoUpdateDTO.getBirthday());
            }
            if (EmptyUtil.isNotNullOrEmpty(accountUserInfoUpdateDTO.getAddress())) {
                // 设置地址
                accountUserInfo.setAddress(accountUserInfoUpdateDTO.getAddress());
            }
            if (EmptyUtil.isNotNullOrEmpty(accountUserInfoUpdateDTO.getInterest())) {
                // 设置兴趣
                accountUserInfo.setInterest(accountUserInfoUpdateDTO.getInterest());
            }
            if (EmptyUtil.isNotNullOrEmpty(accountUserInfoUpdateDTO.getAccessionDate())) {
                // 设置加入日期
                accountUserInfo.setAccessionDate(accountUserInfoUpdateDTO.getAccessionDate());
            }
            if (EmptyUtil.isNotNullOrEmpty(accountUserInfoUpdateDTO.getWebSiteLink())) {
                // 设置网站链接
                accountUserInfo.setWebSiteLink(accountUserInfoUpdateDTO.getWebSiteLink());
            }
            // 设置频道链接
            if (EmptyUtil.isNotNullOrEmpty(accountUserInfoUpdateDTO.getChannelUrl())) {
                accountUserInfo.setChannelUrl(accountUserInfoUpdateDTO.getChannelUrl());
            }
            // 设置账号id
            accountUserInfo.setAccountId(accountUserInfoUpdateDTO.getAccountId());
            // 设置应用名称
            accountUserInfo.setAppName(applicationManagement.getApplicationName());
            // 修改用户信息
            this.saveOrUpdate(accountUserInfo);

        }
    }

    /**
     * 根据id查询用户信息
     *
     * @param id 账号id
     * @return 结果
     */
    @Override
    public AccountUserInfoVO getAccountUserInfo(String id) {
        AccountUserInfo accountUserInfo = this.getOne(new LambdaQueryWrapper<AccountUserInfo>().eq(AccountUserInfo::getAccountId, id));
        if (EmptyUtil.isNullOrEmpty(accountUserInfo)) {
            return new AccountUserInfoVO();
        } else {
            return BeanUtil.toBean(accountUserInfo, AccountUserInfoVO.class);
        }
    }
}
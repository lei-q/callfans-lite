package cn.callfans.social.api.config.server.impl.account;

import cn.callfans.commons.config.DB;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.commons.utils.URI;
import cn.callfans.social.api.config.api.dataobject.BaseDTO;
import cn.callfans.social.api.config.api.dto.account.*;
import cn.callfans.social.api.config.api.dto.forest.body.RunJobBody;
import cn.callfans.social.api.config.api.dto.forest.body.StopJobBody;
import cn.callfans.social.api.config.api.entities.Account;
import cn.callfans.social.api.config.api.entities.AccountPostTask;
import cn.callfans.social.api.config.api.entities.AccountPostTaskDet;
import cn.callfans.social.api.config.api.enums.AppTypeEnum;
import cn.callfans.social.api.config.api.enums.LoginStatusEnum;
import cn.callfans.social.api.config.api.enums.PostTaskDetStatusEnum;
import cn.callfans.social.api.config.api.enums.PostTaskStatusEnum;
import cn.callfans.social.api.config.api.repository.AccountPostTaskDetRepository;
import cn.callfans.social.api.config.api.repository.AccountPostTaskRepository;
import cn.callfans.social.api.config.api.repository.AccountRepository;
import cn.callfans.social.api.config.api.service.account.AccountPostTaskAdminService;
import cn.callfans.social.api.config.api.vo.post.AccountPostTaskDetVO;
import cn.callfans.social.api.config.api.vo.post.AccountPostTaskVO;
import cn.callfans.social.api.config.server.event.PostTaskDelayedExecutionEvent;
import cn.callfans.social.api.config.server.forest.RpaClient;
import cn.callfans.social.api.config.server.forest.vo.rpa.AccountInfoVo;
import cn.callfans.social.api.config.server.forest.vo.rpa.GetTasksVo;
import cn.callfans.social.api.config.server.forest.vo.rpa.RunProcessVo;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONUtil;
import com.alibaba.fastjson.JSON;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.gy.android.cmd.ConnectCmd;
import com.gy.android.cmd.FileCpCmd;
import com.gy.android.cmdexec.ExecResult;
import com.gy.android.cmdexec.local.ExecLocal;
import com.gy.event.ApplicationDelayEventPublisher;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.stream.Collectors;


/**
 * @author lay
 */
@Slf4j
@Service
@DS(DB.CS)

public class AccountPostTaskAdminServiceImpl implements AccountPostTaskAdminService {
    @Resource
    private AccountPostTaskRepository accountPostTaskRepository;

    @Resource
    private AccountPostTaskDetRepository accountPostTaskDetRepository;

    @Resource
    private AccountRepository accountRepository;

    @Resource
    private RpaClient rpaClient;

    @Resource
    private ApplicationDelayEventPublisher publisher;


    @Override
    public AccountPostTaskVO detail(String postSpreadId) {
        AccountPostTaskVO accountPostTaskVO = accountPostTaskRepository.getById(postSpreadId,
                (accountPosttask -> AccountPostTaskVO.convert2Dto(accountPosttask, AccountPostTaskVO.class)));
        return accountPostTaskVO;
    }

    @Override
    public IPage<AccountPostTaskDetVO> pageDetList(AccountPostTaskDetQueryDTO accountPostTaskDetQueryDTO) {

        return accountPostTaskDetRepository.pageList(accountPostTaskDetQueryDTO, (accountPostTaskSub) -> AccountPostTaskDetVO.convert2Dto(accountPostTaskSub, AccountPostTaskDetVO.class));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public AccountPostTask savePostTask(AccountPostTaskSaveDTO accountPostTaskDTO) {

        List<PostAccountDTO> accountDTOs = accountPostTaskDTO.getAccounts();
        if (CollUtil.isEmpty(accountDTOs)) {
            throw new BusinessException("请选择发帖账号");
        }

        List<Account> accounts = accountRepository.list(Wrappers.lambdaQuery(Account.class).in(Account::getId, accountDTOs.stream().map(PostAccountDTO::getId).toList()));

        checkFile(accountPostTaskDTO.getFileUrl());

        accountPostTaskRepository.saveOrUpdate(accountPostTaskDTO.toEntity(() -> {
            AccountPostTask accountPostTask = JSON.parseObject(JSON.toJSONString(accountPostTaskDTO), AccountPostTask.class);
            accountPostTask.setStatus(PostTaskStatusEnum.READ_RUN);
            return accountPostTask;
        }));


        AccountPostTask accountPostTask = accountPostTaskRepository.getOneByJobName(accountPostTaskDTO.getJobName());


        // 先删除所有明细
        accountPostTaskDetRepository.delByMasterId(accountPostTask.getId());

        List<AccountPostTaskDet> accountPostTaskDets = accounts.stream().map(account -> {
            AccountPostTaskDet accountPostTaskDet = new AccountPostTaskDet();
            accountPostTaskDet.setAccountId(account.getId());
            accountPostTaskDet.setAppAccount(account.getAppAccount());
            accountPostTaskDet.setPostTaskId(accountPostTask.getId());
            accountPostTaskDet.setStatus(PostTaskDetStatusEnum.READ_RUN);
            accountPostTaskDet.setDeviceIp(account.getDeviceIp());
            return accountPostTaskDet;
        }).collect(Collectors.toList());


        // 批量保存明细
        accountPostTaskDetRepository.saveBatch(accountPostTaskDets);

        return accountPostTask;

    }

    /**
     * 检查文件
     *
     * @param fileUrl
     */
    private void checkFile(String fileUrl) {
        if (StrUtil.isBlank(fileUrl)) {
            return;
        }

        List<String> files = StrUtil.split(fileUrl, StrUtil.COMMA);

        if (files.size() > 4) {
            throw new BusinessException("上传文件不得超过4个");
        }

        if (files.stream().filter(file -> StrUtil.endWith(file, "mp4") || StrUtil.endWith(file, "mov") || StrUtil.endWith(file, "webm") || StrUtil.endWith(file, "gif")).count() > 1) {
            throw new BusinessException("上传视频文件不得超过1个");
        }

    }

    @Override
    public Map<Long, Long> getDetCountByMasterIds(List<Long> masterIds) {

        LambdaQueryWrapper<AccountPostTaskDet> wrapper = Wrappers.lambdaQuery(AccountPostTaskDet.class).in(AccountPostTaskDet::getPostTaskId, masterIds);

        List<AccountPostTaskDet> dets = accountPostTaskDetRepository.list(wrapper);

        if (CollUtil.isEmpty(dets)) {
            return null;
        }

        return dets.stream().collect(Collectors.groupingBy(AccountPostTaskDet::getPostTaskId, Collectors.counting()));

    }

    @Override
    public Boolean cancel(AccountPostTaskCancelDTO cancelDTO) {

        AccountPostTask accountPostTask = accountPostTaskRepository.getById(cancelDTO.getPostTaskId());

        if (Objects.isNull(accountPostTask)) {

            log.warn("发帖任务不存在：[{}]", cancelDTO.getPostTaskId());

            throw new BusinessException("发帖任务不存在");
        }

        String jobId = accountPostTask.getJobId();

        if (StrUtil.isBlank(jobId)) {
            throw new BusinessException("当前任务未运行，或已中断");
        }

        RunProcessVo runProcessVo = rpaClient.cancelJob(new StopJobBody(jobId));

        if (!runProcessVo.getSuccess()) {
            throw new BusinessException(runProcessVo.getMsg());
        }

        accountPostTask.setStatus(PostTaskStatusEnum.CANCELED);

        accountPostTaskRepository.saveOrUpdate(accountPostTask);

        List<AccountPostTaskDet> postTaskDets = accountPostTaskDetRepository.list(Wrappers.lambdaQuery(AccountPostTaskDet.class)
                .eq(AccountPostTaskDet::getPostTaskId, accountPostTask.getId()));
        if (CollUtil.isNotEmpty(postTaskDets)) {
            for (AccountPostTaskDet postTaskDet : postTaskDets) {
                postTaskDet.setStatus(PostTaskDetStatusEnum.CANCELED);
            }
            accountPostTaskDetRepository.updateBatch(postTaskDets);

            return runProcessVo.getSuccess();

        }

        return true;
    }

    @Override
    @Transactional
    public Boolean publish(AccountPostTaskSaveDTO publishDTO) {

        AccountPostTask accountPostTask = savePostTask(publishDTO);

        List<PostAccountDTO> accountDtos = publishDTO.getAccounts();
        if (CollUtil.isEmpty(accountDtos)) {
            throw new BusinessException("请选择发帖账号");
        }

        //查询账号
        Map<Long, Account> accountMap = accountRepository.list(Wrappers.lambdaQuery(Account.class).in(Account::getId, publishDTO.getAccounts().stream().map(PostAccountDTO::getId).collect(Collectors.toList())))
                .stream().collect(Collectors.toMap(Account::getId, Function.identity(), (o1, o2) -> o1));

        AtomicReference<String> processId = new AtomicReference<>("");
        Set<String> picSet = new HashSet<>();
        List<String> phones = accountDtos.stream().map(accountDto -> {
            Account account = accountMap.get(accountDto.getId());
            if (account == null || !LoginStatusEnum.LOGINED.equals(account.getLoginStatus())) {
                throw new BusinessException("发布失败，账号未登录: " + accountDto.getAppAccount());
            }
            AppTypeEnum convert = AppTypeEnum.convert(account.getAppName());
            if (!convert.isSupported()) processId.set(convert.getScript()[1]);

            // 上传多媒体文件到 android 设备
            try {
                List<String> medias = StrUtil.split(accountPostTask.getFileUrl(), StrUtil.COMMA);
                if (CollUtil.isNotEmpty(medias)) {
                    ExecLocal.execCommand(new ConnectCmd(account.getDeviceIp()));
                    for (String media : medias) {
                        String pathByUrl = URI.getPathByUrl(media);
                        picSet.add(StrUtil.subAfter(pathByUrl, "/", true));
                        try {
                            log.info("推送图片到手机 media:{}, pathByUrl:{}", media, pathByUrl);
                            ExecLocal.execCommand(new FileCpCmd(account.getDeviceIp() + ":5555", StrUtil.concat(true, "/mnt/data/", pathByUrl), "/storage/emulated/0/Pictures"));
                        } catch (IOException e) {
                            throw new RuntimeException(e);
                        }

                    }
                }
            } catch (Exception e) {
                log.error("账号：{}，ip：{} ; 无法上传多媒体文件到 android 设备", account.getAppAccount(), account.getDeviceIp());

                log.error("原因：", e);
            }


            return account.getDeviceIp() + ":5555";
        }).toList();

        // 判断开始时间
        long interval = interval(publishDTO.getStartTime());
        String pics = StrUtil.join(StrUtil.COMMA, picSet);
        if (interval < 0) {
            //立即执行
            nowPublish(accountPostTask, publishDTO, processId, phones, pics);

        } else {
            publisher.publishEvent(new PostTaskDelayedExecutionEvent((val) -> nowPublish(accountPostTask, publishDTO, processId, phones, pics), interval));
        }

        return true;
    }

    /**
     * 更新明细
     *
     * @param accountPostTask
     */
    private void updateTaskDet(AccountPostTask accountPostTask, PostTaskDetStatusEnum statusEnum) {
        // 保存 rpa 的taskId 到发帖任务明细表中
        GetTasksVo tasks = rpaClient.getTasks(accountPostTask.getJobId());
        if (Objects.nonNull(tasks) && CollUtil.isNotEmpty(tasks.getResults())) {
            List<GetTasksVo.RpaTask> rpaTasks = tasks.getResults();

            List<AccountPostTaskDet> postTaskDets = accountPostTaskDetRepository.list(Wrappers.lambdaQuery(AccountPostTaskDet.class)
                    .eq(AccountPostTaskDet::getPostTaskId, accountPostTask.getId()));
            if (CollUtil.isNotEmpty(postTaskDets)) {
                Map<String, AccountPostTaskDet> postTaskDetMap = postTaskDets.stream().collect(Collectors.toMap(AccountPostTaskDet::getDeviceIp, Function.identity(), (o1, o2) -> o1));
                for (GetTasksVo.RpaTask rpaTask : rpaTasks) {
                    log.info("rpa 发布时的作业详情：{}", JSONUtil.toJsonStr(tasks));
                    AccountPostTaskDet postTaskDet = postTaskDetMap.get(rpaTask.getPhoneIp());
                    postTaskDet.setStatus(statusEnum);
                    postTaskDet.setRpaTaskId(rpaTask.getId());
                    if (rpaTask.getStartTime() > 0) {
                        postTaskDet.setStartTime(LocalDateTime.ofInstant(Instant.ofEpochSecond(rpaTask.getStartTime()), ZoneId.systemDefault()));
                    } else {
                        postTaskDet.setStartTime(accountPostTask.getCreateTime());
                    }
                    if (rpaTask.getFinishTime() > 0) {
                        postTaskDet.setEndTime(LocalDateTime.ofInstant(Instant.ofEpochSecond(rpaTask.getFinishTime()), ZoneId.systemDefault()));
                    }

                }
                accountPostTaskDetRepository.updateBatch(postTaskDetMap.values());
            }
        }
    }

    /**
     * 立即发布
     *
     * @param accountPostTask
     * @param publishDTO
     * @param process_id
     * @param phones
     * @param pics
     * @return rpa 平台的 jobId
     */
    private String nowPublish(AccountPostTask accountPostTask, AccountPostTaskSaveDTO
            publishDTO, AtomicReference<String> process_id, List<String> phones, String pics) {
        RunJobBody runJobBody = new RunJobBody();

        runJobBody.setJob_name(publishDTO.getJobName());
        runJobBody.setInterval(0);
        runJobBody.setProcess_id(process_id.get());
        runJobBody.setPhones_run(phones);
        runJobBody.addVar(var -> var.id("")
                .name("text")
                .value(publishDTO.getHeadline())
                .cuser("")
                .scope("flow")
                .visible("yes").dataType("string")
                .job_editable(true).exec()
        );
        runJobBody.addVar(var -> var.id("")
                .name("pics")
                .value(pics)
                .cuser("")
                .scope("flow")
                .visible("yes").dataType("string")
                .job_editable(true).exec()
        );

        RunProcessVo<AccountInfoVo> accountInfoVoRunProcessVo = rpaClient.runProcess(runJobBody);

        String jobId = accountInfoVoRunProcessVo.getJob_id();

        if (StrUtil.isBlank(jobId)) {
            jobId = accountInfoVoRunProcessVo.getData().getJob_id();
        }

        accountPostTask.setJobId(jobId);
        accountPostTask.setStatus(PostTaskStatusEnum.RUNNING);
        accountPostTaskRepository.saveOrUpdate(accountPostTask);

        updateTaskDet(accountPostTask, PostTaskDetStatusEnum.RUNNING);

//        publisher.publishEvent(new LoopTaskStatusEvent(new PostTaskStatusEventSource(accountPostTask), 3L));

        return jobId;
    }

    /**
     * 判断是否立即执行
     *
     * @param startTime 开始时间
     * @return 返回与当前时间相差的秒数
     */
    private long interval(LocalDateTime startTime) {

        if (Objects.isNull(startTime)) {
            return -1;
        }

        return (startTime.toInstant(ZoneOffset.of("+8")).toEpochMilli() - System.currentTimeMillis()) / 1000;

    }

    @Override
    public Boolean rePublish(AccountPostTaskPublishDTO publishDTO) throws IOException {

        AccountPostTask accountPostTask = accountPostTaskRepository.getById(publishDTO.getPostTaskId());

        if (Objects.isNull(accountPostTask)) {

            log.warn("发帖任务不存在：[{}]", publishDTO.getPostTaskId());

            throw new BusinessException("发帖任务不存在");
        }

        List<AccountPostTaskDet> postTaskDets = accountPostTaskDetRepository.list(Wrappers.lambdaQuery(AccountPostTaskDet.class).eq(AccountPostTaskDet::getPostTaskId, publishDTO.getPostTaskId()));

        if (CollUtil.isEmpty(postTaskDets)) {
            log.warn("发帖任务不存在：[{}]", publishDTO.getPostTaskId());
            throw new BusinessException("发帖任务下账号信息不存在");
        }

        //查询账号
        Map<Long, Account> accountMap = accountRepository.list(Wrappers.lambdaQuery(Account.class).in(Account::getId, postTaskDets.stream().map(AccountPostTaskDet::getAccountId).collect(Collectors.toList())))
                .stream().collect(Collectors.toMap(Account::getId, Function.identity(), (o1, o2) -> o1));
        AtomicReference<String> process_id = new AtomicReference<>("");
        Set<String> picSet = new HashSet<>();
        List<String> phones = postTaskDets.stream().map(accountDto -> {
            Account account = accountMap.get(accountDto.getAccountId());
            if (account == null || !LoginStatusEnum.LOGINED.equals(account.getLoginStatus())) {
                throw new BusinessException("发布失败，账号未登录: " + accountDto.getAppAccount());
            }
            AppTypeEnum convert = AppTypeEnum.convert(account.getAppName());
            if (!convert.isSupported())  process_id.set(convert.getScript()[1]);

            // 上传多媒体文件到 android 设备
            try {
                List<String> medias = StrUtil.split(accountPostTask.getFileUrl(), StrUtil.COMMA);
                if (CollUtil.isNotEmpty(medias)) {
                    ExecResult connectResult = ExecLocal.execCommand(new ConnectCmd(account.getDeviceIp()));
                    log.warn("connect 执行结果: {}", connectResult.getResult());
                    for (String media : medias) {
                        String pathByUrl = URI.getPathByUrl(media);
                        picSet.add(StrUtil.subAfter(pathByUrl, "/", true));
                        log.info("推送图片到手机 media:{}, pathByUrl:{}", media, pathByUrl);
                        ExecResult execResult = ExecLocal.execCommand(new FileCpCmd(account.getDeviceIp() + ":5555", StrUtil.concat(true, "/mnt/data/", pathByUrl), "/storage/emulated/0/Pictures"));
                        log.warn("cp 执行结果: {}", execResult.getResult());
                    }
                }
            } catch (Exception e) {
                log.error("账号：{}，ip：{} ; 无法上传多媒体文件到 android 设备", account.getAppAccount(), account.getDeviceIp());

                log.error("原因：", e);
            }

            return account.getDeviceIp() + ":5555";
        }).toList();

        AccountPostTaskSaveDTO accountPostTaskSaveDTO = BaseDTO.convert2Dto(accountPostTask, AccountPostTaskSaveDTO.class);
        // 立即发布
        nowPublish(accountPostTask, accountPostTaskSaveDTO, process_id, phones, StrUtil.join(StrUtil.COMMA, picSet));

        return true;
    }

    @Override
    public Boolean deleteBatch(AccountPostTaskDeleteDTO accountPostTaskDeleteDTO) {

        // 删除主表
        accountPostTaskRepository.delBatchByIds(accountPostTaskDeleteDTO.getPostTaskIds());

        // 删除明细表
        accountPostTaskDetRepository.delBatch(Wrappers.lambdaQuery(AccountPostTaskDet.class).in(AccountPostTaskDet::getPostTaskId, accountPostTaskDeleteDTO.getPostTaskIds()));

        return true;
    }
}

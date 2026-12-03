package cn.callfans.social.api.config.server.event.task;

import cn.callfans.social.api.config.server.forest.RpaClient;
import cn.callfans.social.api.config.api.dto.forest.body.JobResultBody;
import cn.callfans.social.api.config.server.forest.vo.rpa.AccountInfoVo;
import cn.callfans.social.api.config.server.forest.vo.rpa.GetTasksVo;
import cn.callfans.social.api.config.server.forest.vo.rpa.JobResultVo;
import cn.callfans.social.api.config.server.forest.vo.rpa.RunProcessVo;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.commons.utils.EmptyUtil;
import cn.callfans.social.api.config.api.repository.AccountInfoRepository;
import cn.callfans.social.api.config.api.repository.AccountUserInfoRepository;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.social.api.config.api.entities.AccountInfo;
import cn.callfans.social.api.config.api.entities.AccountUserInfo;
import cn.hutool.core.date.DateUtil;
import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import jakarta.annotation.Resource;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;

@Slf4j
@Async
@Component
public class SyncAccountInfoTaskStatusListen {
    @Resource
    private RpaClient rpaClient;

    @Resource
    private AccountInfoRepository accountInfoRepository;

    @Resource
    private AccountUserInfoRepository accountUserInfoRepository;

    @SneakyThrows
    @Async("listenEventThreadPool")
    @EventListener
    public void listenSyncPostTaskStatusEvent(LoopAccountInfoTaskStatusEvent event) {

        log.info("同步任务状态事件：{}", JSONUtil.toJsonStr(event));

        AccountInfoTaskStatusEventSource accountInfoTaskStatusEventSource = (AccountInfoTaskStatusEventSource) event.getSource();
        AccountInfo accountInfo = accountInfoTaskStatusEventSource.getAccountInfo();

        JobResultBody jobResultBody = new JobResultBody();
        jobResultBody.setExecute_type(JobResultBody.ExecuteType.SYNC.getValue());
        jobResultBody.setJob_id(accountInfo.getJobId());

        JobResultVo<AccountInfoVo> jobResult = rpaClient.getJobResult(jobResultBody);
        String state = jobResult.getState();


        long startTime = System.currentTimeMillis();
        while (RunProcessVo.State.RUNNING.equals(state)) {

            // 30分钟后自动失败
            if ((System.currentTimeMillis() - startTime) > 1000 * 60 * 30) {
                state = RunProcessVo.State.FAILED;
                break;
            }
            jobResult = rpaClient.getJobResult(jobResultBody);
            state = jobResult.getState();

            log.info("间隔 10s 轮询一次");
            Thread.sleep(10000);
        }

        log.info("查询事件执行结果：{}", JSONUtil.toJsonStr(jobResult));

        AccountInfo info = accountInfoRepository.getOne(Wrappers.lambdaQuery(AccountInfo.class)
                .eq(AccountInfo::getId, accountInfo.getId()));

        GetTasksVo rpaTasks = rpaClient.getTasks(info.getJobId());

        if (!EmptyUtil.isNullOrEmpty(rpaTasks) && !EmptyUtil.isNullOrEmpty(rpaTasks.getResults())) {
            for (GetTasksVo.RpaTask rpaTask : rpaTasks.getResults()) {
                log.info("rpa 发布时的作业详情：{}", JSONUtil.toJsonStr(rpaTask));

                if (rpaTask.getStartTime() > 0) {
                    // 设置开始时间
                    info.setStartTime(LocalDateTime.ofInstant(Instant.ofEpochSecond(rpaTask.getStartTime()), ZoneId.systemDefault()));
                }
                if (rpaTask.getFinishTime() > 0) {
                    // 设置结束时间
                    info.setEndTime(LocalDateTime.ofInstant(Instant.ofEpochSecond(rpaTask.getFinishTime()), ZoneId.systemDefault()));
                    // 设置执行时间范围
                    info.setExecutionTimeRange(DateUtil.date(LocalDateTime.ofInstant(Instant.ofEpochSecond(rpaTask.getStartTime()), ZoneId.systemDefault())) + "-" + DateUtil.date(LocalDateTime.ofInstant(Instant.ofEpochSecond(rpaTask.getFinishTime()), ZoneId.systemDefault())));

                    // 设置任务id
                    info.setTaskId(rpaTask.getId());
                    if (RunProcessVo.State.SUCCESSFUL.equals(rpaTask.getState())) {
                        log.warn(rpaTask.getPhoneIp() + " 任务执行成功");
                        info.setTaskStatus(TaskStatusEnum.SUCCESS);
                    } else if (RunProcessVo.State.FAILED.equals(rpaTask.getState())) {
                        log.warn(rpaTask.getPhoneIp() + " 任务执行失败");
                        info.setTaskStatus(TaskStatusEnum.FAIL);
                    } else if (RunProcessVo.State.CANCELED.equals(rpaTask.getState())) {
                        log.warn(rpaTask.getPhoneIp() + " 任务被取消");
                        info.setTaskStatus(TaskStatusEnum.CANCEL);
                    }
                    // 更新任务状态
                    accountInfoRepository.updateById(info);

                    // 信息修改更新用户信息任务状态
                    AccountUserInfo accountUserInfo = accountUserInfoRepository.getById(accountInfoTaskStatusEventSource.getId());
                    if (EmptyUtil.isNullOrEmpty(accountUserInfo)){
                        throw new BusinessException("未找到用户信息");
                    }
                    // 设置任务id
                    accountUserInfo.setTaskId(rpaTask.getId());
                    // 设置状态
                    accountUserInfo.setTaskStatus(info.getTaskStatus());
                    // 修改账号用户信息
                    accountUserInfoRepository.updateById(accountUserInfo);
                }
            }
        }
    }
}

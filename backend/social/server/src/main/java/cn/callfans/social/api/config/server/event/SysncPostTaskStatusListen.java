package cn.callfans.social.api.config.server.event;

import cn.callfans.social.api.config.api.dto.forest.body.JobResultBody;
import cn.callfans.social.api.config.api.entities.AccountPostTask;
import cn.callfans.social.api.config.api.entities.AccountPostTaskDet;
import cn.callfans.social.api.config.api.enums.PostTaskDetStatusEnum;
import cn.callfans.social.api.config.api.enums.PostTaskStatusEnum;
import cn.callfans.social.api.config.api.repository.AccountPostTaskDetRepository;
import cn.callfans.social.api.config.api.repository.AccountPostTaskRepository;
import cn.callfans.social.api.config.server.forest.RpaClient;
import cn.callfans.social.api.config.server.forest.vo.rpa.AccountInfoVo;
import cn.callfans.social.api.config.server.forest.vo.rpa.GetTasksVo;
import cn.callfans.social.api.config.server.forest.vo.rpa.JobResultVo;
import cn.callfans.social.api.config.server.forest.vo.rpa.RunProcessVo;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import jakarta.annotation.Resource;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * @author lay
 */
@Slf4j
//@Async
//@Component
@Deprecated
public class SysncPostTaskStatusListen {

    @Resource
    private RpaClient rpaClient;

    @Resource
    private AccountPostTaskRepository accountPostTaskRepository;

    @Resource
    private AccountPostTaskDetRepository accountPostTaskDetRepository;

    @SneakyThrows
//    @Async("listenEventThreadPool")
//    @EventListener
    public void listenSyncPostTaskStatusEvent(LoopTaskStatusEvent event) {

        log.info("开始执行同步状态的事件");

        // 事件源类型守卫：本监听器只处理发帖任务（PostTaskStatusEventSource）。
        // 通用任务（TaskStatusEventSource）由 SyncTaskStatusListen 处理，跳过避免 ClassCastException。
        Object sourceObj = event.getSource();
        if (!(sourceObj instanceof PostTaskStatusEventSource postTaskStatusEventSource)) {
            log.info("非发帖任务事件, 跳过, sourceType={}",
                    sourceObj != null ? sourceObj.getClass().getSimpleName() : "null");
            return;
        }
        AccountPostTask accountPostTask = postTaskStatusEventSource.getAccountPostTask();


        JobResultBody jobResultBody = new JobResultBody();
        jobResultBody.setExecute_type(JobResultBody.ExecuteType.PUBLISH.getValue());
        jobResultBody.setJob_id(accountPostTask.getJobId());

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

        List<AccountPostTaskDet> postTaskDets = accountPostTaskDetRepository.list(Wrappers.lambdaQuery(AccountPostTaskDet.class)
                .eq(AccountPostTaskDet::getPostTaskId, accountPostTask.getId()));
        if (CollUtil.isNotEmpty(postTaskDets)) {
            Map<String, AccountPostTaskDet> postTaskDetMap = postTaskDets.stream().collect(Collectors.toMap(AccountPostTaskDet::getDeviceIp, Function.identity(), (o1, o2) -> o1));
            GetTasksVo rpaTasks = rpaClient.getTasks(accountPostTask.getJobId());
            if (Objects.nonNull(rpaTasks) && CollUtil.isNotEmpty(rpaTasks.getResults())) {
                for (GetTasksVo.RpaTask rpaTask : rpaTasks.getResults()) {
                    log.info("rpa 发布时的作业详情：{}", JSONUtil.toJsonStr(rpaTask));
                    AccountPostTaskDet postTaskDet = postTaskDetMap.get(rpaTask.getPhoneIp());

                    if (rpaTask.getStartTime() > 0) {
                        postTaskDet.setStartTime(LocalDateTime.ofInstant(Instant.ofEpochSecond(rpaTask.getStartTime()), ZoneId.systemDefault()));
                    }
                    if (rpaTask.getFinishTime() > 0) {
                        postTaskDet.setEndTime(LocalDateTime.ofInstant(Instant.ofEpochSecond(rpaTask.getFinishTime()), ZoneId.systemDefault()));
                    }

                    if (RunProcessVo.State.SUCCESSFUL.equals(rpaTask.getState())) {
                        log.warn(rpaTask.getPhoneIp() + " 设备执行成功");
                        postTaskDet.setStatus(PostTaskDetStatusEnum.SUCCESS);
                    } else {
                        log.warn(rpaTask.getPhoneIp() + " 设备执行失败");
                        postTaskDet.setStatus(PostTaskDetStatusEnum.FAILED);
                    }
                }
            }
            accountPostTaskDetRepository.updateBatch(postTaskDetMap.values());
        }

        JobResultVo resultVo = rpaClient.getLink(accountPostTask.getJobId());
        if(Objects.nonNull(resultVo)){
            accountPostTask.setPostLink(String.valueOf(resultVo.getData()));
        }

        if (RunProcessVo.State.SUCCESSFUL.equals(state)) {
            log.warn("执行成功");
            accountPostTask.setStatus(PostTaskStatusEnum.SUCCESS);
        } else {
            log.warn("执行失败");
            accountPostTask.setStatus(PostTaskStatusEnum.FAILED);
        }
        accountPostTaskRepository.updateById(accountPostTask);


    }
}

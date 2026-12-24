package cn.callfans.social.api.config.server.forest;

import cn.callfans.commons.core.domain.ResultResponse;
import cn.callfans.social.api.config.api.dto.forest.body.JobResultBody;
import cn.callfans.social.api.config.api.dto.forest.body.RunJobBody;
import cn.callfans.social.api.config.api.dto.forest.body.StopJobBody;
import cn.callfans.social.api.config.server.forest.vo.rpa.*;
import com.dtflys.forest.annotation.*;
import org.springframework.stereotype.Component;

/**
 * @描述：与RPA交互
 * @创建人： Harman/Kardon
 * @创建时间：2024年05月10日 11:21
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Component
@BaseRequest(baseURL = "#{callfans.rpa.baseUrl}")
public interface RpaClient {

    @Get(url = "/jobs/tasklog/?task_id={taskId}", connectTimeout = 2000, readTimeout = 4000)
    TaskLogResponse getTaskLog(@Var("taskId") String taskId);

    @lombok.Data
    class TaskLogResponse {
        private String log;
        private TaskLogResponse data;

        public String content() {
            return log == null && data != null ? data.getLog() : log;
        }
    }

    /**
     * 获取全部脚本信息
     * @param token
     * @return
     */
    @Get(url = "/processes/?limit=100&offset=0", headers = { "Authorization: ${token}" })
    ResultResponse<RespResultVo> getProcess(@Var("token") String token);

    /**
     * 获取主任务结果
     * @param jobResultBody
     * @return
     */
    @Post(url = "/socials/execute/state", connectTimeout = 10000, readTimeout = 15000)
    JobResultVo<AccountInfoVo> getJobResult(@JSONBody JobResultBody jobResultBody);

    /**
     * 获取任务执行详情
     * @param job
     * @return
     */
    @Get(url = "/jobs/tasks/?job={job}&limit=10&offset=0", connectTimeout = 10000, readTimeout = 15000)
    GetTasksVo getTasks(@Var("job") String job);

    /**
     * 启动任务
     * @param body
     * @return
     */
    @Post(url = "/jobs/run", connectTimeout = 10000, readTimeout = 15000, interceptor = RpaJobEnvInterceptor.class)
    RunProcessVo<AccountInfoVo> runProcess(@JSONBody RunJobBody body);

    /**
     * 停止任务
     * @param stopJobBody
     * @return
     */
    @Post(url = "/jobs/stop", connectTimeout = 10000, readTimeout = 15000)
    RunProcessVo cancelJob(@JSONBody StopJobBody stopJobBody);

    /**
     *
     * @param job
     * @return
     */
    @Get(url = "/jobs/?name={jobName}&limit=1&offset=0", connectTimeout = 10000, readTimeout = 15000)
    GetTasksVo getJobResult(@Var("jobName") String job);

    /**
     * 获取发帖成功后的帖子的连接
     * @param job
     * @return
     */
    @Get(url = "/socials/publish/link/?job_id={job}&limit=10&offset=0")
    JobResultVo getLink(@Var("job") String job);

}

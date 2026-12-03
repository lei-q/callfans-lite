package cn.callfans.social.api.config.server.forest.vo.rpa;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

import java.util.List;

/**
 * 任务列表结果
 * @author lay
 */
@Data
public class GetTasksVo extends RpaVo{
    public List<RpaTask> results;
    @Data
    public static class RpaTask {
        private String id;
        private String job;
        @JsonProperty("start_time")
        private Long startTime;
        @JsonProperty("finish_time")
        private Long finishTime;
        private String phone;
        @JsonProperty("phone_ip")
        private String phoneIp;
        @JsonProperty("phone_port")
        private int phonePort;
        private String state;
        @JsonProperty("create_time")
        private long createTime;
        private String remark;
        @JsonProperty("job_name")
        private String jobName;
    }
}

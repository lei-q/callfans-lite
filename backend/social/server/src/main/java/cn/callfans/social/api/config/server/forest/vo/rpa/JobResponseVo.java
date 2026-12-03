package cn.callfans.social.api.config.server.forest.vo.rpa;

import lombok.Data;

import java.util.List;

@Data
public class JobResponseVo {
    private int count;
    private String next;
    private String previous;
    private List<Job> results;

    @Data
    public class Job {
        private String id;
        private String name;
        private String kind;
        private String process;
        private String process_name;
        private long start_time;
        private long finish_time;
        private String state;
        private String state_name;
        private Object schedule;
        private long create_time;
        private Object create_user;
        private String remark;
        private int device_num;
        private String realname;
    }
}


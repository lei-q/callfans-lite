package cn.callfans.social.api.config.api.dto.sechedule;

import lombok.Data;

import java.util.List;

@Data
public class ScheduleCacheDTO {

    /**
     * 日程id
     */
    private List<String> scheduleIds;
}

package cn.callfans.social.api.config.api.dto.sechedule;

import lombok.Data;

import java.util.List;

@Data
public class ScheduleCacheQueryDTO {

    /**
     * 账号ID列表
     */
    private List<String> accountIds;
}

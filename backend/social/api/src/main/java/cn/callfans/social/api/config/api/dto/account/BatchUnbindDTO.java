package cn.callfans.social.api.config.api.dto.account;

import cn.callfans.social.api.config.api.enums.BatchBindEnum;
import lombok.Data;

import java.util.List;

@Data
public class BatchUnbindDTO {

    /**
     * 设备id集合
     */
    private List<String> deviceIds;

    /**
     * 解绑类型 代理/账号/全部
     */
    private BatchBindEnum type;

    /**
     * 是否删除
     */
    private Boolean isDel;
}

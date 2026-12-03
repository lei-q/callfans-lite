package cn.callfans.social.api.config.server.event.task;

import cn.callfans.social.api.config.api.entities.AccountInfo;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class AccountInfoTaskStatusEventSource {
    /**
     * 账号信息
     */
    private AccountInfo accountInfo;

    /**
     * 账号信息id
     */
    private String id;
}

package cn.callfans.social.api.config.server.event.task;

import cn.callfans.social.api.config.api.entities.AccountInfo;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * @描述：
 * @創建人： Harman/Kardon
 * @創建時間：2024年12月26日 14:18
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class AccountInfoSyncTaskStatusEventSource {
    /**
     * 账号信息
     */
    private AccountInfo accountInfo;
}

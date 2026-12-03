package cn.callfans.social.api.config.server.event;

import cn.callfans.social.api.config.api.entities.AccountPostTask;
import lombok.AllArgsConstructor;
import lombok.Data;

/**
 * @author lay
 */
@Data
@AllArgsConstructor
public class PostTaskStatusEventSource {

    private AccountPostTask accountPostTask;
}

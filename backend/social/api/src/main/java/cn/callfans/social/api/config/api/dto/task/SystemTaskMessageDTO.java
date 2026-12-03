package cn.callfans.social.api.config.api.dto.task;

import cn.callfans.social.api.config.api.dto.account.AccountUserInfoDTO;
import cn.callfans.social.api.config.api.dto.forest.body.RunJobBody;
import cn.callfans.social.api.config.api.entities.*;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class SystemTaskMessageDTO {

    private TaskDTO taskDTo;

    /**
     * 任务信息
     */
    private SystemTask systemTask;
    /**
     * 执行任务信息
     */
    private RunJobBody runJobBody;
    /**
     * 设备信息
     */
    private String deviceId;

    /**
     * 应用功能
     */
    private DynamicForm dynamicForm;

    /**
     * 用户id
     */
    private Long userId;

    /**
     * 任务日志
     */
    private SystemTaskLog systemTaskLog;

    /**
     * 调度任务记录
     */
    private DispatchJobTask dispatchJobTask;

    private AccountInfo accountInfo;

    private AccountUserInfo accountUserInfo;

    private AccountUserInfoDTO accountUserInfoDTO;

    /**
     * AIBOX 槽位抢占连续失败的计时起点（epoch millis），仅调度内部使用。
     * <p>
     * 首次抢占失败时写入，回队后随消息一起带回；超过阈值仍失败则把任务置 FAIL，
     * 避免"盒子一直拿不到槽位 → 任务永远显示队列中且设备不开机"。
     * 抢占成功后消息即被消费，无需清理。
     */
    private Long slotFailSince;
}

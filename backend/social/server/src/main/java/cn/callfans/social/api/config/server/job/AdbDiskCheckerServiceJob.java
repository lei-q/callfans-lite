package cn.callfans.social.api.config.server.job;

import cn.callfans.commons.enums.LoginStatusEnum;
import cn.callfans.commons.utils.json.JsonUtils;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.enums.DeviceStateEnum;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.social.api.config.api.dto.lark.LarkBotSendDTO;
import cn.callfans.social.api.config.api.entities.Account;
import cn.callfans.social.api.config.api.repository.AccountRepository;
import cn.callfans.social.api.config.api.service.lark.LarkBotService;
import cn.hutool.core.collection.CollUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.gy.android.cmd.CheckDishCmd;
import com.gy.android.cmd.RebootCmd;
import com.gy.android.cmdexec.ExecResult;
import com.gy.android.cmdexec.local.ExecLocal;
import com.xxl.job.core.handler.annotation.XxlJob;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;

@Slf4j
@Component
public class AdbDiskCheckerServiceJob {

    @Resource
    private AccountRepository accountRepository;

    @Resource
    private IMobileDeviceService mobileDeviceService;

    private final static String RESULT = "Directory exists";

    @Resource
    private LarkBotService larkBotService;

    private static final String TIKTOK_APPID = "1866687481668411393";
    private static final String INS_APPID = "1876806174763102210";
    private static final String X_APPID = "1869588401498497026";
    private static final String FACEBOOK_APPID = "1866860992886112257";
    private static final String YOUTUBE_APPID = "1874008788655390721";

    @XxlJob(value = "adbDiskCheckerServiceJob")
    public void execute() {
        String diskPath = "/sdcard/Movies";
        // 查询设备
        List<Account> accounts = accountRepository.list(new LambdaQueryWrapper<Account>()
                .eq(Account::getLoginStatus, LoginStatusEnum.LOGINED)
                .in(Account::getAppId, TIKTOK_APPID, INS_APPID, X_APPID, FACEBOOK_APPID, YOUTUBE_APPID));
        if (CollUtil.isEmpty(accounts)) {
            return;
        }
        accounts.stream().filter(account -> !account.getDeviceIp().equals("-")).toList();
        // 过滤重复的设备
        accounts = accounts.stream().distinct().toList();

        List<String> deviceIds = accounts.stream().map(Account::getDeviceId).toList();
        List<MobileDevice> mobileDevices = mobileDeviceService.listByIds(deviceIds);
        if (CollUtil.isEmpty(mobileDevices)) {
            return;
        }
        mobileDevices = mobileDevices.stream().filter(mobileDevice -> mobileDevice.getDeviceStatus().equals(DeviceStateEnum.ONLINE.toString())).toList();
        log.info("设备列表: {}", JsonUtils.toJsonString(mobileDevices.stream().map(MobileDevice::getDeviceIp).toList()));
        List<String> deviceIps = getDeviceIpsWithPort(mobileDevices);
        for (String deviceIp : deviceIps) {
            boolean exists = checkDiskExists(diskPath, deviceIp);
            log.info("设备 {} 磁盘 {} 是否存在: {}", deviceIp, diskPath, exists);
            if (!exists) {
                // 重启设备
                boolean res = rebootDevice(deviceIp);
                log.info("设备 {} 重启结果: {}", deviceIp, res);
                sendLarkMessage(deviceIp);
            }
        }

    }

    private List<String> getDeviceIpsWithPort(List<MobileDevice> mobileDeviceList) {
        return mobileDeviceList.stream()
                .map(MobileDevice::getDeviceIp)
                .map(ip -> ip + ":5555")
                .toList();
    }

    private void sendLarkMessage(String deviceIp) {
        LarkBotSendDTO larkBotSendDTO = new LarkBotSendDTO();
        larkBotSendDTO.setTitle("磁盘通知 请连接vpn查看");
        larkBotSendDTO.setUserId("all");
        larkBotSendDTO.setPrompt(deviceIp + "磁盘挂载失效,设备已重启");
        larkBotSendDTO.setContent("https://callfansai.cn:18443/social_web/Device/ProjectionMatrix");
        log.info("发送消息成功{}", JsonUtils.toJsonString(larkBotSendDTO));
        larkBotService.sendMessage(larkBotSendDTO);
    }

    private boolean checkDiskExists(String path, String device) {
        try {
            ExecResult execResult = ExecLocal.execCommand(new CheckDishCmd(device, path));
            log.info("adb指令{}", execResult.getResult());
            return execResult.getStates();
        } catch (Exception e) {
            log.error("执行ADB命令时发生错误，设备: {}, 路径: {}", device, path, e);
            return false; // 设备检查失败后返回 false
        }
    }

    private boolean rebootDevice(String device) {
        try {
            ExecResult execResult = ExecLocal.execCommand(new RebootCmd(device));
            log.info("adb指令{}", execResult.getResult());
            return execResult.getStates();
        } catch (Exception e) {
            log.info("执行ADB命令时发生错误，设备: {}", device, e);
            return false; // 设备检查失败后返回 false
        }
    }

}

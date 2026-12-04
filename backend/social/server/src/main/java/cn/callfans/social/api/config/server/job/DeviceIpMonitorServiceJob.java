package cn.callfans.social.api.config.server.job;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.social.api.config.api.dto.lark.LarkBotSendDTO;
import cn.callfans.social.api.config.api.entities.AccountJob;
import cn.callfans.social.api.config.api.repository.AccountJobRepository;
import cn.callfans.social.api.config.api.service.lark.LarkBotService;
import cn.hutool.json.JSONObject;
import com.gy.android.cmd.*;
import com.gy.android.cmdexec.ExecResult;
import com.gy.android.cmdexec.local.ExecLocal;
import com.xxl.job.core.handler.annotation.XxlJob;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.impl.client.HttpClients;
import org.apache.http.util.EntityUtils;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.List;

@Component
@Slf4j
public class DeviceIpMonitorServiceJob {
    @Resource
    private AccountJobRepository accountJobRepository;

    @Resource
    private LarkBotService larkBotService;

    private static final String PATH = "/system/bin";
    private static final String NAME = "curl";
    private static final String IN_PATH = "/usr/bin/curl";
    private static final String CONF_PATH = "/etc/resolv.conf";

    @XxlJob("deviceIpMonitorJob")
    public void deviceIpMonitorJob() {
        List<AccountJob> accountJobs = accountJobRepository.list();
        if (accountJobs.isEmpty()) {
            // 没有配置账号任务（Lite 默认如此）不是错误：直接返回，别每轮都记一条 ERROR、让调度记失败
            log.debug("设备 IP 监控：没有账号任务，跳过");
            return;
        }
        accountJobs.forEach(accountJob -> {
            try {

                // 检查是否有curl
                ExecResult curlResult = ExecLocal.execCommand(new CheckPhoneCurlCmd(accountJob.getDeviceIp() + ":5555", PATH, NAME));
                if (!curlResult.getStates()) {
                    throw new BusinessException("adb指令执行失败1");
                }

                if (curlResult.getLineResult() == null || curlResult.getLineResult().isEmpty()) {
                    // 进行推送curl
                    ExecResult execResult = ExecLocal.execCommand(new PushFileToPhoneCmd(accountJob.getDeviceIp() + ":5555", IN_PATH, PATH), true);
                    if (!execResult.getStates()) {
                        throw new BusinessException("adb指令执行失败2");
                    }
                    // resolv.conf追加 nameserver 8.8.8.8
                    ExecResult confResult = ExecLocal.execCommand(new PushConfToPhoneCmd(accountJob.getDeviceIp() + ":5555"));
                    if (!confResult.getStates()) {
                        throw new BusinessException("adb指令执行失败3");
                    }
                }else {
                    // 读取最后一行检查是否是curl
                    String lastLine = curlResult.getLineResult().get(curlResult.getLineResult().size() - 1);
                    if (lastLine.contains("curl")) {
                        // 检查 resolv.conf 中是否存在 nameserver 8.8.8.8
                        ExecResult checkConfResult = ExecLocal.execCommand(new CheckConfCmd(accountJob.getDeviceIp() + ":5555", CONF_PATH));
                        if (!checkConfResult.getStates()) {
                            throw new BusinessException("adb指令执行失败4");
                        }
                        boolean found = false;
                        for (String result : checkConfResult.getLineResult()) {
                            if ("nameserver 8.8.8.8".equals(result)) {
                                found = true;
                                break;
                            }
                        }
                        if (!found) {
                            // 追加 nameserver 8.8.8.8
                            ExecResult confResult = ExecLocal.execCommand(new PushConfToPhoneCmd(accountJob.getDeviceIp() + ":5555"));
                            if (!confResult.getStates()) {
                                throw new BusinessException("adb指令执行失败5");
                            }
                        }
                    }

                }
                // 执行检查ip
                ExecResult execResult = ExecLocal.execCommand(new CheckPhoneIpCmd(accountJob.getDeviceIp() + ":5555"));
                log.info("adb指令执行{}", execResult.getStates());
                log.info("adb指令执行结果{}", execResult.getResult());
                if (!execResult.getStates()) {
                    throw new BusinessException("adb指令执行失败6");
                }
                // 读取数据的最后一行
                String lastLine = execResult.getLineResult().get(execResult.getLineResult().size() - 1);
                log.info("adb指令执行结果最后一行{}", lastLine);
                // 解析IP归属地
                String ipLocation = getIpLocation(lastLine);
                log.info("ip归属地{}", ipLocation);
                // 比较ip是否变更
                if (!lastLine.equals(accountJob.getPublicIp())) {
                    // 发送消息
                    sendAlert(accountJob, lastLine, ipLocation);
                }
            } catch (Exception e) {
                log.error("处理设备 {} 时发生异常: {}", accountJob.getDeviceIp(), e.getMessage());
            }
        });
    }

    private void sendAlert(AccountJob accountJob, String currentIp, String ipLocation) {
        LarkBotSendDTO larkBotSendDTO = new LarkBotSendDTO();
        larkBotSendDTO.setTitle("IP变更告警 请连接vpn查看");
        larkBotSendDTO.setUserId("all");
        larkBotSendDTO.setPrompt("设备" + accountJob.getDeviceIp() + "的手机IP已变更,变更后IP为" + currentIp + ",IP归属地为" + ipLocation);
        larkBotSendDTO.setContent("https://callfansai.cn:18443/social_web/Device/ProjectionMatrix");
        larkBotService.sendMessage(larkBotSendDTO);
    }

    private String getIpLocation(String ip) {
        CloseableHttpClient httpClient = HttpClients.createDefault();
        HttpGet request = new HttpGet("https://ipinfo.io/" + ip + "/json");
        try (CloseableHttpResponse response = httpClient.execute(request)) {
            if (response.getStatusLine().getStatusCode() == 200) {
                String responseBody = EntityUtils.toString(response.getEntity());
                JSONObject jsonObject = new JSONObject(responseBody);
                return jsonObject.getStr("city") + ", " + jsonObject.getStr("region") + ", " + jsonObject.getStr("country");
            } else {
                log.error("Failed to get IP location for IP: {}", ip);
            }
        } catch (IOException e) {
            log.error("Error while getting IP location for IP: {}", ip, e);
        }
        return "Unknown";
    }

}

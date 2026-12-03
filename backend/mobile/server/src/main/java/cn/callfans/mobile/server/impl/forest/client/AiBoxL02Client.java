package cn.callfans.mobile.server.impl.forest.client;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.mobile.server.impl.forest.client.vo.DeviceVo;
import cn.callfans.mobile.server.impl.forest.AI_BOX_Client;
import cn.callfans.mobile.server.impl.forest.client.req.AIBOXOperation;
import cn.callfans.mobile.server.impl.forest.rlt.AIBoxResp;
import cn.hutool.core.util.StrUtil;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;


/**
 * @描述：访问百度盒子客户端
 * @創建人： Harman/Kardon
 * @創建時間：2025年12月9日 13:47
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Slf4j
@Component(value = "aiBoxL02Client")
public class AiBoxL02Client {

    @Resource
    private AI_BOX_Client ai_box_client;

    /** 标准 MAC 地址：xx:xx:xx:xx:xx:xx 或 xx-xx-xx-xx-xx-xx */
    private static final Pattern MAC_PATTERN =
            Pattern.compile("([0-9a-fA-F]{2}[:-]){5}[0-9a-fA-F]{2}");


    /**
     * 通用盒子操作（同步等待响应，调用方应根据返回类型做相应检查）。
     * <p>
     * 返回类型说明：
     * <ul>
     *     <li>{@code create} / {@code stop} / {@code start} → {@link AIBoxResp}</li>
     *     <li>{@code reset} / {@code restart} → {@link cn.callfans.mobile.server.impl.forest.rlt.AIBoxRestartOrResetResp}</li>
     *     <li>{@code info} → {@code List<DeviceVo>}</li>
     * </ul>
     * 因此这里用 {@code Object} 作为返回类型，调用方按已知 opType 自行 cast。
     * 加 {@code default} 兜底覆盖未来新增的 opType（如 remove / rename / backup / restore），避免编译期
     * "switch 表达式未涵盖所有可能的输入值"报错。
     *
     * @param operation 操作（含 opType）
     * @param ip        盒子 IP
     * @return 盒子侧的响应（类型依 opType 而异）
     * @throws BusinessException 当 opType 未实现时
     */
    public Object optAI_BOXDevice(AIBOXOperation operation, String ip) {
        return switch (operation.opTypeEnum()) {
            case CREATE -> ai_box_client.create(ip, operation);
            case STOP -> ai_box_client.stop(ip, operation);
            case START -> ai_box_client.start(ip, operation);
            case RESET -> ai_box_client.reset(ip, operation);
            case RESTART -> ai_box_client.restart(ip, operation);
            case INFO -> devices_AiBox(ip, operation);
            default -> throw new BusinessException("暂不支持的百度盒子操作类型: " + operation.getOpType());
        };
    }

    /**
     * 设备信息
     */
    public List<DeviceVo> devices_AiBox(String ip, AIBOXOperation operation) {
        return toDeviceVoList(ip, ai_box_client.list(ip, operation));
    }

    /**
     * 设备信息（严格读）。
     * <p>
     * {@link #devices_AiBox} 在盒子 info 回包失败时静默降级成空列表，调用方无法区分
     * 「查询失败」和「盒子上确实没有设备」。本方法在回包为空或 code 非成功时直接抛
     * {@link BusinessException}，供「设备是否真的不在盒子上」这类判定使用。
     *
     * @throws BusinessException 盒子回包失败（不要把它当成空列表）
     */
    public List<DeviceVo> devices_AiBoxStrict(String ip) {
        AIBoxResp resp = ai_box_client.list(ip, AIBOXOperation.builder()
                .opType(AIBoxOpType.INFO).status("all").build());
        if (resp == null || !resp.isSuccess()) {
            throw new BusinessException("读取盒子设备列表失败, nodeIp=" + ip
                    + ", code=" + (resp == null ? "null" : resp.getCode())
                    + ", info=" + (resp == null ? "null" : resp.getInfo()));
        }
        return toDeviceVoList(ip, resp);
    }

    private List<DeviceVo> toDeviceVoList(String ip, AIBoxResp resp) {
        List<DeviceVo> result = new ArrayList<>();
        if (resp == null || !resp.isSuccess()) {
            return result;
        }
        resp.parseDevices().forEach(device -> {
            DeviceVo vo = new DeviceVo();
            vo.setDeviceIp(device.getIp());
            vo.setIp(ip);
            vo.setConIdx(device.getPhoneSN());
            vo.setNames(device.getIp());
            vo.setStatus(device.getState());
            vo.setDeviceMac(normalizeMac(device.getMac()));
            vo.setContainerId(device.getVmSN());
            vo.setWsPort(device.getWsPort());
            result.add(vo);
        });
        return result;
    }

    /**
     * 归一盒子 info 回包里的 mac。
     * <p>
     * 线上盒子的 info 数组里偶尔会出现转义/JSON 片段残留，例如
     * {@code \n\t\t"mac" : "00:0a:0b:0a:3b:59"}，直接入库会把整段脏文本写进 {@code device_mac}。
     * 这里优先用 MAC 正则抽取标准地址；抽不到再清掉转义与引号，避免污染设备信息。
     *
     * @param raw 盒子 info 回包中的 mac 原文
     * @return 归一后的 MAC；原文为空时原样返回
     */
    static String normalizeMac(String raw) {
        if (StrUtil.isBlank(raw)) {
            return raw;
        }
        Matcher matcher = MAC_PATTERN.matcher(raw);
        if (matcher.find()) {
            return matcher.group();
        }
        return raw.replace("\\n", "")
                .replace("\\t", "")
                .replace("\"", "")
                .trim();
    }
}

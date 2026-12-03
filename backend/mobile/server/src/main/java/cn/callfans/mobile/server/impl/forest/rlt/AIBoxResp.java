package cn.callfans.mobile.server.impl.forest.rlt;

import cn.callfans.commons.core.domain.BaseEntity;
import com.alibaba.fastjson.JSON;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.util.Collections;
import java.util.List;

/**
 * @描述：
 * @創建人： Harman/Kardon
 * @創建時間：2025年12月09日 14:19
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Slf4j
public class AIBoxResp extends BaseEntity {
    /**
     * 返回值
     */
    private String code;
    /**
     * 返回信息。
     * <p>
     * 盒子回包里 {@code info} 就是一个字符串字段，内容随 opType 而变：
     * <ul>
     *     <li>{@code info} 等查询操作：JSON 数组<b>字符串</b>，如
     *         {@code "[{\"phoneSN\":\"50\",\"vmSN\":\"0\",\"state\":\"RUNNING\",...}]"}</li>
     *     <li>{@code start} / {@code stop} 等状态操作：纯文本，如
     *         {@code "start success."}、
     *         {@code "phone sn:58, config is used with running vm sn:2"}</li>
     * </ul>
     * 这里原样保留盒子返回的原文：状态类回包里的失败原因（如"配置已被运行中的容器占用"）
     * <b>只</b>以纯文本形式出现在这里，是判断"该换哪个容器"的唯一依据。
     */
    private String info;

    public Boolean isSuccess() {
        return "0".equals(code);
    }

    /**
     * 把 {@link #getInfo()} 里的 JSON 数组文本解析成设备列表。
     * <p>
     * 查询类 opType 的 info 是数组字符串；状态类 opType 的 info 是纯文本，解析不了就返回空列表。
     * <p>
     * 早期版本对所有内容都走 {@code JSON.parseArray(...)}，结果纯文本消息会被丢进 fastjson v1 →
     * fastjson2 的 reader 链，最终在 {@code ObjectReaderBean.processExtra -> skipValue} 阶段
     * 抛出 {@code JSONValidException}（offset 7, char s 这类）——这一抛会让整个开机/关机 RPC
     * 失败，即便上层根本用不到设备列表。这里先做一次轻量判型：以 {@code [} 开头才走 JSON 解析。
     *
     * @return 设备列表；info 不是数组文本时返回空列表
     */
    public List<AiBoxDevice> parseDevices() {
        if (info == null || info.isEmpty()) {
            return Collections.emptyList();
        }
        String trimmed = info.trim();
        if (!trimmed.startsWith("[")) {
            // 纯文本消息（如 "start success."），不进入 JSON 解析路径
            log.debug("AIBox info 为非 JSON 内容, 跳过解析. 内容=[{}]", info);
            return Collections.emptyList();
        }
        // 形如 JSON 数组：清理盒子侧历史版本里偶尔混入的字面转义
        String cleaned = info.replace("\\n\\t\\t\\", "")
                .replace("\\n\\t", "")
                .replace("\\n", "");
        try {
            return JSON.parseArray(cleaned, AiBoxDevice.class);
        } catch (Exception e) {
            log.warn("AIBox info JSON 解析失败, 已降级为空列表. 原始内容=[{}], 异常=", info, e);
            return Collections.emptyList();
        }
    }

    @Data
    public static class AiBoxDevice extends BaseEntity {
        /**
         * 设备IP
         */
        private String ip;
        /**
         * mac
         */
        private String mac;

        private Integer phoneSN;

        private String state;

        private String vmSN;

        private Integer wsPort;
    }
}

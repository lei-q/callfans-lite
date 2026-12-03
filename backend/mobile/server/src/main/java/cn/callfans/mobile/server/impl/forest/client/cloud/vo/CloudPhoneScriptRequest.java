package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 云机脚本执行请求（OpenAPI schema: PhoneScriptRequest）。
 * <p>
 * 为运行中的云机创建异步 Shell 脚本任务，使用镜像原生 sh，不注入 set -e 或 pipefail。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CloudPhoneScriptRequest {

    /**
     * 云机编号列表；各编号去除首尾空白后不得重复
     */
    private List<String> phoneCodes;

    /**
     * UTF-8 脚本内容，最大 65536 字节，不允许出现 NUL 字符
     */
    private String script;

    /**
     * 脚本执行时长上限，单位毫秒，范围 1~600000；由节点从脚本启动时计时
     */
    private Integer timeoutMs;
}

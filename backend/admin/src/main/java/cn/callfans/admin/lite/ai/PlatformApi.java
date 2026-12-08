package cn.callfans.admin.lite.ai;

import com.fasterxml.jackson.databind.JsonNode;

/** 机器人访问平台功能的唯一通道：只能调平台已有的 HTTP 接口，并带当前登录用户自己的凭据。 */
public interface PlatformApi {
    /** 返回响应里的 data；业务失败（code != 200）抛 ToolException。 */
    JsonNode call(String method, String path, JsonNode body);

    class ToolException extends RuntimeException {
        public ToolException(String m) { super(m); }
    }
}

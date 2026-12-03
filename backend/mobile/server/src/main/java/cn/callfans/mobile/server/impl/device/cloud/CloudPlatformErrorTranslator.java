package cn.callfans.mobile.server.impl.device.cloud;

import cn.callfans.commons.exception.BusinessException;
import cn.hutool.core.util.StrUtil;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 云平台错误码翻译器。
 * <p>
 * 云 IaaS 开放平台的错误响应体与成功响应体结构一致（{@code code/message/data/traceId}），
 * 拦截器把响应体原样带进异常信息里，这里再把已知错误码翻译成中文提示，
 * 方便前端直接展示；未知错误码原样抛出，保留平台原始信息便于排查。
 *
 * @author everyBody
 */
@Component
public class CloudPlatformErrorTranslator {

    /**
     * 平台「云机未运行或已离线」错误码
     */
    public static final String CODE_DEVICE_NOT_RUNNING = "409604001";

    /**
     * 平台错误响应体中的错误码
     */
    private static final Pattern PLATFORM_JSON_CODE = Pattern.compile("\"code\"\\s*:\\s*(\\d+)");

    /**
     * 平台业务失败信息中的错误码
     */
    private static final Pattern PLATFORM_TEXT_CODE = Pattern.compile("code=(\\d+)");

    /**
     * 平台错误码 -> 友好提示
     */
    private static final Map<String, String> PLATFORM_ERROR_MESSAGES = Map.of(
            "404604001", "云机不存在或不属于当前租户",
            CODE_DEVICE_NOT_RUNNING, "云机未运行或已离线，请先启动云机",
            "422204001", "请求参数校验失败",
            "422204006", "截图预览参数无效",
            "503804001", "云平台依赖服务暂不可用",
            "503804002", "云机连接配置不可用",
            "503804003", "云平台信令签发失败",
            "503804006", "云平台截图缓存或授权不可用");

    /**
     * 判断异常是不是平台返回的「云机未运行或已离线」。
     * <p>
     * 判定要在翻译之前做：翻译后的文案里没有 {@code code=} 片段，提取不到错误码。
     *
     * @param e 平台调用异常
     * @return 是「云机未运行或已离线」返回 true
     */
    public boolean isDeviceNotRunning(BusinessException e) {
        if (e == null) {
            return false;
        }
        return CODE_DEVICE_NOT_RUNNING.equals(extractPlatformCode(e.getMessage()));
    }

    /**
     * 把平台错误码翻译成友好提示，未知错误码原样返回。
     *
     * @param e 平台调用异常
     * @return 转换后的异常
     */
    public BusinessException translate(BusinessException e) {
        if (e == null) {
            return new BusinessException("云平台接口调用失败");
        }
        String message = e.getMessage();
        if (StrUtil.isBlank(message)) {
            return e;
        }
        String code = extractPlatformCode(message);
        if (code == null) {
            return e;
        }
        String friendly = PLATFORM_ERROR_MESSAGES.get(code);
        if (friendly == null) {
            return e;
        }
        return new BusinessException(friendly + "（平台错误码 " + code + "）");
    }

    /**
     * 从异常信息里提取平台错误码。
     *
     * @param message 异常信息
     * @return 平台错误码，提取不到时返回 null
     */
    public String extractPlatformCode(String message) {
        if (StrUtil.isBlank(message)) {
            return null;
        }
        Matcher jsonMatcher = PLATFORM_JSON_CODE.matcher(message);
        if (jsonMatcher.find()) {
            return jsonMatcher.group(1);
        }
        Matcher textMatcher = PLATFORM_TEXT_CODE.matcher(message);
        if (textMatcher.find()) {
            return textMatcher.group(1);
        }
        return null;
    }
}

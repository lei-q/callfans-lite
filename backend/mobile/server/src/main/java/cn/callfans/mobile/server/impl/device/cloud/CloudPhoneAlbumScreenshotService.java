package cn.callfans.mobile.server.impl.device.cloud;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.mobile.server.impl.device.cloud.vo.CloudAlbumScreenshotVO;
import cn.callfans.mobile.server.impl.device.cloud.vo.CloudScriptResultVO;
import cn.hutool.core.util.StrUtil;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 云机截图入相册服务。
 * <p>
 * 平台的截图接口（{@code /open-api/phone/screenshot}、{@code /open-api/phone/screenshot-token}）
 * 只把画面缓存到平台侧、给一个临时地址，<b>不会在云机本地落文件</b>，
 * 所以云机的相册里看不到。这里改成在云机里自己截图：
 * <ol>
 *     <li>用平台的 {@code /open-api/phone/script}（以 root 身份在云机里跑原生 sh）执行 {@code screencap}，
 *     把 PNG 写到 {@code /sdcard/DCIM/Camera}；</li>
 *     <li>再广播一次媒体扫描，让相册立刻能刷出这张图（Android 7 以后 MediaProvider 也会自己监听
 *     {@code /sdcard} 的变化，广播只是保险）；</li>
 *     <li>脚本把保存路径和字节数回显出来，这里解析出来返回。</li>
 * </ol>
 * 文件落在标准相册目录、名字带时间戳，Android 的图库应用能直接扫到。
 *
 * @author everyBody
 */
@Slf4j
@Service
public class CloudPhoneAlbumScreenshotService {

    /**
     * 脚本回显里表示「截图已保存」的前缀
     */
    private static final String SAVED_PREFIX = "SAVED:";

    /**
     * 缺省的相册目录
     */
    private static final String DEFAULT_ALBUM_DIR = "/sdcard/DCIM/Camera";

    /**
     * 相册目录的长度上限
     */
    private static final int MAX_ALBUM_DIR_LENGTH = 200;

    /**
     * 相册目录的白名单：只允许 /sdcard/ 下的字母、数字、点、下划线与连字符
     */
    private static final Pattern ALBUM_DIR_PATTERN =
            Pattern.compile("^/sdcard(/[A-Za-z0-9._-]+)+$");

    /**
     * 脚本回显里表示「截图失败」的前缀
     */
    private static final String FAILED_PREFIX = "SCREENCAP_FAILED:";

    /**
     * 云机里的相册目录
     */
    @Value("${callfans.cloud.screenshot.album-dir:/sdcard/DCIM/Camera}")
    private String albumDir;

    /**
     * 脚本执行时长上限（毫秒）
     */
    @Value("${callfans.cloud.screenshot.timeout-ms:60000}")
    private int defaultTimeoutMs;

    @Resource
    private CloudPhoneScriptService scriptService;

    /**
     * 给云机截图并存进相册目录。
     *
     * @param deviceIds 我们平台的设备编号集合
     * @param directory 相册目录，为空时用配置的默认目录
     * @param timeoutMs 脚本执行时长上限（毫秒），为空用默认值
     * @return 每台云机的截图结果
     */
    public List<CloudAlbumScreenshotVO> screenshot(List<String> deviceIds, String directory, Integer timeoutMs) {
        String dir = normalizeDir(directory);
        String script = buildScript(dir);
        int timeout = timeoutMs == null || timeoutMs <= 0 ? defaultTimeoutMs : timeoutMs;
        List<CloudScriptResultVO> scriptResults = scriptService.execute(deviceIds, script, timeout);
        List<CloudAlbumScreenshotVO> results = new ArrayList<>();
        if (scriptResults == null) {
            return results;
        }
        for (CloudScriptResultVO scriptResult : scriptResults) {
            results.add(toResult(scriptResult));
        }
        return results;
    }

    /**
     * 拼截图脚本。
     * <p>
     * 平台用镜像自带的 sh，不会自动开启 {@code set -e}，所以这里逐步判断退出码；
     * 输出里回显一行 {@code SAVED:路径:字节数}，靠它把结果带回来。
     *
     * @param dir 相册目录
     * @return 脚本内容
     */
    private String buildScript(String dir) {
        // 目录已经过了白名单校验（不含引号等 shell 元字符），这里再加一层单引号
        return "DIR='" + dir + "'\n"
                + "TS=$(date +%Y%m%d_%H%M%S)\n"
                + "FILE=$DIR/screenshot_$TS.png\n"
                + "mkdir -p $DIR || exit 1\n"
                + "screencap -p $FILE\n"
                + "CODE=$?\n"
                + "if [ $CODE -ne 0 ]; then\n"
                + "  echo \"" + FAILED_PREFIX + "$CODE\"\n"
                + "  exit $CODE\n"
                + "fi\n"
                + "SIZE=$(wc -c < $FILE | tr -d ' ')\n"
                + "am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file://$FILE >/dev/null 2>&1\n"
                + "am broadcast -a android.intent.action.MEDIA_MOUNTED -d file://$DIR >/dev/null 2>&1\n"
                + "echo \"" + SAVED_PREFIX + "$FILE:$SIZE\"\n"
                + "exit 0\n";
    }

    /**
     * 把脚本执行结果整理成截图结果。
     *
     * @param scriptResult 脚本执行结果
     * @return 截图结果
     */
    private CloudAlbumScreenshotVO toResult(CloudScriptResultVO scriptResult) {
        String output = scriptResult.getOutput();
        String path = extractValue(output, SAVED_PREFIX);
        String failure = extractValue(output, FAILED_PREFIX);
        boolean scriptOk = Boolean.TRUE.equals(scriptResult.getSuccess());
        Long size = null;
        if (StrUtil.isNotBlank(path)) {
            String[] parts = path.split(":");
            path = parts[0];
            if (parts.length > 1) {
                try {
                    size = Long.parseLong(parts[1].trim());
                } catch (NumberFormatException e) {
                    log.warn("截图字节数解析失败：[{}]", parts[1]);
                }
            }
        }
        boolean success = scriptOk && StrUtil.isNotBlank(path);
        String remark;
        if (success) {
            remark = "截图已保存到云机相册目录";
        } else if (StrUtil.isNotBlank(failure)) {
            remark = "截图失败，screencap 退出码：" + failure.trim();
        } else if (!scriptOk) {
            remark = StrUtil.blankToDefault(scriptResult.getRemark(), "截图脚本执行失败");
        } else {
            remark = "截图脚本执行完了，但没拿到保存路径";
        }
        return CloudAlbumScreenshotVO.builder()
                .deviceId(scriptResult.getDeviceId())
                .phoneCode(scriptResult.getPhoneCode())
                .taskId(scriptResult.getTaskId())
                .filePath(path)
                .fileName(StrUtil.isBlank(path) ? null : path.substring(path.lastIndexOf('/') + 1))
                .fileSize(size)
                .exitCode(scriptResult.getExitCode())
                .success(success)
                .remark(remark)
                .build();
    }

    /**
     * 从脚本输出里取某个前缀后面的值。
     *
     * @param output 脚本输出
     * @param prefix 前缀
     * @return 前缀后面的值；没有则返回 null
     */
    private static String extractValue(String output, String prefix) {
        if (StrUtil.isBlank(output)) {
            return null;
        }
        for (String line : output.split("\\r?\\n")) {
            String trimmed = line.trim();
            if (trimmed.startsWith(prefix)) {
                return trimmed.substring(prefix.length()).trim();
            }
        }
        return null;
    }

    /**
     * 规整相册目录。
     * <p>
     * 目录会被拼进云机里以 root 身份执行的脚本，所以这里做严格白名单：
     * 只能是以 {@code /sdcard/} 开头、由字母数字与 {@code . _ -} 组成的路径，
     * 不允许空格、引号、{@code $ ; & | > < ` \ newline} 等任何 shell 元字符，
     * 也不允许点路径段 —— 否则就是命令注入。
     *
     * @param directory 目录
     * @return 规整后的目录
     */
    private String normalizeDir(String directory) {
        String dir = StrUtil.isBlank(directory) ? albumDir : directory.trim();
        if (StrUtil.isBlank(dir)) {
            dir = DEFAULT_ALBUM_DIR;
        }
        if (!dir.startsWith("/")) {
            dir = "/" + dir;
        }
        while (dir.endsWith("/")) {
            dir = dir.substring(0, dir.length() - 1);
        }
        if (dir.length() > MAX_ALBUM_DIR_LENGTH) {
            throw new BusinessException("相册目录过长");
        }
        if (!ALBUM_DIR_PATTERN.matcher(dir).matches()) {
            throw new BusinessException("相册目录只能位于 /sdcard/ 下，且只能包含字母、数字与 . _ - 这些字符");
        }
        for (String segment : dir.split("/")) {
            if (".".equals(segment) || "..".equals(segment)) {
                throw new BusinessException("相册目录不能包含点路径段");
            }
        }
        return dir;
    }
}

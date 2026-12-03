package cn.callfans.mobile.server.impl.device.cloud;

import cn.callfans.mobile.server.impl.device.cloud.vo.CloudScriptResultVO;
import cn.hutool.core.util.StrUtil;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 云机命令执行服务（走云平台开放平台的脚本接口）。
 * <p>
 * 云机的 {@code adbd} 只接一条 TCP 传输，谁先连上谁占着名额，
 * RPA 那边就再也连不上了（现象是 adb 设备变 {@code offline}、Appium 报找不到设备）。
 * 所以「只建通道」模式下应用不能自己连云机的 ADB，需要在云机上做点什么时，
 * 改用平台的 {@code POST /open-api/phone/script}：它是以 root 身份在云机里跑原生 sh，
 * 跟 ADB 传输完全没关系，互不干扰。
 * <p>
 * 云机里自带的 {@code am}、{@code pm}、{@code dumpsys}、{@code input}、{@code reboot}
 * 等命令都能直接用，所以常见的设备控制动作都能用脚本替代 adb。
 *
 * @author everyBody
 */
@Slf4j
@Service
public class CloudPhoneShellService {

    /**
     * 磁盘检查脚本的回显内容，与原来 adb 版 {@code CheckDishCmd} 的判定口径保持一致
     */
    private static final String DISK_EXISTS_MARK = "Directory exists";

    /**
     * 路径白名单：只允许绝对路径，路径段里只能有字母、数字与 {@code . _ -}
     * <p>
     * 路径会被拼进云机里以 root 身份执行的脚本，不允许空格、引号、
     * {@code $ ; & | > < ` \ newline} 等任何 shell 元字符，也不允许点路径段。
     */
    private static final Pattern SAFE_ABS_PATH_PATTERN =
            Pattern.compile("^/[A-Za-z0-9._-]+(/[A-Za-z0-9._-]+)*$");

    /**
     * 路径的长度上限
     */
    private static final int MAX_PATH_LENGTH = 200;

    /**
     * 反斜杠（单引号里转义单引号时要用）
     */
    private static final char BACKSLASH = (char) 92;

    /**
     * 脚本里的换行
     * <p>
     * 用字符码拼出来，脚本内容里就不用再担心转义了。
     */
    private static final String NL = String.valueOf((char) 10);

    /**
     * 脚本输出里「文件没设上时间」的标记
     */
    private static final String TOUCH_FAILED_MARK = "TOUCH_FAILED:";

    /**
     * 脚本输出里「文件不在云机里」的标记
     */
    private static final String FILE_MISSING_MARK = "FILE_MISSING:";

    /**
     * {@code touch -t} 用的时间格式：{@code [[CC]YY]MMDDhhmm[.ss]}
     */
    private static final DateTimeFormatter TOUCH_TIME_FORMATTER =
            DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    /**
     * {@code touch -d} 用的时间格式
     */
    private static final DateTimeFormatter TOUCH_DATE_FORMATTER =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /**
     * 重启脚本的等待上限（毫秒）
     * <p>
     * 云机重启会把正在跑的脚本任务打断，平台那边拿不到终态，
     * 所以这里不等太久，脚本被受理就算成功。
     */
    private static final int REBOOT_TIMEOUT_MS = 15_000;

    /**
     * 脚本执行服务
     */
    @Resource
    private CloudPhoneScriptService scriptService;

    /**
     * 在云机里跑一段脚本。
     *
     * @param deviceId  我们平台的设备编号（{@code mobile_device.id}）
     * @param script    脚本内容
     * @param timeoutMs 脚本执行时长上限（毫秒），为空用平台默认值
     * @return 执行结果；出异常时返回 null
     */
    public CloudScriptResultVO execScript(String deviceId, String script, Integer timeoutMs) {
        if (StrUtil.isBlank(deviceId)) {
            log.warn("设备编号为空，跳过云机脚本执行");
            return null;
        }
        try {
            List<CloudScriptResultVO> results =
                    scriptService.execute(Collections.singletonList(deviceId), script, timeoutMs);
            if (results == null || results.isEmpty()) {
                log.warn("云机[{}]脚本执行没有返回结果", deviceId);
                return null;
            }
            return results.get(0);
        } catch (Exception e) {
            log.error("云机[{}]脚本执行失败", deviceId, e);
            return null;
        }
    }

    /**
     * 检查云机里的目录还在不在。
     * <p>
     * 用来判断设备的磁盘挂载有没有失效：挂载失效时目录不存在，需要重启设备。
     * 语义与原来 adb 版的 {@code CheckDishCmd} 一致。
     *
     * @param deviceId 我们平台的设备编号
     * @param path     目录路径
     * @return 目录存在返回 true；不存在、路径不合法或执行失败返回 false
     */
    public boolean diskExists(String deviceId, String path) {
        String safePath;
        try {
            safePath = normalizePath(path);
        } catch (Exception e) {
            log.error("云机[{}]磁盘检查路径不合法：[{}]", deviceId, path, e);
            return false;
        }
        // 平台用镜像自带的 sh，不会自动开启 set -e，所以这里逐步判断退出码
        String script = "if [ -d '" + safePath + "' ]; then\n"
                + "  echo \"" + DISK_EXISTS_MARK + "\"\n"
                + "  exit 0\n"
                + "fi\n"
                + "exit 1\n";
        CloudScriptResultVO result = execScript(deviceId, script, null);
        if (result == null) {
            return false;
        }
        boolean exists = Boolean.TRUE.equals(result.getSuccess())
                && StrUtil.isNotBlank(result.getOutput())
                && result.getOutput().contains(DISK_EXISTS_MARK);
        if (!exists) {
            log.warn("云机[{}]目录[{}]不存在，脚本结果：exitCode={}, remark={}",
                    deviceId, safePath, result.getExitCode(), result.getRemark());
        }
        return exists;
    }

    /**
     * 重启云机。
     * <p>
     * 重启会把正在跑的脚本任务打断，平台那边未必拿得到终态，
     * 所以这里只要脚本被平台受理就算成功，设备重连由 RPA 侧的 adb server
     * 自动重连与隧道管理器重建会话兜底。
     *
     * @param deviceId 我们平台的设备编号
     * @return 脚本被受理返回 true；没被受理返回 false
     */
    public boolean reboot(String deviceId) {
        CloudScriptResultVO result = execScript(deviceId, "reboot\n", REBOOT_TIMEOUT_MS);
        if (result == null) {
            return false;
        }
        boolean accepted = StrUtil.isNotBlank(result.getTaskId());
        if (!accepted) {
            log.warn("云机[{}]重启脚本没被平台受理：{}", deviceId, result.getRemark());
        }
        return accepted;
    }

    /**
     * 在云机里创建目录，目录已存在也算成功。
     *
     * @param deviceId 我们平台的设备编号
     * @param dirPath  目录路径
     * @return 创建成功返回 true
     */
    public boolean createDir(String deviceId, String dirPath) {
        String path;
        try {
            path = quoteShellPath(dirPath);
        } catch (Exception e) {
            log.error("云机[{}]目录路径不合法：[{}]", deviceId, dirPath, e);
            return false;
        }
        String script = "mkdir -p " + path + NL;
        CloudScriptResultVO result = execScript(deviceId, script, null);
        if (result == null) {
            return false;
        }
        boolean ok = Boolean.TRUE.equals(result.getSuccess())
                && result.getExitCode() != null && result.getExitCode() == 0;
        if (!ok) {
            log.warn("云机[{}]创建目录[{}]失败，脚本结果：exitCode={}, remark={}",
                    deviceId, dirPath, result.getExitCode(), result.getRemark());
        }
        return ok;
    }

    /**
     * 设置云机里文件的修改时间，并刷新媒体索引。
     * <p>
     * 平台推进云机的文件带的是平台自己的时间戳，素材要按发布顺序排列
     * （RPA 靠「最新的几个文件」挑素材），所以推完必须把时间改成排好的顺序。
     * 媒体索引不刷新的话，相册/图库里看不到刚推进去的文件。
     * <p>
     * 这一步合并成一次脚本提交：脚本接口是异步任务 + 轮询终态，
     * 每多一次往返就多几秒，素材一多就拖得明显。
     *
     * @param deviceId 我们平台的设备编号
     * @param fileTimes 文件路径 → 要设置的修改时间
     * @param scanDir  要刷新索引的目录
     * @return 脚本执行成功返回 true
     */
    public boolean applyFileTimesAndRefreshIndex(String deviceId, Map<String, LocalDateTime> fileTimes, String scanDir) {
        if (fileTimes == null || fileTimes.isEmpty()) {
            log.info("云机[{}]没有要设置时间的文件，跳过", deviceId);
            return true;
        }
        List<String> lines = new ArrayList<>();
        List<String> paths = new ArrayList<>();
        for (Map.Entry<String, LocalDateTime> entry : fileTimes.entrySet()) {
            String path;
            try {
                path = quoteShellPath(entry.getKey());
            } catch (Exception e) {
                log.error("云机[{}]文件路径不合法：[{}]", deviceId, entry.getKey(), e);
                continue;
            }
            LocalDateTime time = entry.getValue();
            if (time == null) {
                continue;
            }
            // 失败标记里带序号，不带路径：路径里可能有引号之类的字符，塞进 echo 容易出问题
            int index = paths.size();
            paths.add(entry.getKey());
            // 文件不存在时不要 touch，否则会凭空造出一个空文件
            lines.add("if [ -f " + path + " ]; then");
            // 先按绝对时间戳设置（跟原来 adb push 保留 mtime 的效果一致，不受云机时区影响），
            // 云机里的 touch 不认 @时间戳 时退回按墙钟字符串设置
            lines.add("  touch -d " + quoteShellArg("@" + epochOf(time)) + " " + path
                    + " || touch -t " + time.format(TOUCH_TIME_FORMATTER) + " " + path
                    + " || touch -d " + quoteShellArg(time.format(TOUCH_DATE_FORMATTER)) + " " + path
                    + " || echo \"" + TOUCH_FAILED_MARK + index + "\"");
            lines.add("else");
            lines.add("  echo \"" + FILE_MISSING_MARK + index + "\"");
            lines.add("fi");
            // 刷一次媒体索引，相册/图库才知道来了新文件
            lines.add("am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d "
                    + quoteShellArg("file://" + entry.getKey()) + " >/dev/null 2>&1");
        }
        try {
            String scanPath = validateShellPath(scanDir);
            lines.add("am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d "
                    + quoteShellArg("file://" + scanPath) + " >/dev/null 2>&1");
            lines.add("am broadcast -a android.intent.action.MEDIA_MOUNTED -d "
                    + quoteShellArg("file://" + scanPath) + " >/dev/null 2>&1");
            lines.add("exit 0");
        } catch (Exception e) {
            log.error("云机[{}]媒体索引目录不合法：[{}]", deviceId, scanDir, e);
            return false;
        }
        String script = String.join(NL, lines) + NL;
        CloudScriptResultVO result = execScript(deviceId, script, null);
        if (result == null) {
            return false;
        }
        boolean ok = Boolean.TRUE.equals(result.getSuccess());
        String output = result.getOutput();
        List<String> touched = extractMarkedPaths(output, TOUCH_FAILED_MARK, paths);
        if (!touched.isEmpty()) {
            ok = false;
            log.warn("云机[{}]这些文件没设上时间：{}", deviceId, touched);
        }
        List<String> missing = extractMarkedPaths(output, FILE_MISSING_MARK, paths);
        if (!missing.isEmpty()) {
            ok = false;
            log.warn("云机[{}]这些文件在云机里不存在：{}", deviceId, missing);
        }
        if (!ok) {
            log.warn("云机[{}]设置文件时间/刷新索引失败，脚本结果：exitCode={}, remark={}",
                    deviceId, result.getExitCode(), result.getRemark());
        }
        return ok;
    }

    /**
     * 把本地时间换算成 Unix 时间戳（秒）。
     * <p>
     * 用绝对时间戳而不是墙钟字符串，云机的时区跟标准服务不一致时也不会差几个小时。
     *
     * @param time 本地时间
     * @return Unix 时间戳（秒）
     */
    private static long epochOf(LocalDateTime time) {
        return time.atZone(ZoneId.systemDefault()).toEpochSecond();
    }

    /**
     * 从脚本输出里找出带某个标记的文件。
     *
     * @param output 脚本输出
     * @param mark   标记前缀
     * @param paths  文件路径（与脚本里的序号一一对应）
     * @return 被标记的文件路径
     */
    private static List<String> extractMarkedPaths(String output, String mark, List<String> paths) {
        List<String> marked = new ArrayList<>();
        if (StrUtil.isBlank(output)) {
            return marked;
        }
        for (String line : output.split("\\r?\\n")) {
            String trimmed = line.trim();
            if (!trimmed.startsWith(mark)) {
                continue;
            }
            int index = -1;
            try {
                index = Integer.parseInt(trimmed.substring(mark.length()).trim());
            } catch (NumberFormatException e) {
                log.warn("脚本输出里的标记解析失败：[{}]", trimmed);
            }
            if (index >= 0 && index < paths.size()) {
                marked.add(paths.get(index));
            }
        }
        return marked;
    }

    /**
     * 校验并转义路径，供脚本使用。
     *
     * @param path 路径
     * @return 转义后的路径（带单引号）
     */
    private String quoteShellPath(String path) {
        return quoteShellArg(validateShellPath(path));
    }

    /**
     * 校验路径。
     * <p>
     * 与 {@link #normalizePath(String)} 的严格 ASCII 白名单不同，这里允许中文等字符
     * （素材目录名里拼了账号名），但仍然要求绝对路径、不含控制字符、不含空路径段与点路径段。
     *
     * @param path 路径
     * @return 校验后的路径
     */
    private String validateShellPath(String path) {
        if (StrUtil.isBlank(path)) {
            throw new IllegalArgumentException("路径不能为空");
        }
        String trimmed = path.trim();
        if (trimmed.length() > MAX_PATH_LENGTH) {
            throw new IllegalArgumentException("路径过长");
        }
        if (!trimmed.startsWith("/")) {
            throw new IllegalArgumentException("路径必须是绝对路径");
        }
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (c < 0x20 || c == 0x7F) {
                throw new IllegalArgumentException("路径不能包含控制字符");
            }
        }
        // split 会丢掉结尾的空段，所以结尾带斜杠的目录路径不会被误判
        String[] segments = trimmed.split("/");
        for (int i = 1; i < segments.length; i++) {
            String segment = segments[i];
            if (segment.isEmpty() || ".".equals(segment) || "..".equals(segment)) {
                throw new IllegalArgumentException("路径不能包含空路径段或点路径段");
            }
        }
        return trimmed;
    }

    /**
     * 把值转义成 shell 的单引号参数。
     *
     * @param value 值
     * @return 带单引号的参数
     */
    private static String quoteShellArg(String value) {
        if (value == null) {
            return "''";
        }
        if (value.indexOf('\'') < 0) {
            return "'" + value + "'";
        }
        // 单引号里的单引号要先断开引号、转义、再接上
        return "'" + value.replace("'", "'" + BACKSLASH + "''") + "'";
    }

    /**
     * 规整要检查的目录路径。
     *
     * @param path 目录路径
     * @return 规整后的路径
     */
    private String normalizePath(String path) {
        if (StrUtil.isBlank(path)) {
            throw new IllegalArgumentException("目录路径不能为空");
        }
        String trimmed = path.trim();
        if (trimmed.length() > MAX_PATH_LENGTH) {
            throw new IllegalArgumentException("目录路径过长");
        }
        if (!SAFE_ABS_PATH_PATTERN.matcher(trimmed).matches()) {
            throw new IllegalArgumentException("目录路径只能包含字母、数字与 . _ - 这些字符，且必须是绝对路径");
        }
        for (String segment : trimmed.split("/")) {
            if (".".equals(segment) || "..".equals(segment)) {
                throw new IllegalArgumentException("目录路径不能包含点路径段");
            }
        }
        return trimmed;
    }
}

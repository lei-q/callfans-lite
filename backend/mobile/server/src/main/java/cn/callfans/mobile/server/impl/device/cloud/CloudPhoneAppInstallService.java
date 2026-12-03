package cn.callfans.mobile.server.impl.device.cloud;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.mobile.server.impl.device.cloud.vo.CloudInstallOutcome;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiClient;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiService;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneAcceptedTask;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneAppInstallRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneRejectedTask;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneTaskData;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudTaskInfoItem;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.gy.oss.OssUtil;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 云机应用安装服务。
 * <p>
 * 云机（{@code mobile_arm_server.chip_code = CLOUD_PHONE}）跑在云平台容器里，
 * 本地那套「下 APK → adb install」的路子对云机不适用，云机安装统一走云 IaaS 开放平台：
 * <ol>
 *     <li>{@code POST /open-api/storage/upload-sts}：把安装包登记成当前租户的租户文件，
 *     平台按文件摘要（SHA-256）判断是否命中秒传，命中时直接返回可用的 {@code fileTid}，
 *     未命中时返回对象存储的 STS 临时凭据；</li>
 *     <li>用 STS 凭据把安装包直传到平台的对象存储；</li>
 *     <li>{@code POST /open-api/storage/upload-probe}：轮询平台侧的校验进度，
 *     等文件状态变成「可用」；</li>
 *     <li>{@code POST /open-api/phone/app/install}：按 {@code fileTid} 给云机批量安装，
 *     平台单次最多受理 100 台，超出自动分批；</li>
 *     <li>{@code POST /open-api/task/info}：轮询安装任务状态，得出每台云机的最终结果。</li>
 * </ol>
 * 平台的安装接口只接受公网 HTTP(S) 地址，而平台自己的安装包放在内网对象存储里，
 * 所以安装包必须先上传到云平台的租户文件，云机再从平台对象存储拉取安装。
 *
 * @author everyBody
 */
@Slf4j
@Service
public class CloudPhoneAppInstallService {

    /**
     * 平台单次请求最多受理的云机数量
     */
    private static final int MAX_PHONE_CODES_PER_REQUEST = 100;

    /**
     * 云平台文件分类：安卓安装包（APK/XAPK/APKS 都填 APK）
     */
    private static final String FILE_CATEGORY_APK = "APK";

    /**
     * 安装包的 MIME 类型
     */
    private static final String APK_CONTENT_TYPE = "application/vnd.android.package-archive";

    /**
     * 下载安装包的超时时间（毫秒）
     */
    private static final int DOWNLOAD_TIMEOUT_MS = 30_000;

    /**
     * 等待安装任务完成的时长（毫秒）
     */
    @Value("${callfans.cloud.app-install.task-wait-ms:600000}")
    private long taskWaitMs;

    /**
     * 轮询任务状态的间隔（毫秒）
     */
    @Value("${callfans.cloud.app-install.poll-interval-ms:3000}")
    private long pollIntervalMs;

    /**
     * 等待平台校验安装包完成的时长（毫秒）
     */
    @Value("${callfans.cloud.app-install.upload-wait-ms:900000}")
    private long uploadWaitMs;

    /**
     * 租户网盘里安装包的存放目录前缀
     */
    @Value("${callfans.cloud.app-install.tenant-path-prefix:/apk}")
    private String tenantPathPrefix;

    /**
     * 我们自己对象存储里安装包所在的桶（直传应用包）。
     * <p>
     * 桶名要符合 S3 规范（小写字母、数字、{@code .}、{@code -}），不能带斜杠；
     * 老的 {@code mobile.app.direct-file-path} 配的是路径（形如 {@code /direct-app/}），
     * 当桶名用会被 MinIO 客户端拒掉，这里保留兜底但默认取合法的桶名。
     */
    @Value("${mobile.app.apk-bucket:${mobile.app.direct-file-path:apk-bucket}}")
    private String apkBucket;

    @Resource
    private CloudOpenApiClient cloudClient;

    @Resource
    private CloudOpenApiService cloudApiService;

    @Resource
    private CloudPlatformErrorTranslator errorTranslator;

    @Resource
    private OssUtil ossUtil;

    /**
     * 租户文件上传器：把安装包变成云平台可用的租户文件
     */
    @Resource
    private CloudTenantFileUploader tenantFileUploader;

    /**
     * 安装包摘要 → 云端租户文件编号。
     * <p>
     * 同一个安装包给多台云机安装时只用上传一次，这里按 SHA-256 缓存住租户文件编号。
     */
    private final ConcurrentHashMap<String, String> tenantFileCache = new ConcurrentHashMap<>();

    /**
     * 给云机安装应用。
     *
     * @param phoneCodes  云机编号集合
     * @param apkPath     安装包地址：可能是下载地址，也可能是对象存储里的对象名
     * @param appFullName 安装包文件名（我们对象存储里的对象名）
     * @return 云机编号 → 安装结果
     */
    public Map<String, CloudInstallOutcome> install(List<String> phoneCodes, String apkPath, String appFullName) {
        Map<String, CloudInstallOutcome> outcomes = new HashMap<>();
        if (CollUtil.isEmpty(phoneCodes)) {
            return outcomes;
        }
        // 平台不接受重复的云机编号，先去重
        List<String> targets = new ArrayList<>(new LinkedHashSet<>(phoneCodes));
        // 安装包先上传成云端租户文件，云机再从平台对象存储拉取
        String fileTid = ensureTenantFile(apkPath, appFullName);
        List<CloudPhoneAcceptedTask> acceptedTasks = new ArrayList<>();
        for (List<String> batch : partition(targets, MAX_PHONE_CODES_PER_REQUEST)) {
            CloudPhoneTaskData taskData = submitInstall(fileTid, batch);
            if (taskData == null) {
                continue;
            }
            if (CollUtil.isNotEmpty(taskData.getRejectedTasks())) {
                for (CloudPhoneRejectedTask rejected : taskData.getRejectedTasks()) {
                    outcomes.put(rejected.getPhoneCode(), CloudInstallOutcome.fail(rejectReason(rejected)));
                }
            }
            if (CollUtil.isNotEmpty(taskData.getAcceptedTasks())) {
                acceptedTasks.addAll(taskData.getAcceptedTasks());
            }
        }
        // 已受理的任务要等到终态才知道成功还是失败
        for (CloudPhoneAcceptedTask task : acceptedTasks) {
            outcomes.put(task.getPhoneCode(), awaitInstallOutcome(task));
        }
        return outcomes;
    }

    /**
     * 提交安装任务。
     *
     * @param fileTid    租户文件编号
     * @param phoneCodes 本批云机编号
     * @return 平台受理结果
     */
    private CloudPhoneTaskData submitInstall(String fileTid, List<String> phoneCodes) {
        try {
            return cloudApiService.unwrap(cloudClient.installApp(CloudPhoneAppInstallRequest.builder()
                    .phoneCodes(phoneCodes)
                    .fileTid(fileTid)
                    .build()));
        } catch (BusinessException e) {
            throw errorTranslator.translate(e);
        }
    }

    /**
     * 等待安装任务进入终态。
     *
     * @param task 已受理的安装任务
     * @return 安装结果
     */
    private CloudInstallOutcome awaitInstallOutcome(CloudPhoneAcceptedTask task) {
        CloudTaskInfoItem info = CloudPlatformTaskAwaiter.awaitTask(cloudClient, cloudApiService,
                task.getTaskId(), taskWaitMs, pollIntervalMs);
        if (info == null) {
            log.warn("云机[{}]安装任务[{}]在 {}ms 内未完成", task.getPhoneCode(), task.getTaskId(), taskWaitMs);
            return CloudInstallOutcome.fail("云平台安装任务超时，任务编号：" + task.getTaskId());
        }
        if (CloudPlatformTaskAwaiter.isSuccess(info)) {
            log.info("云机[{}]安装任务[{}]执行成功", task.getPhoneCode(), task.getTaskId());
            return CloudInstallOutcome.success();
        }
        log.warn("云机[{}]安装任务[{}]执行失败，任务状态：{}", task.getPhoneCode(), task.getTaskId(), info.getStatus());
        return CloudInstallOutcome.fail("云平台安装任务执行失败，任务状态：" + info.getStatus());
    }

    /**
     * 取平台给出的未受理原因。
     *
     * @param rejected 未受理的任务
     * @return 拒绝原因
     */
    private String rejectReason(CloudPhoneRejectedTask rejected) {
        if (rejected == null) {
            return "云平台未受理该云机的安装任务";
        }
        return StrUtil.isBlank(rejected.getReasonMessage())
                ? "云平台未受理该云机的安装任务" : rejected.getReasonMessage();
    }

    /**
     * 保证安装包在云平台侧是可用的租户文件，返回租户文件编号。
     * <p>
     * 流程：算摘要 → 申请上传凭据（命中秒传就直接用）→ 直传对象存储 → 轮询平台校验结果。
     *
     * @param apkPath     安装包地址
     * @param appFullName 安装包文件名
     * @return 租户文件编号
     */
    private String ensureTenantFile(String apkPath, String appFullName) {
        Path localFile = downloadApk(apkPath, appFullName);
        try {
            String sha256 = sha256(localFile);
            long size = size(localFile);
            String cached = tenantFileCache.get(sha256);
            if (cached != null) {
                log.info("安装包摘要[{}]已有云端租户文件[{}]，直接复用", sha256, cached);
                return cached;
            }
            String fileTid = tenantFileUploader.ensureTenantFile(() -> Files.newInputStream(localFile),
                    size, sha256, FILE_CATEGORY_APK, APK_CONTENT_TYPE, tenantPath(sha256), uploadWaitMs);
            tenantFileCache.put(sha256, fileTid);
            return fileTid;
        } finally {
            deleteQuietly(localFile);
        }
    }

    /**
     * 取安装包，落成临时文件。
     * <p>
     * 安装包可能来自两个地方：直接给了一个下载地址，或者放在我们自己的对象存储里，
     * 这里按顺序尝试，直到取到为止。
     *
     * @param apkPath     安装包地址
     * @param appFullName 安装包文件名
     * @return 安装包临时文件
     */
    private Path downloadApk(String apkPath, String appFullName) {
        List<String> failures = new ArrayList<>();
        if (StrUtil.isNotBlank(apkPath) && (apkPath.startsWith("http://") || apkPath.startsWith("https://"))) {
            try {
                return downloadFromUrl(apkPath);
            } catch (Exception e) {
                failures.add("下载地址[" + apkPath + "]下载失败：" + e.getMessage());
            }
        }
        List<String> objects = new ArrayList<>();
        if (StrUtil.isNotBlank(appFullName)) {
            objects.add(appFullName);
        }
        if (StrUtil.isNotBlank(apkPath) && !apkPath.startsWith("http")) {
            objects.add(apkPath);
        }
        for (String object : objects) {
            try {
                return copyFromOss(object);
            } catch (Exception e) {
                failures.add("对象存储[" + object + "]读取失败：" + e.getMessage());
            }
        }
        throw new BusinessException("未找到可安装的应用包：" + String.join("；", failures));
    }

    /**
     * 从下载地址下载安装包。
     *
     * @param url 安装包地址
     * @return 安装包临时文件
     * @throws Exception 下载失败时抛出
     */
    private Path downloadFromUrl(String url) throws Exception {
        Path target = Files.createTempFile("cloud-apk-", ".apk");
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setConnectTimeout(DOWNLOAD_TIMEOUT_MS);
        connection.setReadTimeout(DOWNLOAD_TIMEOUT_MS);
        connection.setInstanceFollowRedirects(true);
        try (InputStream in = connection.getInputStream()) {
            Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            connection.disconnect();
        }
        return target;
    }

    /**
     * 从我们自己的对象存储读取安装包。
     *
     * @param object 对象名
     * @return 安装包临时文件
     * @throws Exception 读取失败时抛出
     */
    private Path copyFromOss(String object) throws Exception {
        Path target = Files.createTempFile("cloud-apk-", ".apk");
        try (InputStream in = ossUtil.getObject(apkBucket, object)) {
            if (in == null) {
                throw new IllegalStateException("对象不存在");
            }
            Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) {
            deleteQuietly(target);
            throw e;
        }
        return target;
    }

    /**
     * 计算文件 SHA-256 摘要。
     *
     * @param file 文件
     * @return 小写十六进制摘要
     */
    private String sha256(Path file) {
        return CloudTenantFileUploader.sha256(file);
    }

    /**
     * 文件字节数。
     *
     * @param file 文件
     * @return 字节数
     */
    private long size(Path file) {
        try {
            return Files.size(file);
        } catch (Exception e) {
            log.error("读取安装包大小失败", e);
            throw new BusinessException("读取安装包大小失败：" + e.getMessage());
        }
    }

    /**
     * 租户网盘里安装包的存放路径，按内容摘要命名，天然去重。
     *
     * @param sha256 文件摘要
     * @return 租户网盘路径
     */
    private String tenantPath(String sha256) {
        String prefix = StrUtil.isBlank(tenantPathPrefix) ? "/apk" : tenantPathPrefix.trim();
        if (!prefix.startsWith("/")) {
            prefix = "/" + prefix;
        }
        while (prefix.endsWith("/")) {
            prefix = prefix.substring(0, prefix.length() - 1);
        }
        return prefix + "/" + sha256 + ".apk";
    }

    /**
     * 按平台单次上限分批。
     *
     * @param phoneCodes 云机编号集合
     * @param batchSize  单批大小
     * @param <T>        元素类型
     * @return 分批结果
     */
    private <T> List<List<T>> partition(List<T> items, int batchSize) {
        List<List<T>> batches = new ArrayList<>();
        for (int i = 0; i < items.size(); i += batchSize) {
            batches.add(items.subList(i, Math.min(i + batchSize, items.size())));
        }
        return batches;
    }

    /**
     * 删除临时文件，失败只记日志。
     *
     * @param file 临时文件
     */
    private void deleteQuietly(Path file) {
        if (file == null) {
            return;
        }
        try {
            Files.deleteIfExists(file);
        } catch (Exception e) {
            log.warn("删除临时文件[{}]失败：{}", file, e.getMessage());
        }
    }
}

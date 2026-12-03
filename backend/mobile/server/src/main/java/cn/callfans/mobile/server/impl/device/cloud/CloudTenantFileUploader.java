package cn.callfans.mobile.server.impl.device.cloud;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiClient;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiService;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudFileQueryItem;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudFileQueryRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudFileUploadGrant;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudFileUploadProbe;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudFileUploadProbeRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudFileUploadRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudFileUploadSts;
import cn.hutool.core.util.StrUtil;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.credentials.StaticProvider;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.List;

/**
 * 云平台租户文件上传器。
 * <p>
 * 云 IaaS 开放平台把「文件」分成两层：
 * <ul>
 *     <li><b>租户文件</b>：当前租户在平台对象存储里的一份内容，用
 *     {@code fileTid}（{@code fs_tenant_file.id}）标识；</li>
 *     <li><b>云机里的文件</b>：云机 {@code /sdcard/} 下的一个路径。</li>
 * </ul>
 * 两层之间靠平台的推送接口搭桥，而「把本地文件变成租户文件」这段是共用的：
 * <ol>
 *     <li>{@code POST /open-api/storage/upload-sts}：登记文件，平台按文件摘要
 *     （SHA-256）判断是否命中秒传，命中时直接返回可用的 {@code fileTid}，
 *     未命中时返回对象存储的 STS 临时凭据；</li>
 *     <li>用 STS 凭据把内容直传到平台的对象存储；</li>
 *     <li>{@code POST /open-api/storage/upload-probe}：轮询平台侧的校验进度，
 *     等文件状态变成「可用」（{@code status=1}）。</li>
 * </ol>
 * 应用安装（{@link CloudPhoneAppInstallService}）与文件推送
 * （{@link CloudFilePushService}）都要先过这一段，所以抽在这里。
 * <p>
 * <b>安全</b>：STS 里的 {@code secretAccessKey}、{@code sessionToken} 只在内存中
 * 使用，不落日志、不落库。
 *
 * @author everyBody
 */
@Slf4j
@Service
public class CloudTenantFileUploader {

    /**
     * 租户文件状态：可用
     */
    private static final int FILE_STATUS_READY = 1;

    /**
     * 租户文件终态：上传失败、上传超时
     */
    private static final List<Integer> FILE_FINAL_STATUS = List.of(-1, -2);

    /**
     * 单次 PUT 上传的大小上限，超过后走分片上传
     */
    private static final long SINGLE_PUT_LIMIT = 64L * 1024 * 1024;

    /**
     * 分片上传的分片大小
     */
    private static final long MULTIPART_PART_SIZE = 16L * 1024 * 1024;

    /**
     * 没有 MIME 类型时用的默认值
     */
    private static final String DEFAULT_CONTENT_TYPE = "application/octet-stream";

    /**
     * 直传完成后到第一次探测的间隔（毫秒）。
     * <p>
     * 平台要求「SDK 上传完成后 1～2 秒开始探测」，上传完立刻探测平台会认为
     * 会话还没进入校验阶段，直接返回 400 malformed request。
     */
    @Value("${callfans.cloud.file.first-probe-delay-ms:2000}")
    private long firstProbeDelayMs;

    /**
     * 探测文件状态的间隔（毫秒）
     */
    @Value("${callfans.cloud.file.poll-interval-ms:3000}")
    private long pollIntervalMs;

    @Resource
    private CloudOpenApiClient cloudClient;

    @Resource
    private CloudOpenApiService cloudApiService;

    @Resource
    private CloudPlatformErrorTranslator errorTranslator;

    /**
     * 文件内容的来源，可以重复打开。
     * <p>
     * 摘要要读一遍、直传还要读一遍，所以这里给的是「能再开一次流」的来源，
     * 而不是一次性流。
     */
    @FunctionalInterface
    public interface ContentSource {

        /**
         * 打开文件内容。
         *
         * @return 内容流
         * @throws IOException 打开失败时抛出
         */
        InputStream open() throws IOException;
    }

    /**
     * 保证内容在云平台侧是可用的租户文件，返回租户文件编号。
     * <p>
     * 流程：申请上传凭据（命中秒传就直接用，连流都不用开）→ 直传对象存储 →
     * 轮询平台校验结果。
     *
     * @param source       文件内容来源
     * @param size         文件字节数
     * @param sha256       文件摘要（小写十六进制）
     * @param fileCategory 文件分类（APK / IMAGE / VIDEO / AUDIO / OTHER）
     * @param mimeType     文件的 MIME 类型
     * @param tenantPath   租户网盘里的存放路径（与对象存储物理路径独立）
     * @param uploadWaitMs 等平台校验完成的最长时长（毫秒）
     * @return 租户文件编号（{@code fileTid}）
     */
    public String ensureTenantFile(ContentSource source, long size, String sha256, String fileCategory,
                                   String mimeType, String tenantPath, long uploadWaitMs) {
        CloudFileUploadGrant grant = applyUploadSts(tenantPath, sha256, size, fileCategory, mimeType);
        if (grant == null || StrUtil.isBlank(grant.getFileTid())) {
            throw new BusinessException("云平台未返回租户文件信息");
        }
        if (grant.getStatus() != null && grant.getStatus() == FILE_STATUS_READY) {
            // 命中秒传：平台侧已有同样内容的文件，不用再传
            log.info("文件摘要[{}]命中云平台秒传，租户文件编号：[{}]", sha256, grant.getFileTid());
            return grant.getFileTid();
        }
        try (InputStream in = source.open()) {
            uploadToCloudStorage(grant.getSts(), in, size, mimeType);
        } catch (IOException e) {
            throw new BusinessException("读取待上传文件失败：" + e.getMessage());
        }
        String fileTid = awaitFileReady(grant.getFileTid(), tenantPath, uploadWaitMs);
        log.info("文件摘要[{}]已上传到云平台，租户文件编号：[{}]", sha256, fileTid);
        return fileTid;
    }

    /**
     * 申请上传凭据。
     *
     * @param tenantPath   租户网盘路径
     * @param sha256       文件摘要（小写十六进制）
     * @param size         文件字节数
     * @param fileCategory 文件分类
     * @param mimeType     文件的 MIME 类型
     * @return 上传授权
     */
    private CloudFileUploadGrant applyUploadSts(String tenantPath, String sha256, long size,
                                                String fileCategory, String mimeType) {
        try {
            return cloudApiService.unwrap(cloudClient.applyUploadSts(CloudFileUploadRequest.builder()
                    .tenantPath(tenantPath)
                    .sha256(sha256)
                    .sizeBytes(size)
                    .fileCategory(fileCategory)
                    .mimeType(StrUtil.blankToDefault(mimeType, DEFAULT_CONTENT_TYPE))
                    .createDirectories(true)
                    .durationSeconds(3600)
                    .build()));
        } catch (BusinessException e) {
            throw errorTranslator.translate(e);
        }
    }

    /**
     * 用平台签发的 STS 凭据把内容直传到平台的对象存储。
     * <p>
     * 包级可见，方便单元测试替换掉真正的网络上传。
     *
     * @param sts         临时凭据
     * @param content     文件内容
     * @param size        文件字节数
     * @param contentType 文件的 MIME 类型
     */
    void uploadToCloudStorage(CloudFileUploadSts sts, InputStream content, long size, String contentType) {
        if (sts == null || StrUtil.isBlank(sts.getEndpoint()) || StrUtil.isBlank(sts.getBucket())
                || StrUtil.isBlank(sts.getObjectKey())) {
            throw new BusinessException("云平台未返回上传凭据，无法上传文件");
        }
        try {
            MinioClient.Builder builder = MinioClient.builder()
                    .endpoint(sts.getEndpoint())
                    .credentialsProvider(new StaticProvider(sts.getAccessKeyId(), sts.getSecretAccessKey(),
                            sts.getSessionToken()));
            if (StrUtil.isNotBlank(sts.getRegion())) {
                builder.region(sts.getRegion());
            }
            MinioClient client = builder.build();
            long partSize = size > SINGLE_PUT_LIMIT ? MULTIPART_PART_SIZE : -1L;
            client.putObject(PutObjectArgs.builder()
                    .bucket(sts.getBucket())
                    .object(sts.getObjectKey())
                    .stream(content, size, partSize)
                    .contentType(StrUtil.blankToDefault(contentType, DEFAULT_CONTENT_TYPE))
                    .build());
            log.info("文件已上传到云平台对象存储：桶=[{}] 对象=[{}] 大小=[{}]",
                    sts.getBucket(), sts.getObjectKey(), size);
        } catch (Exception e) {
            log.error("文件上传到云平台对象存储失败", e);
            throw new BusinessException("文件上传到云平台失败：" + e.getMessage());
        }
    }

    /**
     * 等待平台把租户文件校验成可用状态。
     * <p>
     * 平台要求直传完成后 1～2 秒再开始探测，探测间隔也要跟着平台返回的
     * {@code nextProbeAfterSeconds} 走；探测接口本身出错（网络抖动、平台 400/409 等）时，
     * 退回「查询文件」确认状态，避免对着一台不可用的探测接口空等到超时。
     *
     * @param fileTid    租户文件编号
     * @param tenantPath 租户网盘路径，探测失败时按它反查文件状态
     * @param timeoutMs  最长等待时长
     * @return 租户文件编号
     */
    private String awaitFileReady(String fileTid, String tenantPath, long timeoutMs) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        // 直传刚结束就探测会被平台判成请求异常，按文档等 1～2 秒再探
        sleep(Math.min(Math.max(firstProbeDelayMs, 0), Math.max(timeoutMs, 0)));
        String lastError = null;
        long delay = pollIntervalMs;
        while (true) {
            CloudFileUploadProbe probe = null;
            try {
                probe = probeUpload(fileTid);
            } catch (BusinessException e) {
                lastError = e.getMessage();
                log.warn("查询云平台文件[{}]上传状态失败：{}", fileTid, lastError);
            }
            Integer status = probe == null ? null : probe.getStatus();
            String message = probe == null ? null : probe.getMessage();
            if (status == null) {
                // 探测接口不可用，退回「查询文件」确认状态
                status = queryFileStatus(tenantPath);
            }
            if (status != null) {
                if (status == FILE_STATUS_READY) {
                    log.info("云平台文件[{}]校验完成，可以使用", fileTid);
                    return fileTid;
                }
                if (FILE_FINAL_STATUS.contains(status)) {
                    throw new BusinessException("云平台校验文件失败："
                            + StrUtil.blankToDefault(message, "文件状态 " + status));
                }
                Integer nextProbeAfterSeconds = probe == null ? null : probe.getNextProbeAfterSeconds();
                delay = nextProbeAfterSeconds != null && nextProbeAfterSeconds > 0
                        ? nextProbeAfterSeconds * 1000L : pollIntervalMs;
            } else {
                delay = pollIntervalMs;
            }
            long remain = deadline - System.currentTimeMillis();
            if (remain <= 0) {
                throw new BusinessException("云平台校验文件超时，租户文件编号：" + fileTid
                        + (StrUtil.isBlank(lastError) ? "" : "，最后一次探测失败原因：" + lastError));
            }
            sleep(Math.min(delay, remain));
        }
    }

    /**
     * 探测租户文件的上传处理状态。
     *
     * @param fileTid 租户文件编号
     * @return 上传状态
     * @throws BusinessException 平台调用失败时抛出
     */
    private CloudFileUploadProbe probeUpload(String fileTid) {
        return cloudApiService.unwrap(cloudClient.probeUpload(CloudFileUploadProbeRequest.builder()
                .fileTid(fileTid)
                .build()));
    }

    /**
     * 按租户网盘路径查询文件处理状态，作为探测接口的兜底。
     *
     * @param tenantPath 租户网盘路径
     * @return 文件状态；查不到时返回 null
     */
    private Integer queryFileStatus(String tenantPath) {
        String fileName = fileNameOf(tenantPath);
        if (StrUtil.isBlank(fileName)) {
            return null;
        }
        try {
            List<CloudFileQueryItem> items = cloudApiService.scrollAll(scroller -> cloudClient.queryFiles(
                    CloudFileQueryRequest.builder().scroller(scroller).fileName(fileName).build()));
            for (CloudFileQueryItem item : items) {
                if (tenantPath.equals(item.getTenantPath())) {
                    return item.getStatus();
                }
            }
            return null;
        } catch (Exception e) {
            log.warn("查询云平台租户文件[{}]状态失败：{}", tenantPath, e.getMessage());
            return null;
        }
    }

    /**
     * 取租户网盘路径里的文件名。
     *
     * @param tenantPath 租户网盘路径
     * @return 文件名
     */
    private String fileNameOf(String tenantPath) {
        if (StrUtil.isBlank(tenantPath)) {
            return null;
        }
        int index = tenantPath.lastIndexOf('/');
        return index >= 0 ? tenantPath.substring(index + 1) : tenantPath;
    }

    /**
     * 计算内容的 SHA-256 摘要（小写十六进制）。
     *
     * @param content 文件内容
     * @return 摘要
     */
    public static String sha256(InputStream content) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[8192];
            int read;
            while ((read = content.read(buffer)) != -1) {
                digest.update(buffer, 0, read);
            }
            StringBuilder sb = new StringBuilder();
            for (byte b : digest.digest()) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            log.error("计算文件摘要失败", e);
            throw new BusinessException("计算文件摘要失败：" + e.getMessage());
        }
    }

    /**
     * 计算文件的 SHA-256 摘要（小写十六进制）。
     *
     * @param file 文件
     * @return 摘要
     */
    public static String sha256(Path file) {
        try (InputStream in = Files.newInputStream(file)) {
            return sha256(in);
        } catch (IOException e) {
            log.error("计算文件摘要失败", e);
            throw new BusinessException("计算文件摘要失败：" + e.getMessage());
        }
    }

    /**
     * 休眠指定时长。
     *
     * @param millis 时长（毫秒）
     */
    private static void sleep(long millis) {
        try {
            Thread.sleep(Math.max(0, millis));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}

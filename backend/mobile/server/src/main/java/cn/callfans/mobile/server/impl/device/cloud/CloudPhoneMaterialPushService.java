package cn.callfans.mobile.server.impl.device.cloud;

import cn.callfans.mobile.server.impl.device.cloud.vo.CloudFilePushResultVO;
import cn.callfans.mobile.server.impl.device.cloud.vo.CloudMaterialFile;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 云机素材推送服务。
 * <p>
 * 发帖任务要把素材（图/视频）推进云机的 {@code /sdcard/Movies}，RPA 再从那里挑最新的几个去发。
 * 原来这条线走的是「本地 adb connect + adb push」，对云机根本不适用：
 * <ul>
 *     <li>云机的 {@code deviceIp} 是平台内网地址（{@code 10.128.x.x}），standard 连不通，
 *     每条 adb 命令都要等到超时，素材一多就特别慢，最后还一个都没推进去；</li>
 *     <li>就算连得通，本地 adb 连一下就把 RPA 那条 ADB 传输顶掉了（见
 *     {@link CloudPhoneLocalAdbGuard}）。</li>
 * </ul>
 * 所以云机这条路改成走云平台开放平台：
 * <ol>
 *     <li>素材先由后端下载到本地（云机够不着我们自己的对象存储，只能后端先取回来）；</li>
 *     <li>本地文件上传成云平台的租户文件，拿到 {@code fileTid}
 *     （{@link CloudTenantFileUploader}）；</li>
 *     <li>{@code POST /open-api/phone/file/push}：平台把文件推到云机的目标路径
 *     （{@link CloudFilePushService#pushExisting}）；</li>
 *     <li>最后用一次脚本把文件时间改成排好的顺序，并刷新媒体索引
 *     （{@link CloudPhoneShellService#applyFileTimesAndRefreshIndex}）。</li>
 * </ol>
 * 素材的先后顺序靠文件时间体现：RPA 靠「最新的几个文件」挑素材，
 * 而平台推进去的文件带的是平台自己的时间戳，所以推完必须重新设置。
 *
 * @author everyBody
 */
@Slf4j
@Service
public class CloudPhoneMaterialPushService {

    /**
     * 云机里素材存放的目录
     */
    public static final String MOVIES_DIR = "/sdcard/Movies";

    /**
     * 平台文件分类：图片
     */
    private static final String FILE_CATEGORY_IMAGE = "IMAGE";

    /**
     * 平台文件分类：视频
     */
    private static final String FILE_CATEGORY_VIDEO = "VIDEO";

    /**
     * 平台文件分类：其它
     */
    private static final String FILE_CATEGORY_OTHER = "OTHER";

    /**
     * 租户网盘里素材的存放目录前缀
     */
    @Value("${callfans.cloud.material.tenant-path-prefix:/material}")
    private String tenantPathPrefix;

    /**
     * 等平台把上传件校验成「可用」的最长时长（毫秒）
     */
    @Value("${callfans.cloud.file.upload-wait-ms:900000}")
    private long uploadWaitMs;

    @Resource
    private CloudFilePushService filePushService;

    @Resource
    private CloudTenantFileUploader tenantFileUploader;

    @Resource
    private CloudPhoneShellService shellService;

    /**
     * 把素材推进云机。
     * <p>
     * 每个文件先变成云平台的租户文件，再由平台推进云机；全部推完之后，
     * 一次性把文件时间设好并刷新媒体索引。
     *
     * @param deviceId  我们平台的设备编号（{@code mobile_device.id}）
     * @param folderName 素材目录名，为空时不建目录
     * @param materials 素材列表
     * @return 全部推送成功返回 true
     */
    public boolean pushMaterials(String deviceId, String folderName, List<CloudMaterialFile> materials) {
        if (StrUtil.isBlank(deviceId)) {
            log.error("设备编号为空，无法推送素材");
            return false;
        }
        if (CollUtil.isEmpty(materials)) {
            log.info("云机[{}]没有要推送的素材", deviceId);
            return true;
        }
        if (StrUtil.isNotBlank(folderName)) {
            if (!shellService.createDir(deviceId, MOVIES_DIR + "/" + folderName)) {
                log.error("云机[{}]创建素材目录[{}]失败", deviceId, folderName);
                return false;
            }
            log.info("云机[{}]素材目录创建成功：{}/{}", deviceId, MOVIES_DIR, folderName);
        }
        boolean allSuccess = true;
        // 文件路径 → 要设置的修改时间，顺序与素材顺序一致
        Map<String, LocalDateTime> fileTimes = new LinkedHashMap<>();
        for (CloudMaterialFile material : materials) {
            String fileName = material.getFileName();
            if (StrUtil.isBlank(fileName)) {
                log.error("云机[{}]有素材没有文件名，跳过", deviceId);
                allSuccess = false;
                continue;
            }
            Path localFile = Paths.get(material.getLocalPath());
            if (!Files.exists(localFile)) {
                log.error("云机[{}]素材文件[{}]不存在，跳过", deviceId, material.getLocalPath());
                allSuccess = false;
                continue;
            }
            String destination = MOVIES_DIR + "/" + fileName;
            try {
                String fileTid = uploadToTenant(localFile, fileName);
                List<CloudFilePushResultVO> results =
                        filePushService.pushExisting(List.of(deviceId), fileTid, null, null, destination);
                if (CollUtil.isEmpty(results) || !Boolean.TRUE.equals(results.get(0).getSuccess())) {
                    String remark = CollUtil.isEmpty(results) ? "平台没有返回推送结果" : results.get(0).getRemark();
                    log.error("云机[{}]素材[{}]推送失败：{}", deviceId, fileName, remark);
                    allSuccess = false;
                    continue;
                }
                log.info("云机[{}]素材[{}]推送成功：{}", deviceId, fileName, destination);
                fileTimes.put(destination, material.getFileTime());
            } catch (Exception e) {
                log.error("云机[{}]素材[{}]推送异常", deviceId, fileName, e);
                allSuccess = false;
            }
        }
        // 文件时间与媒体索引合并成一次脚本，脚本接口是异步任务，每多一次往返就多几秒
        if (!fileTimes.isEmpty()
                && !shellService.applyFileTimesAndRefreshIndex(deviceId, fileTimes, MOVIES_DIR + "/")) {
            log.error("云机[{}]设置素材时间/刷新媒体索引失败", deviceId);
            allSuccess = false;
        }
        return allSuccess;
    }

    /**
     * 把本地文件上传成云平台的租户文件，返回租户文件编号。
     *
     * @param localFile 本地文件
     * @param fileName  文件名（用来推断分类与 MIME 类型）
     * @return 租户文件编号
     */
    private String uploadToTenant(Path localFile, String fileName) {
        String sha256 = CloudTenantFileUploader.sha256(localFile);
        long size;
        try {
            size = Files.size(localFile);
        } catch (Exception e) {
            throw new IllegalStateException("读取素材大小失败：" + e.getMessage(), e);
        }
        return tenantFileUploader.ensureTenantFile(() -> Files.newInputStream(localFile),
                size, sha256, fileCategoryOf(fileName), mimeTypeOf(fileName),
                tenantPath(sha256, fileName), uploadWaitMs);
    }

    /**
     * 租户网盘里素材的存放路径，按内容摘要命名，天然去重。
     *
     * @param sha256  文件摘要
     * @param fileName 文件名
     * @return 租户网盘路径
     */
    private String tenantPath(String sha256, String fileName) {
        String prefix = StrUtil.isBlank(tenantPathPrefix) ? "/material" : tenantPathPrefix.trim();
        if (!prefix.startsWith("/")) {
            prefix = "/" + prefix;
        }
        while (prefix.endsWith("/")) {
            prefix = prefix.substring(0, prefix.length() - 1);
        }
        int index = fileName.lastIndexOf('.');
        String suffix = index < 0 ? "" : fileName.substring(index);
        return prefix + "/" + sha256 + suffix;
    }

    /**
     * 按文件扩展名推断平台的文件分类。
     *
     * @param fileName 文件名
     * @return 文件分类
     */
    private static String fileCategoryOf(String fileName) {
        String suffix = suffixOf(fileName);
        switch (suffix) {
            case "jpg":
            case "jpeg":
            case "png":
            case "webp":
            case "gif":
            case "bmp":
                return FILE_CATEGORY_IMAGE;
            case "mp4":
            case "mov":
            case "mkv":
            case "avi":
                return FILE_CATEGORY_VIDEO;
            default:
                return FILE_CATEGORY_OTHER;
        }
    }

    /**
     * 按文件扩展名推断 MIME 类型。
     *
     * @param fileName 文件名
     * @return MIME 类型
     */
    private static String mimeTypeOf(String fileName) {
        String suffix = suffixOf(fileName);
        switch (suffix) {
            case "jpg":
            case "jpeg":
                return "image/jpeg";
            case "png":
                return "image/png";
            case "webp":
                return "image/webp";
            case "gif":
                return "image/gif";
            case "bmp":
                return "image/bmp";
            case "mp4":
                return "video/mp4";
            case "mov":
                return "video/quicktime";
            case "mkv":
                return "video/x-matroska";
            default:
                return "application/octet-stream";
        }
    }

    /**
     * 取文件名的扩展名（小写，不含点）。
     *
     * @param fileName 文件名
     * @return 扩展名
     */
    private static String suffixOf(String fileName) {
        int index = fileName.lastIndexOf('.');
        return index < 0 ? "" : fileName.substring(index + 1).toLowerCase(Locale.ROOT);
    }
}

package cn.callfans.social.api.config.server.service.screenshot;

import cn.callfans.commons.config.DB;
import cn.callfans.social.api.config.api.entities.DispatchProject;
import cn.callfans.social.api.config.api.entities.SystemTask;
import cn.callfans.social.api.config.api.entities.SystemTaskLog;
import cn.callfans.social.api.config.api.entities.UploadDevicePicBO;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.repository.DispatchProjectRepository;
import cn.callfans.social.api.config.api.repository.SystemTaskLogRepository;
import cn.callfans.social.api.config.api.repository.SystemTaskRepository;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONUtil;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gy.oss.OssUtil;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 项目截图记录导出服务 —— 按项目维度导出图片 ZIP 包。
 * <p>
 * 数据流：
 * <ol>
 *     <li>{@code social_dispatch_project} → 项目名称</li>
 *     <li>{@code social_system_task}（{@code projectId} 过滤） → 任务列表</li>
 *     <li>{@code social_system_task_log}（{@code systemTaskId IN (tasks)} 且 {@code ai_log / ai_photos} 非空）</li>
 *     <li>每条 log 的 {@code ai_photos}（即 {@code taskPics}）里所有图片 → 拉字节流 → 写进 ZIP</li>
 * </ol>
 * <p>
 * ZIP 内部目录结构：
 * <pre>
 *   {项目名}/{设备IP}/{任务名}/{logId}_{序号}_{原文件名}
 * </pre>
 * 拉取失败（MinIO 找不到 / 流为空 / 异常）的图片跳过，不进 ZIP；同一导出任务存在失败时
 * 在 ZIP 根目录额外写入 {@code _MANIFEST.txt} 汇总失败清单，便于重试或审计追溯。
 * <p>
 * 与旧 {@code export(xlsx)} 实现的关系：本方法为完全替换 —— Excel 内嵌缩略图的形式
 * 在图片量大时 xlsx 体积失控（160x100 EMU 限制 × 每张图全字节嵌入），改为"原图直接 zip"
 * 后既保留原画质，又避免 POI 依赖；图片张数按原 {@code ai_photos} 顺序排列。
 *
 * @author lay
 */
@Slf4j
@Service
@DS(DB.CS)
public class ProjectScreenshotExportService {

    private static final String BUCKET_NAME = "task-screenshot-bucket";

    /** ZIP 根目录的失败汇总文件名 */
    static final String MANIFEST_ENTRY_NAME = "_MANIFEST.txt";

    /** ZIP 内部目录占位（当某段字段为空时使用，避免路径出现空段） */
    private static final String UNNAMED_SEGMENT = "未命名";

    @Resource
    private DispatchProjectRepository dispatchProjectRepository;

    @Resource
    private SystemTaskRepository systemTaskRepository;

    @Resource
    private SystemTaskLogRepository systemTaskLogRepository;

    @Resource
    private OssUtil ossUtil;

    /**
     * 用于在 {@code aiPhotos} 反序列化兜底时把 {@code LinkedHashMap} 转回
     * {@link UploadDevicePicBO.UploadTaskDocument} —— MyBatis-Plus 3.5.5
     * JacksonTypeHandler 在 {@code List<X>} 字段上会丢失泛型，反序列化结果
     * 是 {@code List<LinkedHashMap>} 而不是 {@code List<UploadTaskDocument>}。
     */
    @Resource
    private ObjectMapper objectMapper;

    /**
     * MinIO 对象名前缀 —— 写入侧
     * {@link cn.callfans.social.api.config.server.repository.impl.SystemTaskLogRepositoryImpl#uploadAiInfoByRpaTaskId}
     * 等处把 object 名拼上这个前缀当作"视图路径"存进 {@code ai_photos.file} 字段。
     * <p>
     * 读取侧必须把它剥掉再用 {@link OssUtil#getObject(String, String)} 拉，否则 MinIO
     * 找不到字面名为 {@code "social/oss/view/xxx.png"} 的对象。
     * <p>
     * 与 {@code SystemTaskLogRepositoryImpl.SYSTEM_OSS_VIEW_PATH} 同步；本类本地
     * 拷贝避免跨包依赖，值变化时需两边同步改。
     */
    static final String OSS_VIEW_PATH_PREFIX = "social/oss/view/";

    /**
     * 主入口：按 projectId 生成截图记录 zip 字节流。
     * <p>
     * 项目无任务 / 无 log → 返回仅含 {@link #MANIFEST_ENTRY_NAME}（"项目内无截图日志"）的最小 zip，
     * 不抛异常，前端拿到正常响应即可下载。
     *
     * @param projectId 项目 ID
     * @return zip 字节流
     */
    public byte[] exportZip(Long projectId) {
        if (projectId == null) {
            throw new IllegalArgumentException("projectId 不能为空");
        }
        List<ExportRow> rows = listExportRows(projectId);
        String projectName = rows.isEmpty() ? resolveProjectName(projectId) : rows.get(0).projectName();
        return buildZip(projectName, rows);
    }

    /**
     * 复用原 {@code export(xlsx)} 的数据 fetch 逻辑：项目名 + 任务列表 + 任务日志 + 拉平为每 log 一行。
     * <p>
     * 与旧版的差异：{@code ExportRow} 增加 {@code systemTaskLogId} 字段，用于 ZIP 内文件名
     * 全局去重（同一项目下不同 log 可能产生同名原图，按 logId 前缀可稳定区分）。
     */
    private List<ExportRow> listExportRows(Long projectId) {
        DispatchProject project = dispatchProjectRepository.getService().getById(projectId);
        String projectName = project != null ? StrUtil.nullToEmpty(project.getProjectName()) : "";

        List<SystemTask> tasks = systemTaskRepository.getService().list(
                new LambdaQueryWrapper<SystemTask>()
                        .eq(SystemTask::getProjectId, projectId)
                        // 只导出"任务整体成功"的截图 —— 父任务处于 FAIL/CANCEL/TIMEOUT/IN_EXECUTION
                        // 等非终态或失败态时,即便有零星 SUCCESS 的 SystemTaskLog(例如多次重试后部分成功),
                        // 也不导出,避免导出半成品任务的截图。
                        .eq(SystemTask::getTaskStatus, TaskStatusEnum.SUCCESS));
        if (CollUtil.isEmpty(tasks)) {
            return new ArrayList<>();
        }
        Map<String, SystemTask> taskById = new HashMap<>(tasks.size());
        for (SystemTask t : tasks) {
            if (StrUtil.isNotBlank(t.getId())) {
                taskById.put(t.getId(), t);
            }
        }

        List<String> taskIds = new ArrayList<>(taskById.keySet());
        List<SystemTaskLog> logs = systemTaskLogRepository.getService().list(
                new LambdaQueryWrapper<SystemTaskLog>()
                        .in(SystemTaskLog::getSystemTaskId, taskIds)
                        .eq(SystemTaskLog::getTaskStatus, TaskStatusEnum.SUCCESS)
                        .and(w -> w.isNotNull(SystemTaskLog::getTaskPics))
                        .orderByAsc(SystemTaskLog::getStartTime));

        List<ExportRow> rows = new ArrayList<>();
        if (CollUtil.isNotEmpty(logs)) {
            for (SystemTaskLog log : logs) {
                List<UploadDevicePicBO.UploadTaskDocument> photos = toUploadTaskDocuments(log.getTaskPics());
                List<String> fileKeys = new ArrayList<>();
                if (CollUtil.isNotEmpty(photos)) {
                    for (UploadDevicePicBO.UploadTaskDocument photo : photos) {
                        // aiPhotos 为空 / file 字段 null 或 "" → fileKeys 不占位（ZIP 直接跳过该图），
                        // 与旧 Excel 用 [暂无截图] 占位的口径不同 —— zip 是物理图片导出，不进就是没图。
                        if (photo != null && StrUtil.isNotBlank(photo.getFile())) {
                            fileKeys.add(photo.getFile());
                        }
                    }
                }
                SystemTask task = taskById.get(log.getSystemTaskId());
                String taskType = task != null ? StrUtil.nullToEmpty(task.getTaskType()) : "";
                String taskName = task != null ? StrUtil.nullToEmpty(task.getTitle()) : "";
                String deviceIp = StrUtil.nullToEmpty(log.getDeviceIp());
                String aiLogJson = renderAiLog(log.getAiLog());
                rows.add(new ExportRow(
                        StrUtil.nullToEmpty(log.getId()),
                        projectName,
                        deviceIp,
                        taskType,
                        taskName,
                        aiLogJson,
                        fileKeys));
            }
        }
        return rows;
    }

    /**
     * 把 MyBatis-Plus JacksonTypeHandler 读出的 {@code aiPhotos} 强转成
     * {@code List<UploadTaskDocument>}。
     * <p>
     * 背景：MP 3.5.5 的 {@code JacksonTypeHandler} 在 {@code List<X>} 字段上
     * 会丢泛型，实际类型是 {@code List<LinkedHashMap>}。直接 for-each 强转
     * 会抛 {@code ClassCastException}（"LinkedHashMap cannot be cast to
     * UploadTaskDocument"）。这里用 {@link ObjectMapper#convertValue} 兜底：
     * 元素已经是 {@code UploadTaskDocument} 时 no-op，是 {@code LinkedHashMap}
     * 时按 schema 转回去。
     *
     * @param raw MP 反序列化后的原始 List（元素可能是 {@code LinkedHashMap} 也可能是 {@code UploadTaskDocument}）
     * @return 转换后的强类型 List；raw 为 null 或空时返回原值
     */
    private List<UploadDevicePicBO.UploadTaskDocument> toUploadTaskDocuments(List<?> raw) {
        if (raw == null || raw.isEmpty()) {
            return (List<UploadDevicePicBO.UploadTaskDocument>) (List<?>) raw;
        }
        Object first = raw.get(0);
        if (first instanceof UploadDevicePicBO.UploadTaskDocument) {
            // 类型已正确，无需转换
            return (List<UploadDevicePicBO.UploadTaskDocument>) (List<?>) raw;
        }
        // 兜底：按 schema 转换每个元素
        List<UploadDevicePicBO.UploadTaskDocument> converted = new ArrayList<>(raw.size());
        for (Object item : raw) {
            if (item == null) {
                continue;
            }
            try {
                converted.add(objectMapper.convertValue(item, UploadDevicePicBO.UploadTaskDocument.class));
            } catch (Exception e) {
                log.warn("ai_photos 元素转 UploadTaskDocument 失败, 跳过: {}", e.getMessage());
            }
        }
        return converted;
    }

    /**
     * 把 ai_log Map 序列化为可读 JSON 字符串；空时返回空串。
     * <p>
     * 当前 zip 模式不再把 aiLog 写进 ZIP entry（zip 是图片导出，结构里不带诊断记录列），
     * 但 {@link ExportRow} 保留该字段方便后续扩展（比如生成同名 .json 元数据 sidecar），
     * 实现保留不删除。
     */
    private String renderAiLog(String aiLog) {
        if (aiLog == null || aiLog.isEmpty()) {
            return "";
        }
        try {
            return JSONUtil.toJsonStr(aiLog);
        } catch (Exception e) {
            log.warn("ai_log 序列化失败: {}", e.getMessage());
            return aiLog;
        }
    }

    /**
     * 把行列表打成 ZIP 字节流。
     * <p>
     * 路径格式：{@code {projectName}/{deviceIp}/{taskName}/{logId}_{idx2}_{basename}}。
     * <p>
     * 失败处理：
     * <ul>
     *     <li>fileKey 空白：跳过（{@code listExportRows} 阶段已过滤，这里兜底再判一次）</li>
     *     <li>MinIO 拉取失败（{@link #fetchImage} 返回 null/空）：跳过，记入 failures 列表</li>
     *     <li>任意行有失败 → ZIP 根目录写入 {@link #MANIFEST_ENTRY_NAME}（含总数 + 失败清单）</li>
     * </ul>
     * ZIP entry 名要做 zip 路径安全化：剔除 {@code / \ : * ? " < > |} 这类非法字符，
     * 空白段用 {@link #UNNAMED_SEGMENT} 兜底。
     */
    private byte[] buildZip(String projectName, List<ExportRow> rows) {
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream();
             ZipOutputStream zip = new ZipOutputStream(baos, StandardCharsets.UTF_8)) {

            String safeProject = safePathSegment(projectName);
            List<String> failures = new ArrayList<>();
            int written = 0;

            if (CollUtil.isNotEmpty(rows)) {
                for (ExportRow r : rows) {
                    if (CollUtil.isEmpty(r.fileKeys())) {
                        continue;
                    }
                    String safeDevice = safePathSegment(r.deviceIp());
                    String safeTask = safePathSegment(r.taskName());
                    String safeLogId = safePathSegment(r.systemTaskLogId());
                    if (StrUtil.isBlank(safeLogId)) {
                        // 没 logId 时退化用 deviceIp_taskName 拼一个相对稳定的标识
                        safeLogId = safeDevice + "_" + safeTask;
                    }
                    for (int i = 0; i < r.fileKeys().size(); i++) {
                        String fileKey = r.fileKeys().get(i);
                        if (StrUtil.isBlank(fileKey)) {
                            continue;
                        }
                        byte[] img = fetchImage(fileKey);
                        if (img == null || img.length == 0) {
                            failures.add(String.format("%s/%s 第 %d 张(fileKey=%s)",
                                    safeDevice, safeTask, i + 1, fileKey));
                            continue;
                        }
                        String basename = extractBasename(fileKey);
                        String entryName = String.format("%s/%s/%s/%s_%02d_%s",
                                safeProject, safeDevice, safeTask, safeLogId, i + 1, basename);
                        ZipEntry entry = new ZipEntry(entryName);
                        zip.putNextEntry(entry);
                        zip.write(img);
                        zip.closeEntry();
                        written++;
                    }
                }
            }

            // 写汇总：rows 为空 / 有失败都写一份 _MANIFEST.txt，让前端能区分"项目没截图"和"拉取失败"
            String manifest = buildManifest(written, failures, rows);
            ZipEntry manifestEntry = new ZipEntry(MANIFEST_ENTRY_NAME);
            zip.putNextEntry(manifestEntry);
            zip.write(manifest.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();

            zip.finish();
            return baos.toByteArray();
        } catch (IOException e) {
            log.error("导出项目截图 zip 异常, projectName={}", projectName, e);
            throw new RuntimeException("导出项目截图 zip 失败: " + e.getMessage(), e);
        }
    }

    /**
     * 生成 {@link #MANIFEST_ENTRY_NAME} 的内容。
     * <p>
     * 三种情形：
     * <ul>
     *     <li>rows 为空 → "项目内无任何含 ai_log / ai_photos 的日志"</li>
     *     <li>有失败 → 总数 + 失败清单</li>
     *     <li>全部成功 → 总数 + "无失败"</li>
     * </ul>
     */
    private static String buildManifest(int written, List<String> failures, List<ExportRow> rows) {
        StringBuilder sb = new StringBuilder();
        if (CollUtil.isEmpty(rows)) {
            sb.append("项目内无任何含 ai_log / ai_photos 的日志记录。\n");
            return sb.toString();
        }
        sb.append("共写入 ").append(written).append(" 张图片。\n");
        if (failures.isEmpty()) {
            sb.append("无拉取失败。\n");
        } else {
            sb.append("跳过 ").append(failures.size())
                    .append(" 张（MinIO 拉取失败 / 空 fileKey），清单如下：\n");
            for (String f : failures) {
                sb.append("  - ").append(f).append("\n");
            }
        }
        return sb.toString();
    }

    /**
     * 从 MinIO 拉取对象字节流，失败兜底返回 null（ZIP 跳过该图并计入失败清单）。
     * <p>
     * 重要：{@code fileKey} 入参是写入侧存的"视图路径"（{@link #OSS_VIEW_PATH_PREFIX}
     * + objectName），必须先剥掉前缀再用 {@link OssUtil#getObject(String, String)} 拉。
     * 旧代码直接把视图路径当 objectName 调 MinIO，所以始终 NoSuchKey → 拉取失败。
     *
     * @param fileKey ai_photos 元素里的 {@code file} 字段值（视图路径）
     * @return 图片字节；fileKey 空白或 MinIO 拉取失败时返回 null
     */
    private byte[] fetchImage(String fileKey) {
        if (StrUtil.isBlank(fileKey)) {
            return null;
        }
        String objectName = toObjectName(fileKey);
        String bucket = BUCKET_NAME;
        log.debug("MinIO 拉取截图: bucket={}, objectName={}", bucket, objectName);
        try (InputStream in = ossUtil.getObject(bucket, objectName)) {
            if (in == null) {
                log.warn("MinIO 返回 null 流: bucket={}, objectName={}", bucket, objectName);
                return null;
            }
            return in.readAllBytes();
        } catch (Exception e) {
            log.warn("从 MinIO 拉取截图失败: bucket={}, objectName={}, err={}",
                    bucket, objectName, e.getMessage(), e);
            return null;
        }
    }

    /**
     * 把视图路径（{@code "social/oss/view/xxx.png"}）还原成 MinIO 真实对象名
     * （{@code "xxx.png"}）。若已不带前缀则原样返回。
     * <p>
     * 抽成 static 供单测直接断言前缀剥离逻辑。
     */
    static String toObjectName(String fileKey) {
        if (fileKey == null) {
            return null;
        }
        if (fileKey.startsWith(OSS_VIEW_PATH_PREFIX)) {
            return fileKey.substring(OSS_VIEW_PATH_PREFIX.length());
        }
        return fileKey;
    }

    /**
     * 项目名兜底查询 —— 当 {@link #listExportRows} 返回空（项目无任务 / 无 log）时
     * 仍然希望文件名里能带项目名。失败兜底 {@link #UNNAMED_SEGMENT}。
     */
    private String resolveProjectName(Long projectId) {
        try {
            DispatchProject project = dispatchProjectRepository.getService().getById(projectId);
            if (project != null && StrUtil.isNotBlank(project.getProjectName())) {
                return project.getProjectName();
            }
        } catch (Exception e) {
            log.warn("查询项目名称失败, projectId={}: {}", projectId, e.getMessage());
        }
        return "";
    }

    /**
     * 把字符串处理成 ZIP 路径段：剔除 {@code / \ : * ? " < > |} 等非法字符；
     * 全空白或 null 兜底为 {@link #UNNAMED_SEGMENT}。
     * <p>
     * 注：zip 规范允许 Unicode（zip 走 UTF-8 时），所以中文项目名 / IP 保留，只
     * 替换文件系统保留字符。
     */
    private static String safePathSegment(String s) {
        if (StrUtil.isBlank(s)) {
            return UNNAMED_SEGMENT;
        }
        String cleaned = s.replaceAll("[/\\\\:*?\"<>|]", "_").trim();
        if (cleaned.isEmpty()) {
            return UNNAMED_SEGMENT;
        }
        // 防止 '.' / '..' 这类会被部分解压工具当成特殊目录的纯点文件名
        if (cleaned.equals(".") || cleaned.equals("..")) {
            return UNNAMED_SEGMENT;
        }
        return cleaned;
    }

    /**
     * 从 fileKey（视图路径）里取 basename（最后一段），用作 ZIP entry 文件名后缀。
     * 已带原扩展名（如 {@code .png / .jpg}），直接拼接即可。
     */
    private static String extractBasename(String fileKey) {
        String objectName = toObjectName(fileKey);
        if (StrUtil.isBlank(objectName)) {
            return "unknown.bin";
        }
        int slash = objectName.lastIndexOf('/');
        String name = slash >= 0 ? objectName.substring(slash + 1) : objectName;
        if (StrUtil.isBlank(name)) {
            return "unknown.bin";
        }
        // 替换 entry 名里可能残留的非法字符（basename 来自对象名,理论上不会含 /,
        // 但仍兜底一次）
        return name.replaceAll("[\\\\:*?\"<>|]", "_");
    }

    /**
     * 单行导出模型（图片字节不在模型里，构建 ZIP 时按 fileKeys 现拉）。
     * <p>
     * {@code fileKeys} 是该行所属 log 的 ai_photos 列表的 file 字段值；{@code listExportRows}
     * 阶段已经过滤掉 null / 空白 fileKey（不进 ZIP），ZIP 构建阶段再判一次兜底。
     * <p>
     * {@code systemTaskLogId} 用于 ZIP 内文件名全局去重 —— 同一项目下不同 log 的
     * ai_photos 原文件可能重名（同一 RPA_AI_PHOTO 复用），logId 前缀可稳定区分。
     */
    private record ExportRow(String systemTaskLogId,
                             String projectName,
                             String deviceIp,
                             String taskType,
                             String taskName,
                             String aiLogJson,
                             List<String> fileKeys) {
    }
}

package cn.callfans.social.api.config.server.impl.feishu;

import cn.callfans.commons.config.DB;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.framework.cache.RedisUtil;
import cn.callfans.social.api.config.api.dto.feishu.FeishuAppConfig;
import cn.callfans.social.api.config.api.dto.feishu.FeishuExportProgressVO;
import cn.callfans.social.api.config.api.dto.feishu.FeishuExportRequestDTO;
import cn.callfans.social.api.config.api.entities.Account;
import cn.callfans.social.api.config.api.entities.SystemTask;
import cn.callfans.social.api.config.api.entities.SystemTaskLog;
import cn.callfans.social.api.config.api.entities.UploadDevicePicBO;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.service.ISystemTaskLogService;
import cn.callfans.social.api.config.api.service.ISystemTaskService;
import cn.callfans.social.api.config.api.service.feishu.FeishuAuthService;
import cn.callfans.social.api.config.api.service.feishu.FeishuConfigProvider;
import cn.callfans.social.api.config.api.service.feishu.FeishuExportService;
import cn.callfans.social.api.config.server.mapper.AccountMapper;
import cn.callfans.social.api.config.server.utils.LocaleUtils;
import cn.callfans.social.api.config.server.utils.TaskDocumentCsvReader;
import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.io.FileUtil;
import cn.hutool.core.util.RandomUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.http.HttpUtil;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.dynamic.datasource.toolkit.DynamicDataSourceContextHolder;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.gy.oss.OssUtil;
import jakarta.annotation.Resource;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;

import java.io.File;
import java.io.InputStream;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 任务数据导出到飞书多维表格服务实现。
 * <p>
 * 导出为异步任务，进度写入 Redis（feishu:export:job:{jobId}，30 分钟有效），前端轮询展示。
 * 流程：校验授权 → 读取任务 → 解析文档 → 创建多维表格 → 创建数据表 → 上传附件 → 批量写入记录。
 */
@Service
@DS(DB.CS)
@Slf4j
public class FeishuExportServiceImpl implements FeishuExportService {

    private static final String JOB_KEY_PREFIX = "feishu:export:job:";
    private static final long JOB_TTL_SECONDS = 1800;

    /**
     * 按飞书账号缓存复用的多维表格（长期有效，用户手动删除后下次导出自动重建）
     */
    private static final String BASE_CACHE_KEY_PREFIX = "feishu:export:base:";

    /**
     * 数据表名称时间后缀，避免同表名冲突
     */
    private static final DateTimeFormatter TABLE_NAME_FORMATTER = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss");

    /**
     * 单次导出任务数上限
     */
    private static final int MAX_TASK_COUNT = 500;

    /**
     * 飞书 batch_create 单批记录数上限（官方上限 1000，这里取 500 更稳）
     */
    private static final int BATCH_SIZE = 500;

    /**
     * 单表最大行数，超出自动分表
     */
    private static final int MAX_ROWS_PER_TABLE = 20_000;

    /**
     * 多维表格单表字段数上限
     */
    private static final int MAX_TABLE_FIELDS = 300;

    /**
     * 文本单元格最大长度，超出截断
     */
    private static final int MAX_CELL_LENGTH = 10_000;

    /**
     * 单行附件数量上限
     */
    private static final int MAX_ATTACHMENTS_PER_ROW = 20;

    /**
     * 飞书字段名最大长度
     */
    private static final int MAX_FIELD_NAME_LENGTH = 50;

    /**
     * 文件名最大长度
     */
    private static final int MAX_FILE_NAME_LENGTH = 100;

    /**
     * 固定列（顺序即飞书数据表字段顺序）
     */
    private static final String FIELD_INDEX = "序号";
    private static final String FIELD_DEVICE_IP = "设备IP";
    private static final String FIELD_TASK_TYPE = "任务类型";
    private static final String FIELD_APP_NAME = "应用名称";
    private static final String FIELD_NICKNAME = "用户昵称";
    private static final String FIELD_ACCOUNT = "用户账号";
    private static final String FIELD_ACTION = "行为描述";
    private static final String FIELD_RESULT_IMAGES = "结果截图";
    private static final String FIELD_CREATE_TIME = "创建时间";
    private static final String FIELD_STATUS = "状态";
    private static final List<String> FIXED_FIELD_ORDER = List.of(
            FIELD_INDEX, FIELD_DEVICE_IP, FIELD_TASK_TYPE, FIELD_APP_NAME,
            FIELD_NICKNAME, FIELD_ACCOUNT, FIELD_ACTION, FIELD_RESULT_IMAGES,
            FIELD_CREATE_TIME, FIELD_STATUS);
    private static final Set<String> FIXED_FIELDS = new HashSet<>(FIXED_FIELD_ORDER);

    /**
     * 应用名称下拉选项与颜色（飞书单选颜色：0 红 1 橙 2 黄 3 绿 4 蓝 5 紫 6 灰 12 浅紫）
     */
    private static final Map<String, Integer> APP_NAME_COLORS = new LinkedHashMap<>();
    private static final int COLOR_RED = 0;
    private static final int COLOR_GREEN = 3;
    private static final int COLOR_GRAY = 6;

    /**
     * 状态列固定中文文案（与飞书表头保持一致，不随界面语言变化）
     */
    private static final Map<TaskStatusEnum, String> STATUS_LABELS = new EnumMap<>(TaskStatusEnum.class);

    static {
        APP_NAME_COLORS.put("小红书", COLOR_RED);
        APP_NAME_COLORS.put("抖音", 5);
        APP_NAME_COLORS.put("快手", 1);
        APP_NAME_COLORS.put("微博", 2);
        APP_NAME_COLORS.put("Tiktok", COLOR_GRAY);
        APP_NAME_COLORS.put("Instagram", 12);
        APP_NAME_COLORS.put("Facebook", 4);
        APP_NAME_COLORS.put("X", COLOR_GRAY);
        APP_NAME_COLORS.put("Reddit", 1);
        APP_NAME_COLORS.put("Bilibili", 12);

        STATUS_LABELS.put(TaskStatusEnum.SUCCESS, "成功");
        STATUS_LABELS.put(TaskStatusEnum.FAIL, "失败");
        STATUS_LABELS.put(TaskStatusEnum.BE_EXECUTED, "待执行");
        STATUS_LABELS.put(TaskStatusEnum.IN_QUEUE, "排队中");
        STATUS_LABELS.put(TaskStatusEnum.IN_EXECUTION, "执行中");
        STATUS_LABELS.put(TaskStatusEnum.CANCEL, "已取消");
        STATUS_LABELS.put(TaskStatusEnum.TIMEOUT, "超时");
    }

    @Resource
    private ISystemTaskService taskService;

    @Resource
    private ISystemTaskLogService systemTaskLogService;

    @Resource
    private TaskDocumentCsvReader taskDocumentCsvReader;

    @Resource
    private FeishuApiClient feishuApiClient;

    @Resource
    private FeishuAuthService feishuAuthService;

    @Resource
    private FeishuConfigProvider feishuConfigProvider;

    @Resource
    private OssUtil ossUtil;

    @Resource
    private RedisUtil redisUtil;

    @Resource
    private MessageSource messageSource;

    @Resource
    private AccountMapper accountMapper;

    @Resource(name = "feishu-export")
    private ThreadPoolTaskExecutor feishuExportExecutor;

    @Value("${rpa.task.bucket:task-screenshot-bucket}")
    private String screenshotBucketName;

    @Override
    public String startExport(FeishuExportRequestDTO request, Long userId) {
        if (request == null) {
            throw new BusinessException(msg("feishu.export.params.empty"));
        }
        // 导出前先校验飞书应用凭证：未配置、无效或配置中心不可用时直接提示，避免创建必然失败的导出任务
        feishuConfigProvider.getConfig();
        List<String> taskIds = normalizeTaskIds(request.getTaskIds());
        if (taskIds.isEmpty()) {
            throw new BusinessException(msg("feishu.export.select.tasks"));
        }
        if (taskIds.size() > MAX_TASK_COUNT) {
            throw new BusinessException(msg("feishu.export.too.many", MAX_TASK_COUNT));
        }
        if (StrUtil.isBlank(request.getSessionId())) {
            throw new BusinessException(msg("feishu.export.auth.required"));
        }
        // 提前校验授权有效性，避免任务创建后才发现授权过期
        feishuAuthService.getAccessToken(request.getSessionId(), userId);

        ExportJob job = new ExportJob();
        job.setJobId(RandomUtil.randomString(32));
        job.setUserId(userId);
        job.setStatus("RUNNING");
        job.setPercent(0);
        job.setStage(msg("feishu.export.stage.created"));
        job.setLocale(request.getLocale());
        job.setTotalTasks(taskIds.size());
        job.setRecordCount(0);
        job.setAttachmentCount(0);
        job.setSkippedFiles(0);
        job.setFailedFiles(0);
        saveJob(job);

        String jobId = job.getJobId();
        String sessionId = request.getSessionId();
        String tableName = request.getTableName();
        feishuExportExecutor.execute(() -> runExport(jobId, userId, sessionId, taskIds, tableName));
        return jobId;
    }

    @Override
    public FeishuExportProgressVO getProgress(String jobId, Long userId) {
        ExportJob job = loadJob(jobId);
        if (job == null) {
            throw new BusinessException(msg("feishu.export.not.found"));
        }
        if (!Objects.equals(job.getUserId(), userId)) {
            throw new BusinessException(msg("feishu.export.forbidden"));
        }
        return FeishuExportProgressVO.builder()
                .jobId(job.getJobId())
                .status(job.getStatus())
                .percent(job.getPercent())
                .stage(job.getStage())
                .totalTasks(job.getTotalTasks())
                .recordCount(job.getRecordCount())
                .attachmentCount(job.getAttachmentCount())
                .skippedFiles(job.getSkippedFiles())
                .failedFiles(job.getFailedFiles())
                .url(job.getUrl())
                .message(job.getMessage())
                .build();
    }

    /**
     * 异步执行导出，异常统一落到任务状态，前端可感知失败原因
     */
    private void runExport(String jobId, Long userId, String sessionId, List<String> taskIds, String tableName) {
        ExportJob job = loadJob(jobId);
        if (job == null) {
            return;
        }
        // 异步线程没有请求上下文，类上的 @DS 不会生效，这里显式切到业务库，避免落到默认库
        DynamicDataSourceContextHolder.push(DB.CS);
        // 异步线程没有请求上下文，这里恢复提交任务时的语言
        LocaleContextHolder.setLocale(LocaleUtils.fromTag(job.getLocale()));
        try {
            FeishuAppConfig config = feishuConfigProvider.getConfig();
            String[] tokenRef = {feishuAuthService.getAccessToken(sessionId, userId)};

            update(job, 8, msg("feishu.export.stage.read_tasks"));
            List<SystemTask> tasks = taskService.listByIds(taskIds);
            if (CollUtil.isEmpty(tasks)) {
                // 任务可能已被删除：仍继续创建多维表格，便于用户确认导出链路是否正常
                log.warn("飞书导出未找到选中任务, jobId={}, taskIds={}", jobId, taskIds);
            }
            Map<String, SystemTask> taskMap = tasks.stream()
                    .collect(Collectors.toMap(SystemTask::getId, task -> task, (a, b) -> a));
            List<SystemTaskLog> logs = systemTaskLogService.list(
                    Wrappers.lambdaQuery(SystemTaskLog.class).in(SystemTaskLog::getSystemTaskId, taskIds));

            update(job, 15, msg("feishu.export.stage.parse_documents"));
            TaskDocumentCsvReader.CsvParseResult parseResult = taskDocumentCsvReader.parse(logs);
            job.setFailedFiles(parseResult.getFailedFiles());
            // 以任务日志为数据主体：没有 taskJsonContents 的日志也会产出一行（动态列为空）
            List<TaskDocumentCsvReader.ParsedRow> dataRows =
                    buildExportRows(logs, parseResult.getRows());
            log.info("飞书导出数据行组装完成, jobId={}, tasks={}, logs={}, rows={}, dynamicFields={}",
                    jobId, tasks.size(), logs.size(), dataRows.size(), parseResult.getFields().size());

            update(job, 22, msg("feishu.export.stage.create_base"));
            String baseName = buildBaseName(tableName);
            // 按飞书账号复用同一个多维表格，避免每次导出都在飞书空间新建一个
            String openId = feishuAuthService.getAuthorizedOpenId(sessionId, userId);
            String baseCacheKey = baseCacheKey(userId, openId);
            BaseRef base = resolveBase(config, tokenRef, sessionId, userId, baseCacheKey, baseName);
            // 多维表格可用后立即回写地址：即使后续写记录/传附件失败，前端也能拿到地址去核对
            job.setUrl(base.getUrl());
            saveJob(job);

            update(job, 26, msg("feishu.export.stage.init_table"));
            List<TaskDocumentCsvReader.DynamicField> dynamicFields = parseResult.getFields();
            List<String> headerNames = buildHeaderNames(dynamicFields);
            if (headerNames.size() + FIXED_FIELDS.size() > MAX_TABLE_FIELDS) {
                throw new BusinessException(msg("feishu.export.error.too_many_fields",
                        headerNames.size(), MAX_TABLE_FIELDS));
            }
            List<List<TaskDocumentCsvReader.ParsedRow>> tableChunks =
                    CollUtil.split(dataRows, MAX_ROWS_PER_TABLE);
            if (tableChunks.isEmpty()) {
                // 没有任何可用数据时也要保证至少有一张数据表
                tableChunks = new ArrayList<>();
                tableChunks.add(Collections.emptyList());
            }
            Map<String, Integer> appNameOptions = buildAppNameOptions(tasks);
            Map<String, Integer> statusOptions = buildStatusOptions(logs);
            List<Map<String, Object>> fieldDefinitions =
                    buildFieldDefinitions(headerNames, appNameOptions, statusOptions);
            // 原地复用上次的数据表：同步字段，记录按「数据序号」更新/新增/删除，表 id 与分享链接保持不变
            String tableSuffix = LocalDateTime.now().format(TABLE_NAME_FORMATTER);
            List<String> existingTableIds = new ArrayList<>(base.getTableIds());
            int neededTableCount = tableChunks.size();
            List<String> tableIds = new ArrayList<>(neededTableCount);
            List<String> createdTableIds = new ArrayList<>();
            List<String> staleTableIds = new ArrayList<>();
            try {
                for (int i = 0; i < neededTableCount; i++) {
                    if (i < existingTableIds.size()) {
                        String existingTableId = existingTableIds.get(i);
                        try {
                            syncTableFields(config, tokenRef, sessionId, userId,
                                    base.getAppToken(), existingTableId, fieldDefinitions);
                            tableIds.add(existingTableId);
                            continue;
                        } catch (FeishuApiException e) {
                            // 表已被删除或无权限：重建，稍后清理旧表
                            log.warn("原地更新数据表失败, 将重建, tableId={}, error={}",
                                    existingTableId, e.getMessage());
                            staleTableIds.add(existingTableId);
                        }
                    }
                    String suffix = i == 0 ? tableSuffix : tableSuffix + "_" + (i + 1);
                    String newTableId = createNewTable(config, tokenRef, sessionId, userId,
                            base.getAppToken(), msg("feishu.export.table.name.indexed", suffix), fieldDefinitions);
                    createdTableIds.add(newTableId);
                    tableIds.add(newTableId);
                }
            } catch (RuntimeException e) {
                // 建表失败时回滚本次新建的表，避免留下残余数据表
                cleanupTables(config, tokenRef, sessionId, userId, base.getAppToken(), createdTableIds);
                throw e;
            }
            // 分表数量变少时，删除多余的历史数据表
            for (int i = neededTableCount; i < existingTableIds.size(); i++) {
                staleTableIds.add(existingTableIds.get(i));
            }
            for (String staleTableId : staleTableIds) {
                try {
                    callWithToken(sessionId, userId, tokenRef, token -> {
                        feishuApiClient.deleteTable(config, token, base.getAppToken(), staleTableId);
                        return null;
                    });
                } catch (Exception e) {
                    log.warn("删除多余数据表失败, tableId={}, error={}", staleTableId, e.getMessage());
                }
            }
            // 新建的多维表格会自带一张默认空表，全部就绪后删掉
            deleteDefaultTable(config, tokenRef, sessionId, userId, base);
            base.getTableIds().clear();
            base.getTableIds().addAll(tableIds);
            saveBaseCache(baseCacheKey, base);

            // 链接带上 table 参数，打开后直接定位到数据表
            String finalUrl = appendTableParam(base.getUrl(), tableIds.get(0));
            job.setUrl(finalUrl);
            saveJob(job);

            update(job, 28, msg("feishu.export.stage.upload_attachments.simple"));
            uploadResultImages(config, base.getAppToken(), tokenRef, sessionId, userId, dataRows, job);

            update(job, 78, msg("feishu.export.stage.write_records.simple"));
            writeRecords(config, base.getAppToken(), tokenRef, sessionId, userId, tableChunks, tableIds,
                    dynamicFields, headerNames, taskMap, job);

            job.setStatus("SUCCESS");
            job.setPercent(100);
            job.setStage(job.getRecordCount() > 0
                    ? msg("feishu.export.stage.done")
                    : msg("feishu.export.stage.done.empty"));
            job.setUrl(finalUrl);
            saveJob(job);
            log.info("飞书导出完成, jobId={}, records={}, attachments={}, url={}",
                    jobId, job.getRecordCount(), job.getAttachmentCount(), finalUrl);
        } catch (Exception e) {
            log.error("飞书导出失败, jobId={}", jobId, e);
            job.setStatus("FAILED");
            job.setStage(msg("feishu.export.stage.failed"));
            job.setMessage(StrUtil.maxLength(
                    StrUtil.blankToDefault(e.getMessage(), e.getClass().getSimpleName()), 500));
            saveJob(job);
        } finally {
            LocaleContextHolder.resetLocaleContext();
            DynamicDataSourceContextHolder.poll();
        }
    }

    /**
     * 逐任务日志上传「结果截图」到多维表格（按链接/OSS 对象去重，同一图片只上传一次）。
     */
    private void uploadResultImages(FeishuAppConfig config, String appToken, String[] tokenRef,
                                    String sessionId, Long userId,
                                    List<TaskDocumentCsvReader.ParsedRow> rows, ExportJob job) {
        Map<String, SystemTaskLog> logsWithRows = new LinkedHashMap<>();
        for (TaskDocumentCsvReader.ParsedRow row : rows) {
            logsWithRows.putIfAbsent(row.getTaskLog().getId(), row.getTaskLog());
        }
        Map<String, String> uploadedCache = new HashMap<>();
        int processed = 0;
        for (SystemTaskLog taskLog : logsWithRows.values()) {
            List<String> tokens = uploadLogImages(config, appToken, tokenRef, sessionId, userId,
                    taskLog, uploadedCache, job);
            // 记录每个任务日志的图片 token，写入记录时按日志复用
            job.getAttachmentTokensByLog().put(taskLog.getId(), tokens);
            processed++;
            int percent = 28 + (int) (50L * processed / Math.max(1, logsWithRows.size()));
            update(job, Math.min(percent, 78),
                    msg("feishu.export.stage.upload_attachments", processed, logsWithRows.size()));
        }
    }

    /**
     * 上传单个任务日志的结果截图，返回该日志可用的 file_token 列表
     */
    private List<String> uploadLogImages(FeishuAppConfig config, String appToken, String[] tokenRef,
                                         String sessionId, Long userId, SystemTaskLog taskLog,
                                         Map<String, String> uploadedCache, ExportJob job) {
        List<FileRef> refs = collectScreenshotRefs(taskLog);
        List<String> tokens = new ArrayList<>();
        for (FileRef ref : refs) {
            if (tokens.size() >= MAX_ATTACHMENTS_PER_ROW) {
                break;
            }
            String cached = uploadedCache.get(ref.getCacheKey());
            if (cached != null) {
                tokens.add(cached);
                continue;
            }
            File tempFile = downloadToTemp(ref);
            if (tempFile == null) {
                job.setSkippedFiles(job.getSkippedFiles() + 1);
                continue;
            }
            try {
                String fileToken = uploadImageWithRefresh(config, tokenRef, sessionId, userId,
                        appToken, tempFile, ref.getDisplayName());
                uploadedCache.put(ref.getCacheKey(), fileToken);
                tokens.add(fileToken);
                job.setAttachmentCount(job.getAttachmentCount() + 1);
            } catch (Exception e) {
                job.setFailedFiles(job.getFailedFiles() + 1);
                log.warn("飞书结果截图上传失败, taskLogId={}, file={}, error={}",
                        taskLog.getId(), ref.getDisplayName(), e.getMessage());
            } finally {
                FileUtil.del(tempFile);
            }
        }
        return tokens;
    }

    /**
     * 收集单个任务日志的结果截图（taskPics），优先使用 https 资源链接
     */
    private List<FileRef> collectScreenshotRefs(SystemTaskLog taskLog) {
        Map<String, FileRef> refs = new LinkedHashMap<>();
        List<UploadDevicePicBO.UploadTaskPic> pics = resolveTaskPics(taskLog);
        if (CollUtil.isEmpty(pics)) {
            return new ArrayList<>();
        }
        for (UploadDevicePicBO.UploadTaskPic pic : pics) {
            List<String> candidates = new ArrayList<>();
            if (StrUtil.isNotBlank(pic.getFileOriginalName())) {
                candidates.add(pic.getFileOriginalName());
            }
            String url = null;
            if (StrUtil.isNotBlank(pic.getFile())
                    && StrUtil.startWithIgnoreCase(pic.getFile().trim(), "http")) {
                url = pic.getFile().trim();
            }
            String baseName = StrUtil.subAfter(StrUtil.nullToEmpty(pic.getFile()), "/", true);
            if (StrUtil.isNotBlank(baseName)) {
                candidates.add(baseName);
            }
            List<String> cleaned = candidates.stream()
                    .filter(StrUtil::isNotBlank)
                    .distinct()
                    .collect(Collectors.toList());
            if (cleaned.isEmpty() && url == null) {
                continue;
            }
            String cacheKey = url != null
                    ? url
                    : screenshotBucketName + "|" + cleaned.get(0);
            String fileName = ensureImageExtension(resolveFileName(pic.getFileName(),
                    url != null ? url : cleaned.get(0)));
            refs.putIfAbsent(cacheKey, new FileRef(screenshotBucketName, cleaned, fileName, url));
        }
        return new ArrayList<>(refs.values());
    }

    /**
     * 兼容 MyBatis 泛型丢失：task_pics 反序列化后元素可能退化为 LinkedHashMap
     */
    private List<UploadDevicePicBO.UploadTaskPic> resolveTaskPics(SystemTaskLog taskLog) {
        Object raw = taskLog.getTaskPics();
        if (!(raw instanceof List)) {
            return Collections.emptyList();
        }
        List<UploadDevicePicBO.UploadTaskPic> pics = new ArrayList<>();
        for (Object item : (List<?>) raw) {
            if (item instanceof UploadDevicePicBO.UploadTaskPic) {
                pics.add((UploadDevicePicBO.UploadTaskPic) item);
            } else if (item instanceof Map) {
                pics.add(BeanUtil.toBean(item, UploadDevicePicBO.UploadTaskPic.class));
            }
        }
        return pics;
    }

    /**
     * 图片文件名补齐扩展名，飞书按扩展名识别图片类型
     */
    private String ensureImageExtension(String fileName) {
        String lower = StrUtil.nullToEmpty(fileName).toLowerCase();
        if (lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg")
                || lower.endsWith(".webp") || lower.endsWith(".gif") || lower.endsWith(".bmp")) {
            return fileName;
        }
        return fileName + ".jpg";
    }

    /**
     * 从图片链接或 OSS 下载到本地临时文件，全部失败返回 null
     */
    private File downloadToTemp(FileRef ref) {
        String suffix = tempSuffix(ref.getDisplayName());
        if (StrUtil.isNotBlank(ref.getUrl())) {
            try {
                byte[] bytes = HttpUtil.downloadBytes(ref.getUrl());
                if (bytes != null && bytes.length > 0) {
                    File tempFile = File.createTempFile("feishu-image-", suffix);
                    FileUtil.writeBytes(bytes, tempFile);
                    return tempFile;
                }
            } catch (Exception e) {
                log.debug("图片链接下载失败: url={}, error={}", ref.getUrl(), e.getMessage());
            }
        }
        for (String key : ref.getCandidates()) {
            try (InputStream in = ossUtil.getObject(ref.getBucket(), key)) {
                if (in == null) {
                    continue;
                }
                File tempFile = File.createTempFile("feishu-image-", suffix);
                FileUtil.writeFromStream(in, tempFile);
                return tempFile;
            } catch (Exception e) {
                log.debug("OSS 截图读取失败: bucket={}, key={}, error={}", ref.getBucket(), key, e.getMessage());
            }
        }
        log.warn("飞书结果截图不存在,已跳过: url={}, bucket={}, keys={}",
                ref.getUrl(), ref.getBucket(), ref.getCandidates());
        return null;
    }

    /**
     * 临时文件后缀必须带点，缺省按 jpg 处理
     */
    private String tempSuffix(String fileName) {
        int index = StrUtil.nullToEmpty(fileName).lastIndexOf('.');
        if (index > 0 && index < fileName.length() - 1) {
            return fileName.substring(index);
        }
        return ".jpg";
    }

    /**
     * 上传图片素材（bitable_image），token 失效时刷新后重试一次
     */
    private String uploadImageWithRefresh(FeishuAppConfig config, String[] tokenRef, String sessionId, Long userId,
                                          String appToken, File tempFile, String fileName) {
        try {
            return feishuApiClient.uploadImage(config, tokenRef[0], appToken, tempFile, fileName);
        } catch (FeishuApiException e) {
            if (!e.isTokenInvalid()) {
                throw e;
            }
            tokenRef[0] = feishuAuthService.refreshAccessToken(sessionId, userId);
            return feishuApiClient.uploadImage(config, tokenRef[0], appToken, tempFile, fileName);
        }
    }

    /**
     * 以任务日志为主体组装导出行：每条日志至少一行，
     * 文档解析出的多条记录按日志归组追加，保证固定列数据不因缺少文档而丢失。
     */
    private List<TaskDocumentCsvReader.ParsedRow> buildExportRows(List<SystemTaskLog> logs,
                                                                  List<TaskDocumentCsvReader.ParsedRow> parsedRows) {
        Map<String, List<TaskDocumentCsvReader.ParsedRow>> rowsByLog = new LinkedHashMap<>();
        for (TaskDocumentCsvReader.ParsedRow row : parsedRows) {
            rowsByLog.computeIfAbsent(row.getTaskLog().getId(), key -> new ArrayList<>()).add(row);
        }
        List<TaskDocumentCsvReader.ParsedRow> rows = new ArrayList<>();
        for (SystemTaskLog taskLog : logs) {
            List<TaskDocumentCsvReader.ParsedRow> logRows = rowsByLog.remove(taskLog.getId());
            if (CollUtil.isEmpty(logRows)) {
                rows.add(new TaskDocumentCsvReader.ParsedRow(taskLog, Collections.emptyMap()));
            } else {
                rows.addAll(logRows);
            }
        }
        // 解析出记录但任务列表未覆盖的极端情况（如日志被并发删除），仍然保留数据行
        rowsByLog.values().forEach(rows::addAll);
        return rows;
    }

    /**
     * 分批写入数据记录，单表超过 2 万行时由上层拆分为多表。
     * <p>
     * 记录按「序号」原地同步：序号已存在则更新、缺失则新增、上次多出来的则删除，
     * 不再清空整表重写，记录 id 保持不变。
     */
    private void writeRecords(FeishuAppConfig config, String appToken, String[] tokenRef,
                              String sessionId, Long userId,
                              List<List<TaskDocumentCsvReader.ParsedRow>> tableChunks,
                              List<String> tableIds, List<TaskDocumentCsvReader.DynamicField> dynamicFields,
                              List<String> headerNames,
                              Map<String, SystemTask> taskMap, ExportJob job) {
        int totalRows = tableChunks.stream().mapToInt(List::size).sum();
        Map<String, String> statusTextByLogId = new HashMap<>();
        Map<String, Account> accountByLogId = resolveAccountByLog(tableChunks);
        for (List<TaskDocumentCsvReader.ParsedRow> chunk : tableChunks) {
            for (TaskDocumentCsvReader.ParsedRow row : chunk) {
                SystemTaskLog taskLog = row.getTaskLog();
                statusTextByLogId.computeIfAbsent(taskLog.getId(),
                        key -> resolveStatusText(taskLog.getTaskStatus()));
            }
        }
        int rowIndex = 1;
        int written = 0;
        for (int i = 0; i < tableChunks.size(); i++) {
            String tableId = tableIds.get(i);
            // 已存在的记录按「序号」建索引，匹配上的原地更新，剩余的最后删除
            ExistingRecords existing = listExistingRecords(config, tokenRef, sessionId, userId,
                    appToken, tableId);
            Map<Integer, String> staleRecordIds = existing.getByIndex();
            for (List<TaskDocumentCsvReader.ParsedRow> batch : CollUtil.split(tableChunks.get(i), BATCH_SIZE)) {
                List<Map<String, Object>> updates = new ArrayList<>(batch.size());
                List<Map<String, Object>> creates = new ArrayList<>(batch.size());
                // 每行序号自增，跨批次保持连续
                for (TaskDocumentCsvReader.ParsedRow row : batch) {
                    int currentIndex = rowIndex++;
                    Map<String, Object> fields = buildRecordFields(row, dynamicFields, headerNames,
                            taskMap, statusTextByLogId, accountByLogId, job, currentIndex);
                    String existingId = staleRecordIds.remove(currentIndex);
                    if (existingId == null) {
                        creates.add(Map.of("fields", fields));
                        continue;
                    }
                    Map<String, Object> record = new LinkedHashMap<>();
                    record.put("record_id", existingId);
                    record.put("fields", fields);
                    updates.add(record);
                }
                if (!updates.isEmpty()) {
                    callWithToken(sessionId, userId, tokenRef, token -> {
                        feishuApiClient.batchUpdateRecords(config, token, appToken, tableId, updates);
                        return null;
                    });
                }
                if (!creates.isEmpty()) {
                    callWithToken(sessionId, userId, tokenRef, token -> {
                        feishuApiClient.batchCreateRecords(config, token, appToken, tableId, creates);
                        return null;
                    });
                }
                written += batch.size();
                job.setRecordCount(written);
                int percent = 78 + (int) (20L * written / Math.max(1, totalRows));
                update(job, Math.min(percent, 98),
                        msg("feishu.export.stage.write_records", written, totalRows));
            }
            // 本次导出行数变少时，删除上个版本多出来的记录
            List<String> staleIds = new ArrayList<>(staleRecordIds.values());
            // 历史遗留（无序号/序号重复）的记录一并清理，避免越积越多
            staleIds.addAll(existing.getWithoutIndex());
            if (!staleIds.isEmpty()) {
                for (List<String> batch : CollUtil.split(staleIds, BATCH_SIZE)) {
                    callWithToken(sessionId, userId, tokenRef, token -> {
                        feishuApiClient.batchDeleteRecords(config, token, appToken, tableId, batch);
                        return null;
                    });
                }
            }
        }
    }

    /**
     * 读取数据表现有记录，按「序号」建立 序号 → recordId 索引；
     * 无序号或序号重复的记录单独收集，写完后删除。
     */
    private ExistingRecords listExistingRecords(FeishuAppConfig config, String[] tokenRef,
                                                String sessionId, Long userId,
                                                String appToken, String tableId) {
        List<JSONObject> records = callWithToken(sessionId, userId, tokenRef,
                token -> feishuApiClient.listRecords(config, token, appToken, tableId));
        Map<Integer, String> indexToRecordId = new HashMap<>();
        List<String> withoutIndex = new ArrayList<>();
        for (JSONObject record : records) {
            String recordId = record.getStr("record_id");
            JSONObject fields = record.getJSONObject("fields");
            if (StrUtil.isBlank(recordId) || fields == null) {
                continue;
            }
            Object indexValue = fields.get(FIELD_INDEX);
            if (indexValue == null) {
                withoutIndex.add(recordId);
                continue;
            }
            try {
                int index = (int) Double.parseDouble(String.valueOf(indexValue).trim());
                if (indexToRecordId.putIfAbsent(index, recordId) != null) {
                    withoutIndex.add(recordId);
                }
            } catch (NumberFormatException e) {
                withoutIndex.add(recordId);
                log.warn("忽略序号无法解析的记录, tableId={}, value={}", tableId, indexValue);
            }
        }
        return new ExistingRecords(indexToRecordId, withoutIndex);
    }

    /**
     * 解析任务日志对应的账号信息：优先用 acc_id，查不到再按 device_id 反查 social_account。
     * <p>历史日志可能没有存昵称/账号，导出时按设备补齐。</p>
     */
    private Map<String, Account> resolveAccountByLog(List<List<TaskDocumentCsvReader.ParsedRow>> tableChunks) {
        Set<Long> accIds = new HashSet<>();
        Set<String> deviceIds = new HashSet<>();
        for (List<TaskDocumentCsvReader.ParsedRow> chunk : tableChunks) {
            for (TaskDocumentCsvReader.ParsedRow row : chunk) {
                SystemTaskLog taskLog = row.getTaskLog();
                if (taskLog.getAccId() != null) {
                    accIds.add(taskLog.getAccId());
                }
                if (StrUtil.isNotBlank(taskLog.getDeviceId())) {
                    deviceIds.add(taskLog.getDeviceId());
                }
            }
        }
        Map<Long, Account> accountByAccId = accIds.isEmpty() ? Collections.emptyMap()
                : accountMapper.selectBatchIds(accIds).stream()
                .collect(Collectors.toMap(Account::getId, account -> account, (a, b) -> a));
        Map<String, Account> accountByDeviceId = deviceIds.isEmpty() ? Collections.emptyMap()
                : accountMapper.selectList(Wrappers.lambdaQuery(Account.class)
                .in(Account::getDeviceId, deviceIds)).stream()
                .filter(account -> StrUtil.isNotBlank(account.getDeviceId()))
                .collect(Collectors.toMap(Account::getDeviceId, account -> account, (a, b) -> a));

        Map<String, Account> result = new HashMap<>();
        for (List<TaskDocumentCsvReader.ParsedRow> chunk : tableChunks) {
            for (TaskDocumentCsvReader.ParsedRow row : chunk) {
                SystemTaskLog taskLog = row.getTaskLog();
                Account account = taskLog.getAccId() == null ? null : accountByAccId.get(taskLog.getAccId());
                // 日志里可能没有昵称/账号，退化为按设备反查
                if (account == null
                        || (StrUtil.isBlank(account.getNickName()) && StrUtil.isBlank(account.getAppAccount()))) {
                    Account deviceAccount = StrUtil.isBlank(taskLog.getDeviceId())
                            ? null : accountByDeviceId.get(taskLog.getDeviceId());
                    if (deviceAccount != null) {
                        account = deviceAccount;
                    }
                }
                if (account != null) {
                    result.put(taskLog.getId(), account);
                }
            }
        }
        return result;
    }

    /**
     * 构造单条记录的 fields：固定列 + 动态表头列
     */
    private Map<String, Object> buildRecordFields(TaskDocumentCsvReader.ParsedRow row,
                                                  List<TaskDocumentCsvReader.DynamicField> dynamicFields,
                                                  List<String> headerNames,
                                                  Map<String, SystemTask> taskMap,
                                                  Map<String, String> statusTextByLogId,
                                                  Map<String, Account> accountByLogId,
                                                  ExportJob job, int rowIndex) {
        SystemTaskLog taskLog = row.getTaskLog();
        SystemTask task = taskMap.get(taskLog.getSystemTaskId());
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put(FIELD_INDEX, rowIndex);
        fields.put(FIELD_DEVICE_IP, StrUtil.blankToDefault(taskLog.getDeviceIp(),
                task == null ? "" : StrUtil.nullToEmpty(task.getDeviceIp())));
        fields.put(FIELD_TASK_TYPE, task == null ? "" : StrUtil.nullToEmpty(task.getTaskType()));
        fields.put(FIELD_APP_NAME, task == null ? "" : StrUtil.nullToEmpty(task.getAppName()));
        Account account = accountByLogId.get(taskLog.getId());
        fields.put(FIELD_NICKNAME, account == null ? "" : StrUtil.nullToEmpty(account.getNickName()));
        fields.put(FIELD_ACCOUNT, account == null ? "" : StrUtil.nullToEmpty(account.getAppAccount()));
        fields.put(FIELD_ACTION, task == null ? "" : StrUtil.nullToEmpty(task.getTitle()));
        List<String> imageTokens = job.getAttachmentTokensByLog()
                .getOrDefault(taskLog.getId(), Collections.emptyList());
        if (CollUtil.isNotEmpty(imageTokens)) {
            List<Map<String, Object>> images = imageTokens.stream()
                    .map(token -> Map.<String, Object>of("file_token", token))
                    .collect(Collectors.toList());
            fields.put(FIELD_RESULT_IMAGES, images);
        }
        if (taskLog.getCreateTime() != null) {
            fields.put(FIELD_CREATE_TIME, taskLog.getCreateTime()
                    .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli());
        }
        fields.put(FIELD_STATUS, statusTextByLogId.getOrDefault(taskLog.getId(), ""));
        Map<String, String> values = row.getValues() == null ? Collections.emptyMap() : row.getValues();
        for (int i = 0; i < dynamicFields.size(); i++) {
            TaskDocumentCsvReader.DynamicField dynamicField = dynamicFields.get(i);
            // records 按 key 取值，表头用 label（key 为空时退化为表头名）
            String valueKey = StrUtil.blankToDefault(dynamicField.getKey(), dynamicField.getName());
            String value = values.getOrDefault(valueKey, "");
            fields.put(headerNames.get(i), truncateCell(value));
        }
        return fields;
    }

    /**
     * 构造数据表字段定义：固定列（含下拉选项与颜色）+ 动态列
     */
    private List<Map<String, Object>> buildFieldDefinitions(List<String> headerNames,
                                                            Map<String, Integer> appNameOptions,
                                                            Map<String, Integer> statusOptions) {
        List<Map<String, Object>> fields = new ArrayList<>();
        fields.add(fieldDefinition(FIELD_INDEX, 2));
        fields.add(fieldDefinition(FIELD_DEVICE_IP, 1));
        fields.add(fieldDefinition(FIELD_TASK_TYPE, 1));
        fields.add(selectFieldDefinition(FIELD_APP_NAME, appNameOptions));
        fields.add(fieldDefinition(FIELD_NICKNAME, 1));
        fields.add(fieldDefinition(FIELD_ACCOUNT, 1));
        fields.add(fieldDefinition(FIELD_ACTION, 1));
        fields.add(fieldDefinition(FIELD_RESULT_IMAGES, 17));
        fields.add(fieldDefinition(FIELD_CREATE_TIME, 5));
        fields.add(selectFieldDefinition(FIELD_STATUS, statusOptions));
        for (String headerName : headerNames) {
            fields.add(fieldDefinition(headerName, 1));
        }
        return fields;
    }

    private Map<String, Object> fieldDefinition(String fieldName, int type) {
        Map<String, Object> field = new LinkedHashMap<>();
        field.put("field_name", fieldName);
        field.put("type", type);
        return field;
    }

    /**
     * 单选字段定义：选项名 → 颜色
     */
    private Map<String, Object> selectFieldDefinition(String fieldName, Map<String, Integer> options) {
        Map<String, Object> field = fieldDefinition(fieldName, 3);
        Map<String, Object> property = new LinkedHashMap<>();
        List<Map<String, Object>> optionList = new ArrayList<>();
        for (Map.Entry<String, Integer> entry : options.entrySet()) {
            Map<String, Object> option = new LinkedHashMap<>();
            option.put("name", entry.getKey());
            option.put("color", entry.getValue());
            optionList.add(option);
        }
        property.put("options", optionList);
        field.put("property", property);
        return field;
    }

    /**
     * 应用名称选项：常见应用固定颜色，其它应用兜底灰色
     */
    private Map<String, Integer> buildAppNameOptions(List<SystemTask> tasks) {
        Map<String, Integer> options = new LinkedHashMap<>();
        APP_NAME_COLORS.forEach(options::put);
        for (SystemTask task : tasks) {
            String appName = StrUtil.trimToEmpty(task.getAppName());
            if (StrUtil.isNotBlank(appName)) {
                options.putIfAbsent(appName, COLOR_GRAY);
            }
        }
        return options;
    }

    /**
     * 状态下拉选项：成功绿色、失败红色，其余状态兜底灰色
     */
    private Map<String, Integer> buildStatusOptions(List<SystemTaskLog> logs) {
        Map<String, Integer> options = new LinkedHashMap<>();
        options.put(resolveStatusText(TaskStatusEnum.SUCCESS), COLOR_GREEN);
        options.put(resolveStatusText(TaskStatusEnum.FAIL), COLOR_RED);
        for (SystemTaskLog taskLog : logs) {
            String text = resolveStatusText(taskLog.getTaskStatus());
            if (StrUtil.isNotBlank(text)) {
                options.putIfAbsent(text, COLOR_GRAY);
            }
        }
        return options;
    }

    /**
     * 状态列固定中文文案
     */
    private String resolveStatusText(TaskStatusEnum status) {
        if (status == null) {
            return "";
        }
        return STATUS_LABELS.getOrDefault(status, status.name());
    }

    /**
     * 动态表头转飞书字段名：与固定列冲突加前缀、去重、限长，保持传入顺序
     */
    private List<String> buildHeaderNames(List<TaskDocumentCsvReader.DynamicField> header) {
        List<String> names = new ArrayList<>();
        if (CollUtil.isEmpty(header)) {
            return names;
        }
        Set<String> used = new HashSet<>();
        for (int i = 0; i < header.size(); i++) {
            String name = StrUtil.nullToEmpty(header.get(i).getName())
                    .replaceAll("[\\r\\n\\t]", " ").trim();
            if (StrUtil.isBlank(name)) {
                name = "列" + (i + 1);
            }
            if (FIXED_FIELDS.contains(name)) {
                name = "数据_" + name;
            }
            String base = truncateFieldName(name);
            name = base;
            // 同名、或限长/清洗后撞名时递增后缀，保证飞书字段名唯一
            int count = 1;
            while (used.contains(name)) {
                count++;
                name = truncateFieldName(base + "_" + count);
            }
            used.add(name);
            names.add(name);
        }
        return names;
    }

    private String truncateFieldName(String name) {
        return name.length() > MAX_FIELD_NAME_LENGTH ? name.substring(0, MAX_FIELD_NAME_LENGTH) : name;
    }

    /**
     * 文本单元格超过 1 万字符截断，避免超出飞书单元格上限
     */
    private String truncateCell(String value) {
        String cell = StrUtil.nullToEmpty(value);
        if (cell.length() > MAX_CELL_LENGTH) {
            return cell.substring(0, MAX_CELL_LENGTH) + "…(已截断)";
        }
        return cell;
    }

    /**
     * 解析文件名：优先展示名，其次 OSS key 的 basename；去掉换行并限长
     */
    private String resolveFileName(String displayName, String fallbackKey) {
        String name = StrUtil.blankToDefault(displayName, StrUtil.subAfter(StrUtil.nullToEmpty(fallbackKey), "/", true));
        name = StrUtil.nullToEmpty(name).replaceAll("[\\r\\n\\t]", " ").trim();
        if (StrUtil.isBlank(name)) {
            name = "file";
        }
        if (name.length() > MAX_FILE_NAME_LENGTH) {
            String ext = StrUtil.subAfter(name, ".", true);
            String prefix = StrUtil.sub(name, 0, MAX_FILE_NAME_LENGTH - ext.length() - 2);
            name = prefix + "." + ext;
        }
        return name;
    }

    /**
     * 创建一张新的数据表，返回 table_id
     */
    private String createNewTable(FeishuAppConfig config, String[] tokenRef, String sessionId, Long userId,
                                  String appToken, String tableName, List<Map<String, Object>> fieldDefinitions) {
        JSONObject tableResponse = callWithToken(sessionId, userId, tokenRef,
                token -> feishuApiClient.createTable(config, token, appToken, tableName, fieldDefinitions));
        String tableId = feishuApiClient.extractData(tableResponse).getStr("table_id");
        if (StrUtil.isBlank(tableId)) {
            throw new BusinessException(msg("feishu.export.error.table_id"));
        }
        return tableId;
    }

    /**
     * 解析本次导出使用的多维表格：优先复用飞书账号名下已缓存的表格，
     * 缓存不可用（被删除/无权限）时重新创建并覆盖缓存。
     */
    private BaseRef resolveBase(FeishuAppConfig config, String[] tokenRef, String sessionId, Long userId,
                                String cacheKey, String baseName) {
        BaseRef cached = readBaseCache(cacheKey);
        if (cached != null && StrUtil.isNotBlank(cached.getAppToken())) {
            try {
                // 校验缓存的多维表格仍可访问，避免用户手动删除后写入失败
                callWithToken(sessionId, userId, tokenRef, token -> {
                    feishuApiClient.getBitable(config, token, cached.getAppToken());
                    return null;
                });
                return cached;
            } catch (FeishuApiException e) {
                // 仅飞书明确返回无权限/不存在时重建，网络异常保留缓存避免重复建表
                log.warn("复用多维表格失败, 将重新创建, appToken={}, error={}",
                        cached.getAppToken(), e.getMessage());
                clearBaseCache(cacheKey);
            }
        }
        JSONObject appResponse = callWithToken(sessionId, userId, tokenRef,
                token -> feishuApiClient.createBitable(config, token, baseName));
        JSONObject appInfo = feishuApiClient.extractData(appResponse).getJSONObject("app");
        if (appInfo == null || StrUtil.isBlank(appInfo.getStr("app_token"))) {
            throw new BusinessException(msg("feishu.export.error.app_token"));
        }
        BaseRef ref = new BaseRef();
        ref.setAppToken(appInfo.getStr("app_token"));
        ref.setUrl(appInfo.getStr("url"));
        ref.setDefaultTableId(appInfo.getStr("default_table_id"));
        // 立即缓存，保证后续导出（含本次失败重试）复用同一个多维表格
        saveBaseCache(cacheKey, ref);
        return ref;
    }

    /**
     * 同步数据表字段：只补缺失列、删多余列，表头一致时不动任何字段。
     * <p>
     * 飞书不允许删除主字段，主字段始终保持不动。
     */
    private void syncTableFields(FeishuAppConfig config, String[] tokenRef, String sessionId, Long userId,
                                 String appToken, String tableId, List<Map<String, Object>> fieldDefinitions) {
        List<JSONObject> existingFields = callWithToken(sessionId, userId, tokenRef,
                token -> feishuApiClient.listFields(config, token, appToken, tableId));
        String primaryFieldId = null;
        String primaryFieldName = null;
        for (JSONObject field : existingFields) {
            if (Boolean.TRUE.equals(field.getBool("is_primary"))) {
                primaryFieldId = field.getStr("field_id");
                primaryFieldName = field.getStr("field_name");
                break;
            }
        }
        if (primaryFieldId == null && !existingFields.isEmpty()) {
            // 兼容接口未返回 is_primary 的情况：首列即主字段
            primaryFieldId = existingFields.get(0).getStr("field_id");
            primaryFieldName = existingFields.get(0).getStr("field_name");
        }

        Map<String, Map<String, Object>> desiredFields = new LinkedHashMap<>();
        for (Map<String, Object> definition : fieldDefinitions) {
            desiredFields.put((String) definition.get("field_name"), definition);
        }

        // 历史表的主字段可能是「数据序号」等旧名称：只改名、不改类型，避免飞书拒绝类型变更导致名称也改不了
        if (primaryFieldId != null && StrUtil.isNotBlank(primaryFieldName)
                && !FIXED_FIELD_ORDER.get(0).equals(primaryFieldName)
                && desiredFields.containsKey(FIXED_FIELD_ORDER.get(0))) {
            String primaryFieldIdValue = primaryFieldId;
            Map<String, Object> desiredPrimary = desiredFields.get(FIXED_FIELD_ORDER.get(0));
            Map<String, Object> update = new LinkedHashMap<>();
            update.put("field_name", desiredPrimary.get("field_name"));
            try {
                callWithToken(sessionId, userId, tokenRef, token -> {
                    feishuApiClient.updateField(config, token, appToken, tableId,
                            primaryFieldIdValue, update);
                    return null;
                });
                primaryFieldName = (String) desiredPrimary.get("field_name");
            } catch (Exception e) {
                log.warn("重命名数据表主字段失败, tableId={}, fieldId={}, error={}",
                        tableId, primaryFieldId, e.getMessage());
            }
        }

        // 动态表头（JSON 数据列）与本次数据不一致时整体重建，保证复用表的表头同步更新
        List<String> desiredHeaderNames = new ArrayList<>();
        for (Map<String, Object> definition : fieldDefinitions) {
            String fieldName = (String) definition.get("field_name");
            if (!FIXED_FIELDS.contains(fieldName)) {
                desiredHeaderNames.add(fieldName);
            }
        }
        List<String> existingHeaderNames = new ArrayList<>();
        for (JSONObject field : existingFields) {
            String fieldId = field.getStr("field_id");
            String fieldName = field.getStr("field_name");
            if (StrUtil.isBlank(fieldId) || fieldId.equals(primaryFieldId) || FIXED_FIELDS.contains(fieldName)) {
                continue;
            }
            existingHeaderNames.add(fieldName);
        }
        boolean rebuildHeaders = !existingHeaderNames.equals(desiredHeaderNames);
        if (rebuildHeaders) {
            // 数据列名称或顺序变化时旧列无法原地重排，只能删除后按最新表头顺序重建
            for (JSONObject field : existingFields) {
                String fieldId = field.getStr("field_id");
                String fieldName = field.getStr("field_name");
                if (StrUtil.isBlank(fieldId) || fieldId.equals(primaryFieldId) || FIXED_FIELDS.contains(fieldName)) {
                    continue;
                }
                callWithToken(sessionId, userId, tokenRef, token -> {
                    feishuApiClient.deleteField(config, token, appToken, tableId, fieldId);
                    return null;
                });
            }
            for (String headerName : desiredHeaderNames) {
                Map<String, Object> definition = fieldDefinition(headerName, 1);
                callWithToken(sessionId, userId, tokenRef, token -> {
                    feishuApiClient.createField(config, token, appToken, tableId, definition);
                    return null;
                });
            }
            log.info("飞书数据表表头已同步更新, tableId={}, oldHeaders={}, newHeaders={}",
                    tableId, existingHeaderNames, desiredHeaderNames);
        }

        // 表头一致时 keptNames 包含全部现有列，不会产生任何字段增删
        Set<String> keptNames = new HashSet<>();
        if (primaryFieldName != null) {
            keptNames.add(primaryFieldName);
        }
        for (JSONObject field : existingFields) {
            String fieldId = field.getStr("field_id");
            String fieldName = field.getStr("field_name");
            if (StrUtil.isBlank(fieldId) || fieldId.equals(primaryFieldId)) {
                continue;
            }
            if (rebuildHeaders && !FIXED_FIELDS.contains(fieldName)) {
                // 动态列已在上面整体重建
                continue;
            }
            Map<String, Object> desired = desiredFields.get(fieldName);
            if (desired != null) {
                if (sameFieldType(field, desired)) {
                    keptNames.add(fieldName);
                    continue;
                }
                // 类型/下拉选项变化时优先原地更新，保持列位置不变
                if (updateExistingField(config, tokenRef, sessionId, userId, appToken, tableId,
                        fieldId, desired)) {
                    keptNames.add(fieldName);
                    continue;
                }
            }
            callWithToken(sessionId, userId, tokenRef, token -> {
                feishuApiClient.deleteField(config, token, appToken, tableId, fieldId);
                return null;
            });
        }
        for (Map.Entry<String, Map<String, Object>> entry : desiredFields.entrySet()) {
            if (keptNames.contains(entry.getKey())) {
                continue;
            }
            if (rebuildHeaders && !FIXED_FIELDS.contains(entry.getKey())) {
                // 动态列已在上面整体重建
                continue;
            }
            callWithToken(sessionId, userId, tokenRef, token -> {
                feishuApiClient.createField(config, token, appToken, tableId, entry.getValue());
                return null;
            });
        }
    }

    /**
     * 原地更新字段定义（名称/类型/选项），失败时返回 false 由调用方删除重建
     */
    private boolean updateExistingField(FeishuAppConfig config, String[] tokenRef, String sessionId,
                                        Long userId, String appToken, String tableId, String fieldId,
                                        Map<String, Object> desired) {
        try {
            callWithToken(sessionId, userId, tokenRef, token -> {
                feishuApiClient.updateField(config, token, appToken, tableId, fieldId, desired);
                return null;
            });
            return true;
        } catch (Exception e) {
            log.warn("原地更新字段失败,将删除重建: tableId={}, fieldId={}, error={}",
                    tableId, fieldId, e.getMessage());
            return false;
        }
    }

    /**
     * 字段名相同、类型一致且（单选）选项一致时直接复用，避免无意义的删除/重建。
     * <p>选项有变化时返回 false，删除后重建，保证下拉选项与颜色是最新的。</p>
     */
    @SuppressWarnings("unchecked")
    private boolean sameFieldType(JSONObject existing, Map<String, Object> desired) {
        Integer type = existing.getInt("type");
        Object desiredType = desired.get("type");
        if (type == null || !(desiredType instanceof Number)
                || type.intValue() != ((Number) desiredType).intValue()) {
            return false;
        }
        Object desiredProperty = desired.get("property");
        if (!(desiredProperty instanceof Map)) {
            return true;
        }
        Map<String, Object> property = (Map<String, Object>) desiredProperty;
        Object options = property.get("options");
        if (!(options instanceof List)) {
            return true;
        }
        Set<String> desiredNames = new HashSet<>();
        for (Object option : (List<?>) options) {
            if (option instanceof Map) {
                Object name = ((Map<?, ?>) option).get("name");
                if (name != null) {
                    desiredNames.add(String.valueOf(name));
                }
            }
        }
        Set<String> existingNames = new HashSet<>();
        JSONObject existingProperty = existing.getJSONObject("property");
        JSONArray existingOptions = existingProperty == null ? null : existingProperty.getJSONArray("options");
        if (existingOptions != null) {
            for (int i = 0; i < existingOptions.size(); i++) {
                JSONObject option = existingOptions.getJSONObject(i);
                if (option != null && StrUtil.isNotBlank(option.getStr("name"))) {
                    existingNames.add(option.getStr("name"));
                }
            }
        }
        return desiredNames.equals(existingNames);
    }

    /**
     * 建表失败时回滚本次已创建的数据表（失败仅告警）
     */
    private void cleanupTables(FeishuAppConfig config, String[] tokenRef, String sessionId, Long userId,
                               String appToken, List<String> tableIds) {
        for (String tableId : tableIds) {
            try {
                callWithToken(sessionId, userId, tokenRef, token -> {
                    feishuApiClient.deleteTable(config, token, appToken, tableId);
                    return null;
                });
            } catch (Exception e) {
                log.warn("回滚本次创建的数据表失败, tableId={}, error={}", tableId, e.getMessage());
            }
        }
    }

    /**
     * 删除新建多维表格自带的默认空表（仅首次创建时有，失败仅告警）
     */
    private void deleteDefaultTable(FeishuAppConfig config, String[] tokenRef, String sessionId, Long userId,
                                    BaseRef base) {
        if (StrUtil.isBlank(base.getDefaultTableId())) {
            return;
        }
        String tableId = base.getDefaultTableId();
        try {
            callWithToken(sessionId, userId, tokenRef, token -> {
                feishuApiClient.deleteTable(config, token, base.getAppToken(), tableId);
                return null;
            });
            base.setDefaultTableId(null);
        } catch (Exception e) {
            log.warn("删除多维表格默认空表失败, tableId={}, error={}", tableId, e.getMessage());
        }
    }

    /**
     * 多维表格缓存 key：优先按飞书 open_id，获取不到时退回登录用户维度
     */
    private String baseCacheKey(Long userId, String openId) {
        return BASE_CACHE_KEY_PREFIX + (StrUtil.isNotBlank(openId) ? openId : "u" + userId);
    }

    private BaseRef readBaseCache(String cacheKey) {
        Object value = redisUtil.get(cacheKey);
        if (value == null) {
            return null;
        }
        try {
            JSONObject json = JSONUtil.parseObj(value.toString());
            BaseRef ref = new BaseRef();
            ref.setAppToken(json.getStr("appToken"));
            ref.setUrl(json.getStr("url"));
            ref.setDefaultTableId(json.getStr("defaultTableId"));
            JSONArray tableIds = json.getJSONArray("tableIds");
            if (tableIds != null) {
                for (int i = 0; i < tableIds.size(); i++) {
                    ref.getTableIds().add(tableIds.getStr(i));
                }
            }
            return ref;
        } catch (Exception e) {
            log.warn("解析多维表格缓存失败, key={}, error={}", cacheKey, e.getMessage());
            return null;
        }
    }

    /**
     * 多维表格缓存长期有效：同一个飞书账号始终复用同一个多维表格
     */
    private void saveBaseCache(String cacheKey, BaseRef base) {
        JSONObject json = new JSONObject();
        json.set("appToken", base.getAppToken());
        json.set("url", base.getUrl());
        json.set("defaultTableId", base.getDefaultTableId());
        json.set("tableIds", base.getTableIds());
        redisUtil.set(cacheKey, json.toString());
    }

    private void clearBaseCache(String cacheKey) {
        redisUtil.del(cacheKey);
    }

    /**
     * 给多维表格链接追加 table 参数，打开后直接定位到导出数据表
     */
    private String appendTableParam(String url, String tableId) {
        if (StrUtil.isBlank(url) || StrUtil.isBlank(tableId)) {
            return url;
        }
        return url + (url.contains("?") ? "&" : "?") + "table=" + tableId;
    }

    /**
     * 国际化取词，使用当前线程绑定的语言
     */
    private String msg(String key, Object... args) {
        return messageSource.getMessage(key, args, LocaleContextHolder.getLocale());
    }

    /**
     * 多维表格名称：自定义优先，否则使用固定的默认名称（同账号长期复用）
     */
    private String buildBaseName(String tableName) {
        String name = StrUtil.nullToEmpty(tableName).replaceAll("[\\r\\n\\t]", " ").trim();
        if (StrUtil.isBlank(name)) {
            name = msg("feishu.export.base.name");
        }
        return name.length() > 80 ? name.substring(0, 80) : name;
    }

    /**
     * 请求任务 id 去空去重
     */
    private List<String> normalizeTaskIds(List<String> taskIds) {
        if (CollUtil.isEmpty(taskIds)) {
            return Collections.emptyList();
        }
        LinkedHashSet<String> unique = new LinkedHashSet<>();
        for (String taskId : taskIds) {
            if (StrUtil.isNotBlank(taskId)) {
                unique.add(taskId.trim());
            }
        }
        return new ArrayList<>(unique);
    }

    /**
     * 调用飞书接口，user_access_token 失效时刷新后重试一次
     */
    private <T> T callWithToken(String sessionId, Long userId, String[] tokenRef, FeishuCall<T> call) {
        try {
            return call.call(tokenRef[0]);
        } catch (FeishuApiException e) {
            if (!e.isTokenInvalid()) {
                throw e;
            }
            tokenRef[0] = feishuAuthService.refreshAccessToken(sessionId, userId);
            return call.call(tokenRef[0]);
        }
    }

    private void update(ExportJob job, int percent, String stage) {
        job.setPercent(percent);
        job.setStage(stage);
        saveJob(job);
    }

    private void saveJob(ExportJob job) {
        redisUtil.set(JOB_KEY_PREFIX + job.getJobId(), JSONUtil.toJsonStr(job), JOB_TTL_SECONDS);
    }

    private ExportJob loadJob(String jobId) {
        if (StrUtil.isBlank(jobId)) {
            return null;
        }
        Object value = redisUtil.get(JOB_KEY_PREFIX + jobId);
        if (value == null) {
            return null;
        }
        return JSONUtil.toBean(value.toString(), ExportJob.class);
    }

    /**
     * 飞书接口调用模板（支持 lambda 内抛出运行时异常）
     */
    @FunctionalInterface
    private interface FeishuCall<T> {
        T call(String token);
    }

    /**
     * 结果截图引用：优先 https 链接，其次 OSS 候选 key
     */
    private static class FileRef {
        private final String bucket;
        private final List<String> candidates;
        private final String displayName;
        private final String url;

        private FileRef(String bucket, List<String> candidates, String displayName, String url) {
            this.bucket = bucket;
            this.candidates = candidates;
            this.displayName = displayName;
            this.url = url;
        }

        private String getBucket() {
            return bucket;
        }

        private List<String> getCandidates() {
            return candidates;
        }

        private String getDisplayName() {
            return displayName;
        }

        private String getUrl() {
            return url;
        }

        private String getCacheKey() {
            return StrUtil.isNotBlank(url) ? url : bucket + "|" + candidates.get(0);
        }
    }

    /**
     * 数据表现有记录索引：序号 → recordId，以及需要清理的异常记录
     */
    @Data
    @AllArgsConstructor
    private static class ExistingRecords {
        private Map<Integer, String> byIndex;
        private List<String> withoutIndex;
    }

    /**
     * 复用的多维表格引用（Redis 缓存结构）
     */
    @Data
    private static class BaseRef {
        private String appToken;
        private String url;
        /**
         * 新建多维表格自带的默认空表，仅本次运行期使用
         */
        private String defaultTableId;
        private List<String> tableIds = new ArrayList<>();
    }

    /**
     * 导出任务（Redis 持久化结构）
     */
    @Data
    public static class ExportJob {
        private String jobId;
        private Long userId;
        private String status;
        private Integer percent;
        private String stage;
        private Integer totalTasks;
        private Integer recordCount;
        private Integer attachmentCount;
        private Integer skippedFiles;
        private Integer failedFiles;
        private String url;
        private String message;
        /**
         * 提交任务时的前端语言，异步线程按该语言输出提示与命名
         */
        private String locale;
        /**
         * 任务日志 id -> 附件 file_token 列表，仅运行期使用，不参与序列化展示
         */
        private Map<String, List<String>> attachmentTokensByLog = new HashMap<>();
    }
}
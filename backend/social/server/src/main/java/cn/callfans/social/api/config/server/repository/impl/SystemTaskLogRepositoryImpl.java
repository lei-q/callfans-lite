package cn.callfans.social.api.config.server.repository.impl;


import cn.callfans.commons.config.DB;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.commons.utils.MessageUtils;
import cn.callfans.social.api.config.api.entities.SystemTaskLog;
import cn.callfans.social.api.config.api.entities.TaskAIInfoPushBO;
import cn.callfans.social.api.config.api.entities.UploadDevicePicBO;
import cn.callfans.social.api.config.api.repository.SystemTaskLogRepository;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.RandomUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.service.IService;
import com.gy.oss.OssUtil;
import io.minio.ObjectWriteResponse;
import jakarta.annotation.Resource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

@Service
@DS(DB.CS)

public class SystemTaskLogRepositoryImpl extends BaseRepositoryImpl<SystemTaskLog> implements SystemTaskLogRepository {

    @Value("${rpa.task.bucket:task-screenshot-bucket}")
    private String bucketName;
    @Value(("${rpa.task.document.bucket:task-documents-bucket}"))
    private String documentBucketName;
    private static final String SYSTEM_OSS_VIEW_PATH = "social/oss/view/";
    /**
     * ai_log JSON 数组元素的时间格式
     */
    private static final DateTimeFormatter AI_LOG_TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /**
     * 截图对象名的时间格式
     */
    private static final DateTimeFormatter IMAGE_NAME_FORMATTER = DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS");
    /**
     * 允许的图片 Content-Type
     */
    private static final Set<String> IMAGE_CONTENT_TYPES = Set.of("image/png", "image/jpeg", "image/webp");
    /**
     * 允许的图片扩展名
     */
    private static final Set<String> IMAGE_EXTENSIONS = Set.of("png", "jpg", "jpeg", "webp");
    /**
     * 单次上传截图数量上限
     */
    private static final int MAX_IMAGE_COUNT = 10;
    /**
     * 单张截图大小上限：20MB
     */
    private static final long MAX_IMAGE_SIZE = 20L * 1024 * 1024;
    /**
     * 单次截图总大小上限：50MB
     */
    private static final long MAX_TOTAL_SIZE = 50L * 1024 * 1024;
    @Resource
    private OssUtil ossUtil;

    @Deprecated
    @Override
    public String updateTaskScreenshotPics(UploadDevicePicBO picDTO) {
        SystemTaskLog taskLog = this.getMapper().selectOne(Wrappers.lambdaQuery(SystemTaskLog.class)
                .eq(SystemTaskLog::getRpaJobId, picDTO.getRpaJobId()));
        if (Objects.nonNull(taskLog)) {
            List<UploadDevicePicBO.UploadTaskPic> pics =  new ArrayList<>();
            picDTO.getFiles().forEach(dto -> {
                InputStream in = OssUtil.base64ToInputStream(cleanBase64Data(dto.getFile()));
                String fileName = "RPA_IMG_" + System.currentTimeMillis() + ".jpg";
                ObjectWriteResponse objectWriteResponse = ossUtil.uploadFile(bucketName, /*taskLog.getDeviceIp() + "/" +*/ fileName, in);
                String object = objectWriteResponse.object();
                String picPath = SYSTEM_OSS_VIEW_PATH.concat(object);
                pics.add(UploadDevicePicBO.UploadTaskPic.builder()
                        .fileOriginalName(fileName).file(picPath).fileName(StrUtil.isBlank(dto.getFileName())?fileName:dto.getFileName()).build());
            });
            if (CollUtil.isEmpty(taskLog.getTaskPics())) {
                taskLog.setTaskPics(pics);
            } else {
                taskLog.getTaskPics().addAll(pics);
            }
            this.getMapper().updateById(taskLog);
        }
        return picDTO.getRpaJobId();
    }

    @Override
    public List<UploadDevicePicBO.UploadTaskPic> uploadTaskPicsByFile(List<MultipartFile> files, String rpaTaskId) {
        validateTaskPics(files);
        // rpa_job_id 无唯一约束，取最新一条任务日志
        List<SystemTaskLog> matched = this.getMapper().selectList(Wrappers.lambdaQuery(SystemTaskLog.class)
                .eq(SystemTaskLog::getRpaJobId, rpaTaskId)
                .orderByDesc(SystemTaskLog::getId)
                .last("limit 1"));
        SystemTaskLog taskLog = CollUtil.isEmpty(matched) ? null : matched.get(0);
        if (Objects.isNull(taskLog)) {
            // 先校验再上传，避免图片传上去了却没有落库，留下孤儿文件
            throw new BusinessException("未找到对应的任务日志, rpaTaskId=" + rpaTaskId);
        }
        List<UploadDevicePicBO.UploadTaskPic> pics = new ArrayList<>(files.size());
        for (MultipartFile file : files) {
            String objectName = buildImageObjectName(file);
            ObjectWriteResponse objectWriteResponse = ossUtil.uploadFile(bucketName, file, objectName, "application/octet-stream");
            String filePath = SYSTEM_OSS_VIEW_PATH.concat(objectWriteResponse.object());
            pics.add(UploadDevicePicBO.UploadTaskPic.builder()
                    .fileOriginalName(objectName)
                    .fileName(cleanDisplayName(file.getOriginalFilename(), objectName))
                    .file(filePath).build());
        }
        if (CollUtil.isEmpty(taskLog.getTaskPics())) {
            taskLog.setTaskPics(pics);
        } else {
            taskLog.getTaskPics().addAll(pics);
        }
        this.getMapper().updateById(taskLog);
        return pics;
    }

    /**
     * 校验截图文件：非空、数量、单张大小、总大小、类型
     *
     * @param files 截图文件列表
     */
    private void validateTaskPics(List<MultipartFile> files) {
        if (CollUtil.isEmpty(files)) {
            throw new BusinessException("请选择要上传的截图");
        }
        if (files.size() > MAX_IMAGE_COUNT) {
            throw new BusinessException("单次最多上传 " + MAX_IMAGE_COUNT + " 张截图");
        }
        long totalSize = 0L;
        for (MultipartFile file : files) {
            if (Objects.isNull(file) || file.isEmpty()) {
                throw new BusinessException("存在空文件，请重新选择");
            }
            if (file.getSize() > MAX_IMAGE_SIZE) {
                throw new BusinessException("单张截图不能超过 20MB");
            }
            if (!isSupportedImage(file)) {
                throw new BusinessException("仅支持 png/jpeg/webp 格式的截图");
            }
            totalSize += file.getSize();
        }
        if (totalSize > MAX_TOTAL_SIZE) {
            throw new BusinessException("单次截图总大小不能超过 50MB");
        }
    }

    /**
     * 是否为允许的图片类型：Content-Type 或扩展名命中白名单即可
     *
     * @param file 上传文件
     * @return 是否允许
     */
    private boolean isSupportedImage(MultipartFile file) {
        String contentType = StrUtil.nullToEmpty(file.getContentType()).toLowerCase(Locale.ROOT);
        if (IMAGE_CONTENT_TYPES.contains(contentType)) {
            return true;
        }
        return IMAGE_EXTENSIONS.contains(resolveExtension(file));
    }

    /**
     * 生成截图 OSS 对象名：RPA_IMG_&lt;时间戳&gt;_&lt;6位随机&gt;.&lt;扩展名&gt;
     * <p>时间戳 + 随机串，避免同一毫秒上传多张时互相覆盖。</p>
     *
     * @param file 上传文件
     * @return OSS 对象名
     */
    private String buildImageObjectName(MultipartFile file) {
        return "RPA_IMG_" + LocalDateTime.now().format(IMAGE_NAME_FORMATTER)
                + "_" + RandomUtil.randomString(6) + "." + resolveExtension(file);
    }

    /**
     * 解析图片扩展名，优先取原文件名后缀，其次按 Content-Type 兜底
     *
     * @param file 上传文件
     * @return 小写扩展名，无法识别时返回 png
     */
    private String resolveExtension(MultipartFile file) {
        String originalName = StrUtil.nullToEmpty(file.getOriginalFilename());
        String ext = StrUtil.subAfter(originalName, ".", true).toLowerCase(Locale.ROOT);
        if (IMAGE_EXTENSIONS.contains(ext)) {
            return ext;
        }
        String contentType = StrUtil.nullToEmpty(file.getContentType()).toLowerCase(Locale.ROOT);
        if ("image/jpeg".equals(contentType)) {
            return "jpg";
        }
        if ("image/webp".equals(contentType)) {
            return "webp";
        }
        return "png";
    }

    /**
     * 清洗展示用文件名：只保留文件名本身（去掉路径），空时回退为对象名
     *
     * @param originalName 原始文件名
     * @param fallback     兜底名称
     * @return 展示名
     */
    private String cleanDisplayName(String originalName, String fallback) {
        String raw = StrUtil.nullToEmpty(originalName).replace("\\", "/").trim();
        if (StrUtil.isBlank(raw)) {
            return fallback;
        }
        // 只有真正带路径分隔符时才截取文件名：hutool 的 subAfter 在找不到分隔符时返回 null
        String name = raw.contains("/") ? StrUtil.subAfter(raw, "/", true) : raw;
        if (StrUtil.isBlank(name)) {
            return fallback;
        }
        return StrUtil.sub(name, 0, 100);
    }

    @Override
    public List<UploadDevicePicBO.UploadTaskDocument> updateTaskScreenshotDocs(List<MultipartFile> documents, String rpaTaskId) {
        if (CollUtil.isEmpty(documents)) {
            throw new BusinessException("请选择要上传的文档");
        }
        // rpa_job_id 没有唯一约束，历史数据可能命中多行；取最新一条
        List<SystemTaskLog> matched = this.getMapper().selectList(Wrappers.lambdaQuery(SystemTaskLog.class)
                .eq(SystemTaskLog::getRpaJobId, rpaTaskId)
                .orderByDesc(SystemTaskLog::getId)
                .last("limit 1"));
        SystemTaskLog taskLog = CollUtil.isEmpty(matched) ? null : matched.get(0);
        if (Objects.isNull(taskLog)) {
            // 先校验再上传，避免文件传上去了却没有落库，留下孤儿文件
            throw new BusinessException("未找到对应的任务日志, rpaTaskId=" + rpaTaskId);
        }
        List<UploadDevicePicBO.UploadTaskDocument> documentDbs = new ArrayList<>();
        documents.forEach(document -> {
            // OSS 对象名加 RPA_DOC_ 前缀并带随机串，避免同一毫秒同名文件互相覆盖；对外展示的 fileName 用文档原名
            String originalName = cleanDisplayName(document.getOriginalFilename(), "document");
            String objectName = "RPA_DOC_" + LocalDateTime.now().format(IMAGE_NAME_FORMATTER)
                    + "_" + RandomUtil.randomString(6) + "_" + originalName;
            ObjectWriteResponse objectWriteResponse = ossUtil.uploadFile(documentBucketName, document, objectName, "application/octet-stream");
            String filePath = SYSTEM_OSS_VIEW_PATH.concat(objectWriteResponse.object());
            documentDbs.add(UploadDevicePicBO.UploadTaskDocument.builder()
                    .fileOriginalName(objectName)
                    .fileName(originalName)
                    .file(filePath).build());
        });
        // 文档改为追加，多次上传不覆盖历史
        if (CollUtil.isEmpty(taskLog.getTaskDocuments())) {
            taskLog.setTaskDocuments(documentDbs);
        } else {
            taskLog.getTaskDocuments().addAll(documentDbs);
        }
        this.getMapper().updateById(taskLog);
        return documentDbs;
    }

    @Override
    public String uploadTaskJsonContent(String jsonContent, String rpaTaskId) {
        if (StrUtil.isBlank(jsonContent)) {
            throw new BusinessException(MessageUtils.message("device.task.json.upload.empty"));
        }
        if (!JSONUtil.isTypeJSON(jsonContent)) {
            throw new BusinessException(MessageUtils.message("device.task.json.upload.invalid"));
        }
        // rpa_job_id 没有唯一约束，历史数据可能命中多行；取最新一条
        List<SystemTaskLog> matched = this.getMapper().selectList(Wrappers.lambdaQuery(SystemTaskLog.class)
                .eq(SystemTaskLog::getRpaJobId, rpaTaskId)
                .orderByDesc(SystemTaskLog::getId)
                .last("limit 1"));
        SystemTaskLog taskLog = CollUtil.isEmpty(matched) ? null : matched.get(0);
        if (Objects.isNull(taskLog)) {
            throw new BusinessException(
                    MessageUtils.message("device.task.json.upload.task_log_not_found", rpaTaskId));
        }
        // 单值存储：重复上送直接用最新内容覆盖
        this.getMapper().update(null, Wrappers.lambdaUpdate(SystemTaskLog.class)
                .set(SystemTaskLog::getTaskJsonContents, jsonContent)
                .eq(SystemTaskLog::getId, taskLog.getId()));
        return jsonContent;
    }

    /**
     * 清理64图片数据
     * @param picData
     * @return
     */
    private String cleanBase64Data(String picData) {
        if (picData == null) {
            throw new IllegalArgumentException("Base64 数据不能为空");
        }

        // 移除 data URL 前缀
        if (picData.contains("base64,")) {
            return picData.substring(picData.indexOf("base64,") + 7);
        }

        return picData.trim();
    }

    @Override
    public void uploadAiInfoByRpaTaskId(TaskAIInfoPushBO pushReq) {
        // rpa_job_id 没有唯一约束，历史数据可能命中多行；取最新一条，避免 selectOne 抛 TooManyResultsException
        List<SystemTaskLog> matched = this.getMapper().selectList(Wrappers.lambdaQuery(SystemTaskLog.class)
                .eq(SystemTaskLog::getRpaJobId, pushReq.getRpaTaskId())
                .orderByDesc(SystemTaskLog::getId)
                .last("limit 1"));
        SystemTaskLog taskLog = CollUtil.isEmpty(matched) ? null : matched.get(0);
        if (Objects.isNull(taskLog)) {
            // 先校验再上传，避免图片传上去了却没有落库，留下孤儿文件
            throw new BusinessException("未找到对应的任务日志, rpaTaskId=" + pushReq.getRpaTaskId());
        }
        List<UploadDevicePicBO.UploadTaskDocument> photoDbs = new ArrayList<>();
        if (CollUtil.isNotEmpty(pushReq.getAiPhotos())) {
            pushReq.getAiPhotos().forEach(photo -> {
                String fileName = "RPA_AI_PHOTO_" + System.currentTimeMillis() + "_" + photo.getOriginalFilename();
                ObjectWriteResponse objectWriteResponse = ossUtil.uploadFile(bucketName, photo, fileName, "application/octet-stream");
                String filePath = SYSTEM_OSS_VIEW_PATH.concat(objectWriteResponse.object());
                photoDbs.add(UploadDevicePicBO.UploadTaskDocument.builder().fileOriginalName(fileName)
                        .fileName(fileName).file(filePath).build());
            });
        }
        boolean hasAiLog = StrUtil.isNotBlank(pushReq.getAiLog());
        if (!hasAiLog && photoDbs.isEmpty()) {
            // 文本与图片都没带，不产生无意义记录
            return;
        }

        // 旧字段 ai_photos 同样改为追加，保留全部历史截图，供截图导出等旧逻辑使用
        if (!photoDbs.isEmpty()) {
            List<UploadDevicePicBO.UploadTaskDocument> allPhotos = new ArrayList<>();
            if (CollUtil.isNotEmpty(taskLog.getAiPhotos())) {
                allPhotos.addAll(taskLog.getAiPhotos());
            }
            allPhotos.addAll(photoDbs);
            SystemTaskLog photoUpdate = new SystemTaskLog();
            photoUpdate.setId(taskLog.getId());
            photoUpdate.setVersion(taskLog.getVersion());
            photoUpdate.setAiPhotos(allPhotos);
            this.getMapper().updateById(photoUpdate);
        }

        // 新结构：ai_log 存 JSON 数组，一次上送追加一个元素（文本与截图绑定在同一条记录里）
        JSONObject record = JSONUtil.createObj()
                .set("createTime", LocalDateTime.now().format(AI_LOG_TIME_FORMATTER))
                .set("log", pushReq.getAiLog())
                .set("photos", photoDbs);
        // 并发场景下"先查再改"会互相覆盖，改由数据库原子追加：
        // 历史数据不是数组时（单对象/单文本）先包一层数组再追加
        this.getMapper().update(null, Wrappers.lambdaUpdate(SystemTaskLog.class)
                .setSql("ai_log = JSON_ARRAY_APPEND("
                        + "CASE WHEN ai_log IS NULL THEN JSON_ARRAY() "
                        + "WHEN JSON_TYPE(ai_log) = 'ARRAY' THEN ai_log "
                        + "ELSE JSON_ARRAY(ai_log) END, '$', JSON_EXTRACT({0}, '$'))", record.toString())
                .eq(SystemTaskLog::getId, taskLog.getId()));
    }

    @Override
    public void appendAiLog(Long logId, String logText) {
        if (logId == null || StrUtil.isBlank(logText)) {
            return;
        }
        // 与 RPA 上送共用同一结构：{createTime, log, photos}，前端无需区分来源
        JSONObject record = JSONUtil.createObj()
                .set("createTime", LocalDateTime.now().format(AI_LOG_TIME_FORMATTER))
                .set("log", logText)
                .set("photos", List.of());
        this.getMapper().update(null, Wrappers.lambdaUpdate(SystemTaskLog.class)
                .setSql("ai_log = JSON_ARRAY_APPEND("
                        + "CASE WHEN ai_log IS NULL THEN JSON_ARRAY() "
                        + "WHEN JSON_TYPE(ai_log) = 'ARRAY' THEN ai_log "
                        + "ELSE JSON_ARRAY(ai_log) END, '$', JSON_EXTRACT({0}, '$'))", record.toString())
                .eq(SystemTaskLog::getId, logId));
    }

    @Override

    public BaseMapper<SystemTaskLog> getMapper() {
        return buildMapper(SystemTaskLog.class);
    }

    @Override
    public IService<SystemTaskLog> getService() {
        return buildService(SystemTaskLog.class);
    }
}

package cn.callfans.social.api.config.api.repository;

import cn.callfans.social.api.config.api.entities.SystemTaskLog;
import cn.callfans.social.api.config.api.entities.TaskAIInfoPushBO;
import cn.callfans.social.api.config.api.entities.UploadDevicePicBO;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;


public interface SystemTaskLogRepository extends BaseRepository<SystemTaskLog>{

    /**
     * 上传RPA任务截图信息（base64 方式，已废弃，请使用 {@link #uploadTaskPicsByFile}）
     * @param picDTO
     * @return
     */
    @Deprecated
    String updateTaskScreenshotPics(UploadDevicePicBO picDTO);

    /**
     * 上传RPA任务截图（文件流方式）
     *
     * @param files      截图文件列表
     * @param rpaTaskId  RPA任务ID
     * @return 本次上传的截图列表（file=资源地址，fileName=原始文件名，fileOriginalName=OSS对象名）
     */
    List<UploadDevicePicBO.UploadTaskPic> uploadTaskPicsByFile(List<MultipartFile> files, String rpaTaskId);

    /**
     * 上传文档信息
     *
     * @param documents 文档列表
     * @param rpaTaskId RPA任务ID
     * @return 上传后的文档列表（file=资源地址，fileName=文档原名，fileOriginalName=OSS对象名）
     */
    List<UploadDevicePicBO.UploadTaskDocument> updateTaskScreenshotDocs(List<MultipartFile> documents, String rpaTaskId);

    /**
     * 上传任务相关JSON内容
     * <p>每次调用覆盖 {@code task_json_contents} 为本次上送的 JSON 字符串。</p>
     *
     * @param jsonContent JSON 字符串内容
     * @param rpaTaskId   RPA任务ID
     * @return 本次上传的 JSON 字符串
     */
    String uploadTaskJsonContent(String jsonContent, String rpaTaskId);

    /**
     * 上传ai相关任务信息
     * <p>每次调用向 {@code ai_log} JSON 数组追加一条诊断记录，不再覆盖历史。</p>
     *
     * @param pushReq
     */
    void uploadAiInfoByRpaTaskId(TaskAIInfoPushBO pushReq);

    /**
     * 向 {@code ai_log} 追加一条纯文本诊断记录（无截图）。
     * <p>
     * 与 {@link #uploadAiInfoByRpaTaskId} 使用同一 JSON 数组结构，
     * 供调度/排队诊断（为什么还在排队、槽位被谁占用、下次何时重试）使用。
     * </p>
     *
     * @param logId   任务日志 ID（{@code social_system_task_log.id}）
     * @param logText 诊断文本
     */
    void appendAiLog(Long logId, String logText);
}

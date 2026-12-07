package cn.callfans.mobile.server.impl.forest.client.cloud;

import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudAdbCreateRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudAdbPhoneCodesRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudAdbCreateTaskRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudAdbCreateTaskResult;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudAdbCredentials;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudAdbScrollRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudAdbScrollResult;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudAdbSessionIdRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudAdbSessionItem;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudApplicationQueryRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudApplicationScrollResult;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudApiResponse;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudBoardChangePhoneSpecRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudBoardChangePhoneSpecResult;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudBoardChangePhoneTypeRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudBoardChangePhoneTypeResult;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudBoardImagePrewarmRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudBoardImageRemoveRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudBoardQueryRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudBoardResetRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudBoardRestartRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudBoardScrollResult;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudBoardTaskData;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudFileDownloadPathRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudFileDownloadRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudFileDownloadResponse;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudFileQueryRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudFileScrollResult;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudFileUploadGrant;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudFileUploadProbe;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudFileUploadProbeRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudFileUploadRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudImageQueryRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudImageScrollResult;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneAppInstallAppRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneAppInstallPathRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneAppInstallRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneAppInstallUrlRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneAppUninstallRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneBackupQueryRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneBackupScrollResult;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneChangeImageRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneChangeModelRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneConnectionTicketRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneConnectionTicketResponse;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneCreateData;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneCreateRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneDataBackupRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneDataRestoreRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneDeleteRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneEgressIpRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneFileDeleteRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneFilePushPathRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneFilePushRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneFilePushUrlRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneGroupConnectionTicketRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneGroupConnectionTicketResponse;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneLocationRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneModelScrollRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneModelScrollResult;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneProxyStartRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneProxyStopRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneQueryRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneQuickNewRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneRestartRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneResetRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneScreenshotRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneScreenshotTokenRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneScreenshotTokenResponse;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneScriptRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneScrollResult;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneSpecQueryRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneSpecScrollResult;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneStartRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneStopRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneTaskData;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudTaskInfoItem;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudTaskInfoRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudTaskQueryRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudTaskScrollResult;
import com.dtflys.forest.annotation.BaseRequest;
import com.dtflys.forest.annotation.JSONBody;
import com.dtflys.forest.annotation.Post;
import org.springframework.stereotype.Component;

/**
 * 云 IaaS 开放平台接口客户端。
 * <p>
 * 全部接口均为 {@code POST} + {@code application/json}，Base URL 由
 * {@link CloudOpenApiInterceptor} 拼接，认证头由同一拦截器按 HMAC-SHA-256 规则生成。
 * 平台统一使用 {@code {code, message, data, traceId}} 响应封装，失败时 {@code data} 为 {@code null}。
 *
 * @author everyBody
 */
@Component
@BaseRequest(interceptor = CloudOpenApiInterceptor.class)
public interface CloudOpenApiClient {

    /**
     * 重启板卡 POST https://openapi.vmaos.com/open-api/board/restart
     *
     * @param request 板卡服务重启请求
     * @return 板卡重启任务处理结果
     */
    @Post(url = "/open-api/board/restart")
    CloudApiResponse<CloudBoardTaskData> restartBoard(@JSONBody CloudBoardRestartRequest request);

    /**
     * 重置板卡 POST https://openapi.vmaos.com/open-api/board/reset
     *
     * @param request 板卡重置请求
     * @return 板卡重置任务处理结果
     */
    @Post(url = "/open-api/board/reset")
    CloudApiResponse<CloudBoardTaskData> resetBoard(@JSONBody CloudBoardResetRequest request);

    /**
     * 移除板卡镜像 POST https://openapi.vmaos.com/open-api/board/image/remove
     *
     * @param request 板卡镜像移除请求
     * @return 板卡镜像移除任务处理结果
     */
    @Post(url = "/open-api/board/image/remove")
    CloudApiResponse<CloudBoardTaskData> removeBoardImage(@JSONBody CloudBoardImageRemoveRequest request);

    /**
     * 预热板卡镜像 POST https://openapi.vmaos.com/open-api/board/image/prewarm
     *
     * @param request 板卡镜像预热请求
     * @return 板卡镜像预热任务处理结果
     */
    @Post(url = "/open-api/board/image/prewarm")
    CloudApiResponse<CloudBoardTaskData> prewarmBoardImage(@JSONBody CloudBoardImagePrewarmRequest request);

    /**
     * 查询板卡 POST https://openapi.vmaos.com/open-api/board/query
     * <p>
     * 按板卡 ID 降序滚动查询，下一批需回传响应中的 nextCursor 并保持筛选条件不变。
     *
     * @param request 板卡滚动查询请求
     * @return 板卡滚动查询结果
     */
    @Post(url = "/open-api/board/query")
    CloudApiResponse<CloudBoardScrollResult> queryBoards(@JSONBody CloudBoardQueryRequest request);

    /**
     * 修改板卡云机规格 POST https://openapi.vmaos.com/open-api/board/change-phone-spec
     *
     * @param request 板卡云机规格修改请求
     * @return 修改后的板卡和规格
     */
    @Post(url = "/open-api/board/change-phone-spec")
    CloudApiResponse<CloudBoardChangePhoneSpecResult> changeBoardPhoneSpec(@JSONBody CloudBoardChangePhoneSpecRequest request);

    /**
     * 修改板卡云机类型 POST https://openapi.vmaos.com/open-api/board/change-phone-type
     *
     * @param request 板卡云机类型修改请求
     * @return 修改后的板卡和规格
     */
    @Post(url = "/open-api/board/change-phone-type")
    CloudApiResponse<CloudBoardChangePhoneTypeResult> changeBoardPhoneType(@JSONBody CloudBoardChangePhoneTypeRequest request);

    /**
     * 查询云机规格 POST https://openapi.vmaos.com/open-api/phone-spec/query
     * <p>
     * 只返回已启用的云机规格，按规格 ID 降序滚动查询。
     *
     * @param request 云机规格滚动查询请求
     * @return 已启用云机规格滚动查询结果
     */
    @Post(url = "/open-api/phone-spec/query")
    CloudApiResponse<CloudPhoneSpecScrollResult> queryPhoneSpecs(@JSONBody CloudPhoneSpecQueryRequest request);

    /**
     * 查询镜像 POST https://openapi.vmaos.com/open-api/image/query
     * <p>
     * 查询已启用镜像，按 ID 降序滚动查询。
     *
     * @param request 镜像滚动查询请求
     * @return 已启用镜像滚动查询结果
     */
    @Post(url = "/open-api/image/query")
    CloudApiResponse<CloudImageScrollResult> queryImages(@JSONBody CloudImageQueryRequest request);

    /**
     * 创建云机 POST https://openapi.vmaos.com/open-api/phone/create
     * <p>
     * 按每块板卡已设置的云机类型创建，未配置云机类型时该板卡会被拒绝。
     *
     * @param request 云机创建请求
     * @return 云机创建任务处理结果
     */
    @Post(url = "/open-api/phone/create")
    CloudApiResponse<CloudPhoneCreateData> createPhones(@JSONBody CloudPhoneCreateRequest request);

    /**
     * 启动云机 POST https://openapi.vmaos.com/open-api/phone/start
     *
     * @param request 云机启动请求
     * @return 云机启动任务处理结果
     */
    @Post(url = "/open-api/phone/start")
    CloudApiResponse<CloudPhoneTaskData> startPhones(@JSONBody CloudPhoneStartRequest request);

    /**
     * 停止云机 POST https://openapi.vmaos.com/open-api/phone/stop
     *
     * @param request 云机停止请求
     * @return 云机停止任务处理结果
     */
    @Post(url = "/open-api/phone/stop")
    CloudApiResponse<CloudPhoneTaskData> stopPhones(@JSONBody CloudPhoneStopRequest request);

    /**
     * 重启云机 POST https://openapi.vmaos.com/open-api/phone/restart
     *
     * @param request 云机重启请求
     * @return 云机重启任务处理结果
     */
    @Post(url = "/open-api/phone/restart")
    CloudApiResponse<CloudPhoneTaskData> restartPhones(@JSONBody CloudPhoneRestartRequest request);

    /**
     * 重置云机 POST https://openapi.vmaos.com/open-api/phone/reset
     *
     * @param request 云机重置请求
     * @return 云机重置任务处理结果
     */
    @Post(url = "/open-api/phone/reset")
    CloudApiResponse<CloudPhoneTaskData> resetPhones(@JSONBody CloudPhoneResetRequest request);

    /**
     * 删除云机 POST https://openapi.vmaos.com/open-api/phone/delete
     *
     * @param request 云机删除请求
     * @return 云机删除任务处理结果
     */
    @Post(url = "/open-api/phone/delete")
    CloudApiResponse<CloudPhoneTaskData> deletePhones(@JSONBody CloudPhoneDeleteRequest request);

    /**
     * 变更云机型号 POST https://openapi.vmaos.com/open-api/phone/change-model
     *
     * @param request 品牌机型更换请求
     * @return 云机型号变更任务处理结果
     */
    @Post(url = "/open-api/phone/change-model")
    CloudApiResponse<CloudPhoneTaskData> changePhoneModel(@JSONBody CloudPhoneChangeModelRequest request);

    /**
     * 变更云机镜像 POST https://openapi.vmaos.com/open-api/phone/change-image
     *
     * @param request 云机镜像更换请求
     * @return 云机镜像变更任务处理结果
     */
    @Post(url = "/open-api/phone/change-image")
    CloudApiResponse<CloudPhoneTaskData> changePhoneImage(@JSONBody CloudPhoneChangeImageRequest request);

    /**
     * 一键新机 POST https://openapi.vmaos.com/open-api/phone/quick-new
     * <p>
     * 批量重新生成云机实例及设备身份信息。
     *
     * @param request 一键新机请求
     * @return 一键新机任务处理结果
     */
    @Post(url = "/open-api/phone/quick-new")
    CloudApiResponse<CloudPhoneTaskData> quickNewPhones(@JSONBody CloudPhoneQuickNewRequest request);

    /**
     * 启动代理 POST https://openapi.vmaos.com/open-api/phone/proxy/start
     * <p>
     * 设置代理后按重启云机任务的动作保存代理状态并重启容器，成功任务均会重启云机。
     *
     * @param request 云机启动代理请求
     * @return 云机代理启动任务处理结果
     */
    @Post(url = "/open-api/phone/proxy/start")
    CloudApiResponse<CloudPhoneTaskData> startPhoneProxy(@JSONBody CloudPhoneProxyStartRequest request);

    /**
     * 关闭代理 POST https://openapi.vmaos.com/open-api/phone/proxy/stop
     * <p>
     * 停止代理、清除透明代理规则及持久化代理配置并禁用重启重放。
     *
     * @param request 云机关闭代理请求
     * @return 云机代理关闭任务处理结果
     */
    @Post(url = "/open-api/phone/proxy/stop")
    CloudApiResponse<CloudPhoneTaskData> stopPhoneProxy(@JSONBody CloudPhoneProxyStopRequest request);

    /**
     * 设置 GPS 位置 POST https://openapi.vmaos.com/open-api/phone/environment/location
     * <p>
     * 异步设置位置，不修改其他环境设置；平台仅受理当前租户运行且在线的云机。
     * 受理结果不代表执行成功，需按返回的 taskId 查询任务终态。
     *
     * @param request 云机位置设置请求
     * @return 云机位置设置任务处理结果
     */
    @Post(url = "/open-api/phone/environment/location")
    CloudApiResponse<CloudPhoneTaskData> setPhoneLocation(@JSONBody CloudPhoneLocationRequest request);

    /**
     * 查询云机 POST https://openapi.vmaos.com/open-api/phone/query
     * <p>
     * 按云机 ID 降序滚动查询，下一批需回传响应中的 nextCursor 并保持筛选条件不变。
     *
     * @param request 云机滚动查询请求
     * @return 云机滚动查询结果
     */
    @Post(url = "/open-api/phone/query")
    CloudApiResponse<CloudPhoneScrollResult> queryPhones(@JSONBody CloudPhoneQueryRequest request);

    /**
     * 备份云机 POST https://openapi.vmaos.com/open-api/phone/backup
     * <p>
     * 运行中的云机先关机再备份，成功或失败后恢复备份前的运行/关机状态。
     *
     * @param request 云机备份请求
     * @return 云机备份任务受理结果
     */
    @Post(url = "/open-api/phone/backup")
    CloudApiResponse<CloudPhoneTaskData> backupPhones(@JSONBody CloudPhoneDataBackupRequest request);

    /**
     * 还原云机 POST https://openapi.vmaos.com/open-api/phone/restore
     * <p>
     * 以备份查询返回的 code 选择当前租户的完整备份并还原到目标云机。
     *
     * @param request 云机还原请求
     * @return 云机还原任务受理结果
     */
    @Post(url = "/open-api/phone/restore")
    CloudApiResponse<CloudPhoneTaskData> restorePhones(@JSONBody CloudPhoneDataRestoreRequest request);

    /**
     * 查询云机备份 POST https://openapi.vmaos.com/open-api/phone/backup/query
     * <p>
     * 仅查询当前租户的备份，按备份 ID 降序滚动查询。
     *
     * @param request 备份滚动查询请求
     * @return 当前租户备份滚动查询结果
     */
    @Post(url = "/open-api/phone/backup/query")
    CloudApiResponse<CloudPhoneBackupScrollResult> queryPhoneBackups(@JSONBody CloudPhoneBackupQueryRequest request);

    /**
     * 签发云机连接凭证 POST https://openapi.vmaos.com/open-api/phone/connection-ticket
     * <p>
     * 只可连接当前租户的在线运行云机，返回一次性 Token 与公网信令/TURN 地址。
     * AK/SK 不得下发到前端。
     *
     * @param request 连接凭证签发请求
     * @return 连接凭证签发结果
     */
    @Post(url = "/open-api/phone/connection-ticket")
    CloudApiResponse<CloudPhoneConnectionTicketResponse> issueConnectionTicket(@JSONBody CloudPhoneConnectionTicketRequest request);

    /**
     * 签发云机实时截图预览 Token POST https://openapi.vmaos.com/open-api/phone/screenshot-token
     * <p>
     * 为当前租户自有的 1–100 台云机申请截图预览，直接访问返回的 previewUrl 即可读取最新原图。
     *
     * @param request 截图预览 Token 签发请求
     * @return 每台云机可直接访问的完整预览地址
     */
    @Post(url = "/open-api/phone/screenshot-token")
    CloudApiResponse<CloudPhoneScreenshotTokenResponse> issueScreenshotTokens(@JSONBody CloudPhoneScreenshotTokenRequest request);

    /**
     * 云机截图 POST https://openapi.vmaos.com/open-api/phone/screenshot
     * <p>
     * 为当前租户的运行云机创建截图任务，任务成功结果包含 phoneCode、containerId、previewUrl、format 与 expiresAt。
     *
     * @param request 云机截图请求
     * @return 云机截图任务处理结果
     */
    @Post(url = "/open-api/phone/screenshot")
    CloudApiResponse<CloudPhoneTaskData> createScreenshotTask(@JSONBody CloudPhoneScreenshotRequest request);

    /**
     * 签发群控连接凭证 POST https://openapi.vmaos.com/open-api/phone/group-connection-ticket
     * <p>
     * 主控与从控合计最多 100 台，整批校验归属和连接配置后再签发逐台一次性票据。
     *
     * @param request 群控连接凭证签发请求
     * @return 群控凭证签发结果
     */
    @Post(url = "/open-api/phone/group-connection-ticket")
    CloudApiResponse<CloudPhoneGroupConnectionTicketResponse> issueGroupConnectionTicket(@JSONBody CloudPhoneGroupConnectionTicketRequest request);

    /**
     * 查询云机出口 IP POST https://openapi.vmaos.com/open-api/phone/egress-ip
     * <p>
     * 创建出口 IP 查询任务，通过任务信息接口查看 egressIp 与 egressIpRegion。
     *
     * @param request 出口 IP 查询任务请求
     * @return 云机出口 IP 查询任务受理结果
     */
    @Post(url = "/open-api/phone/egress-ip")
    CloudApiResponse<CloudPhoneTaskData> createEgressIpTask(@JSONBody CloudPhoneEgressIpRequest request);

    /**
     * 执行命令 POST https://openapi.vmaos.com/open-api/phone/command（文档里原来的 /phone/script 已改名）
     * <p>
     * 为当前租户的运行云机创建异步 Shell 脚本任务，任务结果含 exitCode 与 output。
     *
     * @param request 脚本执行请求
     * @return 脚本执行任务受理结果
     */
    @Post(url = "/open-api/phone/command")
    CloudApiResponse<CloudPhoneTaskData> executeScript(@JSONBody CloudPhoneScriptRequest request);

    /**
     * 安装应用（租户文件ID） POST https://openapi.vmaos.com/open-api/phone/app/install
     *
     * @param request 应用安装请求
     * @return 安装应用任务受理响应
     */
    @Post(url = "/open-api/phone/app/install")
    CloudApiResponse<CloudPhoneTaskData> installApp(@JSONBody CloudPhoneAppInstallRequest request);

    /**
     * 安装应用（租户网盘路径） POST https://openapi.vmaos.com/open-api/phone/app/install-path
     *
     * @param request 应用安装请求
     * @return 安装应用任务受理响应
     */
    @Post(url = "/open-api/phone/app/install-path")
    CloudApiResponse<CloudPhoneTaskData> installAppByPath(@JSONBody CloudPhoneAppInstallPathRequest request);

    /**
     * 安装应用（应用ID） POST https://openapi.vmaos.com/open-api/phone/app/install-app
     *
     * @param request 应用安装请求
     * @return 安装应用任务受理响应
     */
    @Post(url = "/open-api/phone/app/install-app")
    CloudApiResponse<CloudPhoneTaskData> installAppByAppId(@JSONBody CloudPhoneAppInstallAppRequest request);

    /**
     * 安装应用（公网下载URL） POST https://openapi.vmaos.com/open-api/phone/app/install-url
     * <p>
     * 仅允许公网 HTTP(S)，重定向和 DNS 地址均须为公网。
     *
     * @param request 应用安装请求
     * @return 安装应用任务受理响应
     */
    @Post(url = "/open-api/phone/app/install-url")
    CloudApiResponse<CloudPhoneTaskData> installAppByUrl(@JSONBody CloudPhoneAppInstallUrlRequest request);

    /**
     * 卸载应用 POST https://openapi.vmaos.com/open-api/phone/app/uninstall
     * <p>
     * 只卸载主租户应用，拒绝系统应用；应用不存在时幂等返回 removed=false。
     *
     * @param request 应用卸载请求
     * @return 卸载应用任务受理响应
     */
    @Post(url = "/open-api/phone/app/uninstall")
    CloudApiResponse<CloudPhoneTaskData> uninstallApp(@JSONBody CloudPhoneAppUninstallRequest request);

    /**
     * 查询应用 POST https://openapi.vmaos.com/open-api/app/query
     * <p>
     * 查询当前租户可用且启用的应用，后续滚动需保持筛选条件不变。
     *
     * @param request 应用滚动查询请求
     * @return 当前租户可用且启用的应用
     */
    @Post(url = "/open-api/app/query")
    CloudApiResponse<CloudApplicationScrollResult> queryApps(@JSONBody CloudApplicationQueryRequest request);

    /**
     * 推送文件（租户文件ID） POST https://openapi.vmaos.com/open-api/phone/file/push
     * <p>
     * 推送当前租户可用文件到 /sdcard/ 下的完整目标文件路径，验证 SHA-256 与大小后原子替换。
     *
     * @param request 文件推送请求
     * @return 推送文件任务受理响应
     */
    @Post(url = "/open-api/phone/file/push")
    CloudApiResponse<CloudPhoneTaskData> pushFile(@JSONBody CloudPhoneFilePushRequest request);

    /**
     * 推送文件（租户路径） POST https://openapi.vmaos.com/open-api/phone/file/push-path
     *
     * @param request 文件推送请求
     * @return 推送文件任务受理响应
     */
    @Post(url = "/open-api/phone/file/push-path")
    CloudApiResponse<CloudPhoneTaskData> pushFileByPath(@JSONBody CloudPhoneFilePushPathRequest request);

    /**
     * 推送文件（网址） POST https://openapi.vmaos.com/open-api/phone/file/push-url
     * <p>
     * 平台不下载文件也不登记租户文件，由节点下载、校验并推送到目标路径。
     *
     * @param request 文件推送请求
     * @return 推送文件任务受理响应
     */
    @Post(url = "/open-api/phone/file/push-url")
    CloudApiResponse<CloudPhoneTaskData> pushFileByUrl(@JSONBody CloudPhoneFilePushUrlRequest request);

    /**
     * 删除云机内的文件 POST https://openapi.vmaos.com/open-api/phone/file/delete
     * <p>
     * 每台云机一个任务，删除多个文件并核验不存在；只删普通文件，目录与符号链接会被拒绝，
     * 文件不存在视为已删除。受理不代表完成，要用 taskId 查任务信息。
     *
     * @param request 删除文件请求
     * @return 删除文件任务受理响应
     */
    @Post(url = "/open-api/phone/file/delete")
    CloudApiResponse<CloudPhoneTaskData> deleteFiles(@JSONBody CloudPhoneFileDeleteRequest request);

    /**
     * 查询文件 POST https://openapi.vmaos.com/open-api/storage/query
     * <p>
     * 查询当前租户的文件，按 fileTid 降序滚动查询。
     *
     * @param request 文件滚动查询请求
     * @return 当前租户文件滚动查询结果
     */
    @Post(url = "/open-api/storage/query")
    CloudApiResponse<CloudFileScrollResult> queryFiles(@JSONBody CloudFileQueryRequest request);

    /**
     * 申请上传 STS / 秒传 POST https://openapi.vmaos.com/open-api/storage/upload-sts
     * <p>
     * 命中秒传时返回 status=1、sts=null；临时凭证不得记录或缓存 secretAccessKey、sessionToken。
     *
     * @param request 上传授权申请请求
     * @return 临时上传凭证
     */
    @Post(url = "/open-api/storage/upload-sts")
    CloudApiResponse<CloudFileUploadGrant> applyUploadSts(@JSONBody CloudFileUploadRequest request);

    /**
     * 探测文件上传结果 POST https://openapi.vmaos.com/open-api/storage/upload-probe
     * <p>
     * SDK 上传完成后 1–2 秒开始探测，true 主动终止未完成上传。
     *
     * @param request 上传结果探测请求
     * @return 上传会话状态
     */
    @Post(url = "/open-api/storage/upload-probe")
    CloudApiResponse<CloudFileUploadProbe> probeUpload(@JSONBody CloudFileUploadProbeRequest request);

    /**
     * 按 fileTid 获取文件下载地址 POST https://openapi.vmaos.com/open-api/storage/download-url
     * <p>
     * 签发公网对象存储 GET 下载授权，有效期 300 秒。
     *
     * @param request 文件下载地址申请请求
     * @return 临时文件下载地址及可信文件元数据
     */
    @Post(url = "/open-api/storage/download-url")
    CloudApiResponse<CloudFileDownloadResponse> getFileDownloadUrl(@JSONBody CloudFileDownloadRequest request);

    /**
     * 按租户文件路径获取文件下载地址 POST https://openapi.vmaos.com/open-api/storage/download-url-path
     *
     * @param request 文件下载地址申请请求
     * @return 临时文件下载地址及可信文件元数据
     */
    @Post(url = "/open-api/storage/download-url-path")
    CloudApiResponse<CloudFileDownloadResponse> getFileDownloadUrlByPath(@JSONBody CloudFileDownloadPathRequest request);

    /**
     * 查询任务 POST https://openapi.vmaos.com/open-api/task/query
     * <p>
     * 按任务 ID 降序滚动查询，不返回任务参数及结果 JSON。
     *
     * @param request 任务滚动查询请求
     * @return 任务滚动查询结果
     */
    @Post(url = "/open-api/task/query")
    CloudApiResponse<CloudTaskScrollResult> queryTasks(@JSONBody CloudTaskQueryRequest request);

    /**
     * 任务信息 POST https://openapi.vmaos.com/open-api/task/info
     * <p>
     * 按 taskId 查询单个任务，result 为脱敏后的 JSON 对象，无结果时为 null。
     *
     * @param request 任务信息查询请求
     * @return 单个任务信息
     */
    @Post(url = "/open-api/task/info")
    CloudApiResponse<CloudTaskInfoItem> getTaskInfo(@JSONBody CloudTaskInfoRequest request);

    /**
     * 查询品牌机型 POST https://openapi.vmaos.com/open-api/phone-model/query
     * <p>
     * 查询全平台已启用品牌机型，按 ID 降序滚动查询。
     *
     * @param request 品牌机型滚动查询请求
     * @return 启用品牌机型滚动查询结果
     */
    @Post(url = "/open-api/phone-model/query")
    CloudApiResponse<CloudPhoneModelScrollResult> queryPhoneModels(@JSONBody CloudPhoneModelScrollRequest request);

    /**
     * 创建 ADB 会话 POST https://openapi.vmaos.com/open-api/adb-sessions
     * <p>
     * 返回本次会话的 password，通过原生 SSH 提示输入一次密码后可后台建立隧道。
     *
     * @param request ADB 会话创建请求
     * @return ADB 会话凭据
     */
    @Post(url = "/open-api/adb-sessions")
    CloudApiResponse<CloudAdbCredentials> createAdbSession(@JSONBody CloudAdbCreateRequest request);

    /**
     * 创建 ADB 会话（任务化）POST https://openapi.vmaos.com/open-api/phone/adb/create
     * <p>
     * 任务类型 34001：<b>异步</b>创建，受理即返回任务号与会话号，不等机房把目标端准备好。
     * 连接信息要等任务进入终态后从 {@code task/info} 的 {@code result.connection} 取。
     * <p>
     * 同一台云机的 34001 / 34002 / 34003 互斥受理：平台发现未结束的前置任务时，
     * 会把后续任务持续性化为失败并上报，所以提交前必须保证同一台云机没有未结束的前置任务。
     *
     * @param request ADB 会话创建任务请求
     * @return 受理结果（任务号 + 会话号）
     */
    @Post(url = "/open-api/phone/adb/create")
    CloudApiResponse<CloudAdbCreateTaskResult> createAdbSessionTask(@JSONBody CloudAdbCreateTaskRequest request);

    /**
     * ADB 会话信息 POST https://openapi.vmaos.com/open-api/adb-sessions/info
     *
     * @param request ADB 会话查询请求
     * @return ADB 会话信息
     */
    @Post(url = "/open-api/adb-sessions/info")
    CloudApiResponse<CloudAdbSessionItem> getAdbSession(@JSONBody CloudAdbSessionIdRequest request);

    /**
     * ADB 会话列表 POST https://openapi.vmaos.com/open-api/adb-sessions/query
     *
     * @param request ADB 会话滚动查询请求
     * @return ADB 会话列表
     */
    @Post(url = "/open-api/adb-sessions/query")
    CloudApiResponse<CloudAdbScrollResult> queryAdbSessions(@JSONBody CloudAdbScrollRequest request);

    /**
     * ADB 会话信息（原始结构）POST /open-api/adb-sessions/info
     * <p>
     * 授权有效时带 sshUsername / password / gateway{host,port,hostKey} 与各系统的连接命令；
     * 用 Map 接，交给 {@link cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudAdbConnection#from} 解析。
     */
    @Post(url = "/open-api/adb-sessions/info")
    CloudApiResponse<java.util.Map<String, Object>> getAdbSessionRaw(@JSONBody CloudAdbSessionIdRequest request);

    /**
     * ADB 重签密码（任务化）POST /open-api/phone/adb/credentials
     * <p>
     * 只操作异步创建的会话；同一台云机有未终态 ADB 任务时拒绝；成功后用 info 取新密码，不延长期限。
     */
    @Post(url = "/open-api/phone/adb/credentials")
    CloudApiResponse<CloudAdbCreateTaskResult> renewAdbCredentialsTask(@JSONBody CloudAdbPhoneCodesRequest request);

    /**
     * ADB 会话停止（任务化）POST /open-api/phone/adb/stop
     * <p>
     * 取消、中断都用它；会话已停止或授权已过期时直接成功。
     */
    @Post(url = "/open-api/phone/adb/stop")
    CloudApiResponse<CloudAdbCreateTaskResult> stopAdbSessionTask(@JSONBody CloudAdbPhoneCodesRequest request);
}

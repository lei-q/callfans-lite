package cn.callfans.admin.mobile.controller.app;

import cn.callfans.admin.mobile.controller.app.enums.UploadStatusEnum;
import cn.callfans.admin.mobile.controller.app.req.*;
import cn.callfans.admin.mobile.controller.app.resp.GetOftenAppPageResp;
import cn.callfans.admin.mobile.controller.app.resp.UploadApkResp;
import cn.callfans.commons.constants.KeyValue;
import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.commons.utils.I18nUtils;
import cn.callfans.commons.utils.ImageDataUriUtils;
import cn.callfans.commons.utils.SecurityUtils;
import cn.callfans.mobile.api.entities.ApkUploadRecord;
import cn.callfans.mobile.api.entities.OftenApp;
import cn.callfans.mobile.api.enums.InstallSourceTypeEnum;
import cn.callfans.mobile.api.service.app.IApkUploadRecordService;
import cn.callfans.mobile.api.service.app.IOftenAppService;
import cn.callfans.mobile.api.service.app.dto.PageInstallRecordDTO;
import cn.callfans.mobile.api.service.app.dto.SelectAPKDTO;
import cn.callfans.mobile.api.service.app.param.PageInstallRecordParam;
import cn.callfans.mobile.api.service.app.param.PageOftenAppParam;
import cn.callfans.mobile.api.service.app.util.ApkObjectNameUtil;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.mobile.api.service.device.param.DelAppPackageParam;
import cn.callfans.mobile.api.service.device.param.InstallApkToDevicesParam;
import cn.callfans.mobile.api.service.device.param.SetOftenAppParam;
import cn.callfans.mobile.api.service.device.param.UnloadApkToDevicesParam;
import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import com.alibaba.fastjson.JSON;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.gy.oss.OssUtil;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Objects;

import static cn.callfans.commons.core.domain.AjaxResult.error;
import static cn.callfans.commons.core.domain.AjaxResult.success;

/**
 * 设备APP操作相关前端控制器
 */
@Slf4j
@RestController
@RequestMapping("/mcc/api/app")
public class MobileAppController {

    /**
     * 安装包临时下载地址的有效期（秒）
     */
    private static final int APK_URL_EXPIRE_SECONDS = 3600;

    /**
     * 安装包所在的对象存储桶。
     * <p>
     * 桶名要符合 S3 规范（小写字母、数字、{@code .}、{@code -}），不能带斜杠；
     * 老的 {@code mobile.app.direct-file-path} 配的是路径（形如 {@code /direct-app/}），
     * 当桶名用会被 MinIO 客户端拒掉，这里保留兜底但默认取合法的桶名。
     */
    @Value("${mobile.app.apk-bucket:${mobile.app.direct-file-path:apk-bucket}}")
    private String apkBucket;

    /**
     * 安装包在桶内的对象前缀，可为空
     */
    @Value("${mobile.app.apk-object-prefix:}")
    private String apkObjectPrefix;

    @Resource
    private IOftenAppService oftenAppService;
    @Resource
    private IMobileDeviceService mobileDeviceService;
    @Resource
    private IApkUploadRecordService apkUploadRecordService;
    @Resource
    private OssUtil ossUtil;

    /**
     * 应用程序分页查询
     *
     * @param pageReq 上传记录分页查询请求参数
     * @return 上传记录分页结果
     */
    @GetMapping(value = {"/upload/page", "/upload/page/"})
    public AjaxResult<Page<GetOftenAppPageResp>> apkUploadPage(GetOftenAppPageReq pageReq) {
//        PageOftenAppParam param = BeanUtil.copyProperties(pageReq, PageOftenAppParam.class);
        Page<ApkUploadRecord> recordpage = new Page<>(pageReq.getPageNum(), pageReq.getPageSize());
        Page<ApkUploadRecord> page =  apkUploadRecordService.page(recordpage, Wrappers.lambdaQuery(ApkUploadRecord.class)
                .like(StrUtil.isNotBlank(pageReq.getAppName()), ApkUploadRecord::getAppFullName, pageReq.getAppName())
                .like(StrUtil.isNotBlank(pageReq.getPackageName()), ApkUploadRecord::getPackageName, pageReq.getPackageName()));
        Page<GetOftenAppPageResp> result = new Page<>();
        BeanUtils.copyProperties(page, result);
        List<GetOftenAppPageResp> list = new ArrayList<>();
        for (ApkUploadRecord oftenAppPageResult : page.getRecords()) {
            GetOftenAppPageResp copy = BeanUtil.copyProperties(oftenAppPageResult, GetOftenAppPageResp.class);
            copy.setAppIcon(ImageDataUriUtils.toDataUri(oftenAppPageResult.getAppIcon()));
            copy.setAppId(oftenAppPageResult.getId().toString());
            copy.setAppVersion(oftenAppPageResult.getApkVersion());
            list.add(copy);
        }
        result.setRecords(list);
        return success(result);
    }

    /**
     * 常用应用程序分页查询
     *
     * @param pageReq 常用应用分页查询请求参数
     * @return 常用应用分页结果
     */
    @GetMapping(value = {"/page", "/page/"})
    public AjaxResult<Page<GetOftenAppPageResp>> page(GetOftenAppPageReq pageReq) {
        PageOftenAppParam param = BeanUtil.copyProperties(pageReq, PageOftenAppParam.class);
        Page<OftenApp> oftenAppPage = oftenAppService.getOftenAppPage(param);
        Page<GetOftenAppPageResp> result = new Page<>();
        BeanUtils.copyProperties(oftenAppPage, result);
        List<GetOftenAppPageResp> list = new ArrayList<>();
        for (OftenApp oftenAppPageResult : oftenAppPage.getRecords()) {
            GetOftenAppPageResp copy = BeanUtil.copyProperties(oftenAppPageResult, GetOftenAppPageResp.class);
            copy.setAppIcon(ImageDataUriUtils.toDataUri(oftenAppPageResult.getAppPicture()));
            copy.setAppId(oftenAppPageResult.getId().toString());
            list.add(copy);
        }
        result.setRecords(list);
        return success(result);
    }


    /**
     * 设备应用程序安装记录查询（实时，全部返回）
     * <p>
     * 数据源为设备实时状态（ADB: pm list packages -e -3），仅支持单设备查询；
     * 应用名称/图标/版本等信息由平台应用表回查补全，内存过滤后全量返回。
     *
     * @param pageReq 安装记录分页查询请求参数
     * @param result 绑定校验结果
     * @return 安装记录分页结果
     */
    @GetMapping({"/record/page", "/record/page/"})
    public AjaxResult<Page<PageInstallRecordDTO>> recordPage(@Valid GetAppRecordReq pageReq, BindingResult result) {
        if (result.hasErrors()) {
            return error(result.getFieldError().getDefaultMessage());
        }
        log.info("开始实时查询设备已安装应用,req:[{}]", JSON.toJSONString(pageReq));
        PageInstallRecordParam copy = BeanUtil.copyProperties(pageReq, PageInstallRecordParam.class);
        // 实时查询走内存分页，Page 仅作为容器携带 current/size 供 service subList 使用
        long current = pageReq.getPageNum() == null || pageReq.getPageNum() <= 0 ? 1L : pageReq.getPageNum();
        long size = pageReq.getPageSize() == null || pageReq.getPageSize() <= 0 ? 10L : pageReq.getPageSize();
        Page<PageInstallRecordDTO> page = new Page<>(current, size);
        Page<PageInstallRecordDTO> pageInstallRecordDTOPage = mobileDeviceService.pageRealtimeInstalledApps(page, copy);
        return success(pageInstallRecordDTOPage);
    }

    /**
     * 应用程序安装
     *
     * @param appReq 应用安装请求参数
     * @return 安装结果
     */
    @PostMapping({"/install", "/install/"})
    public AjaxResult<String> install(@RequestBody InstallAppReq appReq) {
        log.info("开始安装应用软件，req：【{}】", JSON.toJSONString(appReq));
        InstallApkToDevicesParam copy = BeanUtil.copyProperties(appReq, InstallApkToDevicesParam.class);
        // InstallAppReq 无 userId 字段，BeanUtil.copyProperties 不会带过来；这里从登录态补齐，
        // 否则 MobileDeviceServiceImpl 通知阶段 param.getUserId() 为 null，NotifyFacade 会跳过通知。
        copy.setUserId(String.valueOf(SecurityUtils.getUserId()));
        if (!Objects.isNull(appReq.getAppId())) {
            SelectAPKDTO uploadRecord = apkUploadRecordService.getUploadRecord(appReq.getAppId(), null, null, null);
            copy.setInstallType(uploadRecord.getInstallType());// 常用安装
            copy.setApkPath(uploadRecord.getApkFilePath());
            copy.setAppName(uploadRecord.getAppName());
            copy.setAppFullName(uploadRecord.getAppFullName());
            copy.setAppVersion(uploadRecord.getApkVersion());
            copy.setPackageName(uploadRecord.getPackageName());
            copy.setAppId(uploadRecord.getFilePathId());
        } else {
            // MINIO直接安装
            SelectAPKDTO uploadRecord = apkUploadRecordService.getUploadRecord(appReq.getFilePathId(), null, null, null);
            copy.setInstallType(uploadRecord.getInstallType()); // MINIO 直接安装
            copy.setApkPath(uploadRecord.getApkFilePath());
            copy.setAppName(uploadRecord.getAppName());
            copy.setAppFullName(uploadRecord.getAppFullName());
            copy.setAppVersion(uploadRecord.getApkVersion());
            copy.setPackageName(uploadRecord.getPackageName());
            copy.setAppId(uploadRecord.getFilePathId());
        }
        KeyValue<Integer, Integer> serviceResponse = mobileDeviceService.installApkToDevices(copy);
        String format = StrUtil.format(I18nUtils.getMessage("error.device.install.result"), serviceResponse.getKey(), serviceResponse.getValue());
        if (serviceResponse.getKey() > 0) return error(format);
        return success();
    }

    /**
     * 安装包上传
     *
     * @param file 上传的APK文件
     * @param uploadAppReq 应用上传请求参数
     * @return 上传结果
     * @throws IOException IO异常
     */
    @PostMapping({"/upload", "/upload/"})
    public AjaxResult<UploadApkResp> upload(@RequestParam("file") MultipartFile file, UploadAppReq uploadAppReq) throws IOException {
        log.info("开始上传安装包, :{}", JSON.toJSONString(uploadAppReq));
        if (!Objects.requireNonNull(file.getOriginalFilename()).endsWith("apk")) {
            return error(I18nUtils.getMessage("error.upload.file.type.invalid"));
        }
        // 1.先判断本地是否在本地已经有记录，有记录则返回
        SelectAPKDTO dto = apkUploadRecordService.getUploadRecord(null, uploadAppReq.getAppVersion(),
                uploadAppReq.getPackageName(), uploadAppReq.getAppName());
        if (Objects.nonNull(dto)) {
            log.info("上传应用已存在相关安装包，packageName：【{}】，apkVersion: 【{}】", uploadAppReq.getPackageName(), uploadAppReq.getAppVersion());
            return success(BeanUtil.copyProperties(dto, UploadApkResp.class));
        }
        // 调用minio client 上传应用包
        // 对象名唯一化：原始文件名会撞车（不同应用都叫 app.apk），后缀保持不变，安装脚本按后缀分流
        String fileName = ApkObjectNameUtil.uniqueObjectName(file.getOriginalFilename());
        // 对象名带桶内前缀，app_full_name 仍存纯文件名（本地安装脚本按文件名落盘）
        String objectName = ApkObjectNameUtil.objectName(apkObjectPrefix, fileName);
        ossUtil.uploadFile(apkBucket, objectName, file.getInputStream());
        // apk_file_path 存对象名（存储坐标），安装时再解析成可下载地址
        ApkUploadRecord uploadRecord = ApkUploadRecord.builder().appName(uploadAppReq.getAppName())
                .appFullName(fileName)
                .packageName(uploadAppReq.getPackageName())
                .apkVersion(uploadAppReq.getAppVersion()).appIcon(ImageDataUriUtils.toDataUri(uploadAppReq.getAppIcon()))
                .packageSize(uploadAppReq.getSize().toString())
                .apkFilePath(objectName)
                .uploadStatus(UploadStatusEnum.SUCC.name())
                .uploadTime(new Date()).build();
        log.info("安装包上传完成，对象名：{}", objectName);
        apkUploadRecordService.save(uploadRecord);
        log.info("上传安装包完成，result:[{}]", JSON.toJSONString(uploadRecord));
        UploadApkResp uploadResp = BeanUtil.copyProperties(uploadRecord, UploadApkResp.class);
        uploadResp.setFilePathId(uploadRecord.getId().toString());
        // 返回给前端的是临时下载地址，库里存的是对象名
        uploadResp.setApkFilePath(downloadUrl(objectName));
        return success(uploadResp);
    }

    /**
     * 取安装包的临时下载地址。
     * <p>
     * 库里存的是对象存储里的对象名，签名地址会过期，这里按需现签一个短期可用的地址。
     *
     * @param objectName 对象名
     * @return 可下载地址；签发失败时返回对象名
     */
    private String downloadUrl(String objectName) {
        try {
            return ossUtil.getPresignedObjectUrl(apkBucket, objectName, APK_URL_EXPIRE_SECONDS);
        } catch (Exception e) {
            log.warn("签发安装包下载地址失败，对象名：{}", objectName, e);
            return objectName;
        }
    }

    /**
     * 卸载应用程序
     *
     * @param unloadAppReq 应用卸载请求参数
     * @return 卸载结果
     */
    @PostMapping({"/unload", "/unload/"})
    public AjaxResult<Boolean> unload(@RequestBody UnloadAppReq unloadAppReq) {
        log.info("开始卸载应用软件，req：【{}】", JSON.toJSONString(unloadAppReq));
        UnloadApkToDevicesParam param = BeanUtil.copyProperties(unloadAppReq, UnloadApkToDevicesParam.class);
        // UnloadAppReq 无 userId 字段，BeanUtil.copyProperties 不会带过来；这里从登录态补齐，
        // 否则 MobileDeviceServiceImpl 通知阶段 param.getUserId() 为 null，NotifyFacade 会跳过通知。
        param.setUserId(String.valueOf(SecurityUtils.getUserId()));
        // 实时列表中 recordId 存的是包名，兼容前端回传：packageName 为空时用 recordId 兜底
        if (StrUtil.isBlank(param.getPackageName()) && StrUtil.isNotBlank(unloadAppReq.getRecordId())) {
            param.setPackageName(unloadAppReq.getRecordId());
        }
        KeyValue<Integer, Integer> serviceResponse = mobileDeviceService.unloadApkToDevices(param);
        String format = StrUtil.format(I18nUtils.getMessage("error.device.uninstall.result"), serviceResponse.getKey(), serviceResponse.getValue());
        if (serviceResponse.getKey() > 0) return error(format);
        log.info("卸载应用软件结束");
        return success(true);
    }

    /**
     * 设置常用应用程序
     *
     * @param setOftenAppReq 设置常用请求参数
     * @param result 绑定校验结果
     * @return 设置结果
     */
    @PostMapping({"/set/often", "/set/often/"})
    public AjaxResult setOften(@Valid @RequestBody SetOftenAppReq setOftenAppReq, BindingResult result) {
        log.info("开始设置应用程序，req：【{}】", JSON.toJSONString(setOftenAppReq));
        if (null == setOftenAppReq.getFilePathIds()) {
            log.info("待操作软件资源路径ID为空");
            return error(I18nUtils.getMessage("error.file.path.ids.empty"));
        }
        SetOftenAppParam copy = BeanUtil.copyProperties(setOftenAppReq, SetOftenAppParam.class);
        // 数据转换
        Boolean serviceResponse = apkUploadRecordService.moveApkDirectToOften(copy);
        if (!serviceResponse) {
            return error(I18nUtils.getMessage("error.operation.failed"));
        }
        log.info("设置常用应用程序结束");
        return success(serviceResponse);
    }

    /**
     * 删除应用程序包（常用APP及直接上传APP）
     *
     * @param delAppPackageReq 删除应用请求参数
     * @param result 绑定校验结果
     * @return 删除结果
     */
    @PostMapping({"/del", "/del/"})
    public AjaxResult doDel(@Valid @RequestBody DelAppPackageReq delAppPackageReq, BindingResult result) {
        log.info("开始删除应用程序包，req：【{}】", JSON.toJSONString(delAppPackageReq));
       if (ObjectUtil.isNotEmpty(delAppPackageReq.getAppFileType())){
           String upperCase = delAppPackageReq.getAppFileType().toUpperCase();
           delAppPackageReq.setAppFileType(upperCase);
       }
        DelAppPackageParam copy = BeanUtil.copyProperties(delAppPackageReq, DelAppPackageParam.class);
        copy.setAppFileType(InstallSourceTypeEnum.convert(delAppPackageReq.getAppFileType()));
        Boolean response = apkUploadRecordService.delApkByAppIdOrFilePathId(copy);
        if (!response) {
            return error(I18nUtils.getMessage("error.operation.failed"));
        }
        log.info("删除应用程序包结束");
        return success();
    }
}

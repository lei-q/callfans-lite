package cn.callfans.mobile.server.impl.app;



import cn.callfans.commons.exception.BusinessException;
import cn.callfans.mobile.api.service.app.IOftenAppService;
import cn.callfans.mobile.api.service.app.IApkUploadRecordService;
import cn.callfans.mobile.api.service.app.dto.SelectAPKDTO;
import cn.callfans.mobile.server.impl.app.mapper.ApkUploadRecordMapper;
import cn.callfans.commons.utils.I18nUtils;
import cn.callfans.commons.utils.ImageDataUriUtils;
import com.alibaba.fastjson.JSON;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import cn.callfans.mobile.api.entities.ApkUploadRecord;
import cn.callfans.mobile.api.entities.OftenApp;
import cn.callfans.mobile.api.service.device.param.DelAppPackageParam;
import cn.callfans.mobile.api.service.device.param.SetOftenAppParam;
import com.gy.oss.OssUtil;
import lombok.extern.slf4j.Slf4j;

import jakarta.annotation.Resource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import cn.hutool.core.util.StrUtil;
import com.baomidou.dynamic.datasource.annotation.DS;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

import static cn.callfans.mobile.api.enums.InstallSourceTypeEnum.*;

/**
 * <p>
 *  服务实现类
 * </p>
 *
 * @author zhuyakang
 * @since 2024-01-08
 */
@Slf4j
@Service
@DS(DB.CS)
@Transactional(rollbackFor = Exception.class)
public class ApkUploadRecordServiceImpl extends ServiceImpl<ApkUploadRecordMapper, ApkUploadRecord> implements IApkUploadRecordService {

    /**
     * 安装包所在的对象存储桶。
     * <p>
     * 桶名要符合 S3 规范（小写字母、数字、{@code .}、{@code -}），不能带斜杠；
     * 老的 {@code mobile.app.direct-file-path} 配的是路径（形如 {@code /direct-app/}），
     * 当桶名用会被 MinIO 客户端拒掉，这里保留兜底但默认取合法的桶名。
     */
    @Value("${mobile.app.apk-bucket:${mobile.app.direct-file-path:apk-bucket}}")
    private String apkBucket;
    @Resource
    @Lazy
    private IOftenAppService oftenAppService;
    @Resource
    private ApkUploadRecordMapper recordMapper;
    @Resource
    private OssUtil ossUtil;

    @Override
    public Boolean moveApkDirectToOften(SetOftenAppParam param) {
        // 根据上传记录编号
        List<ApkUploadRecord> uploadRecords = baseMapper.selectList(Wrappers.<ApkUploadRecord>lambdaQuery()
                .in(ApkUploadRecord::getId, param.getFilePathIds()));
        List<OftenApp> existsOften = oftenAppService.list(new LambdaQueryWrapper<OftenApp>().
                in(OftenApp::getFilePathId, param.getFilePathIds()).eq(OftenApp::getDeleted, 0));
        List<String> existsOftenName = List.of(); List<Long> oftenFilePathIds = List.of();

        if (null != existsOften && !existsOften.isEmpty()) {
            existsOftenName = existsOften.stream().map(OftenApp::getAppName).collect(Collectors.toList());
            oftenFilePathIds = existsOften.stream().map(OftenApp::getFilePathId).toList();
        }

        List<OftenApp> oftenAppDbs = new ArrayList<>();
        for (ApkUploadRecord uploadRecord : uploadRecords) {
            if (!oftenFilePathIds.isEmpty() && oftenFilePathIds.contains(uploadRecord.getId())) {
                log.error("已经设置为常用APP：【{}】:Version:[{}]", uploadRecord.getAppName(), uploadRecord.getApkVersion());
                continue;
            }
            oftenAppDbs.add(OftenApp.builder().packageName(uploadRecord.getPackageName()).appName(uploadRecord.getAppName())
                    .packageSize(uploadRecord.getPackageSize()).appName(uploadRecord.getAppName()).appFullName(uploadRecord.getAppFullName())
                    .filePath(uploadRecord.getApkFilePath()).appPicture(ImageDataUriUtils.toDataUri(uploadRecord.getAppIcon())).appVersion(uploadRecord.getApkVersion())
                    .filePathId(uploadRecord.getId()).build());
        }
        if (!oftenAppDbs.isEmpty() && oftenAppService.saveBatch(oftenAppDbs)) {
            // 或者将app路径更换到 often报下
           log.info("设置常用APP更新结束");
        }
        return Boolean.TRUE;

    }

    @Override
    public Boolean delApkByAppIdOrFilePathId(DelAppPackageParam param) {
        boolean operationFlag = false;
        switch (param.getAppFileType()) {
            case DIRECT:
                List<ApkUploadRecord> uploadRecords = this.getBaseMapper().selectBatchIds(param.getFilePathIds());
                if (!Objects.isNull(uploadRecords)) {
                    log.info("开始删除直接上传的数据记录：【{}】", JSON.toJSONString(uploadRecords));
                    operationFlag = this.removeByIds(param.getFilePathIds());
                    log.info("开始删除直接上传的文件包");
                    //TODO delFileByShell
                }
                break;
            case OFTEN:
                List<OftenApp> oftenApps = oftenAppService.getBaseMapper().selectBatchIds(param.getAppIds());
                if (!Objects.isNull(oftenApps)) {
                    log.info("开始删除常用APP的数据记录：【{}】", JSON.toJSONString(oftenApps));
                    operationFlag = oftenAppService.removeByIds(param.getAppIds());
                    log.info("开始删除常用APP的文件包");
                    //TODO delFileByShell
                }
                break;
            case MINIO:
                List<ApkUploadRecord> minioApks = this.getBaseMapper().selectBatchIds(param.getFilePathIds());
                if (!Objects.isNull(minioApks)) {
                    // apk_file_path 存的是对象名（存储坐标）；老数据里存的不是对象名，回退用 app_full_name
                    List<String> objectNames = minioApks.stream()
                            .map(this::objectNameOf)
                            .filter(StrUtil::isNotBlank).toList();
                    if (!objectNames.isEmpty()) {
                        ossUtil.removeFiles(apkBucket, objectNames);
                    }
                }
                break;
            default:
                log.info("当前不支持的软件来源标识");
                throw new BusinessException(I18nUtils.getMessage("error.unsupported.software.source.identifier"));
        }
        log.info("服务层操作结束");
        return operationFlag;
    }


    /**
     * 取安装包在对象存储里的对象名。
     * <p>
     * 新数据把对象名存在 {@code apk_file_path}；老数据里存的是 MinIO 的区域名（形如 {@code us-east-1}），
     * 这种值在桶里并不存在，这时回退用 {@code app_full_name}（老数据里就是上传时的对象名）。
     *
     * @param record 上传记录
     * @return 对象名，取不到时返回空
     */
    private String objectNameOf(ApkUploadRecord record) {
        String apkFilePath = record.getApkFilePath();
        if (StrUtil.isBlank(apkFilePath)) {
            return record.getAppFullName();
        }
        if (objectExists(apkFilePath)) {
            return apkFilePath;
        }
        if (StrUtil.isNotBlank(record.getAppFullName()) && objectExists(record.getAppFullName())) {
            return record.getAppFullName();
        }
        return apkFilePath;
    }

    /**
     * 对象在桶里是否存在。
     *
     * @param objectName 对象名
     * @return 存在返回 true
     */
    private boolean objectExists(String objectName) {
        try {
            return ossUtil.isObjectExist(apkBucket, objectName);
        } catch (Exception e) {
            log.warn("查询安装包对象是否存在失败，对象名：{}", objectName, e);
            return false;
        }
    }

    @Override
    public SelectAPKDTO getUploadRecord(String appId, String apkVersion, String packageName, String apkName) {
        List<SelectAPKDTO> dbs = new ArrayList<>(recordMapper.selectUnionApkInfo(appId, packageName, apkVersion, apkName));
        if (!dbs.isEmpty()) return dbs.get(0);
        else return null;
    }

}

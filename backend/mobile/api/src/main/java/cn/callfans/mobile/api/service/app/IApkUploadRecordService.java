package cn.callfans.mobile.api.service.app;

import cn.callfans.mobile.api.entities.ApkUploadRecord;
import cn.callfans.mobile.api.service.app.dto.SelectAPKDTO;
import cn.callfans.mobile.api.service.device.param.DelAppPackageParam;
import cn.callfans.mobile.api.service.device.param.SetOftenAppParam;
import cn.callfans.commons.core.domain.AjaxResult;
import com.baomidou.mybatisplus.extension.service.IService;

/**
 * <p>
 *  服务类
 * </p>
 *
 * @author zhuyakang
 * @since 2024-01-08
 */
public interface IApkUploadRecordService extends IService<ApkUploadRecord> {

    /**
     * 将上传应用变更为常用APP
     * @param param
     * @return
     */
    Boolean moveApkDirectToOften(SetOftenAppParam param);

    /**
     * 删除软件包及记录（常用及直接上传）
     * @param param
     * @return
     */
    Boolean delApkByAppIdOrFilePathId(DelAppPackageParam param);

    /**
     * 根据安装包及版本获取上传记录
     * @param apkVersion 版本号
     * @param packageName 包名
     * @return
     */
    SelectAPKDTO getUploadRecord(String appId, String apkVersion, String packageName, String apkName);
}

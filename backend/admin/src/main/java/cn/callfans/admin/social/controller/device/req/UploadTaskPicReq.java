package cn.callfans.admin.social.controller.device.req;

import cn.callfans.social.api.config.api.entities.UploadDevicePicBO;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * @描述：
 * @創建人： Harman/Kardon
 * @創建時間：2025年11月18日 9:51
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class UploadTaskPicReq {

    /**
     * 文件信息
     */
    private List<UploadDevicePicBO.UploadTaskPic> files;
    /**
     * rpa任务编号
     */
    private String rpaJobId;

}

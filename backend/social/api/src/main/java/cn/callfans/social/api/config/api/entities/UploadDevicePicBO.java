package cn.callfans.social.api.config.api.entities;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

/**
 * @描述：设备任务截图信息
 * @創建人： Harman/Kardon
 * @創建時間：2025年11月18日 11:03
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class UploadDevicePicBO {

    /**
     * 文件信息
     */
    private List<UploadTaskPic> files;
    /**
     * rpa任务编号
     */
    private String rpaJobId;


    @Data
    @Builder
    @AllArgsConstructor
    @NoArgsConstructor
    public static class UploadTaskPic {
        /**
         * 文件信息
         */
        private String file;
        /**
         * 文件名字
         */
        private String fileName;
        /**
         * minio文件名
         */
        private String fileOriginalName;

    }

    @Data
    @Builder
    @AllArgsConstructor
    @NoArgsConstructor
    public static class UploadTaskDocument {
        /**
         * 文件信息
         */
        private String file;
        /**
         * 文件名字
         */
        private String fileName;
        /**
         * minio文件名
         */
        private String fileOriginalName;
    }
}

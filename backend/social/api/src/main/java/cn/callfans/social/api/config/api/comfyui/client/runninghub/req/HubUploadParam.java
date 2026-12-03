package cn.callfans.social.api.config.api.comfyui.client.runninghub.req;

import cn.callfans.commons.core.domain.BaseDO;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.File;

/**
 * @描述: RunningHub上传文件信息
 * @創建人： Harman/Kardon
 * @創建時間：2025年08月20日 13:47
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class HubUploadParam extends BaseDO {

    /**
     * running Hub api key
     */
    private String apiKey;

    /**
     * 文件
     */
    private File file;

    /**
     * 文件类型
     */
    private String fileType;

    /**
     * RUNNING_HUB 支持的文件类型
     */
    public static class RunningHubFileType extends BaseDO {
        public static String[] IMAGE_TYPES = new String[]{"JPG","PNG","JPEG"," WEBP"};
        public static String[] AUDIO = new String[]{"MP3", "WAV", "FLAC"};
        public static String[] VIDEO = new String[]{"MP4", "AVI", "MOV", "MKV"};
        public static String[] IMAGE_PACKAGE = new String[]{"ZIP"};
    }
}

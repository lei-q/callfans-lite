package cn.callfans.social.api.config.api.comfyui.dto;

import lombok.Data;

import java.io.Serializable;

@Data
public class ImageInfo implements Serializable {
    private static final long serialVersionUID = 1L;

    // 图片名称
    private String filename;

    // 图片存放位置的文件夹类型（input为上传图片，output为生成的图片）
    private String type;

    // 子文件夹（如果没有可不填）
    private String subfolder;

    // 预览格式（可选）
    private String preview;

    // 通道类型（例如rgb，可选）
    private String channel;


}

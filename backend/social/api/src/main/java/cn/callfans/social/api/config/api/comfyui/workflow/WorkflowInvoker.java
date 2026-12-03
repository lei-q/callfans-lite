package cn.callfans.social.api.config.api.comfyui.workflow;

/**
 * @描述：comfyui工作流执行器
 * @創建人： Harman/Kardon
 * @創建時間：2025年05月16日 17:00
 * @Copyright (c) SH-GUYUAN-版權所有
 */
public interface WorkflowInvoker {

    String[] imageSuffixes = new String[] {
            "JPEG", "PNG","GIF","TIFF","BMP", "WebP", "RAW", "JPG"
    };

    String[] videoSuffixes = new String[] {
            "MP4", "AVI", "MOV", "MKV", "FLV", "WEBM", "M4V", "3GP", "MPEG", "MPG", "RMVB", "TS", "VOB"
    };

    boolean hadNext = false;

    default boolean hasNext() {
        return hadNext;
    }

    default void doNext() {

    }
}

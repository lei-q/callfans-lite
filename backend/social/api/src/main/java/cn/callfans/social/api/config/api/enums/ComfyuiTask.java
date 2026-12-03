package cn.callfans.social.api.config.api.enums;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * @描述：aigc相关任务
 * @創建人： Harman/Kardon
 * @創建時間：2025年05月19日 13:47
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Getter
@AllArgsConstructor
public enum ComfyuiTask {
    CUSTOM_SM ("comfyui.task.custom.sm", "CustomSM"),
    IMAGE_2_TEXT("comfyui.task.image.2.text", "Image2text:Video2text"),
    TITLE_HASHTAGS_MAIN("comfyui.task.title.hashtags.main", "TitleHashtagsMain"),
    CREATE_IMAGE("comfyui.task.create.image", "comfyui_picture:comfyui_vlog"),
    ;

    private final String i18nKey;

    private final String content;

    /**
     * 获取国际化键
     * @return 国际化键
     */
    public String getI18nKey() {
        return i18nKey;
    }

    /**
     * 获取任务内容
     * @return 任务内容
     */
    public String getContent() {
        return content;
    }

    /**
     * 获取任务名称（国际化键）
     * @return 任务名称
     */
    public String getTaskName() {
        return i18nKey;
    }
}

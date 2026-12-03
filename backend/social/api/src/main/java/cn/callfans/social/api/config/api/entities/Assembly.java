package cn.callfans.social.api.config.api.entities;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class Assembly implements Serializable {

    /**
     * 组件id
     */
    private String id;

    /**
     * 模板描述
     */
    private String templatePrompt;

    /**
     * 尺寸
     */
    private String fileSize;

    /**
     * 数量
     */
    private Integer fileNum;

    /**
     * 组件类型
     */
    private String assemblyType;

    /**
     * 主题
     */
    private String topic;
    /**
     * 主文案
     */
    private String mainText;
    /**
     * 主文案参照物
     */
    private String mainTextRef;
    /**
     * 图片或视频链接
     */
    private String taskRef;

    /**
     * 组件坐标
     */
    private String x;

    /**
     * 组件坐标
     */
    private String y;
}

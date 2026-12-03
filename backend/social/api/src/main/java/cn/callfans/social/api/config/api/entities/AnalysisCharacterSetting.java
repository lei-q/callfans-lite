package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseDO;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

/**
 * <p>
 * 社群分析人物设定
 * </p>
 *
 * @author 曼哈卡顿
 * @since 2026-01-30
 */
@Getter
@Setter
@TableName("social_analysis_character_setting")
public class AnalysisCharacterSetting extends BaseDO {

    private static final long serialVersionUID = 1L;

    /**
     * 主键
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 设定名称
     */
    private String settingName;

    /**
     * 具体设置
     */
    private String setting;
}

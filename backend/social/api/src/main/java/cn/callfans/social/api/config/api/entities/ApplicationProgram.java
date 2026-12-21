package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseDO;
import cn.callfans.commons.core.domain.BaseProfile;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

@Data
@AllArgsConstructor
@NoArgsConstructor
@TableName("social_application_program_org")
public class ApplicationProgram extends BaseProfile {

    private static final long serialVersionUID = 1L;

    /**
     * 主键id
     * <p>雪花 id 有 19 位，超过 JS 的 Number 安全整数范围（2^53）；序列化成字符串，避免前端四舍五入后
     * 再按 id 查询时出现「应用功能不存在」。</p>
     */
    @TableId(type = IdType.AUTO, value = "id")
    @JsonSerialize(using = ToStringSerializer.class)
    private Long id;

    /**
     * logo路径
     */
    private String logoPath;

    /**
     * 功能名称
     */
    private String programName;

    /**
     * 脚本id
     */
    private String scriptId;

    /**
     * 表单
     */
    private List<Map<String, Object>> form;

    /**
     * 扩展字段
     */
    private List<Map<String, Object>> extendedColumn;

    /**
     * 系统配置
     */
    private Integer systemConfig;

    /**
     * 业务场景（多选，后端枚举 PROJECT_BUSINESS 编码；历史数据为「直播间运营」）
     */
    private List<String> bizTypes;

    /**
     * 脚本执行优先级（1 最高 ~ 7 最低，默认 4）
     */
    private Integer priority;

}

package cn.callfans.social.api.config.api.dto.dispatch;

import lombok.Data;

import java.util.List;
import java.util.Map;

/**
 * 场外遥控器指令参数
 *
 * @author callfans
 * @since 2026-09-04
 */
@Data
public class RemoteIssueParam {

    /** 客户端生成的唯一请求 ID，回包原样带回 */
    private String requestId;

    /** 项目 ID */
    private Long projectId;

    /** 动作类型：LIKE | COMMENT | FOLLOW | FORWARD | COLLECT | YH */
    private String action;

    /** 指定设备 ID 列表（可选，不传则自动选） */
    private List<String> deviceIds;

    /** 自动选时的设备数（默认：LIKE=10，其他=1） */
    private Integer deviceCount;

    /** 点赞总数（LIKE 时传，按 deviceCount 均分到每台设备） */
    private Integer likeCount;

    /** 评论条数（COMMENT 时传，effective = min(deviceCount, commentCount) 台设备各发 1 条） */
    private Integer commentCount;

    /** 选设备策略：IDLE_FIRST | RANDOM | INCLUDE_ACTIVE（默认 IDLE_FIRST） */
    private String pickStrategy;

    /** 评论内容（COMMENT 时必填） */
    private String content;

    /** 额外 RPA 变量（如 target_url / key_word） */
    private Map<String, Object> contentVars;
}

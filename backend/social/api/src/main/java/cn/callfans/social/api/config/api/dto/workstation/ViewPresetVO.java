package cn.callfans.social.api.config.api.dto.workstation;

import cn.callfans.social.api.config.api.req.OverviewQueryDTO;
import com.alibaba.fastjson2.annotation.JSONField;
import lombok.Data;
import lombok.experimental.Accessors;

import java.io.Serializable;
import java.util.List;

/**
 * 矩阵总览"保留视图"(筛选预设)单条记录。
 * <p>Redis key 按用户分 — {@code matrix:view:preset:{userId}},
 * 同一用户可保存多条视图;多次保存按追加写入,不覆盖已有数据。
 *
 * @author lja
 * @since 2026-09-09
 */
@Data
@Accessors(chain = true)
public class ViewPresetVO implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 视图所属用户 ID;由后端在保存时强制覆盖为当前登录用户,前端传值不生效。
     * <p>Redis key 已经按 userId 分了,这里的 userId 仅作展示/可读性,不参与序列化
     * (用 {@link JSONField#serialize()} = false 防止 FastJSON2 把它落到嵌套 query 里)。
     */
    @JSONField(serialize = false, deserialize = false)
    private Long userId;

    /**
     * 视图唯一标识(UUID 字符串),由后端在保存时生成,作为删除接口的精确匹配键。
     * <p>前端应在保存接口的返回 data 中拿到该 id 并用于删除;name 仅作展示,不再作为删除主键。
     */
    private String id;

    /**
     * 视图名称(用户可读的展示名);为空时按默认值 {@code "default"} 处理。
     * <p>仅用于前端展示,不再作为删除主键 — 删除请使用 {@link #id}。
     */
    private String name;

    /**
     * 筛选条件(同 {@link OverviewQueryDTO} 字段)。
     */
    private OverviewQueryDTO query;

    // ============================================================
    // 视图回显辅助:把"按 ID 存"的筛选项翻译成 {id, name},方便前端展示。
    // 仅在 listViewPresets 出口填充,保存时不读不写。
    // ============================================================

    /** 节点 chip 对应名称(取自 query.chipNodeIds 多选 + query.chipId 兼容单值) */
    private List<NamedOptionVO> chipOptions;

    /** 社媒 App 对应名称(取自 query.appId;按 application_name 匹配) */
    private List<NamedOptionVO> appOptions;

    /** 设备分组对应名称(取自 query.suiteIds) */
    private List<NamedOptionVO> suiteOptions;

    /** 账号标签对应名称(取自 query.accountTags) */
    private List<NamedOptionVO> tagOptions;
}
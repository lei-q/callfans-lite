package cn.callfans.social.api.config.api.dto.datacenter;

import cn.callfans.social.api.config.api.dataobject.Page;
import cn.callfans.social.api.config.api.entities.InternetPublicOpinionAnalysis;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * @描述：社群信息分页查询入参
 * @創建人： Harman/Kardon
 * @創建時間：2026年01月28日 11:10
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
public class AnalysisDataPageDTO extends Page<InternetPublicOpinionAnalysis> {

    /**
     * 应用id
     */
    private String appId;
    /**
     * 分组id集合
     */
    private List<String> suiteIds;
    /**
     * 社群名
     */
    private String groupName;
    /**
     * 标签名
     */
    private String tag;
    /**
     * 账号信息或昵称
     */
    private String accountName;
    /**
     * 设备IP或别名
     */
    private String deviceInfo;

    /**
     * 开始时间
     */
    private LocalDateTime startTime;

    /**
     * 结束时间
     */
    private LocalDateTime endTime;

    /**
     * 不展示的数据信息
     */
    private List<String> deleteIds;

    /**
     * 排序字段
     */
    private Map<String, String> sortFields;


    @Override
    public InternetPublicOpinionAnalysis toEntity() {
        return super.convert2entity(this, InternetPublicOpinionAnalysis.class);
    }
}

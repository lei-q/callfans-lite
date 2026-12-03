package cn.callfans.social.api.config.api.dto.datacenter;

import cn.callfans.social.api.config.api.dataobject.Page;
import cn.callfans.social.api.config.api.entities.DataOverviewTrafficAnalysis;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Data
public class AccountsDataFindDTO extends Page<DataOverviewTrafficAnalysis> {
    /**
     * 应用id
     */
    private String appId;

    /**
     * 所属分组
     */
    private String suiteName;

    /**
     * 账号
     */
    private String accountId;

    /**
     * 设备号
     */
    private String deviceNum;

    /**
     * 开始时间
     */
    private LocalDateTime startTime;

    /**
     * 结束时间
     */
    private LocalDateTime endTime;

    /**
     * 排序字段
     */
    private Map<String, String> sortFields;

    /**
     * 删除的id集合
     */
    private List<String> deleteIds;

    /**
     * 设备id集合
     */
    private List<String> deviceIds;

    @Override
    public DataOverviewTrafficAnalysis toEntity() {
        return super.convert2entity(this, DataOverviewTrafficAnalysis.class);
    }
}

package cn.callfans.social.api.config.api.dto.datacenter;

import cn.callfans.social.api.config.api.dataobject.Page;
import cn.callfans.social.api.config.api.entities.CoolApkHotData;
import lombok.Data;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@Data
public class CoolApkDataDTO extends Page<CoolApkHotData> {
    /**
     * 更新时间
     */
    private LocalDate collectionTime;

    /**
     * 热点排名
     */
    @Min(value = 1, message = "排行值最小值不能小于1")
    @Max(value = 50, message = "排行值最大值不能大于50")
    private Integer hotRank;

    /**
     * 作者昵称
     */
    private String author;

    /**
     *  内容
     */
    private String content;

    /**
     * 删除的id集合
     */
    private List<String> deleteIds;

    /**
     * 应用id
     */
    private String appId;

    /**
     * 排序字段
     */
    private Map<String, String> sortFields;

    @Override
    public CoolApkHotData toEntity() {
        return super.convert2entity(this, CoolApkHotData.class);
    }
}

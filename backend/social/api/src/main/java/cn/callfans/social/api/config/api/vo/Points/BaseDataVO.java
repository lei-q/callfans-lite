package cn.callfans.social.api.config.api.vo.Points;

import lombok.Data;

import java.util.List;
import java.util.Map;

@Data
public class BaseDataVO {
    private String field;
    private List<Map<String, String>> fieldData;
    /**
     * 排序
     */
    private Integer sort;
}

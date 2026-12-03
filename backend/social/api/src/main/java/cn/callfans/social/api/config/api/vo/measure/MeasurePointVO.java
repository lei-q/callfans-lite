package cn.callfans.social.api.config.api.vo.measure;

import lombok.Data;

import java.util.List;
import java.util.Map;

@Data
public class MeasurePointVO {

    /**
     * 测点集合
     */
    private List<Map<String,String>> points;
}

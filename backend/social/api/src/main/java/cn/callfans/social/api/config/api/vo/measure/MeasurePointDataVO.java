package cn.callfans.social.api.config.api.vo.measure;

import lombok.Data;

import java.util.Map;

@Data
public class MeasurePointDataVO {

    /**
     * 标题
     */
    private String title;

    /**
     * 数据
     */
    private Map<String, Map<String, String>> pointDatum;
}

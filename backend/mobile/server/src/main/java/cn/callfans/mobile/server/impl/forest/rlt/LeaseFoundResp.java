package cn.callfans.mobile.server.impl.forest.rlt;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

/**
 * @描述：查找返回
 * @創建人： Harman/Kardon
 * @創建時間：2025年12月24日 11:40
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class LeaseFoundResp {

    private Arguments arguments;

    private Integer result;

    private String text;
    @Data
    public static class Arguments {

        private List<Map<String, Object>> hosts;
    }

    public Boolean isSuccess() {
        return result == 0;
    }
}

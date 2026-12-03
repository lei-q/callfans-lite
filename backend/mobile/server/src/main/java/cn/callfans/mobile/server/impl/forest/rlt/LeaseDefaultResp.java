package cn.callfans.mobile.server.impl.forest.rlt;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;


/**
 * @描述：新增、删除返回
 * @創建人： Harman/Kardon
 * @創建時間：2025年12月24日 11:40
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class LeaseDefaultResp {

    private Integer result;

    private String text;


    public Boolean isSuccess() {
        return result == 0;
    }
}

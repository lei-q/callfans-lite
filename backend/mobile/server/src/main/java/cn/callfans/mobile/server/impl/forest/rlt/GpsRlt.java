package cn.callfans.mobile.server.impl.forest.rlt;

import lombok.Data;

@Data
public class GpsRlt {

    /**
     * ok or fail
     */
    private String result;

    /**
     * 备注
     */
    private String description;

    /**
     * 0  此外都是异常
     */
    private Integer code;

}

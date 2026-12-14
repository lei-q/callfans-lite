package cn.callfans.mobile.api.service.notice.param;

import lombok.Data;

@Data
public class NoticePageParam {

    private Integer current = 1;

    private Integer size = 20;

    /** PENDING / WATCH / AUTO，空表示全部 */
    private String section;

    /** ACTIVE / RESOLVED / IGNORED，空表示全部 */
    private String status;
}
package cn.callfans.mobile.api.service.notice.vo;

import lombok.Data;

import java.util.List;

@Data
public class NoticePageVO {

    private List<NoticeItemVO> records;

    private Long total;

    private Long current;

    private Long size;
}
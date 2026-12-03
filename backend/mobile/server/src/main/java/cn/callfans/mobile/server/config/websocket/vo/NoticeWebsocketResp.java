package cn.callfans.mobile.server.config.websocket.vo;

import cn.callfans.commons.core.domain.BaseEntity;

import lombok.Data;

@Data
public class NoticeWebsocketResp extends BaseEntity {

        private String noticeType;

        private HttpRequestAndResponse noticeInfo;


    @Data
    public static class HttpRequestAndResponse extends BaseEntity {

        private String httpMethod;

        private String host;
        //        内容类型
        private String contentType;
        //        连接
        private String connection;
        // 代理链接
        private String proxyConnection;
        // 方法路径
        private String url;

        private Object response;
    }
}
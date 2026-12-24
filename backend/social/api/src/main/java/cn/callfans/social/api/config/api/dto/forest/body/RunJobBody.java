package cn.callfans.social.api.config.api.dto.forest.body;

import cn.callfans.commons.core.domain.BaseDO;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * @author lay
 * @描述：运行脚本
 * @创建人： Harman/Kardon
 * @创建时间：2024年05月10日 11:29
 * @Copyright (c) SH-GUYUAN-版权所有
 */
@Data
public class RunJobBody extends BaseDO {
    private static final long serialVersionUID = 1L;

    /**
     * 作业名称
     */
    private String job_name;
    /**
     * 平台登录脚本流程id
     */
    private String process_id;
    /**
     * 循环次数
     */
    private int interval = 1;
    /**
     * （账号关联的设备）
     */
    private List<String> phones_run;

    private List<Variable> variables = new ArrayList<>();

    /**
     * 临时环境变量（仅对本次任务拉起的子进程生效）
     */
    private Map<String, String> env;

    public Snippet varFull() {
        return new Snippet();
    }

    public class Snippet {
        private String id;
        private String name;
        private String cuser;
        private String scope;
        private String value;
        private String visible;
        private String dataType;
        private Boolean job_editable;
        private String callBackUrl;

        public Snippet id(String id) {
            this.id = id;
            return this;
        }

        public Snippet name(String name) {
            this.name = name;
            return this;
        }

        public Snippet cuser(String cuser) {
            this.cuser = cuser;
            return this;
        }

        public Snippet scope(String scope) {
            this.scope = scope;
            return this;
        }

        public Snippet value(String value) {
            this.value = value;
            return this;
        }

        public Snippet visible(String visible) {
            this.visible = visible;
            return this;
        }

        public Snippet dataType(String dataType) {
            this.dataType = dataType;
            return this;
        }

        public Snippet job_editable(Boolean job_editable) {
            this.job_editable = job_editable;
            return this;
        }

        public Variable exec() {
            Variable variable = new Variable();
            variable.setId(this.id);
            variable.setName(this.name);
            variable.setCuser(this.cuser);
            variable.setScope(this.scope);
            variable.setValue(this.value);
            variable.setVisible(this.visible);
            variable.setDateType(this.dataType);
            variable.setJob_editable(this.job_editable);

            return variable;
        }
    }

    public void addVar(Function<Snippet, Variable> variable) {
        Snippet snippet = new Snippet();
        Variable variables = variable.apply(snippet);
        this.getVariables().add(variables);
    }

    @Data
    public static class Variable extends BaseDO {
        private static final long serialVersionUID = 1L;

        private String id;

        private String name;

        private String cuser;

        private String scope;
        /**
         * （发布文本内容）
         */
        private String value;

        private String visible;

        private String dateType;

        private Boolean job_editable;
    }

    @Data
    public static class BaseInfo extends BaseDO {
        private static final long serialVersionUID = 1L;
        /**
         * 公司
         */
        private String company;

        /**
         * 职务
         */
        private String work;

        /**
         * 国家
         */
        private String country;

        /**
         * 所在地    twitter
         */
        private String location;
        /**
         * 所在地  facebook、youtube
         */
        private String home;

        /**
         * 个人信息
         */
        private String bio;
    }

    /**
     * 流程脚本定义
     */
    public class ProcessScript {
        /* --------------*-----------------------------FACEBOOK-------------------------------------------------------*/
        /**
         * facebook 登录
         */
        public static final String FACEBOOK_LOGIN = "5b4b1194-0201-11ef-98e3-0000054c5638";
        /**
         * facebook 发布
         */
        public static final String FACEBOOK_PUBLISH = "55e17e3a-0de3-11ef-bcd9-0000054c5638";
        /**
         * facebook 同步基础信息
         */
        public static final String FACEBOOK_SYNC_BASE_INFO = "3f893aa4-0de7-11ef-b14e-0000054c5638";
        /**
         * facebook 更新基础信息
         */
        public static final String FACEBOOK_SET_BASE_INFO = "6bee44da-0de7-11ef-b67c-0000054c5638";
        /**
         * facebook 加入群组
         */
        public static final String FACEBOOK_JOIN_GROUP = "6f3d79ca-1efb-11ef-93d0-0000054c5638";
        /**
         * facebook 分享并评论
         */
        public static final String FACEBOOK_SHARE_AND_COMMENT = "5b2ce690-1efb-11ef-bdbc-0000054c5638";
        /**
         * facebook 收藏
         */
        public static final String FACEBOOK_COLLECT = "49d97250-1efb-11ef-90ab-0000054c5638";
        /**
         * facebook 删除好友
         */
        public static final String FACEBOOK_DEL_FRIEND = "3dbe494a-1ef0-11ef-9cbb-0000054c5638";
        /**
         * facebook 浏览
         */
        public static final String FACEBOOK_VIEW = "26e08334-1ef0-11ef-9504-0000054c5638";
        /**
         * facebook 点赞
         */
        public static final String FACEBOOK_LIKE = "b3ced0f0-28a2-11ef-b1a9-0000054c5638";
        /**
         * facebook 评论
         */
        public static final String FACEBOOK_COMMENT = "75ac45be-1e6d-11ef-99ff-0000054c5638";
        /**
         * facebook 添加好友
         */
        public static final String FACEBOOK_ADD_FRIEND = "27f98c6e-1e6d-11ef-aed9-0000054c5638";
        /**
         * facebook 分享
         */
        public static final String FACEBOOK_SHARE = "6a9ce09e-1e6b-11ef-b073-0000054c5638";

        /**
         * facebook养号
         */
        public static final String FACEBOOK_NURTURING = "ef36478a2bb611ef9dd80000054c5638";

        /* --------------*-----------------------------TWITTER-------------------------------------------------------*/
        /**
         * twitter 登录
         */
        public static final String TWITTER_LOGIN = "43d68c54-0603-11ef-ae7d-0000054c5638";
        /**
         * twitter 发布
         */
        public static final String TWITTER_PUBLISH = "64cd3414-0de4-11ef-b70e-0000054c5638";
        /**
         * twitter 同步基础信息
         */
        public static final String TWITTER_SYNC_BASE_INFO = "52a25dba-0de7-11ef-9316-0000054c5638";
        /**
         * twitter 更新基础信息
         */
        public static final String TWITTER_SET_BASE_INFO = "795480a6-0de7-11ef-9505-0000054c5638";
        /**
         * twitter 分享
         */
        public static final String TWITTER_SHARE = "363a6d36-1efb-11ef-965a-0000054c5638";

        /**
         * twitter 收藏
         */
        public static final String TWITTER_COLLECT = "27ce60b4-1efb-11ef-b64c-0000054c5638";
        /**
         * twitter 分享并评论
         */
        public static final String TWITTER_SHARE_AND_COMMENT = "127601da-1efb-11ef-ac49-0000054c5638";

        /**
         * twitter 加入群组
         */
        public static final String TWITTER_JOIN_GROUP = "ffe7b3d4-1efa-11ef-a634-0000054c5638";
        /**
         * twitter 添加好友（关注）
         */
        public static final String TWITTER_ADD_FRIEND = "97307ada-1ef0-11ef-a17f-0000054c5638";
        /**
         * twitter 取消点赞
         */
        public static final String TWITTER_DEL_LIKE = "7c2b8cec-1ef0-11ef-9623-0000054c5638";
        /**
         * twitter 删除好友（取消关注）
         */
        public static final String TWITTER_DEL_FRIEND = "67baecb4-1ef0-11ef-b88d-0000054c5638";
        /**
         * twitter 评论
         */
        public static final String TWITTER_COMMENT = "e0d0e258-1e73-11ef-90d6-0000054c5638";
        /**
         * twitter 点赞
         */
        public static final String TWITTER_LIKE = "c2915c7a-1e73-11ef-bf58-0000054c5638";


        /* --------------*-----------------------------YOUTUBE-------------------------------------------------------*/
        /**
         * youtube 登录
         */
        public static final String YOUTUBE_LOGIN = "fc0c34b4-0de1-11ef-b9b7-0000054c5638";
        /**
         * youtube 发布
         */
        public static final String YOUTUBE_PUBLISH = "96a02726-24b1-11ef-be78-0000054c5638";
        /**
         * youtube 同步基础信息
         */
        public static final String YOUTUBE_SYNC_BASE_INFO = "5c1e8b58-0de7-11ef-9ef9-0000054c5638";
        /**
         * youtube 更新基础信息
         */
        public static final String YOUTUBE_SET_BASE_INFO = "903abf9a-0de7-11ef-bb10-0000054c5638";
        /**
         * youtube 分享
         */
        public static final String YOUTUBE_SHARE = "903abf9a-0de7-11ef-bb10-0000054c5638";
        /**
         * youtube 保存到[稍后再看]
         */
        public static final String YOUTUBE_SEE_LATER = "404ed5fe-2479-11ef-8830-0000054c5638";
        /**
         * youtube 观看视频
         */
        public static final String YOUTUBE_VIEW = "0a662288-22ff-11ef-9591-0000054c5638";
        /**
         * youtube 点赞
         */
        public static final String YOUTUBE_LIKE = "d1a86a76-2257-11ef-9ab8-0000054c5638";
        /**
         * youtube 养号
         */
        public static final String YOUTUBE_NURSING = "5e92ec802bb911ef80ee0000054c5638";

        /* --------------*-----------------------------TIKTOK-------------------------------------------------------*/
        /**
         * tiktok 点赞
         */
        public static final String TIKTOK_LIKE = "3d05148c23db11efa2fe0000054c5638";
        /**
         * tiktok 养号
         */
        public static final String TIKTOK_NURSING = "4cf3c7b42c8d11ef80a50000054c5638";
        /**
         * tiktok_指定视频点赞收藏评论
         */
        public static final String TIKTOK_LIKE_COLLECT_COMMENT = "d11da8662c8f11efa1480000054c5638";
        /**
         * tiktok_添加关注
         */
        public static final String TIKTOK_FOLLOW = "fec820e22d4111efbb090000054c5638";
    }
}

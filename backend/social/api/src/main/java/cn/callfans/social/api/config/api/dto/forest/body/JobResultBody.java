package cn.callfans.social.api.config.api.dto.forest.body;

import cn.callfans.commons.config.BaseEnum;
import cn.callfans.commons.core.domain.BaseDO;
import lombok.Data;

/**
 * @author lay
 * @描述：job 执行结果查询请求体
 * @创建人： Harman/Kardon
 * @创建时间：2024年05月10日 11:29
 * @Copyright (c) SH-GUYUAN-版权所有
 */
@Data
public class JobResultBody extends BaseDO {

    /**
     * 社交媒体操作类型
     */
    private String execute_type;
    /**
     * job id
     */
    private String job_id;


    /**
     * 社交媒体操作类型
     */
    public enum ExecuteType implements BaseEnum<String> {

        PUBLISH("发布"),
        LOGIN("登录"),
        SYNC("同步"),
        SET("设置"),

        ;

        private String content;
        ExecuteType(String content){
            this.content = content;
        }

        @Override
        public String getContent() {
            return content;
        }

        @Override
        public String getName() {
            return name();
        }

        @Override
        public String group() {
            return "EXECUTE_TYPE";
        }

        @Override
        public String getGroupContent() {
            return "社交媒体操作类型";
        }

        @Override
        public String getValue() {
            return name();
        }
    }

}

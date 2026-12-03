package cn.callfans.commons.core.domain.entity;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.Data;

import java.util.List;
@Data
public class SysUsers extends BaseEntity {

    private List<String> userIds;
    private String keyword;

    public SysUsers() {
    }

    public List<String> getUserIds() {
        return userIds;
    }

    public void setUserIds(List<String> userIds) {
        this.userIds = userIds;
    }

    public String getKeyword() {
        return keyword;
    }

    public void setKeyword(String keyword) {
        this.keyword = keyword;
    }

    public SysUsers(List<String> userIds, String keyword) {
        this.userIds = userIds;
        this.keyword = keyword;
    }

    @Override
    public String toString() {
        return "SysUsers{" +
                "userIds=" + userIds +
                ", keyword='" + keyword + '\'' +
                '}';
    }
}

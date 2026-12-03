package cn.callfans.social.api.config.api.vo.sso;

import cn.callfans.commons.core.domain.AjaxResult;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class SsoResponseVo<T> extends AjaxResult<T> {
    private boolean error;

    @Data
    @AllArgsConstructor
    @NoArgsConstructor
    public class Menu {
        private String createBy;
        private String createTime;
        private String updateBy;
        private String updateTime;
        private String remark;
        private Long menuId;
        private String menuName;
        private String parentName;
        private int parentId;
        private int orderNum;
        private String path;
        private String component;
        private String query;
        private String isFrame;
        private String isCache;
        private String menuType;
        private String visible;
        private String status;
        private String perms;
        private String icon;
        private int appId;
        private List<Menu> children;

    }
}





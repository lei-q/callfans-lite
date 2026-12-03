package cn.callfans.commons.aspectj;

import lombok.Data;

@Data
public class DataScopeParams {
    private String extendSql = "";
    private Boolean onlyMyself = false;

}

package cn.callfans.framework.config;

import lombok.Data;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * @author lay
 */
@Data
public class DictCategoteNonPreferred implements Serializable {
    private static final Long serialVersionUID = 1L;

    private String name;

    private String content;

    private String group;

    private String groupContent;

    private int layer;

    private int level;

    private String mark;

    private List<DictCategoteNonPreferred> children = new ArrayList<>();
}

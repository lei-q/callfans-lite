package cn.callfans.mobile.server.config.uitree;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * @author lay
 */
@Data
public class UiTreeNode {
    private String name;
    private Map<String, Object> config;
    private List<UiTreeNode> children = new ArrayList<>();
}

package cn.callfans.mobile.server.impl.forest.rlt;

import lombok.Data;

/**
 * @author lay
 */
@Data
public class ArtifactInfoRlt {
    private Long id;
    private Long project_id;
    private Long repository_id;
    private String digest;
    private String type;

}

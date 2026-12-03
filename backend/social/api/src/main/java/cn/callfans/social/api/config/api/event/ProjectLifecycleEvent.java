package cn.callfans.social.api.config.api.event;

import lombok.Getter;

@Getter
public class ProjectLifecycleEvent {

    public enum Type {
        FINISHED, DELETED
    }

    private final String projectId;
    private final Type type;

    public ProjectLifecycleEvent(String projectId, Type type) {
        this.projectId = projectId;
        this.type = type;
    }
}

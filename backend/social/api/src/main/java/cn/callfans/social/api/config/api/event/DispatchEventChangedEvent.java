package cn.callfans.social.api.config.api.event;

import lombok.Getter;

@Getter
public class DispatchEventChangedEvent {

    private final String projectId;
    private final Long eventId;

    public DispatchEventChangedEvent(String projectId, Long eventId) {
        this.projectId = projectId;
        this.eventId = eventId;
    }

    public DispatchEventChangedEvent(String projectId) {
        this(projectId, null);
    }
}

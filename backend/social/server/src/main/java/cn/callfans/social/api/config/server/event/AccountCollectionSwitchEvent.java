package cn.callfans.social.api.config.server.event;

import java.time.LocalDateTime;

public class AccountCollectionSwitchEvent {
    private final String accountId;
    private final Boolean isOpen;
    private final LocalDateTime timestamp;
    private final String programId;

    public AccountCollectionSwitchEvent(String accountId, Boolean isOpen, String programId) {
        this.accountId = accountId;
        this.isOpen = isOpen;
        this.timestamp = LocalDateTime.now();
        this.programId = programId;

    }

    public String getAccountId() {
        return accountId;
    }

    public Boolean getIsOpen() {
        return isOpen;
    }

    public LocalDateTime getTimestamp() {
        return timestamp;
    }

    public String getProgramId() {
        return programId;
    }
}
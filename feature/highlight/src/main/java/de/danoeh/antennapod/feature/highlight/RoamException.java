package de.danoeh.antennapod.feature.highlight;

import java.io.IOException;

class RoamException extends IOException {
    private final SyncResult result;
    private final int userMessage;

    RoamException(SyncResult result, int userMessage) {
        this(result, userMessage, null);
    }

    RoamException(SyncResult result, int userMessage, Throwable cause) {
        super("Roam request failed: " + result, cause);
        this.result = result;
        this.userMessage = userMessage;
    }

    SyncResult getResult() {
        return result;
    }

    int getUserMessage() {
        return userMessage;
    }
}

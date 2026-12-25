package de.danoeh.antennapod.feature.highlight;

import java.io.IOException;

class RoamException extends IOException {
    private final SyncResult result;

    RoamException(SyncResult result) {
        this(result, null);
    }

    RoamException(SyncResult result, Throwable cause) {
        super("Roam request failed: " + result, cause);
        this.result = result;
    }

    SyncResult getResult() {
        return result;
    }
}

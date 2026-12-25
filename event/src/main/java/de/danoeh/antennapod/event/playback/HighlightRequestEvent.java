package de.danoeh.antennapod.event.playback;

public class HighlightRequestEvent {
    public final long mediaId;
    public final int positionMs;

    public HighlightRequestEvent(long mediaId, int positionMs) {
        this.mediaId = mediaId;
        this.positionMs = positionMs;
    }
}

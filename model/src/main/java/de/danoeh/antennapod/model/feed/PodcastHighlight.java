package de.danoeh.antennapod.model.feed;

public class PodcastHighlight {
    public static final int SYNC_PENDING = 0;
    public static final int SYNC_SYNCED = 1;
    public static final int SYNC_ERROR = -1;
    public static final int SYNC_NOT_REQUESTED = 2;
    public static final int TEXT_READY = 0;
    public static final int TEXT_PENDING = 1;
    public static final int TEXT_IN_PROGRESS = 2;
    public static final int TEXT_FAILED = -1;
    public static final int TEXT_NO_MODEL = -2;
    public static final int TEXT_NOT_DOWNLOADED = -3;
    public static final int TEXT_NO_SPEECH = -4;
    public static final int START_POSITION_UNKNOWN = -1;
    private static final int FALLBACK_LOOKBACK_SEC = 60;

    private long id;
    private final long feedItemId;
    private final String podcastName;
    private final String episodeTitle;
    private final String episodeUrl;
    private final String coverImageUrl;
    private String text;
    private String note;
    private final int positionSec;
    private final long capturedAt;
    private long readwiseId;
    private int startPositionSec = START_POSITION_UNKNOWN;
    private int textStatus = TEXT_READY;
    private String roamBlock;
    private int syncedReadwise;
    private int syncedRoam;
    private boolean starred = false;
    private boolean textEdited = false;

    public PodcastHighlight(long feedItemId, String podcastName, String episodeTitle,
            String episodeUrl, String coverImageUrl, String text, String note,
            int positionSec, long capturedAt) {
        this.feedItemId = feedItemId;
        this.podcastName = podcastName;
        this.episodeTitle = episodeTitle;
        this.episodeUrl = episodeUrl;
        this.coverImageUrl = coverImageUrl;
        this.text = text;
        this.note = note;
        this.positionSec = positionSec;
        this.capturedAt = capturedAt;
        this.syncedReadwise = SYNC_NOT_REQUESTED;
        this.syncedRoam = SYNC_NOT_REQUESTED;
    }

    public long getId() {
        return id;
    }

    public void setId(long id) {
        this.id = id;
    }

    public long getFeedItemId() {
        return feedItemId;
    }

    public String getPodcastName() {
        return podcastName;
    }

    public String getEpisodeTitle() {
        return episodeTitle;
    }

    public String getEpisodeUrl() {
        return episodeUrl;
    }

    public String getCoverImageUrl() {
        return coverImageUrl;
    }

    public String getText() {
        return text;
    }

    public void setText(String text) {
        this.text = text;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }

    public int getPositionSec() {
        return positionSec;
    }

    public long getCapturedAt() {
        return capturedAt;
    }

    public int getSyncedReadwise() {
        return syncedReadwise;
    }

    public void setSyncedReadwise(int syncedReadwise) {
        this.syncedReadwise = syncedReadwise;
    }

    public int getSyncedRoam() {
        return syncedRoam;
    }

    public void setSyncedRoam(int syncedRoam) {
        this.syncedRoam = syncedRoam;
    }

    public long getReadwiseId() {
        return readwiseId;
    }

    public void setReadwiseId(long readwiseId) {
        this.readwiseId = readwiseId;
    }

    public int getTextStatus() {
        return textStatus;
    }

    public void setTextStatus(int textStatus) {
        this.textStatus = textStatus;
    }

    public boolean isStarred() {
        return starred;
    }

    public void setStarred(boolean starred) {
        this.starred = starred;
    }

    public boolean isTextEdited() {
        return textEdited;
    }

    public void setTextEdited(boolean textEdited) {
        this.textEdited = textEdited;
    }

    public String getRoamBlock() {
        return roamBlock;
    }

    public void setRoamBlock(String roamBlock) {
        this.roamBlock = roamBlock;
    }

    public int getStartPositionSec() {
        return startPositionSec;
    }

    public void setStartPositionSec(int startPositionSec) {
        this.startPositionSec = startPositionSec;
    }

    public int getDisplayPositionSec() {
        return startPositionSec == START_POSITION_UNKNOWN ? positionSec : startPositionSec;
    }

    public int getPlaybackPositionSec() {
        return startPositionSec == START_POSITION_UNKNOWN
                ? Math.max(0, positionSec - FALLBACK_LOOKBACK_SEC) : startPositionSec;
    }
}

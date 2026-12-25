package de.danoeh.antennapod.feature.highlight;

import androidx.annotation.Nullable;

import de.danoeh.antennapod.model.feed.PodcastHighlight;
import de.danoeh.antennapod.storage.database.DBReader;
import de.danoeh.antennapod.storage.database.DBWriter;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.ExecutionException;

class HighlightSyncer {
    private final ReadwiseSyncService readwise;
    private final RoamService roam;
    private final Set<Integer> failureMessages = new LinkedHashSet<>();
    private boolean retryNeeded = false;
    private boolean readwiseReachable;
    private boolean roamReachable;

    HighlightSyncer(@Nullable ReadwiseSyncService readwise, @Nullable RoamService roam) {
        this.readwise = readwise;
        this.roam = roam;
        readwiseReachable = readwise != null;
        roamReachable = roam != null;
    }

    void syncPending() throws ExecutionException, InterruptedException {
        for (PodcastHighlight highlight : DBReader.getPodcastHighlights()) {
            if (highlight.getTextStatus() != PodcastHighlight.TEXT_READY) {
                continue;
            }
            if (readwiseReachable && highlight.getSyncedReadwise() == PodcastHighlight.SYNC_PENDING) {
                readwiseReachable = syncToReadwise(highlight);
            }
            if (roamReachable && highlight.getSyncedRoam() == PodcastHighlight.SYNC_PENDING
                    && roam.canSync(highlight)) {
                roamReachable = roam.canUpdate() ? updateInRoam(highlight) : appendToRoam(highlight);
            }
        }
    }

    void deleteRequested() throws ExecutionException, InterruptedException {
        for (PodcastHighlight highlight : DBReader.getPodcastHighlightsToDelete()) {
            boolean readwiseFinished = deleteFromReadwise(highlight);
            boolean roamFinished = deleteFromRoam(highlight);
            if (readwiseFinished && roamFinished) {
                DBWriter.deletePodcastHighlight(highlight.getId()).get();
            }
        }
    }

    boolean isRetryNeeded() {
        return retryNeeded;
    }

    Set<Integer> getFailureMessages() {
        return failureMessages;
    }

    private boolean deleteFromReadwise(PodcastHighlight highlight) throws ExecutionException, InterruptedException {
        if (highlight.getSyncedReadwise() == PodcastHighlight.SYNC_NOT_REQUESTED) {
            return true;
        }
        if (highlight.getReadwiseId() != 0) {
            if (!readwiseReachable) {
                return false;
            }
            SyncResult result = readwise.deleteHighlight(highlight);
            readwiseReachable = handleDeletionResult(result, R.string.readwise_token_invalid_dialog,
                    R.string.highlight_delete_readwise_failed_toast);
            if (!readwiseReachable) {
                return false;
            }
        }
        DBWriter.updatePodcastHighlightSyncStatus(highlight.getId(), PodcastHighlight.SYNC_NOT_REQUESTED).get();
        return true;
    }

    private boolean deleteFromRoam(PodcastHighlight highlight) throws ExecutionException, InterruptedException {
        if (highlight.getSyncedRoam() == PodcastHighlight.SYNC_NOT_REQUESTED) {
            return true;
        }
        if (highlight.getRoamBlock() != null) {
            if (!roamReachable || !roam.canUpdate() || !roam.canSync(highlight)) {
                return false;
            }
            SyncResult result = roam.deleteHighlight(highlight);
            roamReachable = handleDeletionResult(result, R.string.roam_token_invalid_dialog,
                    R.string.highlight_delete_roam_failed_toast);
            if (!roamReachable) {
                return false;
            }
        }
        DBWriter.updatePodcastHighlightRoamSyncStatus(highlight.getId(), PodcastHighlight.SYNC_NOT_REQUESTED).get();
        return true;
    }

    private boolean handleDeletionResult(SyncResult result, int accessDeniedMessage, int rejectedMessage) {
        if (result == SyncResult.RETRY) {
            retryNeeded = true;
            return false;
        } else if (result == SyncResult.ACCESS_DENIED) {
            failureMessages.add(accessDeniedMessage);
            return false;
        } else if (result != SyncResult.SUCCESS) {
            failureMessages.add(rejectedMessage);
        }
        return true;
    }

    private boolean syncToReadwise(PodcastHighlight highlight) throws ExecutionException, InterruptedException {
        SyncResult result = readwise.syncHighlight(highlight);
        if (result == SyncResult.SUCCESS) {
            DBWriter.setPodcastHighlightReadwiseSyncedIfUnchanged(highlight).get();
        } else if (result == SyncResult.RETRY) {
            retryNeeded = true;
        } else if (result == SyncResult.ACCESS_DENIED) {
            failureMessages.add(R.string.readwise_token_invalid_dialog);
        } else {
            DBWriter.updatePodcastHighlightSyncStatus(highlight.getId(), PodcastHighlight.SYNC_ERROR).get();
            failureMessages.add(R.string.capture_error_toast);
        }
        return result != SyncResult.RETRY && result != SyncResult.ACCESS_DENIED;
    }

    private boolean updateInRoam(PodcastHighlight highlight) throws ExecutionException, InterruptedException {
        if (highlight.getRoamBlock() == null) {
            highlight.setRoamBlock(roam.createBlockReference());
            DBWriter.setPodcastHighlightRoamBlock(highlight.getId(), highlight.getRoamBlock()).get();
        }
        SyncResult result = roam.syncHighlight(highlight);
        if (result == SyncResult.SUCCESS) {
            DBWriter.setPodcastHighlightRoamSyncedIfUnchanged(highlight).get();
        } else if (result == SyncResult.RETRY) {
            retryNeeded = true;
        } else if (result == SyncResult.ACCESS_DENIED) {
            failureMessages.add(R.string.roam_token_invalid_dialog);
        } else {
            DBWriter.updatePodcastHighlightRoamSyncStatus(highlight.getId(), PodcastHighlight.SYNC_ERROR).get();
            failureMessages.add(R.string.capture_error_roam_toast);
        }
        return result != SyncResult.RETRY && result != SyncResult.ACCESS_DENIED;
    }

    private boolean appendToRoam(PodcastHighlight highlight) throws ExecutionException, InterruptedException {
        DBWriter.updatePodcastHighlightRoamSyncStatus(highlight.getId(), PodcastHighlight.SYNC_ERROR).get();
        SyncResult result = roam.syncHighlight(highlight);
        if (result == SyncResult.SUCCESS) {
            DBWriter.updatePodcastHighlightRoamSyncStatus(highlight.getId(), PodcastHighlight.SYNC_SYNCED).get();
        } else if (result == SyncResult.RETRY || result == SyncResult.ACCESS_DENIED) {
            DBWriter.updatePodcastHighlightRoamSyncStatus(highlight.getId(), PodcastHighlight.SYNC_PENDING).get();
            if (result == SyncResult.RETRY) {
                retryNeeded = true;
            } else {
                failureMessages.add(R.string.roam_token_invalid_dialog);
            }
        } else {
            failureMessages.add(result == SyncResult.UNKNOWN
                    ? R.string.roam_result_unknown_toast : R.string.capture_error_roam_toast);
        }
        return result != SyncResult.RETRY && result != SyncResult.ACCESS_DENIED;
    }
}

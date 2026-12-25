package de.danoeh.antennapod.feature.highlight;

import android.util.Log;

import de.danoeh.antennapod.model.feed.FeedItem;
import de.danoeh.antennapod.model.feed.FeedMedia;
import de.danoeh.antennapod.model.feed.PodcastHighlight;
import de.danoeh.antennapod.storage.database.DBWriter;

import java.util.concurrent.ExecutionException;

abstract class HighlightStorage {
    private static final String TAG = "HighlightStorage";

    static PodcastHighlight create(FeedItem feedItem, String text, String note, int positionSec, int lookbackSec) {
        FeedMedia media = feedItem.getMedia();
        String podcastName = feedItem.getFeed() != null ? feedItem.getFeed().getTitle() : null;
        String episodeUrl = media != null ? media.getDownloadUrl() : null;
        String imageLocation = feedItem.getImageLocation();
        String coverImageUrl = (imageLocation != null && imageLocation.startsWith("http"))
                ? imageLocation : null;
        PodcastHighlight highlight = new PodcastHighlight(
                feedItem.getId(), podcastName, feedItem.getTitle(), episodeUrl,
                coverImageUrl, text, note, positionSec, System.currentTimeMillis());
        highlight.setStartPositionSec(Math.max(0, positionSec - lookbackSec));
        return highlight;
    }

    static void requestSync(PodcastHighlight highlight, boolean readwise, boolean roam) {
        highlight.setSyncedReadwise(readwise ? PodcastHighlight.SYNC_PENDING : PodcastHighlight.SYNC_NOT_REQUESTED);
        highlight.setSyncedRoam(roam ? PodcastHighlight.SYNC_PENDING : PodcastHighlight.SYNC_NOT_REQUESTED);
    }

    static boolean save(PodcastHighlight highlight) {
        try {
            DBWriter.savePodcastHighlight(highlight).get();
            return highlight.getId() > 0;
        } catch (ExecutionException | InterruptedException e) {
            Log.e(TAG, "Saving highlight failed", e);
            return false;
        }
    }
}

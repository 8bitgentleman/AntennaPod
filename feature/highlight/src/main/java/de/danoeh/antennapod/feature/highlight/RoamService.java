package de.danoeh.antennapod.feature.highlight;

import de.danoeh.antennapod.model.feed.PodcastHighlight;

interface RoamService {
    SyncResult syncHighlight(PodcastHighlight highlight);

    SyncResult deleteHighlight(PodcastHighlight highlight);

    boolean canSync(PodcastHighlight highlight);

    boolean canUpdate();

    String createBlockReference();
}

package de.danoeh.antennapod.feature.highlight;

import de.danoeh.antennapod.model.feed.PodcastHighlight;

interface RoamService {
    SyncResult syncHighlight(PodcastHighlight highlight);

    boolean canUpdate();

    String createBlockReference();

    int getAccessDeniedMessage();
}

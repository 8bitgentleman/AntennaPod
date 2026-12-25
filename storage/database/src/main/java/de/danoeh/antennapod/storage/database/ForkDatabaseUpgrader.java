package de.danoeh.antennapod.storage.database;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import de.danoeh.antennapod.model.feed.FeedPreferences;
import de.danoeh.antennapod.model.feed.PodcastHighlight;

class ForkDatabaseUpgrader {
    private static final int FORK_VERSION_FACTOR = 100;
    private static final int FORK_REVISION = 4;
    private static final int LOWEST_FORK_VERSION = 100000000;
    private static final int FIRST_LEGACY_FORK_VERSION = 3120000;
    private static final int LAST_LEGACY_FORK_VERSION = 3140000;
    private static final int LEGACY_FORK_UPSTREAM_VERSION = 3110000;

    static int toForkVersion(int upstreamVersion) {
        return upstreamVersion * FORK_VERSION_FACTOR + FORK_REVISION;
    }

    static void create(SQLiteDatabase db) {
        ensureForkSchema(db);
    }

    static void upgrade(SQLiteDatabase db, int oldVersion) {
        DBUpgrader.upgrade(db, getUpstreamVersion(db, oldVersion), PodDBAdapter.UPSTREAM_VERSION);
        ensureForkSchema(db);
    }

    private static int getUpstreamVersion(SQLiteDatabase db, int version) {
        if (version >= LOWEST_FORK_VERSION) {
            return version / FORK_VERSION_FACTOR;
        } else if (version >= FIRST_LEGACY_FORK_VERSION && version <= LAST_LEGACY_FORK_VERSION
                && hasColumn(db, PodDBAdapter.TABLE_NAME_PODCAST_HIGHLIGHTS, PodDBAdapter.KEY_ID)) {
            return LEGACY_FORK_UPSTREAM_VERSION;
        }
        return version;
    }

    private static void ensureForkSchema(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS " + PodDBAdapter.TABLE_NAME_PODCAST_HIGHLIGHTS + " ("
                + PodDBAdapter.KEY_ID + " INTEGER PRIMARY KEY AUTOINCREMENT,"
                + PodDBAdapter.KEY_HIGHLIGHT_FEED_ITEM_ID + " INTEGER NOT NULL,"
                + PodDBAdapter.KEY_PODCAST_NAME + " TEXT,"
                + PodDBAdapter.KEY_EPISODE_TITLE + " TEXT,"
                + PodDBAdapter.KEY_EPISODE_URL + " TEXT,"
                + PodDBAdapter.KEY_HIGHLIGHT_IMAGE_URL + " TEXT,"
                + PodDBAdapter.KEY_HIGHLIGHT_TEXT + " TEXT NOT NULL,"
                + PodDBAdapter.KEY_HIGHLIGHT_NOTE + " TEXT,"
                + PodDBAdapter.KEY_POSITION_SEC + " INTEGER NOT NULL,"
                + PodDBAdapter.KEY_CAPTURED_AT + " INTEGER NOT NULL,"
                + PodDBAdapter.KEY_SYNCED_READWISE + " INTEGER DEFAULT 0)");
        addColumnIfMissing(db, PodDBAdapter.TABLE_NAME_FEEDS, PodDBAdapter.KEY_FEED_PRIORITY,
                "INTEGER DEFAULT " + FeedPreferences.DEFAULT_PRIORITY);
        addColumnIfMissing(db, PodDBAdapter.TABLE_NAME_PODCAST_HIGHLIGHTS, PodDBAdapter.KEY_SYNCED_ROAM,
                "INTEGER DEFAULT 0");
        addColumnIfMissing(db, PodDBAdapter.TABLE_NAME_PODCAST_HIGHLIGHTS, PodDBAdapter.KEY_READWISE_ID,
                "INTEGER DEFAULT 0");
        addColumnIfMissing(db, PodDBAdapter.TABLE_NAME_PODCAST_HIGHLIGHTS, PodDBAdapter.KEY_TEXT_STATUS,
                "INTEGER DEFAULT " + PodcastHighlight.TEXT_READY);
        addColumnIfMissing(db, PodDBAdapter.TABLE_NAME_PODCAST_HIGHLIGHTS, PodDBAdapter.KEY_ROAM_BLOCK, "TEXT");
        addColumnIfMissing(db, PodDBAdapter.TABLE_NAME_PODCAST_HIGHLIGHTS, PodDBAdapter.KEY_STARRED,
                "INTEGER DEFAULT 0");
        addColumnIfMissing(db, PodDBAdapter.TABLE_NAME_PODCAST_HIGHLIGHTS, PodDBAdapter.KEY_TEXT_EDITED,
                "INTEGER DEFAULT 1");
        addColumnIfMissing(db, PodDBAdapter.TABLE_NAME_PODCAST_HIGHLIGHTS, PodDBAdapter.KEY_DELETION_REQUESTED,
                "INTEGER DEFAULT 0");
        if (addColumnIfMissing(db, PodDBAdapter.TABLE_NAME_PODCAST_HIGHLIGHTS, PodDBAdapter.KEY_START_POSITION_SEC,
                "INTEGER DEFAULT " + PodcastHighlight.START_POSITION_UNKNOWN)) {
            migrateLegacySyncStatus(db);
        }
    }

    private static void migrateLegacySyncStatus(SQLiteDatabase db) {
        db.execSQL("UPDATE " + PodDBAdapter.TABLE_NAME_PODCAST_HIGHLIGHTS
                + " SET " + PodDBAdapter.KEY_SYNCED_READWISE + "=" + PodcastHighlight.SYNC_NOT_REQUESTED
                + " WHERE " + PodDBAdapter.KEY_SYNCED_READWISE + "=" + PodcastHighlight.SYNC_PENDING
                + " AND " + PodDBAdapter.KEY_SYNCED_ROAM + "!=" + PodcastHighlight.SYNC_PENDING);
        db.execSQL("UPDATE " + PodDBAdapter.TABLE_NAME_PODCAST_HIGHLIGHTS
                + " SET " + PodDBAdapter.KEY_SYNCED_READWISE + "=" + PodcastHighlight.SYNC_PENDING
                + " WHERE " + PodDBAdapter.KEY_SYNCED_READWISE + "=" + PodcastHighlight.SYNC_ERROR);
        db.execSQL("UPDATE " + PodDBAdapter.TABLE_NAME_PODCAST_HIGHLIGHTS
                + " SET " + PodDBAdapter.KEY_SYNCED_ROAM + "=" + PodcastHighlight.SYNC_NOT_REQUESTED
                + " WHERE " + PodDBAdapter.KEY_SYNCED_ROAM + "=" + PodcastHighlight.SYNC_PENDING);
    }

    private static boolean addColumnIfMissing(SQLiteDatabase db, String table, String column, String definition) {
        if (hasColumn(db, table, column)) {
            return false;
        }
        db.execSQL("ALTER TABLE " + table + " ADD COLUMN " + column + " " + definition);
        return true;
    }

    private static boolean hasColumn(SQLiteDatabase db, String table, String column) {
        try (Cursor cursor = db.rawQuery("PRAGMA table_info(" + table + ")", null)) {
            int nameIndex = cursor.getColumnIndexOrThrow("name");
            while (cursor.moveToNext()) {
                if (column.equals(cursor.getString(nameIndex))) {
                    return true;
                }
            }
            return false;
        }
    }
}

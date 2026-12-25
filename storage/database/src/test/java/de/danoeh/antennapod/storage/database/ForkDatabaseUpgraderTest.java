package de.danoeh.antennapod.storage.database;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import androidx.test.platform.app.InstrumentationRegistry;

import de.danoeh.antennapod.model.feed.PodcastHighlight;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.util.Arrays;
import java.util.List;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
public class ForkDatabaseUpgraderTest {
    private static final List<String> TABLES = Arrays.asList(PodDBAdapter.TABLE_NAME_FEEDS,
            PodDBAdapter.TABLE_NAME_FEED_ITEMS, PodDBAdapter.TABLE_NAME_PODCAST_HIGHLIGHTS);
    private Context context;

    @Before
    public void setUp() {
        context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        PodDBAdapter.init(context);
        PodDBAdapter.tearDownTests();
        context.deleteDatabase(PodDBAdapter.DATABASE_NAME);
    }

    @After
    public void tearDown() {
        PodDBAdapter.tearDownTests();
    }

    @Test
    public void testUpgradeFromEveryPreviousVersionMatchesFreshInstall() {
        String freshSchema = openAndDescribe();
        for (int version : new int[]{3110000, 3120000, 3130000, 3140000}) {
            createPreviousDatabase(version);
            assertEquals("From version " + version, freshSchema, openAndDescribe());
        }
    }

    @Test
    public void testUpgradeFromPreviousForkRevision() throws Exception {
        String freshSchema = openAndDescribe();
        PodDBAdapter.getInstance();
        DBWriter.savePodcastHighlight(createHighlight()).get();
        PodDBAdapter.tearDownTests();
        try (SQLiteDatabase db = openRaw()) {
            dropRevision4Columns(db);
            db.setVersion(PodDBAdapter.VERSION - 1);
        }
        assertEquals(freshSchema, openAndDescribe());
        PodcastHighlight highlight = DBReader.getPodcastHighlights().get(0);
        assertTrue(highlight.isTextEdited());
        assertFalse(highlight.isStarred());
    }

    @Test
    public void testHighlightsSurviveUpgrade() {
        createPreviousDatabase(3140000);
        try (SQLiteDatabase db = openRaw()) {
            insertLegacyHighlight(db, 1, PodcastHighlight.SYNC_PENDING, PodcastHighlight.SYNC_SYNCED);
            insertLegacyHighlight(db, 2, PodcastHighlight.SYNC_SYNCED, PodcastHighlight.SYNC_PENDING);
            insertLegacyHighlight(db, 3, PodcastHighlight.SYNC_ERROR, PodcastHighlight.SYNC_PENDING);
            insertLegacyHighlight(db, 4, PodcastHighlight.SYNC_PENDING, PodcastHighlight.SYNC_ERROR);
            insertLegacyHighlight(db, 5, PodcastHighlight.SYNC_PENDING, PodcastHighlight.SYNC_PENDING);
        }

        assertEquals(5, DBReader.getPodcastHighlights().size());
        assertStatus(1, PodcastHighlight.SYNC_NOT_REQUESTED, PodcastHighlight.SYNC_SYNCED);
        assertStatus(2, PodcastHighlight.SYNC_SYNCED, PodcastHighlight.SYNC_NOT_REQUESTED);
        assertStatus(3, PodcastHighlight.SYNC_PENDING, PodcastHighlight.SYNC_NOT_REQUESTED);
        assertStatus(4, PodcastHighlight.SYNC_NOT_REQUESTED, PodcastHighlight.SYNC_ERROR);
        assertStatus(5, PodcastHighlight.SYNC_PENDING, PodcastHighlight.SYNC_NOT_REQUESTED);
        PodcastHighlight highlight = DBReader.getPodcastHighlight(1);
        assertEquals("text", highlight.getText());
        assertEquals(100, highlight.getDisplayPositionSec());
        assertEquals(40, highlight.getPlaybackPositionSec());
    }

    @Test
    public void testReopeningDoesNotRepeatMigration() throws Exception {
        PodDBAdapter.getInstance();
        PodcastHighlight highlight = createHighlight();
        highlight.setSyncedRoam(PodcastHighlight.SYNC_PENDING);
        DBWriter.savePodcastHighlight(highlight).get();
        PodDBAdapter.tearDownTests();
        PodDBAdapter.getInstance();
        assertStatus(highlight.getId(), PodcastHighlight.SYNC_NOT_REQUESTED, PodcastHighlight.SYNC_PENDING);
    }

    @Test
    public void testVersionIsHigherThanInstalledForkVersion() {
        assertTrue(PodDBAdapter.VERSION > 3140000);
        assertEquals(PodDBAdapter.UPSTREAM_VERSION, PodDBAdapter.VERSION / 100);
    }

    @Test
    public void testEditKeepsRoamStatusAndRequeuesReadwise() throws Exception {
        PodcastHighlight highlight = createHighlight();
        highlight.setSyncedReadwise(PodcastHighlight.SYNC_SYNCED);
        highlight.setSyncedRoam(PodcastHighlight.SYNC_SYNCED);
        DBWriter.savePodcastHighlight(highlight).get();
        DBWriter.updatePodcastHighlightTextAndNote(highlight.getId(), "edited", "").get();
        assertEquals("edited", DBReader.getPodcastHighlight(highlight.getId()).getText());
        assertStatus(highlight.getId(), PodcastHighlight.SYNC_PENDING, PodcastHighlight.SYNC_SYNCED);
    }

    @Test
    public void testEditRequeuesRoamWhenBlockIsKnown() throws Exception {
        PodcastHighlight highlight = createHighlight();
        highlight.setSyncedRoam(PodcastHighlight.SYNC_SYNCED);
        highlight.setRoamBlock("graph/uid");
        DBWriter.savePodcastHighlight(highlight).get();
        DBWriter.updatePodcastHighlightTextAndNote(highlight.getId(), "edited", "").get();
        assertStatus(highlight.getId(), PodcastHighlight.SYNC_NOT_REQUESTED, PodcastHighlight.SYNC_PENDING);
        DBWriter.setPodcastHighlightRoamSyncedIfUnchanged(highlight).get();
        assertStatus(highlight.getId(), PodcastHighlight.SYNC_NOT_REQUESTED, PodcastHighlight.SYNC_PENDING);
        DBWriter.setPodcastHighlightRoamSyncedIfUnchanged(
                DBReader.getPodcastHighlight(highlight.getId())).get();
        assertStatus(highlight.getId(), PodcastHighlight.SYNC_NOT_REQUESTED, PodcastHighlight.SYNC_SYNCED);
    }

    @Test
    public void testEditDuringReadwiseSyncStaysPending() throws Exception {
        PodcastHighlight highlight = createHighlight();
        highlight.setSyncedReadwise(PodcastHighlight.SYNC_PENDING);
        DBWriter.savePodcastHighlight(highlight).get();
        DBWriter.updatePodcastHighlightTextAndNote(highlight.getId(), "edited", null).get();
        highlight.setReadwiseId(1337);
        DBWriter.setPodcastHighlightReadwiseSyncedIfUnchanged(highlight).get();
        assertEquals(1337, DBReader.getPodcastHighlight(highlight.getId()).getReadwiseId());
        assertStatus(highlight.getId(), PodcastHighlight.SYNC_PENDING, PodcastHighlight.SYNC_NOT_REQUESTED);

        DBWriter.setPodcastHighlightReadwiseSyncedIfUnchanged(
                DBReader.getPodcastHighlight(highlight.getId())).get();
        assertStatus(highlight.getId(), PodcastHighlight.SYNC_SYNCED, PodcastHighlight.SYNC_NOT_REQUESTED);
    }

    @Test
    public void testChangedPassageReplacesTextAndIsSentAgain() throws Exception {
        PodcastHighlight highlight = createHighlight();
        highlight.setStartPositionSec(40);
        highlight.setSyncedReadwise(PodcastHighlight.SYNC_SYNCED);
        DBWriter.savePodcastHighlight(highlight).get();
        DBWriter.updatePodcastHighlightTextAndNote(highlight.getId(), "text", "note").get();
        assertFalse(DBReader.getPodcastHighlight(highlight.getId()).isTextEdited());
        DBWriter.updatePodcastHighlightTextAndNote(highlight.getId(), "typed", "note").get();
        assertTrue(DBReader.getPodcastHighlight(highlight.getId()).isTextEdited());

        DBWriter.updatePodcastHighlightPassage(highlight.getId(), 50, 90, "words").get();
        PodcastHighlight changed = DBReader.getPodcastHighlight(highlight.getId());
        assertEquals("words", changed.getText());
        assertEquals("note", changed.getNote());
        assertEquals(50, changed.getDisplayPositionSec());
        assertEquals(90, changed.getPositionSec());
        assertFalse(changed.isTextEdited());
        assertStatus(highlight.getId(), PodcastHighlight.SYNC_PENDING, PodcastHighlight.SYNC_NOT_REQUESTED);
    }

    @Test
    public void testRequestedDeletionHidesHighlight() throws Exception {
        PodcastHighlight highlight = createHighlight();
        highlight.setSyncedReadwise(PodcastHighlight.SYNC_SYNCED);
        highlight.setSyncedRoam(PodcastHighlight.SYNC_SYNCED);
        DBWriter.savePodcastHighlight(highlight).get();
        DBWriter.setPodcastHighlightStarred(highlight.getId(), true).get();
        assertTrue(DBReader.getPodcastHighlights().get(0).isStarred());
        DBWriter.requestPodcastHighlightDeletion(highlight.getId(), true, false).get();
        assertTrue(DBReader.getPodcastHighlights().isEmpty());
        assertEquals(1, DBReader.getPodcastHighlightsToDelete().size());
        assertStatus(highlight.getId(), PodcastHighlight.SYNC_SYNCED, PodcastHighlight.SYNC_NOT_REQUESTED);
        DBWriter.setPodcastHighlightRoamSyncedIfUnchanged(highlight).get();
        assertStatus(highlight.getId(), PodcastHighlight.SYNC_SYNCED, PodcastHighlight.SYNC_NOT_REQUESTED);
    }

    private PodcastHighlight createHighlight() {
        return new PodcastHighlight(1, "podcast", "episode", "url", null, "text", null, 100, 1);
    }

    private void createPreviousDatabase(int version) {
        PodDBAdapter.tearDownTests();
        context.deleteDatabase(PodDBAdapter.DATABASE_NAME);
        PodDBAdapter.getInstance();
        PodDBAdapter.tearDownTests();
        try (SQLiteDatabase db = openRaw()) {
            String highlights = "ALTER TABLE " + PodDBAdapter.TABLE_NAME_PODCAST_HIGHLIGHTS + " DROP COLUMN ";
            db.execSQL(highlights + PodDBAdapter.KEY_START_POSITION_SEC);
            db.execSQL(highlights + PodDBAdapter.KEY_READWISE_ID);
            db.execSQL(highlights + PodDBAdapter.KEY_TEXT_STATUS);
            db.execSQL(highlights + PodDBAdapter.KEY_ROAM_BLOCK);
            dropRevision4Columns(db);
            if (version < 3140000) {
                db.execSQL(highlights + PodDBAdapter.KEY_SYNCED_ROAM);
            }
            if (version < 3130000) {
                db.execSQL("ALTER TABLE " + PodDBAdapter.TABLE_NAME_FEEDS
                        + " DROP COLUMN " + PodDBAdapter.KEY_FEED_PRIORITY);
            }
            if (version < 3120000) {
                db.execSQL("DROP TABLE " + PodDBAdapter.TABLE_NAME_PODCAST_HIGHLIGHTS);
            }
            db.setVersion(version);
        }
    }

    private static void dropRevision4Columns(SQLiteDatabase db) {
        String highlights = "ALTER TABLE " + PodDBAdapter.TABLE_NAME_PODCAST_HIGHLIGHTS + " DROP COLUMN ";
        db.execSQL(highlights + PodDBAdapter.KEY_STARRED);
        db.execSQL(highlights + PodDBAdapter.KEY_TEXT_EDITED);
        db.execSQL(highlights + PodDBAdapter.KEY_DELETION_REQUESTED);
    }

    private SQLiteDatabase openRaw() {
        return SQLiteDatabase.openDatabase(context.getDatabasePath(PodDBAdapter.DATABASE_NAME).getPath(),
                null, SQLiteDatabase.OPEN_READWRITE);
    }

    private String openAndDescribe() {
        PodDBAdapter.tearDownTests();
        PodDBAdapter.getInstance();
        PodDBAdapter.tearDownTests();
        StringBuilder schema = new StringBuilder();
        try (SQLiteDatabase db = openRaw()) {
            schema.append(db.getVersion());
            for (String table : TABLES) {
                TreeSet<String> columns = new TreeSet<>();
                try (Cursor cursor = db.rawQuery("PRAGMA table_info(" + table + ")", null)) {
                    while (cursor.moveToNext()) {
                        columns.add(cursor.getString(1) + " " + cursor.getString(2) + " " + cursor.getString(4));
                    }
                }
                schema.append('\n').append(table).append(columns);
            }
        }
        return schema.toString();
    }

    private void insertLegacyHighlight(SQLiteDatabase db, long id, int readwise, int roam) {
        ContentValues values = new ContentValues();
        values.put(PodDBAdapter.KEY_ID, id);
        values.put(PodDBAdapter.KEY_HIGHLIGHT_FEED_ITEM_ID, 1);
        values.put(PodDBAdapter.KEY_HIGHLIGHT_TEXT, "text");
        values.put(PodDBAdapter.KEY_POSITION_SEC, 100);
        values.put(PodDBAdapter.KEY_CAPTURED_AT, 1);
        values.put(PodDBAdapter.KEY_SYNCED_READWISE, readwise);
        values.put(PodDBAdapter.KEY_SYNCED_ROAM, roam);
        db.insertOrThrow(PodDBAdapter.TABLE_NAME_PODCAST_HIGHLIGHTS, null, values);
    }

    private void assertStatus(long id, int readwise, int roam) {
        PodcastHighlight highlight = DBReader.getPodcastHighlight(id);
        assertEquals(readwise, highlight.getSyncedReadwise());
        assertEquals(roam, highlight.getSyncedRoam());
    }
}

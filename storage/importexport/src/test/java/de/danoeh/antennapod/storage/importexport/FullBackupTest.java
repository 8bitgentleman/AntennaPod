package de.danoeh.antennapod.storage.importexport;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.test.core.app.ApplicationProvider;

import de.danoeh.antennapod.model.feed.PodcastHighlight;
import de.danoeh.antennapod.storage.database.DBReader;
import de.danoeh.antennapod.storage.database.PodDBAdapter;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
public class FullBackupTest {
    private Context context;

    @Before
    public void setUp() {
        context = ApplicationProvider.getApplicationContext();
        PodDBAdapter.init(context);
        PodDBAdapter.deleteDatabase();
        insertHighlight("before backup");
    }

    @After
    public void tearDown() {
        PodDBAdapter.tearDownTests();
    }

    @Test
    public void testRestoresDatabaseAndSettingsOfAllTypes() throws IOException {
        getDefaultPreferences().edit()
                .putString("prefTheme", "1")
                .putBoolean("prefBottomNavigation", true)
                .putInt("prefFastForwardSecs", 45)
                .putFloat("prefSomeFloat", 1.1f)
                .putLong("prefFirstSubscriptionTime", 12345678901L)
                .putStringSet("prefMobileUpdateTypes", new HashSet<>(Arrays.asList("images", "sync")))
                .commit();
        getPreferences("SwipeActionsPrefs").edit().putString("PrefSwipeActionsQueue", "a,b").commit();
        byte[] backup = save();

        PodDBAdapter.deleteDatabase();
        insertHighlight("after backup");
        getDefaultPreferences().edit().clear().putString("prefAddedLater", "x").commit();
        getPreferences("SwipeActionsPrefs").edit().clear().commit();
        FullBackup.restore(new ByteArrayInputStream(backup), context);
        reopenDatabase();

        assertEquals(1, DBReader.getPodcastHighlights().size());
        assertEquals("before backup", DBReader.getPodcastHighlights().get(0).getText());
        SharedPreferences preferences = getDefaultPreferences();
        assertEquals("1", preferences.getString("prefTheme", null));
        assertTrue(preferences.getBoolean("prefBottomNavigation", false));
        assertEquals(45, preferences.getInt("prefFastForwardSecs", 0));
        assertEquals(1.1f, preferences.getFloat("prefSomeFloat", 0), 0);
        assertEquals(12345678901L, preferences.getLong("prefFirstSubscriptionTime", 0));
        assertEquals(new HashSet<>(Arrays.asList("images", "sync")),
                preferences.getStringSet("prefMobileUpdateTypes", Collections.emptySet()));
        assertFalse(preferences.contains("prefAddedLater"));
        assertEquals("a,b", getPreferences("SwipeActionsPrefs").getString("PrefSwipeActionsQueue", null));
    }

    @Test
    public void testDoesNotContainLogins() throws IOException {
        getDefaultPreferences().edit()
                .putString("prefProxyPassword", "secret1")
                .putString("prefParentalControlPassword", "secret2").commit();
        getPreferences("readwise").edit().putString("token", "secret3").commit();
        getPreferences("roam").edit().putString("token", "secret4").commit();
        getPreferences("gpodder.net").edit().putString("password", "secret5").commit();
        assertFalse(readSettings(save()).contains("secret"));
    }

    @Test
    public void testKeepsDeviceSettingsAndResetsPlaybackState() throws IOException {
        byte[] backup = save();
        getDefaultPreferences().edit()
                .putString("prefDataFolder", "/this/phone")
                .putString("prefProxyPassword", "mine")
                .putLong("de.danoeh.antennapod.preferences.lastPlayedFeedMediaId", 5).commit();
        FullBackup.restore(new ByteArrayInputStream(backup), context);
        assertEquals("/this/phone", getDefaultPreferences().getString("prefDataFolder", null));
        assertEquals("mine", getDefaultPreferences().getString("prefProxyPassword", null));
        assertFalse(getDefaultPreferences().contains("de.danoeh.antennapod.preferences.lastPlayedFeedMediaId"));
    }

    @Test
    public void testDamagedBackupChangesNothing() throws IOException {
        getDefaultPreferences().edit().putString("prefTheme", "1").commit();
        byte[] backup = save();
        getDefaultPreferences().edit().putString("prefTheme", "2").commit();
        assertRejected(Arrays.copyOf(backup, backup.length / 2));
        assertRejected("no zip file".getBytes(StandardCharsets.UTF_8));
        assertRejected(createZip("{\"format\":2,\"appVersionCode\":0,\"preferences\":{}}"));
        assertRejected(createZip("{\"format\":1,\"appVersionCode\":2000000000,\"preferences\":{}}"));
        assertRejected(createZip("{\"format\":1,\"appVersionCode\":0,\"preferences\":"
                + "{\"default\":{\"prefTheme\":{\"type\":\"x\",\"value\":1}}}}"));
        assertRejected(createZip("{\"format\":1,\"appVersionCode\":0,\"preferences\":{}}"));
    }

    private void assertRejected(byte[] backup) {
        assertThrows(IOException.class, () -> FullBackup.restore(new ByteArrayInputStream(backup), context));
        reopenDatabase();
        assertEquals("2", getDefaultPreferences().getString("prefTheme", null));
        assertEquals("before backup", DBReader.getPodcastHighlights().get(0).getText());
    }

    private void reopenDatabase() {
        PodDBAdapter.tearDownTests();
        PodDBAdapter.init(context);
    }

    private byte[] save() throws IOException {
        ByteArrayOutputStream stream = new ByteArrayOutputStream();
        FullBackup.save(stream, context);
        return stream.toByteArray();
    }

    private static byte[] createZip(String settings) throws IOException {
        ByteArrayOutputStream stream = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(stream)) {
            zip.putNextEntry(new ZipEntry("settings.json"));
            zip.write(settings.getBytes(StandardCharsets.UTF_8));
            zip.putNextEntry(new ZipEntry("database.db"));
        }
        return stream.toByteArray();
    }

    private static String readSettings(byte[] backup) throws IOException {
        ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(backup));
        assertEquals("settings.json", zip.getNextEntry().getName());
        ByteArrayOutputStream content = new ByteArrayOutputStream();
        for (int value = zip.read(); value != -1; value = zip.read()) {
            content.write(value);
        }
        return content.toString();
    }

    private SharedPreferences getDefaultPreferences() {
        return getPreferences(context.getPackageName() + "_preferences");
    }

    private SharedPreferences getPreferences(String name) {
        return context.getSharedPreferences(name, Context.MODE_PRIVATE);
    }

    private static void insertHighlight(String text) {
        PodDBAdapter adapter = PodDBAdapter.getInstance();
        adapter.open();
        adapter.insertPodcastHighlight(new PodcastHighlight(1, "podcast", "episode", "url", null, text, "", 10, 1));
        adapter.close();
    }
}

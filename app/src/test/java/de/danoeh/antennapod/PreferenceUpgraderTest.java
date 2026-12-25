package de.danoeh.antennapod;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.test.platform.app.InstrumentationRegistry;

import de.danoeh.antennapod.storage.preferences.UserPreferences;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(application = android.app.Application.class)
public class PreferenceUpgraderTest {
    private Context context;
    private SharedPreferences versionPrefs;

    @Before
    public void setUp() {
        context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        UserPreferences.init(context);
        versionPrefs = context.getSharedPreferences("app_version", Context.MODE_PRIVATE);
        UserPreferences.setBottomNavigationEnabled(false);
    }

    @Test
    public void testLegacyForkVersionRunsSkippedUpgrades() {
        versionPrefs.edit().putInt("version_code", 3140097).commit();
        PreferenceUpgrader.checkUpgrades(context);
        assertTrue(UserPreferences.isBottomNavigationEnabled());
        assertEquals(BuildConfig.UPSTREAM_VERSION_CODE, versionPrefs.getInt("version_code", -1));
    }

    @Test
    public void testUpgradesRunOnlyOnce() {
        versionPrefs.edit().putInt("version_code", 3140097).commit();
        PreferenceUpgrader.checkUpgrades(context);
        UserPreferences.setBottomNavigationEnabled(false);
        PreferenceUpgrader.checkUpgrades(context);
        assertFalse(UserPreferences.isBottomNavigationEnabled());
    }
}

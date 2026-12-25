package de.danoeh.antennapod.feature.highlight;

import android.view.View;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.FragmentActivity;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.shadows.ShadowLooper;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

@RunWith(RobolectricTestRunner.class)
public class RoamConnectionDialogTest {
    @Test
    public void testAsksForGraphAndToken() {
        ActivityController<FragmentActivity> controller = Robolectric.buildActivity(FragmentActivity.class);
        FragmentActivity activity = controller.get();
        activity.setTheme(com.google.android.material.R.style.Theme_Material3_Light);
        RoamPreferences.init(activity);
        RoamPreferences.disconnect();
        controller.setup();
        RoamConnectionDialog fragment = new RoamConnectionDialog();
        fragment.show(activity.getSupportFragmentManager(), RoamConnectionDialog.TAG);
        ShadowLooper.idleMainLooper();
        AlertDialog dialog = (AlertDialog) fragment.getDialog();
        assertEquals(View.GONE, dialog.getButton(AlertDialog.BUTTON_NEUTRAL).getVisibility());
        assertEquals(View.GONE, dialog.findViewById(R.id.appendOnlyButton).getVisibility());

        ((TextView) dialog.findViewById(R.id.graphEditText)).setText("matt");
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        TextView message = dialog.findViewById(R.id.messageLabel);
        assertEquals(View.VISIBLE, message.getVisibility());
        assertEquals(activity.getString(R.string.roam_connection_incomplete_message), message.getText().toString());
        assertFalse(RoamPreferences.isConfigured());
    }
}

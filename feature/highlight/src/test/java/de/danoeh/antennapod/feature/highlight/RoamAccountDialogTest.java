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

@RunWith(RobolectricTestRunner.class)
public class RoamAccountDialogTest {
    @Test
    public void testAsksForCredentials() {
        ActivityController<FragmentActivity> controller = Robolectric.buildActivity(FragmentActivity.class);
        FragmentActivity activity = controller.get();
        activity.setTheme(com.google.android.material.R.style.Theme_Material3_Light);
        RoamPreferences.init(activity);
        RoamPreferences.setAccount(null);
        controller.setup();
        RoamAccountDialog fragment = new RoamAccountDialog();
        fragment.show(activity.getSupportFragmentManager(), RoamAccountDialog.TAG);
        ShadowLooper.idleMainLooper();
        AlertDialog dialog = (AlertDialog) fragment.getDialog();
        assertEquals(View.VISIBLE, dialog.findViewById(R.id.credentialsContainer).getVisibility());
        assertEquals(View.GONE, dialog.findViewById(R.id.graphList).getVisibility());

        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        TextView message = dialog.findViewById(R.id.messageLabel);
        assertEquals(View.VISIBLE, message.getVisibility());
        assertEquals(activity.getString(R.string.roam_credentials_missing_message), message.getText().toString());
    }
}

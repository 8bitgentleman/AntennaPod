package de.danoeh.antennapod.ui.screen.preferences;

import android.os.Bundle;
import android.widget.EditText;
import android.widget.Toast;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import de.danoeh.antennapod.R;
import de.danoeh.antennapod.feature.highlight.HighlightSyncWorker;
import de.danoeh.antennapod.feature.highlight.ReadwisePreferences;
import de.danoeh.antennapod.feature.highlight.ReadwiseSyncService;
import de.danoeh.antennapod.feature.highlight.RoamAccountDialog;
import de.danoeh.antennapod.feature.highlight.RoamPreferences;
import de.danoeh.antennapod.feature.highlight.SyncResult;
import de.danoeh.antennapod.ui.preferences.screen.AnimatedPreferenceFragment;
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers;
import io.reactivex.rxjava3.core.Single;
import io.reactivex.rxjava3.disposables.Disposable;
import io.reactivex.rxjava3.schedulers.Schedulers;

public class IntegrationsPreferencesFragment extends AnimatedPreferenceFragment {
    private Disposable validationDisposable;

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        addPreferencesFromResource(R.xml.preferences_integrations);
        setupPreferences();
    }

    @Override
    public void onStart() {
        super.onStart();
        updateRoamSummaries();
        ((PreferenceActivity) getActivity()).getSupportActionBar()
                .setTitle(R.string.pref_screen_integrations_title);
    }

    private void setupPreferences() {
        findPreference("pref_readwise_token").setOnPreferenceClickListener(preference -> {
            showTokenDialog();
            return true;
        });
        findPreference("pref_readwise_validate").setOnPreferenceClickListener(preference -> {
            validateToken();
            return true;
        });
        getParentFragmentManager().setFragmentResultListener(RoamAccountDialog.TAG, this,
                (requestKey, result) -> updateRoamSummaries());
        findPreference("pref_roam_account").setOnPreferenceClickListener(preference -> {
            showRoamAccountDialog();
            return true;
        });
        findPreference("pref_roam_graph").setOnPreferenceClickListener(preference -> {
            showRoamGraphDialog();
            return true;
        });
        findPreference("pref_roam_token").setOnPreferenceClickListener(preference -> {
            showRoamTokenDialog();
            return true;
        });
    }

    private void showTokenDialog() {
        EditText editText = new EditText(requireContext());
        String current = ReadwisePreferences.getApiToken();
        if (current != null) {
            editText.setText(current);
        }
        editText.setHint(R.string.readwise_token_hint);
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.pref_readwise_token_title)
                .setView(editText)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                    ReadwisePreferences.setApiToken(editText.getText().toString().trim());
                    HighlightSyncWorker.enqueue(requireContext());
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void updateRoamSummaries() {
        String account = RoamPreferences.getAccount();
        findPreference("pref_roam_account").setSummary(account == null ? getString(R.string.pref_roam_account_sum)
                : RoamPreferences.isSessionExpired() ? getString(R.string.pref_roam_account_expired_sum) : account);
        String graph = RoamPreferences.getGraphName();
        findPreference("pref_roam_graph").setSummary(graph == null || graph.isEmpty()
                ? getString(R.string.pref_roam_graph_sum) : graph);
    }

    private void showRoamAccountDialog() {
        if (RoamPreferences.getAccount() == null || RoamPreferences.isSessionExpired()) {
            new RoamAccountDialog().show(getParentFragmentManager(), RoamAccountDialog.TAG);
            return;
        }
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.pref_roam_account_title)
                .setMessage(RoamPreferences.getAccount())
                .setPositiveButton(R.string.roam_choose_graph_title, (dialog, which) ->
                        new RoamAccountDialog().show(getParentFragmentManager(), RoamAccountDialog.TAG))
                .setNeutralButton(R.string.roam_sign_out_label, (dialog, which) -> {
                    RoamAccountDialog.signOut(requireContext());
                    updateRoamSummaries();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showRoamGraphDialog() {
        EditText editText = new EditText(requireContext());
        String current = RoamPreferences.getGraphName();
        if (current != null) {
            editText.setText(current);
        }
        editText.setHint(R.string.roam_graph_name_hint);
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.pref_roam_graph_title)
                .setView(editText)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                    RoamPreferences.setGraphName(editText.getText().toString().trim());
                    updateRoamSummaries();
                    HighlightSyncWorker.enqueue(requireContext());
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showRoamTokenDialog() {
        EditText editText = new EditText(requireContext());
        String current = RoamPreferences.getApiToken();
        if (current != null) {
            editText.setText(current);
        }
        editText.setHint(R.string.roam_api_token_hint);
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.pref_roam_token_title)
                .setView(editText)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                    RoamPreferences.setApiToken(editText.getText().toString().trim());
                    HighlightSyncWorker.enqueue(requireContext());
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void validateToken() {
        String token = ReadwisePreferences.getApiToken();
        if (token == null || token.isEmpty()) {
            Toast.makeText(requireContext(), R.string.readwise_token_missing_message, Toast.LENGTH_SHORT).show();
            return;
        }
        ReadwiseSyncService service = new ReadwiseSyncService(token);
        validationDisposable = Single.fromCallable(service::validateToken)
                .subscribeOn(Schedulers.io())
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(result -> {
                    int message = R.string.readwise_validation_failed_toast;
                    if (result == SyncResult.SUCCESS) {
                        message = R.string.readwise_token_valid_toast;
                    } else if (result == SyncResult.ACCESS_DENIED) {
                        message = R.string.readwise_token_invalid_toast;
                    }
                    Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show();
                });
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        if (validationDisposable != null) {
            validationDisposable.dispose();
        }
    }
}

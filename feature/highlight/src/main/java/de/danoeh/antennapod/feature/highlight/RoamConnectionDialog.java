package de.danoeh.antennapod.feature.highlight;

import android.app.Dialog;
import android.content.DialogInterface;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.DialogFragment;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import de.danoeh.antennapod.feature.highlight.databinding.DialogRoamConnectionBinding;

import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers;
import io.reactivex.rxjava3.core.Completable;
import io.reactivex.rxjava3.disposables.Disposable;
import io.reactivex.rxjava3.schedulers.Schedulers;

public class RoamConnectionDialog extends DialogFragment {
    public static final String TAG = "RoamConnectionDialog";

    private DialogRoamConnectionBinding viewBinding;
    private Disposable disposable;

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        viewBinding = DialogRoamConnectionBinding.inflate(getLayoutInflater());
        if (savedInstanceState == null) {
            viewBinding.graphEditText.setText(RoamPreferences.getGraphName());
            viewBinding.tokenEditText.setText(RoamPreferences.getApiToken());
        }
        viewBinding.appendOnlyButton.setOnClickListener(v -> connect(false));
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.roam_connect_title)
                .setView(viewBinding.getRoot())
                .setPositiveButton(R.string.roam_connect_label, null)
                .setNegativeButton(android.R.string.cancel, null);
        if (RoamPreferences.isConfigured()) {
            builder.setNeutralButton(R.string.roam_disconnect_label, (dialog, which) -> RoamPreferences.disconnect());
        }
        return builder.create();
    }

    @Override
    public void onStart() {
        super.onStart();
        getConnectButton().setOnClickListener(v -> checkAndConnect());
    }

    private void checkAndConnect() {
        String graph = getGraph();
        String token = getToken();
        if (graph.isEmpty() || token.isEmpty()) {
            showMessage(R.string.roam_connection_incomplete_message);
            return;
        }
        setBusy(true);
        disposable = Completable.fromAction(() -> new RoamApi(token, graph).checkAccess())
                .subscribeOn(Schedulers.io())
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(() -> connect(true), this::showFailure);
    }

    private void connect(boolean canEdit) {
        String graph = getGraph();
        RoamPreferences.connect(graph, getToken(), canEdit);
        HighlightSyncWorker.enqueue(requireContext());
        Toast.makeText(requireContext(), getString(R.string.roam_graph_selected_toast, graph),
                Toast.LENGTH_LONG).show();
        dismissAllowingStateLoss();
    }

    private void showFailure(Throwable throwable) {
        Log.e(TAG, "Roam request failed", throwable);
        setBusy(false);
        boolean refused = throwable instanceof RoamException
                && ((RoamException) throwable).getResult() != SyncResult.RETRY;
        showMessage(refused ? R.string.roam_connection_refused_message : R.string.roam_unreachable_message);
        viewBinding.appendOnlyButton.setVisibility(refused ? View.VISIBLE : View.GONE);
    }

    private void setBusy(boolean busy) {
        viewBinding.progressBar.setVisibility(busy ? View.VISIBLE : View.GONE);
        viewBinding.messageLabel.setVisibility(View.GONE);
        viewBinding.appendOnlyButton.setVisibility(View.GONE);
        viewBinding.graphEditText.setEnabled(!busy);
        viewBinding.tokenEditText.setEnabled(!busy);
        getConnectButton().setEnabled(!busy);
    }

    private void showMessage(int message) {
        viewBinding.messageLabel.setText(message);
        viewBinding.messageLabel.setVisibility(View.VISIBLE);
    }

    private String getGraph() {
        return RoamPreferences.normalizeGraphName(String.valueOf(viewBinding.graphEditText.getText()));
    }

    private String getToken() {
        return String.valueOf(viewBinding.tokenEditText.getText()).trim();
    }

    private Button getConnectButton() {
        return ((AlertDialog) getDialog()).getButton(AlertDialog.BUTTON_POSITIVE);
    }

    @Override
    public void onDismiss(@NonNull DialogInterface dialog) {
        super.onDismiss(dialog);
        if (isAdded()) {
            getParentFragmentManager().setFragmentResult(TAG, Bundle.EMPTY);
        }
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        if (disposable != null) {
            disposable.dispose();
        }
        viewBinding = null;
    }
}

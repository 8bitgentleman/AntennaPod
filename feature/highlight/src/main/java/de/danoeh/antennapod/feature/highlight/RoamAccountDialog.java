package de.danoeh.antennapod.feature.highlight;

import android.app.Dialog;
import android.content.Context;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.DialogFragment;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import de.danoeh.antennapod.feature.highlight.databinding.DialogRoamAccountBinding;

import java.util.List;
import java.util.concurrent.Callable;

import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers;
import io.reactivex.rxjava3.core.Single;
import io.reactivex.rxjava3.disposables.Disposable;
import io.reactivex.rxjava3.functions.Consumer;
import io.reactivex.rxjava3.schedulers.Schedulers;

public class RoamAccountDialog extends DialogFragment {
    public static final String TAG = "RoamAccountDialog";

    private DialogRoamAccountBinding viewBinding;
    private RoamAccount account;
    private Disposable disposable;
    private boolean signedIn;

    public static void signOut(Context context) {
        new RoamAccount(context.getApplicationContext()).signOut();
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        account = new RoamAccount(requireContext().getApplicationContext());
        viewBinding = DialogRoamAccountBinding.inflate(getLayoutInflater());
        signedIn = RoamPreferences.getAccount() != null && !RoamPreferences.isSessionExpired();
        if (savedInstanceState == null) {
            viewBinding.emailEditText.setText(RoamPreferences.getAccount());
        }
        viewBinding.graphList.setOnItemClickListener((parent, view, position, id) ->
                checkGraph((String) parent.getItemAtPosition(position)));
        return new MaterialAlertDialogBuilder(requireContext())
                .setTitle(signedIn ? R.string.roam_choose_graph_title : R.string.roam_sign_in_title)
                .setView(viewBinding.getRoot())
                .setPositiveButton(R.string.roam_sign_in_label, null)
                .setNegativeButton(android.R.string.cancel, null)
                .create();
    }

    @Override
    public void onStart() {
        super.onStart();
        getSignInButton().setOnClickListener(v -> signIn());
        if (signedIn && disposable == null) {
            loadGraphs();
        } else {
            updateViews(false);
        }
    }

    private void signIn() {
        String email = String.valueOf(viewBinding.emailEditText.getText()).trim();
        String password = String.valueOf(viewBinding.passwordEditText.getText());
        if (email.isEmpty() || password.isEmpty()) {
            showMessage(R.string.roam_credentials_missing_message);
            return;
        }
        run(() -> {
            account.signIn(email, password);
            return true;
        }, success -> {
            viewBinding.passwordEditText.setText("");
            signedIn = true;
            getDialog().setTitle(R.string.roam_choose_graph_title);
            loadGraphs();
        });
    }

    private void loadGraphs() {
        run(account::listGraphs, this::showGraphs);
    }

    private void showGraphs(List<String> graphs) {
        updateViews(false);
        if (graphs.isEmpty()) {
            showMessage(R.string.roam_no_graphs_message);
        } else if (graphs.size() == 1) {
            checkGraph(graphs.get(0));
        } else {
            viewBinding.graphList.setAdapter(new ArrayAdapter<>(requireContext(),
                    android.R.layout.simple_list_item_single_choice, graphs));
            int current = graphs.indexOf(RoamPreferences.getGraphName());
            if (current >= 0) {
                viewBinding.graphList.setItemChecked(current, true);
                viewBinding.graphList.setSelection(current);
            }
        }
    }

    private void checkGraph(String graph) {
        run(() -> account.isGraphUsable(graph), usable -> {
            updateViews(false);
            if (usable) {
                selectGraph(graph);
            } else {
                showMessage(R.string.roam_graph_unusable_message);
            }
        });
    }

    private void selectGraph(String graph) {
        RoamPreferences.setGraphName(graph);
        HighlightSyncWorker.enqueue(requireContext());
        Toast.makeText(requireContext(), getString(R.string.roam_graph_selected_toast, graph),
                Toast.LENGTH_LONG).show();
        dismissAllowingStateLoss();
    }

    private <T> void run(Callable<T> task, Consumer<T> onSuccess) {
        if (disposable != null) {
            disposable.dispose();
        }
        updateViews(true);
        disposable = Single.fromCallable(task)
                .subscribeOn(Schedulers.io())
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(onSuccess, this::showFailure);
    }

    private void showFailure(Throwable throwable) {
        Log.e(TAG, "Roam request failed", throwable);
        if (RoamPreferences.isSessionExpired()) {
            signedIn = false;
            getDialog().setTitle(R.string.roam_sign_in_title);
        }
        updateViews(false);
        showMessage(throwable instanceof RoamException
                ? ((RoamException) throwable).getUserMessage() : R.string.roam_unreachable_message);
    }

    private void updateViews(boolean busy) {
        viewBinding.progressBar.setVisibility(busy ? View.VISIBLE : View.GONE);
        viewBinding.messageLabel.setVisibility(View.GONE);
        viewBinding.credentialsContainer.setVisibility(signedIn ? View.GONE : View.VISIBLE);
        viewBinding.emailEditText.setEnabled(!busy);
        viewBinding.passwordEditText.setEnabled(!busy);
        viewBinding.graphList.setVisibility(signedIn ? View.VISIBLE : View.GONE);
        viewBinding.graphList.setEnabled(!busy);
        getSignInButton().setVisibility(signedIn ? View.GONE : View.VISIBLE);
        getSignInButton().setEnabled(!busy);
    }

    private void showMessage(int message) {
        viewBinding.messageLabel.setText(message);
        viewBinding.messageLabel.setVisibility(View.VISIBLE);
    }

    private Button getSignInButton() {
        return ((AlertDialog) getDialog()).getButton(AlertDialog.BUTTON_POSITIVE);
    }

    @Override
    public void onDismiss(@NonNull android.content.DialogInterface dialog) {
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

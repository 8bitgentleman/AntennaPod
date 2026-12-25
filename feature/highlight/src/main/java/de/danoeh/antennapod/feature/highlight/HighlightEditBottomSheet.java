package de.danoeh.antennapod.feature.highlight;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;

import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import de.danoeh.antennapod.feature.highlight.databinding.FragmentHighlightEditBottomSheetBinding;
import de.danoeh.antennapod.model.feed.PodcastHighlight;
import de.danoeh.antennapod.playback.service.PlaybackServiceStarter;
import de.danoeh.antennapod.storage.database.DBReader;
import de.danoeh.antennapod.storage.database.DBWriter;

import java.text.DateFormat;
import java.util.Date;
import java.util.Locale;

import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers;
import io.reactivex.rxjava3.core.Completable;
import io.reactivex.rxjava3.core.Maybe;
import io.reactivex.rxjava3.disposables.Disposable;
import io.reactivex.rxjava3.functions.Action;
import io.reactivex.rxjava3.schedulers.Schedulers;

public class HighlightEditBottomSheet extends BottomSheetDialogFragment {
    public static final String TAG = "HighlightEditBottomSheet";
    private static final String ARG_HIGHLIGHT_ID = "highlight_id";

    private FragmentHighlightEditBottomSheetBinding viewBinding;
    private PodcastHighlight highlight;
    private Runnable onDismissedCallback;
    private Disposable loadDisposable;

    public static HighlightEditBottomSheet newInstance(long highlightId) {
        HighlightEditBottomSheet sheet = new HighlightEditBottomSheet();
        Bundle args = new Bundle();
        args.putLong(ARG_HIGHLIGHT_ID, highlightId);
        sheet.setArguments(args);
        return sheet;
    }

    public void setOnDismissedCallback(Runnable callback) {
        this.onDismissedCallback = callback;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        viewBinding = FragmentHighlightEditBottomSheetBinding.inflate(inflater, container, false);
        return viewBinding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        loadHighlight(true);
        getChildFragmentManager().setFragmentResultListener(HighlightPassageBottomSheet.TAG, getViewLifecycleOwner(),
                (requestKey, result) -> onPassageChanged());
        viewBinding.butSave.setOnClickListener(v -> saveChanges(false, false));
        viewBinding.butRetry.setOnClickListener(v -> retryTranscription());
        viewBinding.butChangePassage.setOnClickListener(v -> changePassage());
        viewBinding.butSendReadwise.setOnClickListener(v -> saveChanges(true, false));
        viewBinding.butSendRoam.setOnClickListener(v -> saveChanges(false, true));
        viewBinding.butDelete.setOnClickListener(v -> confirmDeletion());
        viewBinding.butShare.setOnClickListener(v -> shareText());
        viewBinding.butCopy.setOnClickListener(v -> copyToClipboard());
        viewBinding.butPlayFromHere.setOnClickListener(v -> playFromHere());
    }

    private void loadHighlight(boolean showNote) {
        long highlightId = getArguments() != null ? getArguments().getLong(ARG_HIGHLIGHT_ID, -1) : -1;
        loadDisposable = Maybe.fromCallable(() -> DBReader.getPodcastHighlight(highlightId))
                .subscribeOn(Schedulers.io())
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(h -> {
                    highlight = h;
                    populateFields();
                    if (showNote && highlight != null && highlight.getNote() != null) {
                        viewBinding.edittxtNote.setText(highlight.getNote());
                    }
                }, throwable -> Log.e(TAG, "Loading highlight failed", throwable));
    }

    private void populateFields() {
        if (highlight == null) {
            return;
        }
        viewBinding.edittxtText.setText(highlight.getText());
        String date = DateFormat.getDateInstance().format(new Date(highlight.getCapturedAt()));
        String timestamp = formatPosition(highlight.getDisplayPositionSec());
        viewBinding.txtvHighlightMeta.setText(
                highlight.getPodcastName() + " — " + highlight.getEpisodeTitle()
                + "\n" + timestamp + " · " + date);
        setupTextStatus();
        setupSendButton(viewBinding.butSendReadwise, highlight.getSyncedReadwise(),
                ReadwisePreferences.hasApiToken(), R.string.highlight_send_readwise_label,
                R.string.highlight_resend_readwise_label);
        setupSendButton(viewBinding.butSendRoam, highlight.getSyncedRoam(),
                RoamPreferences.isConfigured(), R.string.highlight_send_roam_label,
                R.string.highlight_resend_roam_label);
    }

    private void setupTextStatus() {
        int status = highlight.getTextStatus();
        boolean pending = status == PodcastHighlight.TEXT_PENDING || status == PodcastHighlight.TEXT_IN_PROGRESS;
        viewBinding.butChangePassage.setVisibility(pending ? View.GONE : View.VISIBLE);
        if (pending) {
            viewBinding.textInputText.setHelperText(getString(R.string.highlight_text_pending_label));
        } else if (status != PodcastHighlight.TEXT_READY) {
            viewBinding.textInputText.setHelperText(getString(HighlightTranscriber.getMessage(status)));
            viewBinding.butRetry.setVisibility(View.VISIBLE);
        } else {
            viewBinding.textInputText.setHelperText(null);
            viewBinding.butRetry.setVisibility(View.GONE);
        }
    }

    private void changePassage() {
        if (highlight == null) {
            return;
        }
        String text = getTrimmedText(viewBinding.edittxtText);
        boolean edited = !text.isEmpty() && (highlight.isTextEdited() || !text.equals(highlight.getText()));
        HighlightPassageBottomSheet.newInstance(highlight.getId(), edited)
                .show(getChildFragmentManager(), HighlightPassageBottomSheet.TAG);
    }

    private void onPassageChanged() {
        boolean roamOutdated = highlight != null && highlight.getSyncedRoam() == PodcastHighlight.SYNC_SYNCED
                && !RoamPreferences.canUpdate(highlight.getRoamBlock());
        Toast.makeText(requireContext(), roamOutdated ? R.string.highlight_saved_roam_unchanged_toast
                : R.string.highlight_saved_toast, Toast.LENGTH_LONG).show();
        loadHighlight(false);
    }

    private void retryTranscription() {
        long id = highlight.getId();
        int status = highlight.getTextStatus();
        Context appContext = requireContext().getApplicationContext();
        writeAndDismiss(() -> HighlightTranscriptionWorker.retry(appContext, id, status),
                R.string.highlight_text_pending_label);
    }

    private void setupSendButton(Button button, int syncStatus, boolean configured, int label, int resendLabel) {
        boolean failed = syncStatus == PodcastHighlight.SYNC_ERROR;
        boolean canSend = failed || syncStatus == PodcastHighlight.SYNC_NOT_REQUESTED;
        button.setText(failed ? resendLabel : label);
        button.setVisibility(configured && canSend ? View.VISIBLE : View.GONE);
    }

    private void saveChanges(boolean sendToReadwise, boolean sendToRoam) {
        if (highlight == null) {
            return;
        }
        String text = getTrimmedText(viewBinding.edittxtText);
        String note = getTrimmedText(viewBinding.edittxtNote);
        if (text.isEmpty()) {
            Toast.makeText(requireContext(), R.string.highlight_text_empty_toast, Toast.LENGTH_SHORT).show();
            return;
        }
        String previousNote = highlight.getNote() != null ? highlight.getNote() : "";
        boolean changed = !text.equals(highlight.getText()) || !note.equals(previousNote);
        boolean roamOutdated = changed && highlight.getSyncedRoam() == PodcastHighlight.SYNC_SYNCED
                && !RoamPreferences.canUpdate(highlight.getRoamBlock());
        long id = highlight.getId();
        Context appContext = requireContext().getApplicationContext();
        writeAndDismiss(() -> {
            if (changed) {
                DBWriter.updatePodcastHighlightTextAndNote(id, text, note).get();
            }
            if (sendToReadwise) {
                DBWriter.updatePodcastHighlightSyncStatus(id, PodcastHighlight.SYNC_PENDING).get();
            }
            if (sendToRoam) {
                DBWriter.updatePodcastHighlightRoamSyncStatus(id, PodcastHighlight.SYNC_PENDING).get();
            }
            HighlightSyncWorker.enqueue(appContext);
        }, roamOutdated ? R.string.highlight_saved_roam_unchanged_toast : R.string.highlight_saved_toast);
    }

    private void confirmDeletion() {
        if (highlight == null) {
            return;
        }
        boolean readwise = canDeleteFromReadwise(highlight);
        boolean roam = canDeleteFromRoam(highlight);
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.highlight_delete_title)
                .setNegativeButton(R.string.cancel_label, null)
                .setPositiveButton(R.string.highlight_delete_label, (dialog, which) -> {
                    boolean deleteCopies = (readwise || roam)
                            && ((AlertDialog) dialog).getListView().isItemChecked(0);
                    deleteHighlight(deleteCopies && readwise, deleteCopies && roam);
                });
        if (readwise || roam) {
            int label = readwise && roam ? R.string.highlight_delete_both_label
                    : readwise ? R.string.highlight_delete_readwise_label : R.string.highlight_delete_roam_label;
            builder.setMultiChoiceItems(new String[]{getString(label)}, null, null);
        }
        builder.show();
    }

    static boolean canDeleteFromReadwise(PodcastHighlight highlight) {
        int status = highlight.getSyncedReadwise();
        return ReadwisePreferences.hasApiToken() && status != PodcastHighlight.SYNC_NOT_REQUESTED
                && (highlight.getReadwiseId() != 0 || status == PodcastHighlight.SYNC_PENDING);
    }

    static boolean canDeleteFromRoam(PodcastHighlight highlight) {
        int status = highlight.getSyncedRoam();
        boolean blockPending = highlight.getRoamBlock() == null && status == PodcastHighlight.SYNC_PENDING;
        return RoamPreferences.isConfigured() && RoamPreferences.canEdit()
                && status != PodcastHighlight.SYNC_NOT_REQUESTED
                && (blockPending || RoamPreferences.canUpdate(highlight.getRoamBlock()));
    }

    private void deleteHighlight(boolean fromReadwise, boolean fromRoam) {
        long id = highlight.getId();
        Context appContext = requireContext().getApplicationContext();
        writeAndDismiss(() -> {
            if (fromReadwise || fromRoam) {
                DBWriter.requestPodcastHighlightDeletion(id, fromReadwise, fromRoam).get();
                HighlightSyncWorker.enqueue(appContext);
            } else {
                DBWriter.deletePodcastHighlight(id).get();
            }
        }, R.string.highlight_deleted_toast);
    }

    private void writeAndDismiss(Action write, int successMessage) {
        viewBinding.butSave.setEnabled(false);
        viewBinding.butRetry.setEnabled(false);
        viewBinding.butSendReadwise.setEnabled(false);
        viewBinding.butSendRoam.setEnabled(false);
        viewBinding.butDelete.setEnabled(false);
        Context appContext = requireContext().getApplicationContext();
        Completable.fromAction(write)
                .subscribeOn(Schedulers.io())
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(() -> {
                    Toast.makeText(appContext, successMessage, Toast.LENGTH_LONG).show();
                    if (isAdded()) {
                        dismissAllowingStateLoss();
                    }
                }, throwable -> {
                    Log.e(TAG, "Storing highlight failed", throwable);
                    Toast.makeText(appContext, R.string.highlight_save_failed_toast, Toast.LENGTH_LONG).show();
                });
    }

    private static String getTrimmedText(EditText editText) {
        return editText.getText() != null ? editText.getText().toString().trim() : "";
    }

    private void shareText() {
        String text = getTrimmedText(viewBinding.edittxtText);
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_TEXT, text);
        startActivity(Intent.createChooser(intent, null));
    }

    private void copyToClipboard() {
        String text = getTrimmedText(viewBinding.edittxtText);
        ClipboardManager clipboard = (ClipboardManager) requireContext()
                .getSystemService(Context.CLIPBOARD_SERVICE);
        clipboard.setPrimaryClip(ClipData.newPlainText("highlight", text));
        Toast.makeText(requireContext(), R.string.capture_copied_toast, Toast.LENGTH_SHORT).show();
    }

    private void playFromHere() {
        if (highlight == null) {
            return;
        }
        long feedItemId = highlight.getFeedItemId();
        int positionMs = highlight.getPlaybackPositionSec() * 1000;
        loadDisposable = Maybe.fromCallable(() -> DBReader.getFeedItem(feedItemId))
                .filter(feedItem -> feedItem.getMedia() != null)
                .subscribeOn(Schedulers.io())
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(feedItem -> {
                    new PlaybackServiceStarter(requireContext(), feedItem.getMedia())
                            .withStartPosition(positionMs)
                            .start();
                    dismiss();
                }, throwable -> showEpisodeMissing(), this::showEpisodeMissing);
    }

    private void showEpisodeMissing() {
        Toast.makeText(requireContext(), R.string.highlight_episode_missing_toast, Toast.LENGTH_LONG).show();
    }

    private String formatPosition(int totalSec) {
        int h = totalSec / 3600;
        int m = (totalSec % 3600) / 60;
        int s = totalSec % 60;
        if (h > 0) {
            return String.format(Locale.getDefault(), "%d:%02d:%02d", h, m, s);
        }
        return String.format(Locale.getDefault(), "%d:%02d", m, s);
    }

    @Override
    public void onDismiss(@NonNull android.content.DialogInterface dialog) {
        super.onDismiss(dialog);
        if (onDismissedCallback != null) {
            onDismissedCallback.run();
        }
    }

    @Override
    public void onStart() {
        super.onStart();
        if (getDialog() != null && getDialog().getWindow() != null) {
            getDialog().getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        if (loadDisposable != null) {
            loadDisposable.dispose();
        }
        viewBinding = null;
    }
}

package de.danoeh.antennapod.feature.highlight;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.SeekBar;
import android.widget.Toast;

import com.bumptech.glide.Glide;

import java.util.Locale;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.ViewModelProvider;
import androidx.media3.session.MediaController;

import com.google.android.material.bottomsheet.BottomSheetDialogFragment;

import de.danoeh.antennapod.feature.highlight.databinding.FragmentCaptureBottomSheetBinding;
import de.danoeh.antennapod.model.feed.FeedItem;
import de.danoeh.antennapod.playback.service.PlaybackController;

public class CaptureBottomSheet extends BottomSheetDialogFragment {
    public static final String TAG = "CaptureBottomSheet";
    private static final String ARG_FEED_ITEM_ID = "feed_item_id";
    private static final String ARG_POSITION_MS = "position_ms";
    private static final String ARG_RESUME_PLAYBACK = "resume_playback";

    private FragmentCaptureBottomSheetBinding viewBinding;
    private HighlightCaptureViewModel viewModel;
    private FeedItem feedItem;
    private int positionMs;
    private Runnable openIntegrationsListener;

    public static CaptureBottomSheet newInstance(FeedItem feedItem, int positionMs, boolean resumePlayback) {
        Bundle args = new Bundle();
        args.putLong(ARG_FEED_ITEM_ID, feedItem.getId());
        args.putInt(ARG_POSITION_MS, positionMs);
        args.putBoolean(ARG_RESUME_PLAYBACK, resumePlayback);
        CaptureBottomSheet sheet = new CaptureBottomSheet();
        sheet.setArguments(args);
        return sheet;
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        positionMs = getArguments() != null ? getArguments().getInt(ARG_POSITION_MS, 0) : 0;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        viewBinding = FragmentCaptureBottomSheetBinding.inflate(inflater, container, false);
        return viewBinding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        viewModel = new ViewModelProvider(this).get(HighlightCaptureViewModel.class);

        long feedItemId = getArguments() != null ? getArguments().getLong(ARG_FEED_ITEM_ID, -1) : -1;
        viewModel.init(feedItemId, positionMs);
        viewModel.getFeedItem().observe(getViewLifecycleOwner(), item -> {
            feedItem = item;
            updateEpisodeInfo();
        });

        setupLookbackSlider();

        viewBinding.butTranscribe.setOnClickListener(v -> viewModel.startTranscription());
        viewBinding.butCancelPreStep.setOnClickListener(v -> dismiss());
        viewBinding.butCancelTranscription.setOnClickListener(v -> dismiss());
        viewBinding.butSetupIntegrations.setOnClickListener(v -> {
            if (openIntegrationsListener != null) {
                openIntegrationsListener.run();
            }
        });

        viewBinding.butSaveLocally.setOnClickListener(v -> save(false, false));
        viewBinding.butSaveReadwise.setOnClickListener(v -> save(true, false));
        viewBinding.butSaveRoam.setOnClickListener(v -> save(false, true));
        viewBinding.butShare.setOnClickListener(v -> shareText(getTranscriptText()));
        viewBinding.butCopy.setOnClickListener(v -> copyToClipboard(getTranscriptText()));
        viewBinding.butCancelEditing.setOnClickListener(v -> dismiss());

        viewModel.getState().observe(getViewLifecycleOwner(), this::onStateChanged);
        viewModel.getTranscript().observe(getViewLifecycleOwner(), transcript -> {
            if (transcript != null) {
                viewBinding.edittxtTranscript.setText(transcript);
                viewModel.onTranscriptShown();
            }
        });
        viewModel.getProblem().observe(getViewLifecycleOwner(), problem ->
                viewBinding.textInputTranscript.setHelperText(getString(problem)));
        viewModel.getSaveResult().observe(getViewLifecycleOwner(), this::onSaveResult);
    }

    @Override
    public void onResume() {
        super.onResume();
        boolean hasReadwise = ReadwisePreferences.hasApiToken();
        boolean hasRoam = RoamPreferences.isConfigured();
        viewBinding.butSaveReadwise.setVisibility(hasReadwise ? View.VISIBLE : View.GONE);
        viewBinding.butSaveRoam.setVisibility(hasRoam ? View.VISIBLE : View.GONE);
        viewBinding.butSetupIntegrations.setVisibility(!hasReadwise && !hasRoam ? View.VISIBLE : View.GONE);
    }

    private void save(boolean sendToReadwise, boolean sendToRoam) {
        String text = getTranscriptText();
        if (text.isEmpty()) {
            Toast.makeText(requireContext(), R.string.highlight_text_empty_toast, Toast.LENGTH_SHORT).show();
            return;
        }
        Editable note = viewBinding.edittxtNote.getText();
        viewModel.save(text, note != null ? note.toString().trim() : "", sendToReadwise, sendToRoam);
    }

    private String getTranscriptText() {
        Editable text = viewBinding.edittxtTranscript.getText();
        return text != null ? text.toString().trim() : "";
    }

    private void onSaveResult(HighlightCaptureViewModel.SaveResult result) {
        boolean saving = result == HighlightCaptureViewModel.SaveResult.SAVING;
        viewBinding.butSaveLocally.setEnabled(!saving);
        viewBinding.butSaveReadwise.setEnabled(!saving);
        viewBinding.butSaveRoam.setEnabled(!saving);
        if (result == HighlightCaptureViewModel.SaveResult.SAVED) {
            Toast.makeText(requireContext(), R.string.highlight_saved_toast, Toast.LENGTH_SHORT).show();
            dismiss();
        } else if (result == HighlightCaptureViewModel.SaveResult.FAILED) {
            Toast.makeText(requireContext(), R.string.highlight_save_failed_toast, Toast.LENGTH_LONG).show();
        }
    }

    private void setupLookbackSlider() {
        int initialLookback = viewModel.getLookbackSec();
        int progress = initialLookback - WhisperPreferences.MIN_LOOKBACK_SEC;
        viewBinding.seekLookback.setProgress(progress);
        updateLookbackLabel(initialLookback);
        viewBinding.seekLookback.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int sec = progress + WhisperPreferences.MIN_LOOKBACK_SEC;
                viewModel.setLookbackSec(sec);
                updateLookbackLabel(sec);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });
    }

    private void updateLookbackLabel(int sec) {
        viewBinding.txtvLookbackValue.setText(getResources().getQuantityString(
                R.plurals.capture_lookback_label, sec, sec));
    }

    private void updateEpisodeInfo() {
        if (feedItem == null) {
            return;
        }
        String podcastName = feedItem.getFeed() != null ? feedItem.getFeed().getTitle() : "";
        String episodeTitle = feedItem.getTitle() != null ? feedItem.getTitle() : "";
        viewBinding.txtvEpisodeInfo.setText(podcastName + " — " + episodeTitle);
        onStateChanged(viewModel.getState().getValue());
        String imageUrl = feedItem.getImageLocation();
        if (imageUrl != null) {
            Glide.with(this).load(imageUrl).into(viewBinding.imgvEpisodeArtwork);
        }
    }

    private void onStateChanged(HighlightCaptureViewModel.State state) {
        viewBinding.layoutPreStep.setVisibility(
                state == HighlightCaptureViewModel.State.PRE_STEP ? View.VISIBLE : View.GONE);
        viewBinding.layoutTranscribing.setVisibility(
                state == HighlightCaptureViewModel.State.TRANSCRIBING ? View.VISIBLE : View.GONE);
        viewBinding.layoutEditing.setVisibility(
                state == HighlightCaptureViewModel.State.EDITING ? View.VISIBLE : View.GONE);
        if (state == HighlightCaptureViewModel.State.EDITING && feedItem != null) {
            String episodeTitle = feedItem.getTitle() != null ? feedItem.getTitle() : "";
            viewBinding.txtvEpisodeInfo.setText(
                    getString(R.string.capture_timestamp_in_episode, formatPosition(positionMs), episodeTitle));
        }
    }

    private String formatPosition(int ms) {
        int totalSec = ms / 1000;
        int h = totalSec / 3600;
        int m = (totalSec % 3600) / 60;
        int s = totalSec % 60;
        return String.format(Locale.getDefault(), "%02d:%02d:%02d", h, m, s);
    }

    private void shareText(String text) {
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_TEXT, text);
        startActivity(Intent.createChooser(intent, null));
    }

    private void copyToClipboard(String text) {
        ClipboardManager clipboard = (ClipboardManager) requireContext()
                .getSystemService(Context.CLIPBOARD_SERVICE);
        clipboard.setPrimaryClip(ClipData.newPlainText("highlight", text));
        Toast.makeText(requireContext(), R.string.capture_copied_toast, Toast.LENGTH_SHORT).show();
    }

    public void setOpenIntegrationsListener(Runnable listener) {
        this.openIntegrationsListener = listener;
    }

    @Override
    public void onDismiss(@NonNull DialogInterface dialog) {
        super.onDismiss(dialog);
        if (getArguments() != null && getArguments().getBoolean(ARG_RESUME_PLAYBACK)) {
            PlaybackController.bindToMedia3Service(
                    requireContext().getApplicationContext(), MediaController::play);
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
        viewBinding = null;
    }
}

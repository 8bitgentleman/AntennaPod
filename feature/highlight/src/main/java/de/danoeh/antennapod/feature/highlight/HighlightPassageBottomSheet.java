package de.danoeh.antennapod.feature.highlight;

import android.graphics.Color;
import android.os.Bundle;
import android.text.Layout;
import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.format.DateUtils;
import android.text.method.LinkMovementMethod;
import android.text.style.BackgroundColorSpan;
import android.text.style.ClickableSpan;
import android.text.style.ForegroundColorSpan;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import de.danoeh.antennapod.feature.highlight.databinding.FragmentHighlightPassageBottomSheetBinding;
import de.danoeh.antennapod.ui.common.ThemeUtils;

import java.util.List;

public class HighlightPassageBottomSheet extends BottomSheetDialogFragment {
    public static final String TAG = "HighlightPassageBottomSheet";
    private static final String ARG_HIGHLIGHT_ID = "highlight_id";
    private static final String ARG_TEXT_EDITED = "text_edited";

    private FragmentHighlightPassageBottomSheetBinding viewBinding;
    private HighlightPassageViewModel viewModel;
    private Object[] selectionSpans;
    private int[] wordOffsets;

    static HighlightPassageBottomSheet newInstance(long highlightId, boolean textEdited) {
        Bundle args = new Bundle();
        args.putLong(ARG_HIGHLIGHT_ID, highlightId);
        args.putBoolean(ARG_TEXT_EDITED, textEdited);
        HighlightPassageBottomSheet sheet = new HighlightPassageBottomSheet();
        sheet.setArguments(args);
        return sheet;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        viewBinding = FragmentHighlightPassageBottomSheetBinding.inflate(inflater, container, false);
        return viewBinding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        selectionSpans = new Object[] {
                new BackgroundColorSpan(ThemeUtils.getColorFromAttr(requireContext(), R.attr.colorPrimaryContainer)),
                new ForegroundColorSpan(ThemeUtils.getColorFromAttr(requireContext(), R.attr.colorOnPrimaryContainer))
        };
        viewBinding.txtvWords.setMovementMethod(LinkMovementMethod.getInstance());
        viewBinding.txtvWords.setHighlightColor(Color.TRANSPARENT);

        viewModel = new ViewModelProvider(this).get(HighlightPassageViewModel.class);
        viewModel.init(requireArguments().getLong(ARG_HIGHLIGHT_ID));
        viewModel.getPassage().observe(getViewLifecycleOwner(), this::showPassage);
        viewModel.getProblem().observe(getViewLifecycleOwner(), problem -> {
            viewBinding.txtvExplanation.setText(problem);
            viewBinding.progressBar.setVisibility(View.GONE);
        });
        viewModel.getSaved().observe(getViewLifecycleOwner(), this::onSaved);

        viewBinding.butStartEarlier.setOnClickListener(v -> viewModel.moveStart(-1));
        viewBinding.butStartLater.setOnClickListener(v -> viewModel.moveStart(1));
        viewBinding.butEndEarlier.setOnClickListener(v -> viewModel.moveEnd(-1));
        viewBinding.butEndLater.setOnClickListener(v -> viewModel.moveEnd(1));
        viewBinding.butSave.setOnClickListener(v -> confirmAndSave());
    }

    private void showPassage(Passage passage) {
        boolean firstTime = wordOffsets == null;
        if (firstTime) {
            viewBinding.txtvExplanation.setText(R.string.highlight_passage_explanation);
            viewBinding.progressBar.setVisibility(View.GONE);
            viewBinding.layoutPassage.setVisibility(View.VISIBLE);
            showWords(passage.getWords());
        }
        Spannable text = (Spannable) viewBinding.txtvWords.getText();
        int lastWord = passage.getEnd();
        int end = wordOffsets[lastWord] + passage.getWords().get(lastWord).text.length();
        for (Object span : selectionSpans) {
            text.setSpan(span, wordOffsets[passage.getStart()], end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        viewBinding.txtvStart.setText(DateUtils.formatElapsedTime(passage.getStartSec()));
        viewBinding.txtvEnd.setText(DateUtils.formatElapsedTime(passage.getEndSec()));
        viewBinding.butStartEarlier.setEnabled(passage.getStart() > 0);
        viewBinding.butStartLater.setEnabled(passage.getStart() < lastWord);
        viewBinding.butEndEarlier.setEnabled(passage.getStart() < lastWord);
        viewBinding.butEndLater.setEnabled(lastWord < passage.getWords().size() - 1);
        viewBinding.butSave.setEnabled(viewModel.isChanged());
        if (firstTime) {
            viewBinding.txtvWords.post(() -> scrollToWord(passage.getStart()));
        }
    }

    private void showWords(List<TimedWord> words) {
        SpannableStringBuilder text = new SpannableStringBuilder();
        wordOffsets = new int[words.size()];
        for (int i = 0; i < words.size(); i++) {
            wordOffsets[i] = text.length();
            text.append(words.get(i).text);
            text.setSpan(new WordSpan(i), wordOffsets[i], text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            text.append(' ');
        }
        viewBinding.txtvWords.setText(text, TextView.BufferType.SPANNABLE);
    }

    private void scrollToWord(int word) {
        Layout layout = viewBinding == null ? null : viewBinding.txtvWords.getLayout();
        if (layout != null) {
            int line = layout.getLineForOffset(wordOffsets[word]);
            viewBinding.scrollWords.scrollTo(0, layout.getLineTop(Math.max(0, line - 1)));
        }
    }

    private void confirmAndSave() {
        if (!requireArguments().getBoolean(ARG_TEXT_EDITED)) {
            save();
            return;
        }
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.highlight_replace_text_title)
                .setMessage(R.string.highlight_replace_text_message)
                .setPositiveButton(R.string.highlight_replace_text_label, (dialog, which) -> save())
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void save() {
        viewBinding.butSave.setEnabled(false);
        viewModel.save();
    }

    private void onSaved(boolean saved) {
        if (!saved) {
            Toast.makeText(requireContext(), R.string.highlight_save_failed_toast, Toast.LENGTH_LONG).show();
            viewBinding.butSave.setEnabled(true);
            return;
        }
        getParentFragmentManager().setFragmentResult(TAG, new Bundle());
        dismiss();
    }

    @Override
    public void onStart() {
        super.onStart();
        if (getDialog() instanceof BottomSheetDialog) {
            ((BottomSheetDialog) getDialog()).getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        }
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        viewBinding = null;
        wordOffsets = null;
    }

    private class WordSpan extends ClickableSpan {
        private final int index;

        WordSpan(int index) {
            this.index = index;
        }

        @Override
        public void onClick(@NonNull View widget) {
            viewModel.moveEdgeTo(index);
        }

        @Override
        public void updateDrawState(@NonNull TextPaint paint) {
            paint.setUnderlineText(false);
        }
    }
}

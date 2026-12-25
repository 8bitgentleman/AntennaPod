package de.danoeh.antennapod.ui.widget;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.Log;
import android.view.View;
import android.widget.RemoteViews;

import androidx.media3.common.Player;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.MultiTransformation;
import com.bumptech.glide.load.Transformation;
import com.bumptech.glide.load.resource.bitmap.CenterCrop;
import com.bumptech.glide.load.resource.bitmap.RoundedCorners;

import de.danoeh.antennapod.ui.appstartintent.MediaButtonStarter;
import de.danoeh.antennapod.ui.common.Converter;
import de.danoeh.antennapod.storage.preferences.UserPreferences;

import java.util.concurrent.TimeUnit;

import de.danoeh.antennapod.model.feed.FeedMedia;
import de.danoeh.antennapod.playback.base.PlayerStatus;
import de.danoeh.antennapod.ui.appstartintent.MainActivityStarter;
import de.danoeh.antennapod.ui.appstartintent.PlaybackSpeedActivityStarter;
import de.danoeh.antennapod.ui.episodes.ImageResourceUtils;
import de.danoeh.antennapod.ui.episodes.TimeSpeedConverter;
import de.danoeh.antennapod.ui.glide.FastBlurTransformation;

/**
 * Updates the state of the player widget.
 */
public abstract class WidgetUpdater {
    private static final String TAG = "WidgetUpdater";
    private static final int DEFAULT_WIDTH = 360;
    private static final int LARGE_MIN_WIDTH = 136;
    private static final int LARGE_MIN_HEIGHT = 176;
    private static final int LARGE_RESERVED_WIDTH = 112;
    private static final int LARGE_BUTTON_WIDTH = 56;
    private static final int ROW_RESERVED_WIDTH = 280;
    private static final int ROW_BUTTON_WIDTH = 40;
    private static final int PADDING_MIN_WIDTH = 80;
    private static final int COVER_MIN_WIDTH = 140;
    private static final int TEXT_MIN_WIDTH = 200;
    private static final int PROGRESS_BAR_MIN_HEIGHT = 80;

    public static class WidgetState {
        final FeedMedia media;
        final PlayerStatus status;
        final int position;
        final int duration;
        final float playbackSpeed;

        public WidgetState(FeedMedia media, PlayerStatus status, int position, int duration, float playbackSpeed) {
            this.media = media;
            this.status = status;
            this.position = position;
            this.duration = duration;
            this.playbackSpeed = playbackSpeed;
        }

        public WidgetState(PlayerStatus status) {
            this(null, status, FeedMedia.INVALID_TIME, FeedMedia.INVALID_TIME, 1.0f);
        }
    }

    /**
     * Update the widgets with the given parameters. Must be called in a background thread.
     */
    public static void updateWidget(Context context, WidgetState widgetState) {
        if (!PlayerWidget.isEnabled(context) || widgetState == null) {
            return;
        }

        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        SharedPreferences prefs = context.getSharedPreferences(PlayerWidget.PREFS_NAME, Context.MODE_PRIVATE);
        for (int id : manager.getAppWidgetIds(new ComponentName(context, PlayerWidget.class))) {
            Bundle options = manager.getAppWidgetOptions(id);
            boolean coverAsBackground = prefs.getBoolean(PlayerWidget.KEY_WIDGET_COVER_BACKGROUND + id, false);
            Bitmap cover = loadCover(context, widgetState.media, coverAsBackground);
            RemoteViews portrait = createViews(context, widgetState, prefs, id, cover,
                    options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH),
                    options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT));
            RemoteViews landscape = createViews(context, widgetState, prefs, id, cover,
                    options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH),
                    options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT));
            manager.updateAppWidget(id, new RemoteViews(landscape, portrait));
        }
    }

    private static RemoteViews createViews(Context context, WidgetState widgetState, SharedPreferences prefs,
                                           int id, Bitmap cover, int reportedWidth, int height) {
        int width = reportedWidth > 0 ? reportedWidth : DEFAULT_WIDTH;
        boolean large = height >= LARGE_MIN_HEIGHT && width >= LARGE_MIN_WIDTH;
        boolean showText = large || width >= TEXT_MIN_WIDTH;
        RemoteViews views = new RemoteViews(context.getPackageName(), getLayout(context, large));

        views.setViewVisibility(R.id.layoutText, showText ? View.VISIBLE : View.GONE);
        views.setViewVisibility(R.id.txtvPlay, width >= TEXT_MIN_WIDTH ? View.VISIBLE : View.GONE);
        int padding = context.getResources().getDimensionPixelSize(R.dimen.widget_padding);
        int horizontalPadding = width >= PADDING_MIN_WIDTH ? padding : 0;
        int verticalPadding = large ? padding : 0;
        views.setViewPadding(R.id.widgetContent,
                horizontalPadding, verticalPadding, horizontalPadding, verticalPadding);

        bindMedia(context, views, widgetState);
        boolean hasProgress = widgetState.media != null && widgetState.position >= 0 && widgetState.duration > 0;
        if (hasProgress) {
            bindProgress(views, widgetState, width);
        }
        boolean showProgressBar = large || (showText && height >= PROGRESS_BAR_MIN_HEIGHT);
        views.setViewVisibility(R.id.progressContainer, hasProgress ? View.VISIBLE : View.GONE);
        views.setViewVisibility(R.id.progressBar, hasProgress && showProgressBar ? View.VISIBLE : View.GONE);
        views.setViewVisibility(R.id.txtvPosition, width >= TEXT_MIN_WIDTH ? View.VISIBLE : View.GONE);
        views.setViewVisibility(R.id.txtvLength, width >= TEXT_MIN_WIDTH ? View.VISIBLE : View.GONE);
        views.setViewVisibility(R.id.txtvProgress, hasProgress ? View.VISIBLE : View.GONE);

        int freeSlots = 0;
        if (widgetState.media != null) {
            freeSlots = large
                    ? (width - LARGE_RESERVED_WIDTH) / LARGE_BUTTON_WIDTH
                    : (width - ROW_RESERVED_WIDTH) / ROW_BUTTON_WIDTH;
        }
        freeSlots = showButton(views, R.id.butRew, freeSlots, prefs, PlayerWidget.KEY_WIDGET_REWIND, id);
        freeSlots = showButton(views, R.id.butFastForward, freeSlots, prefs, PlayerWidget.KEY_WIDGET_FAST_FORWARD, id);
        freeSlots = showButton(views, R.id.butSkip, freeSlots, prefs, PlayerWidget.KEY_WIDGET_SKIP, id);
        showButton(views, R.id.butPlaybackSpeed, freeSlots, prefs, PlayerWidget.KEY_WIDGET_PLAYBACK_SPEED, id);

        boolean coverAsBackground = prefs.getBoolean(PlayerWidget.KEY_WIDGET_COVER_BACKGROUND + id, false);
        boolean showCover = !coverAsBackground && width >= (large ? TEXT_MIN_WIDTH : COVER_MIN_WIDTH);
        views.setViewVisibility(R.id.imgvCover, showCover ? View.VISIBLE : View.GONE);
        views.setViewVisibility(R.id.imgvBackground,
                coverAsBackground && cover != null ? View.VISIBLE : View.GONE);
        if (cover != null) {
            views.setImageViewBitmap(coverAsBackground ? R.id.imgvBackground : R.id.imgvCover, cover);
        } else {
            views.setImageViewResource(R.id.imgvCover, R.mipmap.ic_launcher);
        }
        int color = prefs.getInt(PlayerWidget.KEY_WIDGET_COLOR + id, PlayerWidget.DEFAULT_COLOR);
        views.setInt(R.id.imgvGround, "setImageAlpha", Color.alpha(color));
        return views;
    }

    private static int getLayout(Context context, boolean large) {
        int nightMode = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        if (nightMode == Configuration.UI_MODE_NIGHT_YES) {
            return large ? R.layout.player_widget_large_night : R.layout.player_widget_night;
        }
        return large ? R.layout.player_widget_large : R.layout.player_widget;
    }

    private static void bindMedia(Context context, RemoteViews views, WidgetState widgetState) {
        boolean playing = widgetState.media != null && widgetState.status == PlayerStatus.PLAYING;
        int playIcon = playing ? R.drawable.ic_widget_pause : R.drawable.ic_widget_play;
        String playLabel = context.getString(playing ? R.string.pause_label : R.string.play_label);
        views.setImageViewResource(R.id.butPlay, playIcon);
        views.setContentDescription(R.id.butPlay, playLabel);
        views.setImageViewResource(R.id.imgvPlay, playIcon);
        views.setTextViewText(R.id.txtvPlay, playLabel);
        views.setContentDescription(R.id.butPlayExtended, playLabel);

        if (widgetState.media == null) {
            views.setTextViewText(R.id.txtvTitle, context.getString(R.string.no_media_playing_label));
            views.setViewVisibility(R.id.txtvPodcast, View.GONE);
            PendingIntent openApp = PendingIntent.getActivity(context, R.id.pending_intent_empty_widget,
                    new MainActivityStarter(context).withClearBackStack().getIntent(),
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            views.setOnClickPendingIntent(R.id.widgetContent, openApp);
            views.setOnClickPendingIntent(R.id.butPlay, openApp);
            views.setOnClickPendingIntent(R.id.butPlayExtended, openApp);
            return;
        }

        views.setTextViewText(R.id.txtvTitle, widgetState.media.getEpisodeTitle());
        String podcast = widgetState.media.getFeedTitle();
        views.setTextViewText(R.id.txtvPodcast, podcast);
        views.setViewVisibility(R.id.txtvPodcast, TextUtils.isEmpty(podcast) ? View.GONE : View.VISIBLE);

        views.setOnClickPendingIntent(R.id.widgetContent, new MainActivityStarter(context)
                .withOpenPlayer().withClearBackStack().getPendingIntent());
        views.setOnClickPendingIntent(R.id.butPlaybackSpeed,
                new PlaybackSpeedActivityStarter(context).getPendingIntent());
        PendingIntent playPause = MediaButtonStarter.createPendingIntent(context, Player.COMMAND_PLAY_PAUSE);
        views.setOnClickPendingIntent(R.id.butPlay, playPause);
        views.setOnClickPendingIntent(R.id.butPlayExtended, playPause);
        views.setOnClickPendingIntent(R.id.butRew,
                MediaButtonStarter.createPendingIntent(context, Player.COMMAND_SEEK_BACK));
        views.setOnClickPendingIntent(R.id.butFastForward,
                MediaButtonStarter.createPendingIntent(context, Player.COMMAND_SEEK_FORWARD));
        views.setOnClickPendingIntent(R.id.butSkip,
                MediaButtonStarter.createPendingIntent(context, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM));
    }

    private static void bindProgress(RemoteViews views, WidgetState widgetState, int width) {
        TimeSpeedConverter converter = new TimeSpeedConverter(widgetState.playbackSpeed);
        String position = Converter.getDurationStringLong(converter.convert(widgetState.position));
        String length;
        if (UserPreferences.shouldShowRemainingTime()) {
            int remaining = Math.max(0, widgetState.duration - widgetState.position);
            length = "-" + Converter.getDurationStringLong(converter.convert(remaining));
        } else {
            length = Converter.getDurationStringLong(converter.convert(widgetState.duration));
        }
        views.setTextViewText(R.id.txtvPosition, position);
        views.setTextViewText(R.id.txtvLength, length);
        views.setTextViewText(R.id.txtvProgress,
                width >= ROW_RESERVED_WIDTH ? position + " / " + length : position);
        views.setProgressBar(R.id.progressBar, widgetState.duration, widgetState.position, false);
    }

    private static int showButton(RemoteViews views, int button, int freeSlots,
                                  SharedPreferences prefs, String key, int id) {
        boolean show = freeSlots > 0 && PlayerWidget.isButtonEnabled(prefs, key, id);
        views.setViewVisibility(button, show ? View.VISIBLE : View.GONE);
        return show ? freeSlots - 1 : freeSlots;
    }

    private static Bitmap loadCover(Context context, FeedMedia media, boolean asBackground) {
        if (media == null) {
            return null;
        }
        Resources resources = context.getResources();
        if (asBackground) {
            int size = 4 * resources.getDimensionPixelSize(android.R.dimen.app_icon_size);
            return loadCover(context, size, media, new FastBlurTransformation());
        }
        int radius = resources.getDimensionPixelSize(R.dimen.widget_cover_radius);
        return loadCover(context, resources.getDimensionPixelSize(R.dimen.widget_cover_large), media,
                new MultiTransformation<>(new CenterCrop(), new RoundedCorners(radius)));
    }

    private static Bitmap loadCover(Context context, int iconSize, FeedMedia media, Transformation<Bitmap> transform) {
        try {
            return Glide.with(context)
                    .asBitmap()
                    .load(media.getImageLocation())
                    .dontAnimate()
                    .transform(transform)
                    .submit(iconSize, iconSize)
                    .get(500, TimeUnit.MILLISECONDS);
        } catch (Throwable tr1) {
            try {
                return Glide.with(context)
                        .asBitmap()
                        .load(ImageResourceUtils.getFallbackImageLocation(media))
                        .dontAnimate()
                        .transform(transform)
                        .submit(iconSize, iconSize)
                        .get(500, TimeUnit.MILLISECONDS);
            } catch (Throwable tr2) {
                Log.e(TAG, "Error loading the media icon for the widget", tr2);
                return null;
            }
        }
    }
}

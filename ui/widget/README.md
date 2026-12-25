# :ui:widget

This module manages the widget. The icons specified in this module are rasterized to png. This is necessary to support old Android versions that do not support VectorDrawables. This is only needed for external icons - for the icons within the app, appcompat handles drawing the vectors.
Uses `AppWidgetProvider`; widget state is updated via `WidgetUpdaterWorker` (WorkManager) in response to playback state changes.

## Design

The widget follows the design system of the Parity launcher: a flat ground, ink and grey tones, and the Material You colour only for the progress bar. Colours are in `values/colors.xml` and `values-night/colors.xml`, so the launcher picks light or dark. The accent is overridden in the `-v31` folders.

`WidgetUpdater` chooses a layout by size, separately for portrait and landscape:
- `player_widget_large`: cover, title and podcast, progress bar and a row of buttons. Used from 176dp height.
- `player_widget`: a single row. The progress bar, text, cover and extra buttons are hidden when they do not fit.

Both layouts share view ids. `RemoteViews` ignores actions for ids that a layout does not have.

Launchers reuse the inflated views as long as the layout id stays the same. Every update therefore has to set everything that can change, including the empty state. The `_night` aliases in `values/layouts.xml` give dark mode its own ids, so that switching the theme rebuilds the widget.

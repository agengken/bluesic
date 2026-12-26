package id.bluesic;

import android.appwidget.*;
import android.content.*;
import android.widget.RemoteViews;
import org.json.JSONObject;

public final class MusicWidget extends AppWidgetProvider {
  public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
    Core.init(c);
    JSONObject current = Core.state().optJSONObject("track");
    update(c, current == null ? null : current.optString("title"), false);
  }

  static void update(Context c, String title, boolean active) {
    AppWidgetManager manager = AppWidgetManager.getInstance(c);
    ComponentName name = new ComponentName(c, MusicWidget.class);
    if (manager.getAppWidgetIds(name).length == 0) return;
    RemoteViews views = new RemoteViews(c.getPackageName(), R.layout.widget);
    views.setTextViewText(R.id.widget_song, title == null ? "Bluesic" : title);
    views.setImageViewResource(
        R.id.widget_play,
        active ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play);
    views.setOnClickPendingIntent(R.id.widget_song, PlayerService.home(c));
    views.setOnClickPendingIntent(R.id.widget_art, PlayerService.home(c));
    views.setOnClickPendingIntent(
        R.id.widget_prev, title == null ? PlayerService.home(c) : PlayerService.control(c, "prev"));
    views.setOnClickPendingIntent(
        R.id.widget_play, title == null ? PlayerService.home(c) : PlayerService.control(c, "play"));
    views.setOnClickPendingIntent(
        R.id.widget_next, title == null ? PlayerService.home(c) : PlayerService.control(c, "next"));
    manager.updateAppWidget(name, views);
  }
}

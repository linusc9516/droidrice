package local.mocha.offset;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Current weather widget backed by Open-Meteo and the device location. */
public final class WeatherWidget extends AppWidgetProvider {
    @Override public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        WidgetJobs.refreshWeather(context);
    }

    static void refresh(Context context) {
        WidgetJobs.refreshWeather(context);
    }

    static void updateAll(Context context, WeatherFeed.Snapshot snapshot) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        int[] ids = manager.getAppWidgetIds(new ComponentName(context, WeatherWidget.class));
        if (ids.length == 0) return;
        RemoteViews views = build(context, snapshot);
        for (int id : ids) manager.updateAppWidget(id, views);
    }

    static RemoteViews build(Context context, WeatherFeed.Snapshot snapshot) {
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget_weather);
        if (snapshot == null) {
            views.setImageViewResource(R.id.weather_icon, R.drawable.ic_weather_cloud);
            views.setTextViewText(R.id.weather_temp, "—");
            views.setTextViewText(R.id.weather_detail, "Open DroidRice to refresh");
            views.setTextViewText(R.id.weather_updated, "");
        } else if (!snapshot.valid) {
            views.setImageViewResource(R.id.weather_icon, R.drawable.ic_weather_cloud);
            views.setTextViewText(R.id.weather_temp, "—");
            views.setTextViewText(R.id.weather_detail,
                    snapshot.error == null ? "Weather unavailable" : snapshot.error);
            views.setTextViewText(R.id.weather_updated, "");
        } else {
            views.setImageViewResource(R.id.weather_icon, icon(WeatherFeed.icon(snapshot.code)));
            views.setTextViewText(R.id.weather_temp, Math.round(snapshot.temp) + "°");
            String detail = WeatherFeed.condition(snapshot.code)
                    + " · H " + Math.round(snapshot.high) + "° L " + Math.round(snapshot.low) + "°";
            if (snapshot.error != null) detail += " · stale";
            views.setTextViewText(R.id.weather_detail, detail);
            views.setTextViewText(R.id.weather_updated, new SimpleDateFormat("HH:mm",
                    Locale.getDefault()).format(new Date(snapshot.updated)));
        }
        views.setOnClickPendingIntent(R.id.weather_icon, open(context));
        views.setOnClickPendingIntent(R.id.weather_temp, open(context));
        views.setOnClickPendingIntent(R.id.weather_detail, open(context));
        views.setOnClickPendingIntent(R.id.weather_updated, open(context));
        return views;
    }

    private static int icon(String name) {
        return switch (name) {
            case "sun" -> R.drawable.ic_weather_sun;
            case "partly" -> R.drawable.ic_weather_partly;
            case "rain" -> R.drawable.ic_weather_rain;
            case "storm" -> R.drawable.ic_weather_storm;
            case "snow" -> R.drawable.ic_weather_snow;
            case "fog" -> R.drawable.ic_weather_fog;
            default -> R.drawable.ic_weather_cloud;
        };
    }

    private static PendingIntent open(Context context) {
        Intent intent = context.getPackageManager().getLaunchIntentForPackage("com.weather.Weather");
        if (intent == null) intent = new Intent(context, WeatherSetup.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return PendingIntent.getActivity(context, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
}

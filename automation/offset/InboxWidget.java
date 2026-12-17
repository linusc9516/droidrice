package local.mocha.offset;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.widget.RemoteViews;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Mixed inbox widget: Gmail with forwarded mail tag, and Outlook, switched from the top right. */
public final class InboxWidget extends AppWidgetProvider {
    static final String ACTION_VIEW = "local.mocha.offset.INBOX_VIEW";
    private static final int[] ROWS = {
            R.id.inbox_item1, R.id.inbox_item2, R.id.inbox_item3,
            R.id.inbox_item4, R.id.inbox_item5};
    private static final int[] TAGS = {
            R.id.inbox_tag1, R.id.inbox_tag2, R.id.inbox_tag3,
            R.id.inbox_tag4, R.id.inbox_tag5};
    private static final int[] DOTS = {
            R.id.inbox_dot1, R.id.inbox_dot2, R.id.inbox_dot3,
            R.id.inbox_dot4, R.id.inbox_dot5};
    private static final int[] SENDERS = {
            R.id.inbox_sender1, R.id.inbox_sender2, R.id.inbox_sender3,
            R.id.inbox_sender4, R.id.inbox_sender5};
    private static final int[] SUBJECTS = {
            R.id.inbox_subject1, R.id.inbox_subject2, R.id.inbox_subject3,
            R.id.inbox_subject4, R.id.inbox_subject5};
    private static final int[] TIMES = {
            R.id.inbox_time1, R.id.inbox_time2, R.id.inbox_time3,
            R.id.inbox_time4, R.id.inbox_time5};

    @Override public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        WidgetJobs.refreshInbox(context);
    }

    @Override public void onReceive(Context context, Intent intent) {
        if (ACTION_VIEW.equals(intent.getAction())) {
            MailFeed.toggleView(context);
            MailFeed.Result cached = MailFeed.cached(context);
            if (cached == null) cached = new MailFeed.Result(new ArrayList<>(), null, System.currentTimeMillis());
            updateAll(context, cached);
            return;
        }
        super.onReceive(context, intent);
    }

    static void refresh(Context context) {
        WidgetJobs.refreshInbox(context);
    }

    static void updateAll(Context context, MailFeed.Result result) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        int[] ids = manager.getAppWidgetIds(new ComponentName(context, InboxWidget.class));
        if (ids.length == 0) return;
        RemoteViews views = build(context, result);
        for (int id : ids) manager.updateAppWidget(id, views);
    }

    static RemoteViews build(Context context, MailFeed.Result result) {
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget_inbox);
        String view = MailFeed.view(context);
        boolean outlook = "outlook".equals(view);
        List<MailFeed.Message> visible = new ArrayList<>();
        for (MailFeed.Message message : result.messages) {
            if (outlook ? "outlook".equals(message.source) : !"outlook".equals(message.source))
                visible.add(message);
        }
        boolean hasMail = !visible.isEmpty();
        views.setTextViewText(R.id.inbox_updated, result.error != null && !hasMail
                ? "Setup needed"
                : "Updated " + clock(result.updated) + (result.error != null ? " · stale" : ""));
        views.setTextViewText(R.id.inbox_view, outlook ? "OUTLOOK" : "GMAIL");
        views.setTextColor(R.id.inbox_view, outlook ? Colors.peach : Colors.sapphire);
        Intent toggle = new Intent(context, InboxWidget.class).setAction(ACTION_VIEW);
        views.setOnClickPendingIntent(R.id.inbox_view, PendingIntent.getBroadcast(context, 100, toggle,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        for (int i = 0; i < ROWS.length; i++) {
            if (i >= visible.size()) {
                if (i == 0) {
                    views.setViewVisibility(TAGS[0], View.GONE);
                    views.setViewVisibility(DOTS[0], View.GONE);
                    String empty = result.error != null ? result.error
                            : outlook ? "No important Outlook mail" : "No Gmail mail";
                    views.setTextViewText(SENDERS[0], "");
                    views.setTextViewText(SUBJECTS[0], empty);
                    views.setTextViewText(TIMES[0], "");
                    views.setOnClickPendingIntent(ROWS[0], open(context, outlook ? "outlook" : "gmail", 0));
                } else {
                    views.setViewVisibility(ROWS[i], View.GONE);
                }
                continue;
            }
            MailFeed.Message message = visible.get(i);
            views.setViewVisibility(ROWS[i], View.VISIBLE);
            views.setViewVisibility(TAGS[i], View.VISIBLE);
            views.setViewVisibility(DOTS[i], message.unread ? View.VISIBLE : View.GONE);
            views.setTextViewText(TAGS[i], tag(message.source));
            views.setTextColor(TAGS[i], tagColor(message.source));
            views.setTextViewText(SENDERS[i], message.sender);
            views.setTextViewText(SUBJECTS[i], message.subject);
            views.setTextViewText(TIMES[i], ago(message.time, result.updated));
            views.setOnClickPendingIntent(ROWS[i], open(context, message.source, i));
        }
        return views;
    }

    private static String tag(String source) {
        if ("linus".equals(source)) return "LINUS";
        if ("outlook".equals(source)) return "NTU";
        return "GMAIL";
    }

    private static int tagColor(String source) {
        if ("linus".equals(source)) return Colors.sapphire;
        if ("outlook".equals(source)) return Colors.peach;
        return Colors.mauve;
    }

    private static PendingIntent open(Context context, String source, int row) {
        String pkg = "outlook".equals(source) ? "com.microsoft.office.outlook" : "com.google.android.gm";
        Intent intent = context.getPackageManager().getLaunchIntentForPackage(pkg);
        if (intent == null) intent = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_EMAIL);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        int slot = "linus".equals(source) ? 1 : "outlook".equals(source) ? 2 : 0;
        return PendingIntent.getActivity(context, row * 8 + slot, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static String clock(long time) {
        return new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date(time));
    }

    private static String ago(long time, long now) {
        if (time <= 0) return "";
        long delta = Math.max(0, now - time);
        if (delta < 60000) return "now";
        if (delta < 3600000) return (delta / 60000) + "m";
        if (delta < 86400000) return (delta / 3600000) + "h";
        if (delta < 7 * 86400000L) return (delta / 86400000) + "d";
        return new SimpleDateFormat("d MMM", Locale.getDefault()).format(new Date(time));
    }
}

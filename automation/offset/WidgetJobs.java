package local.mocha.offset;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;

/** Runs widget refreshes outside the AppWidgetProvider broadcast timeout. */
public final class WidgetJobs extends JobService {
    private static final int INBOX = 1;
    private static final int WEATHER = 2;

    static void refreshInbox(Context context) {
        schedule(context, INBOX);
    }

    static void refreshWeather(Context context) {
        schedule(context, WEATHER);
    }

    private static void schedule(Context context, int id) {
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        if (scheduler == null) return;
        JobInfo job = new JobInfo.Builder(id, new ComponentName(context, WidgetJobs.class))
                .setMinimumLatency(0).setOverrideDeadline(2000).build();
        scheduler.schedule(job);
    }

    @Override public boolean onStartJob(JobParameters params) {
        new Thread(() -> {
            try {
                if (params.getJobId() == INBOX)
                    InboxWidget.updateAll(this, MailFeed.refresh(this));
                else if (params.getJobId() == WEATHER)
                    WeatherWidget.updateAll(this, WeatherFeed.refresh(this, false));
            } finally {
                jobFinished(params, false);
            }
        }, "DroidRice widget job").start();
        return true;
    }

    @Override public boolean onStopJob(JobParameters params) {
        return false;
    }
}

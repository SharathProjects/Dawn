package app.dawn.launcher;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;

import java.time.Duration;
import java.time.LocalDate;
import java.time.ZonedDateTime;

/** Two jobs: change the wallpaper just after midnight, and download the next one ahead of time. */
public class DailyJob extends JobService {
    private static final int CHANGE = 1, FETCH = 2;

    static void schedule(Context c) {
        JobScheduler js = c.getSystemService(JobScheduler.class);
        if (!Wallpapers.daily(c)) { js.cancelAll(); return; }
        ZonedDateTime now = ZonedDateTime.now();
        long wait = Duration.between(now, now.toLocalDate().plusDays(1).atStartOfDay(now.getZone())).toMillis() + 5_000;
        ComponentName me = new ComponentName(c, DailyJob.class);
        js.schedule(new JobInfo.Builder(CHANGE, me).setMinimumLatency(wait)
                .setOverrideDeadline(wait + 15 * 60_000).setPersisted(true).build());
        js.schedule(new JobInfo.Builder(FETCH, me).setPersisted(true).setRequiredNetworkType(
                Wallpapers.wifiOnly(c) ? JobInfo.NETWORK_TYPE_UNMETERED : JobInfo.NETWORK_TYPE_ANY).build());
    }

    @Override public boolean onStartJob(JobParameters params) {
        Wallpapers.IO.execute(() -> {
            if (params.getJobId() == FETCH) {
                boolean ok = Wallpapers.prefetch(this, LocalDate.now().toEpochDay() + 1);
                jobFinished(params, !ok);
            } else {
                Wallpapers.changeIfNewDay(this);
                jobFinished(params, false);
                schedule(this);
            }
        });
        return true;
    }

    @Override public boolean onStopJob(JobParameters params) { return true; }
}

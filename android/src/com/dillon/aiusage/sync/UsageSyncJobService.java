package com.dillon.aiusage.sync;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;

import com.dillon.aiusage.data.PrefsStore;
import com.dillon.aiusage.data.UsageRepository;
import com.dillon.aiusage.model.UsageModels.UsageSnapshot;
import com.dillon.aiusage.widget.WidgetActionReceiver;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class UsageSyncJobService extends JobService {
    private static final int JOB_ID = 4201;
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();

    @Override
    public boolean onStartJob(JobParameters params) {
        Context appCtx = getApplicationContext();
        EXECUTOR.execute(() -> {
            try {
                UsageSnapshot snap = UsageRepository.refresh(appCtx, false);
                WidgetActionReceiver.updateAllWidgets(appCtx, snap, false);
            } finally {
                jobFinished(params, false);
            }
        });
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return true;
    }

    public static void schedulePeriodic(Context context) {
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        if (scheduler == null) return;

        PrefsStore prefs = new PrefsStore(context);
        int mins = prefs.getRefreshMinutes();
        if (mins <= 0) {
            scheduler.cancel(JOB_ID);
            return;
        }
        long periodMs = Math.max(15L, mins) * 60_000L;
        JobInfo job = new JobInfo.Builder(JOB_ID, new ComponentName(context, UsageSyncJobService.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(periodMs)
                .setPersisted(true)
                .build();
        scheduler.schedule(job);
    }
}

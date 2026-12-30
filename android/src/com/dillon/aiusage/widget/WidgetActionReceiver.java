package com.dillon.aiusage.widget;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import com.dillon.aiusage.data.UsageRepository;
import com.dillon.aiusage.model.UsageModels.UsageSnapshot;
import com.dillon.aiusage.sync.UsageSyncJobService;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class WidgetActionReceiver extends BroadcastReceiver {
    public static final String ACTION_REFRESH = "com.dillon.aiusage.ACTION_REFRESH";
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent != null ? intent.getAction() : "";
        if (Intent.ACTION_BOOT_COMPLETED.equals(action)) {
            UsageSyncJobService.schedulePeriodic(context);
            triggerAsyncRefresh(context, false);
            return;
        }
        if (ACTION_REFRESH.equals(action)) {
            PendingResult pr = goAsync();
            Context appCtx = context.getApplicationContext();
            EXECUTOR.execute(() -> {
                try {
                    UsageSnapshot cached = UsageRepository.loadCachedOrPlaceholder(appCtx);
                    updateAllWidgets(appCtx, cached, true);
                    UsageSnapshot fresh = UsageRepository.refresh(appCtx, true);
                    updateAllWidgets(appCtx, fresh, false);
                } finally {
                    pr.finish();
                }
            });
        }
    }

    public static void triggerAsyncRefresh(Context context, boolean forceScan) {
        Context appCtx = context.getApplicationContext();
        EXECUTOR.execute(() -> {
            UsageSnapshot fresh = UsageRepository.refresh(appCtx, forceScan);
            updateAllWidgets(appCtx, fresh, false);
        });
    }

    public static void updateAllWidgets(Context context, UsageSnapshot snap, boolean isRefreshing) {
        DashboardWidgetProvider.updateAll(context, snap, isRefreshing);
        StripWidgetProvider.updateAll(context, snap, isRefreshing);
    }
}

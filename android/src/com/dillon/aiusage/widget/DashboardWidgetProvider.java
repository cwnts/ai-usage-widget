package com.dillon.aiusage.widget;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.os.Bundle;

import com.dillon.aiusage.data.UsageRepository;
import com.dillon.aiusage.model.UsageModels.UsageSnapshot;
import com.dillon.aiusage.sync.UsageSyncJobService;

public class DashboardWidgetProvider extends AppWidgetProvider {
    @Override
    public void onUpdate(Context context, AppWidgetManager appWidgetManager, int[] appWidgetIds) {
        renderAll(context, appWidgetManager, appWidgetIds, UsageRepository.loadCachedOrPlaceholder(context), false);
        UsageSyncJobService.schedulePeriodic(context);
        WidgetActionReceiver.triggerAsyncRefresh(context, false);
    }

    @Override
    public void onAppWidgetOptionsChanged(Context context, AppWidgetManager appWidgetManager, int appWidgetId, Bundle newOptions) {
        renderAll(context, appWidgetManager, new int[]{appWidgetId}, UsageRepository.loadCachedOrPlaceholder(context), false);
    }

    @Override
    public void onEnabled(Context context) {
        UsageSyncJobService.schedulePeriodic(context);
    }

    public static void updateAll(Context context, UsageSnapshot snap, boolean isRefreshing) {
        AppWidgetManager mgr = AppWidgetManager.getInstance(context);
        int[] ids = mgr.getAppWidgetIds(new ComponentName(context, DashboardWidgetProvider.class));
        if (ids != null && ids.length > 0) {
            renderAll(context, mgr, ids, snap, isRefreshing);
        }
    }

    private static void renderAll(Context context, AppWidgetManager mgr, int[] ids, UsageSnapshot snap, boolean isRefreshing) {
        for (int id : ids) {
            mgr.updateAppWidget(id, WidgetRenderer.renderDashboard(context, mgr, id, snap, isRefreshing));
        }
    }
}

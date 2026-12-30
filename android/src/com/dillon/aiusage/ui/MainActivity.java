package com.dillon.aiusage.ui;

import android.app.Activity;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.dillon.aiusage.R;
import com.dillon.aiusage.data.PrefsStore;
import com.dillon.aiusage.data.UsageRepository;
import com.dillon.aiusage.model.UsageModels.DailyUsage;
import com.dillon.aiusage.model.UsageModels.ModelUsage;
import com.dillon.aiusage.model.UsageModels.ProviderUsage;
import com.dillon.aiusage.model.UsageModels.QuotaWindow;
import com.dillon.aiusage.model.UsageModels.UsageSnapshot;
import com.dillon.aiusage.sync.UsageSyncJobService;
import com.dillon.aiusage.util.FormatUtil;
import com.dillon.aiusage.widget.DashboardWidgetProvider;
import com.dillon.aiusage.widget.StripWidgetProvider;
import com.dillon.aiusage.widget.WidgetActionReceiver;
import com.dillon.aiusage.widget.WidgetGraphics;
import com.dillon.aiusage.widget.WidgetTheme;

import java.time.LocalDate;
import java.time.format.TextStyle;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private LinearLayout contentCol;
    private TextView statusBadge;
    private Button refreshBtn;
    private UsageSnapshot currentSnap;

    private int cBg, cCard, cInner, cText, cMuted, cAccent, cTrack;
    private WidgetTheme.Palette activePalette;
    private ScrollView rootScroll;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        resolveColors();

        ScrollView scroll = new ScrollView(this);
        rootScroll = scroll;
        scroll.setBackgroundColor(cBg);
        scroll.setFillViewport(true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(16), dp(16), dp(28));
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            android.graphics.Insets sys = insets.getInsets(WindowInsets.Type.systemBars());
            v.setPadding(dp(16) + sys.left, dp(12) + sys.top, dp(16) + sys.right, dp(24) + sys.bottom);
            return insets;
        });

        // Header bar
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(0, 0, 0, dp(12));

        LinearLayout titleStack = new LinearLayout(this);
        titleStack.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        titleStack.setLayoutParams(titleLp);

        TextView title = new TextView(this);
        title.setText("AI Usage");
        title.setTextSize(24f);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setTextColor(cText);

        statusBadge = new TextView(this);
        statusBadge.setTextSize(13f);
        statusBadge.setTextColor(cMuted);
        statusBadge.setText("Loading...");

        titleStack.addView(title);
        titleStack.addView(statusBadge);

        refreshBtn = makeActionButton("Refresh", false);
        refreshBtn.setOnClickListener(v -> triggerRefresh(true));

        Button settingsBtn = makeActionButton("Setup", true);
        LinearLayout.LayoutParams setLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        setLp.setMarginStart(dp(8));
        settingsBtn.setLayoutParams(setLp);
        settingsBtn.setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));

        header.addView(titleStack);
        header.addView(refreshBtn);
        header.addView(settingsBtn);

        contentCol = new LinearLayout(this);
        contentCol.setOrientation(LinearLayout.VERTICAL);

        root.addView(header);
        root.addView(contentCol);
        scroll.addView(root);
        setContentView(scroll);

        handleIncomingIntent(getIntent());
        currentSnap = UsageRepository.loadCachedOrPlaceholder(this);
        renderSnapshot(currentSnap);
        UsageSyncJobService.schedulePeriodic(this);
        triggerRefresh(false);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIncomingIntent(intent);
        triggerRefresh(true);
    }

    @Override
    protected void onResume() {
        super.onResume();
        resolveColors();
        if (rootScroll != null) {
            rootScroll.setBackgroundColor(cBg);
        }
        if (currentSnap != null) {
            renderSnapshot(currentSnap);
        }
    }

    private void handleIncomingIntent(Intent intent) {
        if (intent == null) return;
        Uri data = intent.getData();
        if (data != null && "aiusage".equalsIgnoreCase(data.getScheme())) {
            PrefsStore prefs = new PrefsStore(this);
            if (prefs.applyPairingString(data.toString())) {
                Toast.makeText(this, "Paired with PC Bridge!", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void triggerRefresh(boolean forceScan) {
        refreshBtn.setEnabled(false);
        refreshBtn.setText("...");
        IO.execute(() -> {
            UsageSnapshot snap = UsageRepository.refresh(this, forceScan);
            WidgetActionReceiver.updateAllWidgets(this, snap, false);
            mainHandler.post(() -> {
                currentSnap = snap;
                refreshBtn.setEnabled(true);
                refreshBtn.setText("Refresh");
                renderSnapshot(snap);
            });
        });
    }

    private void renderSnapshot(UsageSnapshot snap) {
        contentCol.removeAllViews();
        PrefsStore prefs = new PrefsStore(this);
        boolean showRem = prefs.isShowRemaining();
        long nowMs = System.currentTimeMillis();

        if ("unconfigured".equals(snap.sourceStatus)) {
            statusBadge.setText("Not connected yet");
            contentCol.addView(buildWelcomeCard());
            contentCol.addView(buildPinWidgetsCard());
            return;
        }

        String age = FormatUtil.formatAge(snap.generatedAtMs, nowMs);
        String host = (snap.hostName == null || snap.hostName.isEmpty()) ? "Source" : snap.hostName;
        if (snap.stale || "cached".equals(snap.sourceStatus)) {
            statusBadge.setText("Cached · " + host + (age.isEmpty() ? "" : " · " + age));
        } else if ("offline".equals(snap.sourceStatus)) {
            statusBadge.setText("Offline · " + host);
        } else {
            statusBadge.setText("Live · " + host + (age.isEmpty() || "now".equals(age) ? "" : " · " + age));
        }

        if (snap.errorMessage != null && !snap.errorMessage.isEmpty()) {
            contentCol.addView(buildNoticeCard(snap.errorMessage));
        }

        // Summary & Chart card
        contentCol.addView(buildSummaryCard(snap));

        // Provider Limit Cards
        for (ProviderUsage p : snap.providers) {
            contentCol.addView(buildProviderCard(p, showRem, nowMs));
        }

        // Top Models Card
        List<ModelUsage> models = snap.modelsToday.isEmpty() ? snap.modelsWeek : snap.modelsToday;
        if (!models.isEmpty()) {
            contentCol.addView(buildModelsCard(models, !snap.modelsToday.isEmpty()));
        }

        // Pin Widget Card
        contentCol.addView(buildPinWidgetsCard());
    }

    private View buildWelcomeCard() {
        LinearLayout card = makeCard();
        TextView h = makeHeading("Connect Your AI Usage");
        TextView body = makeSubtext("Pair with your PC's AI Usage Bridge to get live Codex, Claude Pro, and Antigravity/Gemini limits — or add OpenRouter, Anthropic, or OpenAI keys directly in Setup.");
        body.setPadding(0, dp(6), 0, dp(14));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);

        Button setup = makeActionButton("Open Setup", true);
        setup.setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));

        Button paste = makeActionButton("Paste Pair Link", false);
        LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        pLp.setMarginStart(dp(8));
        paste.setLayoutParams(pLp);
        paste.setOnClickListener(v -> pastePairingFromClipboard());

        row.addView(setup);
        row.addView(paste);
        card.addView(h);
        card.addView(body);
        card.addView(row);
        return card;
    }

    private void pastePairingFromClipboard() {
        ClipboardManager cm = getSystemService(ClipboardManager.class);
        if (cm == null || !cm.hasPrimaryClip()) {
            Toast.makeText(this, "Clipboard is empty", Toast.LENGTH_SHORT).show();
            return;
        }
        ClipData.Item item = cm.getPrimaryClip().getItemAt(0);
        CharSequence text = item != null ? item.coerceToText(this) : null;
        if (text != null && new PrefsStore(this).applyPairingString(text.toString())) {
            Toast.makeText(this, "Paired from clipboard!", Toast.LENGTH_SHORT).show();
            triggerRefresh(true);
        } else {
            Toast.makeText(this, "Clipboard didn't contain an aiusage://pair link", Toast.LENGTH_SHORT).show();
        }
    }

    private View buildNoticeCard(String msg) {
        LinearLayout card = makeCard();
        TextView tv = new TextView(this);
        tv.setText("Sync note: " + msg);
        tv.setTextColor(0xFFF59E0B);
        tv.setTextSize(12.5f);
        card.addView(tv);
        return card;
    }

    private View buildSummaryCard(UsageSnapshot snap) {
        LinearLayout card = makeCard();

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView lbl = makeSubtext("Today (" + (snap.todayTimeZone == null ? "UTC" : snap.todayTimeZone) + ") API-Equiv");
        TextView val = new TextView(this);
        val.setText(FormatUtil.formatUsdExact(snap.todayCostUsd));
        val.setTextSize(26f);
        val.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        val.setTextColor(cText);
        left.addView(lbl);
        left.addView(val);

        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setGravity(Gravity.END);
        TextView lbl7 = makeSubtext("7-Day Total");
        TextView val7 = new TextView(this);
        val7.setText(FormatUtil.formatUsdExact(snap.weekCostUsd));
        val7.setTextSize(20f);
        val7.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        val7.setTextColor(cAccent);
        right.addView(lbl7);
        right.addView(val7);

        top.addView(left);
        top.addView(right);
        card.addView(top);

        String tokLine = FormatUtil.formatTokens(snap.todayTotalTokens) + " tokens today";
        if (snap.todayCacheSavingsUsd > 0.01) {
            tokLine += " · " + FormatUtil.formatUsdExact(snap.todayCacheSavingsUsd) + " cache saved";
        }
        if (snap.weekCacheSavingsUsd > 0.01) {
            tokLine += "\n7d: " + FormatUtil.formatTokens(snap.weekTotalTokens)
                    + " tok · " + FormatUtil.formatUsdExact(snap.weekCacheSavingsUsd) + " saved";
        }
        TextView tokTv = makeSubtext(tokLine);
        tokTv.setPadding(0, dp(6), 0, dp(10));
        card.addView(tokTv);

        if (!snap.daily.isEmpty()) {
            ChartView chart = new ChartView(snap.daily);
            LinearLayout.LayoutParams chartLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(118));
            chart.setLayoutParams(chartLp);
            card.addView(chart);
        }

        return card;
    }

    private View buildProviderCard(ProviderUsage p, boolean showRem, long nowMs) {
        LinearLayout card = makeCard();
        int pColor = WidgetTheme.providerColor(activePalette, p.id, FormatUtil.parseColorSafe(p.accentHex, cAccent));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        View dot = new View(this);
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(10), dp(10));
        dotLp.setMarginEnd(dp(8));
        dot.setLayoutParams(dotLp);
        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setShape(GradientDrawable.OVAL);
        dotBg.setColor(pColor);
        dot.setBackground(dotBg);

        TextView name = new TextView(this);
        name.setText(p.name);
        name.setTextSize(17f);
        name.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        name.setTextColor(cText);
        name.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        String spend = p.extraFoot != null && !p.extraFoot.isEmpty()
                ? p.extraFoot
                : (FormatUtil.formatUsdExact(p.todayCostUsd) + " today · " + FormatUtil.formatUsd(p.weekCostUsd) + " 7d");
        TextView spendTv = makeSubtext(spend);

        header.addView(dot);
        header.addView(name);
        header.addView(spendTv);
        card.addView(header);

        if (p.subtitle != null && !p.subtitle.isEmpty()) {
            TextView sub = makeSubtext(p.subtitle);
            sub.setPadding(dp(18), dp(2), 0, dp(8));
            card.addView(sub);
        }

        for (QuotaWindow w : p.windows) {
            double used = (w.resetsAtMs > 0L && nowMs >= w.resetsAtMs) ? 0.0 : w.usedPercent;
            double disp = showRem ? Math.max(0.0, 100.0 - used) : used;

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(0, dp(6), 0, dp(3));

            TextView lbl = new TextView(this);
            lbl.setText(w.label + " · " + String.format(Locale.US, "%.0f%% %s", disp, showRem ? "left" : "used"));
            lbl.setTextSize(13f);
            lbl.setTextColor(used >= 95.0 ? 0xFFEF4444 : cText);
            lbl.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            String rst = "";
            if (w.resetsAtMs > 0L) {
                rst = FormatUtil.formatCountdown(w.resetsAtMs, nowMs) + " (" + FormatUtil.formatLocalReset(w.resetsAtMs) + ")";
            }
            TextView rstTv = makeSubtext(rst);
            rstTv.setTextSize(11.5f);

            row.addView(lbl);
            row.addView(rstTv);
            card.addView(row);

            double barPct = showRem ? Math.max(0.0, 100.0 - used) : used;
            ProgressBarView bar = new ProgressBarView(barPct, WidgetGraphics.quotaFillColor(used, pColor));
            LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(8));
            barLp.bottomMargin = dp(4);
            bar.setLayoutParams(barLp);
            card.addView(bar);
        }
        return card;
    }

    private View buildModelsCard(List<ModelUsage> models, boolean isToday) {
        LinearLayout card = makeCard();
        card.addView(makeHeading(isToday ? "Models Today" : "Top Models (7 Days)"));
        int limit = Math.min(6, models.size());
        for (int i = 0; i < limit; i++) {
            ModelUsage m = models.get(i);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(0, dp(6), 0, dp(2));

            TextView name = new TextView(this);
            name.setText(m.model);
            name.setTextColor(cText);
            name.setTextSize(13f);
            name.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            TextView stat = makeSubtext(FormatUtil.formatTokens(m.totalTokens) + " · " + FormatUtil.formatUsdExact(m.costUsd));
            row.addView(name);
            row.addView(stat);
            card.addView(row);
        }
        return card;
    }

    private View buildPinWidgetsCard() {
        LinearLayout card = makeCard();
        card.addView(makeHeading("Home Screen Widgets"));
        TextView sub = makeSubtext("Add directly to your Pixel home screen or resize from 2×2 to 4×4.");
        sub.setPadding(0, dp(4), 0, dp(10));
        card.addView(sub);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);

        Button pinDash = makeActionButton("+ 4×2 Dashboard", true);
        pinDash.setOnClickListener(v -> requestPin(DashboardWidgetProvider.class));

        Button pinStrip = makeActionButton("+ 4×1 Strip", false);
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp2.setMarginStart(dp(8));
        pinStrip.setLayoutParams(lp2);
        pinStrip.setOnClickListener(v -> requestPin(StripWidgetProvider.class));

        row.addView(pinDash);
        row.addView(pinStrip);
        card.addView(row);
        return card;
    }

    private void requestPin(Class<?> providerCls) {
        AppWidgetManager mgr = getSystemService(AppWidgetManager.class);
        if (mgr == null || !mgr.isRequestPinAppWidgetSupported()) {
            Toast.makeText(this, "Long-press your Pixel home screen -> Widgets -> AI Usage", Toast.LENGTH_LONG).show();
            return;
        }
        ComponentName comp = new ComponentName(this, providerCls);
        Intent callback = new Intent(this, WidgetActionReceiver.class);
        callback.setAction(WidgetActionReceiver.ACTION_REFRESH);
        PendingIntent pi = PendingIntent.getBroadcast(
                this, 200, callback, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        mgr.requestPinAppWidget(comp, null, pi);
    }

    private LinearLayout makeCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(12);
        card.setLayoutParams(lp);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(cCard);
        bg.setCornerRadius(dp(20));
        card.setBackground(bg);
        return card;
    }

    private TextView makeHeading(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(16f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tv.setTextColor(cText);
        return tv;
    }

    private TextView makeSubtext(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(12.5f);
        tv.setTextColor(cMuted);
        return tv;
    }

    private Button makeActionButton(String label, boolean primary) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(13f);
        b.setPadding(dp(14), dp(8), dp(14), dp(8));
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(14));
        bg.setColor(primary ? cAccent : cInner);
        b.setBackground(bg);
        b.setTextColor(primary ? 0xFFFFFFFF : cText);
        return b;
    }

    private void resolveColors() {
        PrefsStore prefs = new PrefsStore(this);
        activePalette = WidgetTheme.resolve(this, prefs.getWidgetTheme());
        cBg = activePalette.appBg;
        cCard = activePalette.appCard;
        cInner = activePalette.appInner;
        cText = activePalette.textPrimary;
        cMuted = activePalette.textMuted;
        cAccent = activePalette.accent;
        cTrack = activePalette.barTrack;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private final class ProgressBarView extends View {
        private final double pct;
        private final int color;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        ProgressBarView(double pct, int color) {
            super(MainActivity.this);
            this.pct = Math.max(0.0, Math.min(100.0, pct));
            this.color = color;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            float r = h / 2f;
            paint.setColor(cTrack);
            canvas.drawRoundRect(new RectF(0, 0, w, h), r, r, paint);
            if (pct > 0) {
                float fw = Math.max(h, (float) (w * (pct / 100.0)));
                paint.setColor(color);
                canvas.drawRoundRect(new RectF(0, 0, fw, h), r, r, paint);
            }
        }
    }

    private final class ChartView extends View {
        private final List<DailyUsage> daily;
        private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        ChartView(List<DailyUsage> daily) {
            super(MainActivity.this);
            this.daily = daily;
            textPaint.setColor(cMuted);
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setTextSize(dp(10));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (daily.isEmpty()) return;
            float w = getWidth();
            float h = getHeight();
            float topPad = dp(14);
            float botPad = dp(18);
            float chartH = h - topPad - botPad;
            float base = topPad + chartH;

            double maxUsd = 1.0;
            for (DailyUsage d : daily) {
                if (d.costUsd > maxUsd) maxUsd = d.costUsd;
            }

            int n = daily.size();
            float slot = w / n;
            float bw = Math.min(slot * 0.55f, dp(28));
            float r = dp(4);

            for (int i = 0; i < n; i++) {
                DailyUsage d = daily.get(i);
                float cx = slot * i + slot / 2f;
                float l = cx - bw / 2f;
                float rr = cx + bw / 2f;

                barPaint.setColor(cTrack);
                barPaint.setAlpha(80);
                canvas.drawRoundRect(new RectF(l, topPad, rr, base), r, r, barPaint);
                barPaint.setAlpha(255);

                float curBot = base;
                if (d.costUsd > 0.005) {
                    if (d.byProvider.isEmpty()) {
                        float bh = Math.max(dp(3), (float) ((d.costUsd / maxUsd) * chartH));
                        barPaint.setColor(cAccent);
                        canvas.drawRoundRect(new RectF(l, curBot - bh, rr, curBot), r, r, barPaint);
                    } else {
                        for (Map.Entry<String, Double> e : d.byProvider.entrySet()) {
                            if (e.getValue() <= 0.0) continue;
                            float sh = Math.max(dp(2), (float) ((e.getValue() / maxUsd) * chartH));
                            barPaint.setColor(WidgetTheme.providerColor(activePalette, e.getKey(), cAccent));
                            float segTop = Math.max(topPad, curBot - sh);
                            canvas.drawRoundRect(new RectF(l, segTop, rr, curBot), r * 0.6f, r * 0.6f, barPaint);
                            curBot = segTop - dp(1);
                        }
                    }
                    canvas.drawText(FormatUtil.formatUsd(d.costUsd), cx, Math.max(dp(10), curBot - dp(3)), textPaint);
                }
                String lbl = "";
                try {
                    lbl = LocalDate.parse(d.day).getDayOfWeek().getDisplayName(TextStyle.SHORT, Locale.US);
                } catch (Exception ignored) {}
                canvas.drawText(lbl, cx, h - dp(3), textPaint);
            }
        }
    }
}

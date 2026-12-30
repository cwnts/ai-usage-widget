package com.dillon.aiusage.ui;

import android.app.Activity;
import android.appwidget.AppWidgetManager;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.WindowInsets;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import com.dillon.aiusage.R;
import com.dillon.aiusage.data.PrefsStore;
import com.dillon.aiusage.data.UsageRepository;
import com.dillon.aiusage.model.UsageModels.UsageSnapshot;
import com.dillon.aiusage.sync.UsageSyncJobService;
import com.dillon.aiusage.widget.WidgetActionReceiver;
import com.dillon.aiusage.widget.WidgetTheme;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class SettingsActivity extends Activity {
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private int appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID;
    private int cBg, cCard, cInner, cText, cMuted, cAccent;

    private EditText etPairLink, etPrimaryUrl, etFallbackUrl, etBridgeToken;
    private EditText etOpenRouter, etAnthropic, etOpenAi, etCustomUrl, etCustomToken;
    private Spinner spTheme, spInterval;
    private CheckBox cbRemaining, cbSpend;
    private TextView tvTestResult;

    private static final String[] THEME_KEYS = {
            PrefsStore.THEME_CRIMSON,
            PrefsStore.THEME_BLOODGLASS,
            PrefsStore.THEME_OLED,
            PrefsStore.THEME_GLASS,
            PrefsStore.THEME_CYBER,
            PrefsStore.THEME_EMERALD,
            PrefsStore.THEME_AMBER,
            PrefsStore.THEME_YOU,
            PrefsStore.THEME_LIGHT
    };
    private static final String[] THEME_LABELS = {
            "Crimson Noir (Black & Red)",
            "Black & Red Glass",
            "OLED Void",
            "Obsidian Glass",
            "Cyber Neon",
            "Matrix Emerald",
            "Terminal Amber",
            "Material You (Dynamic)",
            "Clean Light"
    };
    private static final int[] INTERVAL_MINS = {15, 30, 60, 0};
    private static final String[] INTERVAL_LABELS = {
            "Every 15 min", "Every 30 min", "Every 60 min", "Manual + App Open"
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setResult(RESULT_CANCELED);
        Bundle extras = getIntent() != null ? getIntent().getExtras() : null;
        if (extras != null) {
            appWidgetId = extras.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID);
        }

        PrefsStore prefs = new PrefsStore(this);
        WidgetTheme.Palette pal = WidgetTheme.resolve(this, prefs.getWidgetTheme());
        cBg = pal.appBg;
        cCard = pal.appCard;
        cInner = pal.appInner;
        cText = pal.textPrimary;
        cMuted = pal.textMuted;
        cAccent = pal.accent;

        ScrollView scroll = new ScrollView(this);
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

        TextView title = new TextView(this);
        title.setText("Widget & Source Setup");
        title.setTextSize(22f);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setTextColor(cText);
        title.setPadding(0, 0, 0, dp(12));
        root.addView(title);

        // Card 1: Quick Pair
        LinearLayout pairCard = makeCard();
        pairCard.addView(makeHeading("Quick Pair (PC Bridge)"));
        pairCard.addView(makeLabel("Paste aiusage://pair?... or http://.../pair?t=... link"));
        etPairLink = makeField("aiusage://pair?url=http://192.168.1.10:8775&token=...", "", false);
        pairCard.addView(etPairLink);
        Button applyPair = makeButton("Apply Pairing Link", false);
        applyPair.setOnClickListener(v -> applyPairLink());
        pairCard.addView(applyPair);
        root.addView(pairCard);

        // Card 2: PC Bridge Details
        LinearLayout bridgeCard = makeCard();
        bridgeCard.addView(makeHeading("PC Usage Bridge (From Here)"));
        bridgeCard.addView(makeLabel("Primary URL (LAN IP or Tailscale/Tunnel)"));
        etPrimaryUrl = makeField("http://192.168.1.10:8775", prefs.getPrimaryUrl(), false);
        bridgeCard.addView(etPrimaryUrl);

        bridgeCard.addView(makeLabel("Fallback / Remote URL (optional)"));
        etFallbackUrl = makeField("http://192.168.1.20:8775 or https://...", prefs.getFallbackUrl(), false);
        bridgeCard.addView(etFallbackUrl);

        bridgeCard.addView(makeLabel("Bearer Token"));
        etBridgeToken = makeField("Token from bridge", prefs.getBridgeToken(), true);
        bridgeCard.addView(etBridgeToken);

        LinearLayout testRow = new LinearLayout(this);
        testRow.setOrientation(LinearLayout.HORIZONTAL);
        testRow.setGravity(Gravity.CENTER_VERTICAL);
        Button testBtn = makeButton("Test Bridge", false);
        tvTestResult = makeLabel("");
        tvTestResult.setPadding(dp(10), 0, 0, 0);
        testBtn.setOnClickListener(v -> testConnection());
        testRow.addView(testBtn);
        testRow.addView(tvTestResult);
        bridgeCard.addView(testRow);
        root.addView(bridgeCard);

        // Card 3: Direct APIs ("or wherever")
        LinearLayout apiCard = makeCard();
        apiCard.addView(makeHeading("Direct Cloud APIs (Optional / Anywhere)"));
        apiCard.addView(makeLabel("OpenRouter API Key"));
        etOpenRouter = makeField("sk-or-v1-...", prefs.getOpenRouterKey(), true);
        apiCard.addView(etOpenRouter);

        apiCard.addView(makeLabel("Anthropic Admin API Key"));
        etAnthropic = makeField("sk-ant-admin-...", prefs.getAnthropicAdminKey(), true);
        apiCard.addView(etAnthropic);

        apiCard.addView(makeLabel("OpenAI Admin API Key"));
        etOpenAi = makeField("sk-admin-...", prefs.getOpenAiAdminKey(), true);
        apiCard.addView(etOpenAi);

        apiCard.addView(makeLabel("Custom Usage JSON Endpoint"));
        etCustomUrl = makeField("https://example.com/usage.json", prefs.getCustomJsonUrl(), false);
        apiCard.addView(etCustomUrl);

        apiCard.addView(makeLabel("Custom Endpoint Bearer Token"));
        etCustomToken = makeField("Optional bearer token", prefs.getCustomJsonToken(), true);
        apiCard.addView(etCustomToken);
        root.addView(apiCard);

        // Card 4: Appearance & Behavior
        LinearLayout appCard = makeCard();
        appCard.addView(makeHeading("Widget Appearance"));
        appCard.addView(makeLabel("Theme"));
        spTheme = new Spinner(this);
        spTheme.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, THEME_LABELS));
        String curTheme = prefs.getWidgetTheme();
        for (int i = 0; i < THEME_KEYS.length; i++) {
            if (THEME_KEYS[i].equals(curTheme)) spTheme.setSelection(i);
        }
        appCard.addView(spTheme);

        appCard.addView(makeLabel("Background Sync"));
        spInterval = new Spinner(this);
        spInterval.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, INTERVAL_LABELS));
        int curInt = prefs.getRefreshMinutes();
        for (int i = 0; i < INTERVAL_MINS.length; i++) {
            if (INTERVAL_MINS[i] == curInt) spInterval.setSelection(i);
        }
        appCard.addView(spInterval);

        cbRemaining = new CheckBox(this);
        cbRemaining.setText("Show % Remaining instead of % Used");
        cbRemaining.setTextColor(cText);
        cbRemaining.setChecked(prefs.isShowRemaining());
        appCard.addView(cbRemaining);

        cbSpend = new CheckBox(this);
        cbSpend.setText("Show $ Spend & Tokens on Widget");
        cbSpend.setTextColor(cText);
        cbSpend.setChecked(prefs.isShowSpendOnWidget());
        appCard.addView(cbSpend);
        root.addView(appCard);

        Button saveBtn = makeButton("Save & Refresh Widgets", true);
        saveBtn.setOnClickListener(v -> saveAndFinish());
        root.addView(saveBtn);

        scroll.addView(root);
        setContentView(scroll);
    }

    private void applyPairLink() {
        String raw = etPairLink.getText().toString().trim();
        PrefsStore tmp = new PrefsStore(this);
        if (tmp.applyPairingString(raw)) {
            etPrimaryUrl.setText(tmp.getPrimaryUrl());
            etFallbackUrl.setText(tmp.getFallbackUrl());
            etBridgeToken.setText(tmp.getBridgeToken());
            Toast.makeText(this, "Pairing details filled! Tap Save & Refresh.", Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(this, "Invalid link format", Toast.LENGTH_SHORT).show();
        }
    }

    private void testConnection() {
        String url = etPrimaryUrl.getText().toString().trim();
        tvTestResult.setText("Testing...");
        IO.execute(() -> {
            try {
                String res = UsageRepository.testHealth(url);
                mainHandler.post(() -> {
                    tvTestResult.setText("OK: " + res);
                    tvTestResult.setTextColor(0xFF10B981);
                });
            } catch (Exception exc) {
                mainHandler.post(() -> {
                    tvTestResult.setText("Failed: " + exc.getMessage());
                    tvTestResult.setTextColor(0xFFEF4444);
                });
            }
        });
    }

    private void saveAndFinish() {
        PrefsStore prefs = new PrefsStore(this);
        prefs.saveSources(
                etPrimaryUrl.getText().toString(),
                etFallbackUrl.getText().toString(),
                etBridgeToken.getText().toString(),
                etOpenRouter.getText().toString(),
                etAnthropic.getText().toString(),
                etOpenAi.getText().toString(),
                etCustomUrl.getText().toString(),
                etCustomToken.getText().toString()
        );
        String theme = THEME_KEYS[spTheme.getSelectedItemPosition()];
        int interval = INTERVAL_MINS[spInterval.getSelectedItemPosition()];
        prefs.saveAppearance(theme, cbRemaining.isChecked(), cbSpend.isChecked(), interval);
        UsageSyncJobService.schedulePeriodic(this);

        IO.execute(() -> {
            UsageSnapshot snap = UsageRepository.refresh(this, true);
            WidgetActionReceiver.updateAllWidgets(this, snap, false);
            mainHandler.post(() -> {
                Toast.makeText(this, "Saved (" + snap.sourceStatus + ")", Toast.LENGTH_SHORT).show();
                if (appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                    Intent res = new Intent();
                    res.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId);
                    setResult(RESULT_OK, res);
                } else {
                    setResult(RESULT_OK);
                }
                finish();
            });
        });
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

    private TextView makeHeading(String txt) {
        TextView tv = new TextView(this);
        tv.setText(txt);
        tv.setTextSize(16f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tv.setTextColor(cText);
        tv.setPadding(0, 0, 0, dp(6));
        return tv;
    }

    private TextView makeLabel(String txt) {
        TextView tv = new TextView(this);
        tv.setText(txt);
        tv.setTextSize(12f);
        tv.setTextColor(cMuted);
        tv.setPadding(0, dp(6), 0, dp(2));
        return tv;
    }

    private EditText makeField(String hint, String value, boolean secret) {
        EditText et = new EditText(this);
        et.setHint(hint);
        et.setText(value);
        et.setTextColor(cText);
        et.setHintTextColor(cMuted);
        et.setTextSize(13.5f);
        et.setSingleLine(true);
        if (secret) {
            et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        } else {
            et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        }
        et.setPadding(dp(12), dp(10), dp(12), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(cInner);
        bg.setCornerRadius(dp(12));
        et.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(6);
        et.setLayoutParams(lp);
        return et;
    }

    private Button makeButton(String label, boolean primary) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(13.5f);
        b.setPadding(dp(16), dp(10), dp(16), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(14));
        bg.setColor(primary ? cAccent : cInner);
        b.setBackground(bg);
        b.setTextColor(primary ? 0xFFFFFFFF : cText);
        return b;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}

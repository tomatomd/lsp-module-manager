package com.yg.lspmodmanager;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

public final class MainActivity extends Activity {
    private static final int STATUS_SUCCESS = 0;
    private static final int STATUS_FAIL = 1;
    private static final int STATUS_SKIP = 2;
    private static final String ALL_KEY = "__all__";
    private static final Pattern SAFE_PKG = Pattern.compile("[A-Za-z0-9_][A-Za-z0-9_.]*");

    // Tone indices for system_accent/neutral resource arrays: suffix maps to tone inversely.
    private static final int T0 = 0, T10 = 1, T50 = 2, T100 = 3, T200 = 4, T300 = 5, T400 = 6,
            T500 = 7, T600 = 8, T700 = 9, T800 = 10, T900 = 11, T1000 = 12;

    private static final class Palette {
        boolean dark;
        int background, onBackground, surface, onSurface, surfaceVariant, onSurfaceVariant;
        int surfaceContainerLow, surfaceContainer, surfaceContainerHigh, surfaceContainerHighest;
        int outline, outlineVariant;
        int primary, onPrimary, primaryContainer, onPrimaryContainer;
        int secondary, onSecondary, secondaryContainer, onSecondaryContainer;
        int tertiary, onTertiary, tertiaryContainer, onTertiaryContainer;
        int error, onError, errorContainer, onErrorContainer;
    }

    private Palette pal;
    private boolean miuix;
    private SharedPreferences prefs;

    private LspRepository repo;
    private int currentUserId;
    private final List<LspRepository.ModuleInfo> modules = new ArrayList<>();
    private int scopeRows = 0;
    private boolean loading = false;
    private boolean stopping = false;
    private boolean rootConnected = false;
    private String loadError;
    private String bannerText = "准备读取本机 LSPosed 模块…";
    private String bannerKind = "info";
    private final List<String> lastDetails = new ArrayList<>();
    private final Set<String> expanded = new HashSet<>();
    private final Map<String, ScopeStatus> statuses = new HashMap<>();
    private String activeStopKey;
    private String activeStopName = "";
    private int stopTotal = 0;
    private int stopDone = 0;
    private ConcurrentLinkedQueue<StopResult> stopResults;
    private final Map<String, TextView> stopButtons = new HashMap<>();
    private final Map<String, Drawable> iconCache = new HashMap<>();
    private Drawable defaultIcon;

    private TextView subtitleView;
    private FrameLayout refreshButton;
    private TextView styleButton;
    private ImageView refreshIcon;
    private TextView globalButton;
    private TextView banner;
    private FrameLayout searchWrap;
    private EditText searchBox;
    private LinearLayout modulesContainer;

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());

    private static final class ScopeStatus {
        final int kind;
        final String text;
        final String detail;

        ScopeStatus(int kind, String text, String detail) {
            this.kind = kind;
            this.text = text;
            this.detail = detail;
        }
    }

    private static final class StopPlan {
        final List<LspRepository.ScopeApp> targets = new ArrayList<>();
        final List<LspRepository.ScopeApp> skipped = new ArrayList<>();
        final Map<String, String> skipReasons = new HashMap<>();
        final Set<String> seen = new HashSet<>();
    }

    private static final class StopResult {
        final int code;
        final int userId;
        final String pkg;
        final String message;
        final boolean ok;

        StopResult(int code, int userId, String pkg, String message, boolean ok) {
            this.code = code;
            this.userId = userId;
            this.pkg = pkg;
            this.message = message;
            this.ok = ok;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences("lspmodmanager", MODE_PRIVATE);
        miuix = "miuix".equals(prefs.getString("style", "m3"));
        int uiMode = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        pal = loadPaletteForStyle(this, uiMode == Configuration.UI_MODE_NIGHT_YES, miuix);
        Window window = getWindow();
        window.setStatusBarColor(pal.background);
        window.setNavigationBarColor(pal.background);
        int flags = window.getDecorView().getSystemUiVisibility();
        if (pal.dark) {
            flags &= ~(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        } else {
            flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        window.getDecorView().setSystemUiVisibility(flags);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        repo = new LspRepository(this);
        currentUserId = android.os.Process.myUid() / 100000;
        defaultIcon = getPackageManager().getDefaultActivityIcon();
        buildUi();
        loadModules();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        io.shutdownNow();
        ui.removeCallbacksAndMessages(null);
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        int uiMode = newConfig.uiMode & Configuration.UI_MODE_NIGHT_MASK;
        pal = loadPaletteForStyle(this, uiMode == Configuration.UI_MODE_NIGHT_YES, miuix);
        rebuildUi();
    }

    private void toggleStyle() {
        miuix = !miuix;
        prefs.edit().putString("style", miuix ? "miuix" : "m3").apply();
        int uiMode = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        pal = loadPaletteForStyle(this, uiMode == Configuration.UI_MODE_NIGHT_YES, miuix);
        rebuildUi();
    }

    private void rebuildUi() {
        String query = searchBox == null ? "" : searchBox.getText().toString();
        Window window = getWindow();
        window.setStatusBarColor(pal.background);
        window.setNavigationBarColor(pal.background);
        int flags = window.getDecorView().getSystemUiVisibility();
        if (pal.dark) {
            flags &= ~(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        } else {
            flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        window.getDecorView().setSystemUiVisibility(flags);
        stopButtons.clear();
        buildUi();
        if (!query.isEmpty()) {
            searchBox.setText(query);
        }
        updateAll();
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(pal.background);
        root.setFitsSystemWindows(true);
        root.setPadding(dp(16), dp(14), dp(16), 0);
        setContentView(root);

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout titleBlock = new LinearLayout(this);
        titleBlock.setOrientation(LinearLayout.VERTICAL);
        TextView title = text("LSP 模块管家", 22, pal.onSurface, true);
        title.setLetterSpacing(0.01f);
        titleBlock.addView(title);
        subtitleView = text("准备读取本机 LSPosed 模块", 12.5f, pal.onSurfaceVariant, false);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = dp(5);
        titleBlock.addView(subtitleView, subLp);
        titleRow.addView(titleBlock, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        refreshButton = new FrameLayout(this);
        refreshButton.setBackground(rippleBg(pal.secondaryContainer, 22,
                withAlpha(pal.onSecondaryContainer, 0.14f)));
        refreshIcon = icon(R.drawable.ic_refresh_24, pal.onSecondaryContainer);
        FrameLayout.LayoutParams refreshIconLp = new FrameLayout.LayoutParams(dp(24), dp(24));
        refreshIconLp.gravity = Gravity.CENTER;
        refreshButton.addView(refreshIcon, refreshIconLp);
        refreshButton.setContentDescription("重新读取 LSPosed 模块");
        refreshButton.setOnClickListener(v -> {
            if (!loading && !stopping) {
                loadModules();
            }
        });
        LinearLayout.LayoutParams refreshLp = new LinearLayout.LayoutParams(dp(44), dp(44));
        refreshLp.leftMargin = dp(10);
        titleRow.addView(refreshButton, refreshLp);

        styleButton = text(miuix ? "MIUIX" : "M3", 12.5f, pal.onSecondaryContainer, true);
        styleButton.setGravity(Gravity.CENTER);
        styleButton.setPadding(dp(10), 0, dp(10), 0);
        styleButton.setBackground(rippleBg(pal.secondaryContainer, 14,
                withAlpha(pal.onSecondaryContainer, 0.14f)));
        styleButton.setContentDescription("切换界面风格（当前 " + (miuix ? "MIUIX" : "Material 3") + "）");
        styleButton.setOnClickListener(v -> toggleStyle());
        LinearLayout.LayoutParams styleLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(36));
        styleLp.leftMargin = dp(8);
        titleRow.addView(styleButton, styleLp);
        root.addView(titleRow);

        globalButton = text("一键停止全部作用域应用", 15, pal.onPrimary, true);
        globalButton.setGravity(Gravity.CENTER);
        globalButton.setPadding(dp(16), 0, dp(16), 0);
        globalButton.setOnClickListener(v -> {
            if (!loading && !stopping && rootConnected) {
                requestStop(null);
            }
        });
        LinearLayout.LayoutParams globalLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(54));
        globalLp.topMargin = dp(18);
        root.addView(globalButton, globalLp);

        banner = text("", 13, pal.onSecondaryContainer, false);
        banner.setLineSpacing(0f, 1.2f);
        banner.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams bannerLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        bannerLp.topMargin = dp(12);
        root.addView(banner, bannerLp);

        searchWrap = new FrameLayout(this);
        if (miuix) {
            searchWrap.setBackground(roundRect(pal.surfaceContainerLow, 14, pal.outlineVariant, 1));
        } else {
            searchWrap.setBackground(roundRect(pal.surfaceContainerHigh, 26, 0, 0));
        }
        searchBox = new EditText(this);
        searchBox.setSingleLine(true);
        searchBox.setGravity(Gravity.CENTER_VERTICAL);
        searchBox.setHint("搜索模块、包名或作用域应用");
        searchBox.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        searchBox.setTextColor(pal.onSurface);
        searchBox.setHintTextColor(pal.onSurfaceVariant);
        searchBox.setBackground(null);
        searchBox.setPadding(dp(48), 0, dp(18), 0);
        searchBox.setInputType(InputType.TYPE_CLASS_TEXT);
        searchBox.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        searchBox.setHighlightColor(withAlpha(pal.primary, 0.25f));
        searchBox.setContentDescription("搜索模块或作用域应用");
        searchWrap.addView(searchBox, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, dp(52)));
        ImageView searchIcon = icon(R.drawable.ic_search_24, pal.onSurfaceVariant);
        FrameLayout.LayoutParams searchIconLp = new FrameLayout.LayoutParams(dp(22), dp(22));
        searchIconLp.gravity = Gravity.CENTER_VERTICAL | Gravity.START;
        searchIconLp.leftMargin = dp(16);
        searchWrap.addView(searchIcon, searchIconLp);
        searchBox.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                renderModules();
            }
        });
        LinearLayout.LayoutParams searchLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(52));
        searchLp.topMargin = dp(12);
        root.addView(searchWrap, searchLp);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        modulesContainer = new LinearLayout(this);
        modulesContainer.setOrientation(LinearLayout.VERTICAL);
        modulesContainer.setPadding(0, dp(12), 0, dp(32));
        scroll.addView(modulesContainer, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
    }

    private void loadModules() {
        if (loading || stopping) {
            return;
        }
        loading = true;
        loadError = null;
        bannerText = "正在读取本机 LSPosed 模块配置…";
        bannerKind = "info";
        lastDetails.clear();
        statuses.clear();
        updateAll();
        io.execute(() -> {
            try {
                LspRepository.Snapshot snapshot = repo.load();
                ui.post(() -> onLoaded(snapshot));
            } catch (Throwable t) {
                String message = t.getMessage();
                if (message == null || message.trim().isEmpty()) {
                    message = t.getClass().getSimpleName();
                }
                final String finalMessage = message;
                ui.post(() -> onLoadFailed(finalMessage));
            }
        });
    }

    private void onLoaded(LspRepository.Snapshot snapshot) {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        modules.clear();
        modules.addAll(snapshot.modules);
        scopeRows = snapshot.scopeRows;
        loading = false;
        rootConnected = true;
        loadError = null;
        statuses.clear();
        lastDetails.clear();
        Set<String> existing = new HashSet<>();
        for (LspRepository.ModuleInfo module : modules) {
            if (expanded.contains(module.pkg)) {
                existing.add(module.pkg);
            }
        }
        expanded.retainAll(existing);
        if (modules.isEmpty()) {
            bannerText = "读取成功，LSPosed 中暂时没有模块记录";
            bannerKind = "warn";
        } else {
            bannerText = "已自动读取 " + modules.size() + " 个模块 · " + scopeRows
                    + " 条作用域，点模块展开查看";
            bannerKind = "info";
        }
        updateAll();
    }

    private void onLoadFailed(String message) {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        loading = false;
        rootConnected = false;
        loadError = message;
        statuses.clear();
        lastDetails.clear();
        if (modules.isEmpty()) {
            bannerText = "读取失败：" + message;
            bannerKind = "error";
        } else {
            bannerText = "刷新失败，仍显示上次读取的 " + modules.size() + " 个模块：" + message;
            bannerKind = "warn";
        }
        updateAll();
    }

    private void updateAll() {
        updateHeader();
        styleBanner();
        renderModules();
    }

    private void updateHeader() {
        int scopeCount = 0;
        for (LspRepository.ModuleInfo module : modules) {
            scopeCount += module.scopes.size();
        }
        String subtitle;
        if (loading) {
            subtitle = "正在读取本机 LSPosed 模块…";
        } else if (rootConnected) {
            subtitle = "Root 已连接 · " + modules.size() + " 个模块 · " + scopeRows + " 条作用域";
        } else if (!modules.isEmpty()) {
            subtitle = "Root 未连接 · 显示上次读取结果";
        } else {
            subtitle = "Root 未连接";
        }
        subtitleView.setText(subtitle);
        boolean canRefresh = !loading && !stopping;
        refreshButton.setEnabled(canRefresh);
        refreshButton.setAlpha(canRefresh ? 1f : 0.38f);
        refreshButton.setContentDescription(loading ? "正在读取 LSPosed 模块" : "重新读取 LSPosed 模块");

        stopButtons.put(ALL_KEY, globalButton);
        boolean globalBusy = stopping && ALL_KEY.equals(activeStopKey);
        StopPlan allPlan = collectAllPlan();
        int allCount = allPlan.targets.size();
        if (loading) {
            globalButton.setText("正在读取模块…");
        } else if (!rootConnected) {
            globalButton.setText(modules.isEmpty() ? "读取失败，点刷新重试" : "Root 未连接，点刷新重试");
        } else if (globalBusy) {
            globalButton.setText("正在停止全部作用域应用 " + stopDone + "/" + stopTotal);
        } else if (stopping) {
            globalButton.setText("正在停止其他任务…");
        } else if (allCount == 0) {
            globalButton.setText(modules.isEmpty() ? "没有可停止的应用" : "暂无可停止的作用域应用");
        } else {
            globalButton.setText("一键停止全部作用域应用 · " + allCount);
        }
        boolean globalEnabled = !loading && rootConnected && !stopping && allCount > 0;
        globalButton.setEnabled(globalEnabled);
        int gr = miuix ? 14 : 27;
        if (globalEnabled) {
            globalButton.setBackground(rippleBg(pal.primary, gr, withAlpha(pal.onPrimary, 0.14f)));
            globalButton.setTextColor(pal.onPrimary);
        } else if (globalBusy) {
            globalButton.setBackground(roundRect(pal.primaryContainer, gr, 0, 0));
            globalButton.setTextColor(pal.onPrimaryContainer);
        } else {
            int disabled = disabledContainer();
            globalButton.setBackground(roundRect(disabled, gr, 0, 0));
            globalButton.setTextColor(disabledContent(disabled));
        }

        searchBox.setEnabled(!loading);
        searchWrap.setAlpha(loading ? 0.55f : 1f);
        searchWrap.setVisibility(modules.isEmpty() && !loading ? View.GONE : View.VISIBLE);
    }

    private void styleBanner() {
        if (bannerText == null || bannerText.isEmpty()) {
            banner.setVisibility(View.GONE);
            return;
        }
        banner.setVisibility(View.VISIBLE);
        banner.setText(bannerText);
        int fill;
        int foreground;
        if ("ok".equals(bannerKind)) {
            fill = pal.primaryContainer;
            foreground = pal.onPrimaryContainer;
        } else if ("warn".equals(bannerKind)) {
            fill = pal.tertiaryContainer;
            foreground = pal.onTertiaryContainer;
        } else if ("error".equals(bannerKind)) {
            fill = pal.errorContainer;
            foreground = pal.onErrorContainer;
        } else {
            fill = pal.secondaryContainer;
            foreground = pal.onSecondaryContainer;
        }
        boolean clickable = !lastDetails.isEmpty() && !loading && !stopping;
        if (clickable) {
            banner.setBackground(rippleBg(fill, bannerRadius(), withAlpha(foreground, 0.14f)));
            banner.setOnClickListener(v -> showDetails());
        } else {
            banner.setBackground(roundRect(fill, bannerRadius(), 0, 0));
            banner.setOnClickListener(null);
        }
        banner.setTextColor(foreground);
        banner.setClickable(clickable);
        banner.setFocusable(clickable);
    }

    private void showDetails() {
        if (lastDetails.isEmpty()) {
            return;
        }
        LinearLayout titleBox = new LinearLayout(this);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        titleBox.setPadding(dp(24), dp(20), dp(24), 0);
        TextView titleView = text("操作结果", 20, pal.onSurface, true);
        titleBox.addView(titleView);

        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setCustomTitle(titleBox);
        builder.setMessage(TextUtils.join("\n", lastDetails));
        builder.setPositiveButton("知道了", null);
        final AlertDialog dialog = builder.create();
        dialog.setOnShowListener(d -> {
            Window w = dialog.getWindow();
            if (w != null) {
                w.setBackgroundDrawable(roundRect(pal.surfaceContainerHigh, miuix ? 20 : 28, 0, 0));
            }
            TextView msg = dialog.findViewById(android.R.id.message);
            if (msg != null) {
                msg.setTextColor(pal.onSurfaceVariant);
                msg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
                msg.setLineSpacing(0f, 1.3f);
            }
            Button ok = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            if (ok != null) {
                ok.setTextColor(pal.primary);
            }
        });
        dialog.show();
        Window w = dialog.getWindow();
        if (w != null) {
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.WRAP_CONTENT);
        }
    }

    private void toggleExpanded(String pkg) {
        if (!expanded.remove(pkg)) {
            expanded.add(pkg);
        }
        renderModules();
    }

    private void renderModules() {
        modulesContainer.removeAllViews();
        if (loading && modules.isEmpty()) {
            modulesContainer.addView(buildLoadingCard());
            return;
        }
        if (modules.isEmpty()) {
            modulesContainer.addView(buildEmptyCard());
            return;
        }
        String query = searchBox.getText().toString().trim().toLowerCase(Locale.ROOT);
        int shown = 0;
        for (LspRepository.ModuleInfo module : modules) {
            boolean moduleHit = query.isEmpty()
                    || containsText(module.label, query)
                    || containsText(module.pkg, query);
            List<LspRepository.ScopeApp> visibleScopes = new ArrayList<>();
            if (query.isEmpty() || moduleHit) {
                visibleScopes.addAll(module.scopes);
            } else {
                for (LspRepository.ScopeApp scope : module.scopes) {
                    if (containsText(scope.label, query) || containsText(scope.pkg, query)) {
                        visibleScopes.add(scope);
                    }
                }
            }
            if (!query.isEmpty() && !moduleHit && visibleScopes.isEmpty()) {
                continue;
            }
            boolean expandedNow = !query.isEmpty() || expanded.contains(module.pkg);
            modulesContainer.addView(buildModuleCard(module, visibleScopes, expandedNow,
                    !query.isEmpty()));
            shown++;
        }
        if (shown == 0) {
            modulesContainer.addView(buildNoMatchCard());
        }
    }

    private View buildLoadingCard() {
        LinearLayout card = cardLayout(28);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        ProgressBar progress = new ProgressBar(this);
        progress.setIndeterminate(true);
        progress.setIndeterminateTintList(ColorStateList.valueOf(pal.primary));
        card.addView(progress, new LinearLayout.LayoutParams(dp(32), dp(32)));
        TextView label = text("正在自动读取 LSPosed 配置…", 13, pal.onSurfaceVariant, false);
        LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        labelLp.topMargin = dp(14);
        card.addView(label, labelLp);
        return card;
    }

    private View buildEmptyCard() {
        LinearLayout card = cardLayout(20);
        if (loadError != null) {
            TextView title = text("读取失败", 16, pal.error, true);
            card.addView(title);
            TextView reason = text("原因：" + loadError, 13, pal.onSurfaceVariant, false);
            reason.setLineSpacing(0f, 1.25f);
            LinearLayout.LayoutParams reasonLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            reasonLp.topMargin = dp(10);
            card.addView(reason, reasonLp);
            TextView hint = text("请确认已允许本应用使用 root、LSPosed 正在运行，然后重新读取。",
                    12.5f, pal.onSurfaceVariant, false);
            hint.setLineSpacing(0f, 1.25f);
            LinearLayout.LayoutParams hintLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            hintLp.topMargin = dp(8);
            card.addView(hint, hintLp);
            TextView retry = filledButton("重新读取");
            retry.setOnClickListener(v -> {
                if (!loading && !stopping) {
                    loadModules();
                }
            });
            LinearLayout.LayoutParams retryLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(48));
            retryLp.topMargin = dp(18);
            card.addView(retry, retryLp);
        } else {
            TextView title = text("还没有模块", 16, pal.onSurface, true);
            card.addView(title);
            TextView message = text("LSPosed 配置里没有模块记录。安装并启用模块后点刷新。",
                    13, pal.onSurfaceVariant, false);
            message.setLineSpacing(0f, 1.25f);
            LinearLayout.LayoutParams msgLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            msgLp.topMargin = dp(10);
            card.addView(message, msgLp);
            TextView retry = filledButton("刷新");
            retry.setOnClickListener(v -> {
                if (!loading && !stopping) {
                    loadModules();
                }
            });
            LinearLayout.LayoutParams retryLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(48));
            retryLp.topMargin = dp(18);
            card.addView(retry, retryLp);
        }
        return card;
    }

    private View buildNoMatchCard() {
        LinearLayout card = cardLayout(24);
        TextView label = text("没有匹配的模块或作用域应用", 13, pal.onSurfaceVariant, false);
        label.setGravity(Gravity.CENTER);
        card.addView(label, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return card;
    }

    private View buildModuleCard(LspRepository.ModuleInfo module,
                                 List<LspRepository.ScopeApp> visibleScopes,
                                 boolean expandedNow, boolean searching) {
        LinearLayout card = cardLayout(16);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        if (!searching) {
            header.setOnClickListener(v -> toggleExpanded(module.pkg));
        }

        ImageView icon = appIcon(module.pkg, module.apkPath, 44);
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(dp(44), dp(44));
        iconLp.rightMargin = dp(12);
        header.addView(icon, iconLp);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView name = text(module.label, 16, pal.onSurface, true);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(name, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        TextView pkg = text(module.pkg, 11, pal.onSurfaceVariant, false);
        pkg.setSingleLine(true);
        pkg.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams pkgLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        pkgLp.topMargin = dp(3);
        texts.addView(pkg, pkgLp);
        header.addView(texts, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.HORIZONTAL);
        right.setGravity(Gravity.CENTER_VERTICAL);
        TextView stateChip = text(module.enabled ? "已启用" : "未启用", 11,
                module.enabled ? pal.onPrimaryContainer : pal.onSurfaceVariant, true);
        stateChip.setGravity(Gravity.CENTER);
        stateChip.setPadding(dp(10), dp(4), dp(10), dp(4));
        stateChip.setBackground(roundRect(module.enabled ? pal.primaryContainer
                : pal.surfaceContainerHighest, miuix ? 100 : 8, 0, 0));
        right.addView(stateChip);
        ImageView chevron = icon(expandedNow ? R.drawable.ic_expand_less_24
                : R.drawable.ic_expand_more_24, pal.onSurfaceVariant);
        LinearLayout.LayoutParams chevronLp = new LinearLayout.LayoutParams(dp(22), dp(22));
        chevronLp.leftMargin = dp(4);
        right.addView(chevron, chevronLp);
        LinearLayout.LayoutParams rightLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rightLp.leftMargin = dp(8);
        header.addView(right, rightLp);
        card.addView(header);

        String meta = "作用域 " + module.scopes.size() + " 个应用";
        if (searching && visibleScopes.size() != module.scopes.size()) {
            meta += " · 当前显示 " + visibleScopes.size() + " 个";
        }
        if (!module.enabled) {
            meta += " · 模块当前未启用";
        }
        if (!expandedNow && !module.scopes.isEmpty()) {
            meta += " · 点按展开";
        }
        TextView metaView = text(meta, 12.5f, pal.onSurfaceVariant, false);
        LinearLayout.LayoutParams metaLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        metaLp.topMargin = dp(10);
        card.addView(metaView, metaLp);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        int execCount = countExecutable(module);
        boolean moduleBusy = stopping && module.pkg.equals(activeStopKey);
        boolean canStop = !loading && rootConnected && !stopping && execCount > 0;
        String stopText;
        if (moduleBusy) {
            stopText = "正在停止 " + stopDone + "/" + stopTotal;
        } else if (module.scopes.isEmpty()) {
            stopText = "无作用域应用";
        } else if (execCount == 0) {
            stopText = "系统核心已跳过";
        } else {
            stopText = "停止作用域应用 · " + execCount;
        }
        TextView stopButton = text(stopText, 13.5f, pal.onErrorContainer, true);
        stopButton.setGravity(Gravity.CENTER);
        stopButton.setPadding(dp(12), 0, dp(12), 0);
        int sr = miuix ? 100 : 22;
        if (moduleBusy) {
            stopButton.setBackground(roundRect(pal.primaryContainer, sr, 0, 0));
            stopButton.setTextColor(pal.onPrimaryContainer);
        } else if (canStop) {
            stopButton.setBackground(rippleBg(pal.errorContainer, sr,
                    withAlpha(pal.onErrorContainer, 0.14f)));
            stopButton.setTextColor(pal.onErrorContainer);
        } else {
            int disabled = disabledContainer();
            stopButton.setBackground(roundRect(disabled, sr, 0, 0));
            stopButton.setTextColor(disabledContent(disabled));
        }
        stopButton.setEnabled(canStop);
        stopButton.setOnClickListener(v -> {
            if (!loading && rootConnected && !stopping && countExecutable(module) > 0) {
                requestStop(module);
            }
        });
        stopButtons.put(module.pkg, stopButton);
        LinearLayout.LayoutParams stopLp = new LinearLayout.LayoutParams(0, dp(44), 1f);
        actions.addView(stopButton, stopLp);

        if (!searching) {
            TextView toggle = text(expandedNow ? "收起" : "展开", 13.5f, pal.primary, true);
            toggle.setGravity(Gravity.CENTER);
            toggle.setPadding(dp(14), 0, dp(14), 0);
            toggle.setBackground(rippleBg(0x00000000, 22, withAlpha(pal.primary, 0.12f)));
            toggle.setOnClickListener(v -> toggleExpanded(module.pkg));
            LinearLayout.LayoutParams toggleLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, dp(44));
            toggleLp.leftMargin = dp(6);
            actions.addView(toggle, toggleLp);
        }
        LinearLayout.LayoutParams actionLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        actionLp.topMargin = dp(12);
        card.addView(actions, actionLp);

        if (expandedNow) {
            LinearLayout scopeWrap = new LinearLayout(this);
            scopeWrap.setOrientation(LinearLayout.VERTICAL);
            scopeWrap.setBackground(roundRect(pal.surfaceContainerHigh, 14, 0, 0));
            scopeWrap.setPadding(dp(6), dp(6), dp(6), dp(6));
            LinearLayout.LayoutParams wrapLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            wrapLp.topMargin = dp(12);
            if (visibleScopes.isEmpty()) {
                TextView empty = text(module.scopes.isEmpty() ? "此模块没有作用域应用"
                        : "没有匹配的作用域应用", 12.5f, pal.onSurfaceVariant, false);
                empty.setPadding(dp(10), dp(12), dp(10), dp(12));
                scopeWrap.addView(empty);
            } else {
                for (int i = 0; i < visibleScopes.size(); i++) {
                    if (i > 0) {
                        View divider = new View(this);
                        divider.setBackgroundColor(pal.outlineVariant);
                        LinearLayout.LayoutParams dividerLp = new LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT, dp(1));
                        dividerLp.leftMargin = dp(10);
                        dividerLp.rightMargin = dp(10);
                        scopeWrap.addView(divider, dividerLp);
                    }
                    scopeWrap.addView(buildScopeRow(visibleScopes.get(i)));
                }
            }
            card.addView(scopeWrap, wrapLp);
        }
        return card;
    }

    private View buildScopeRow(LspRepository.ScopeApp scope) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(10), dp(9), dp(10), dp(9));

        ImageView icon = appIcon(scope.pkg, 26);
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(dp(26), dp(26));
        iconLp.rightMargin = dp(10);
        row.addView(icon, iconLp);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView name = text(scope.label, 13.5f, pal.onSurface, false);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(name, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        String suffix = scope.userId != currentUserId ? " · 用户 " + scope.userId : "";
        TextView pkg = text(scope.pkg + suffix, 11, pal.onSurfaceVariant, false);
        pkg.setSingleLine(true);
        pkg.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams pkgLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        pkgLp.topMargin = dp(2);
        texts.addView(pkg, pkgLp);
        row.addView(texts, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        ScopeStatus status = statuses.get(key(scope));
        if (status != null) {
            int color = status.kind == STATUS_SUCCESS ? pal.primary
                    : (status.kind == STATUS_FAIL ? pal.error : pal.tertiary);
            TextView state = text(status.text, 11.5f, color, true);
            LinearLayout.LayoutParams stateLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            stateLp.leftMargin = dp(8);
            row.addView(state, stateLp);
        }
        return row;
    }

    private LinearLayout cardLayout(int paddingDp) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(paddingDp), dp(paddingDp), dp(paddingDp), dp(paddingDp));
        card.setBackground(roundRect(pal.surfaceContainer, cardRadius(), 0, 0));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(12);
        card.setLayoutParams(lp);
        return card;
    }

    private TextView filledButton(String label) {
        TextView button = text(label, 14.5f, pal.onPrimary, true);
        button.setGravity(Gravity.CENTER);
        button.setBackground(rippleBg(pal.primary, 24, withAlpha(pal.onPrimary, 0.14f)));
        return button;
    }

    private ImageView appIcon(String pkg, int sizeDp) {
        return appIcon(pkg, null, sizeDp);
    }

    private ImageView appIcon(String pkg, String apkPath, int sizeDp) {
        ImageView view = new ImageView(this);
        view.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
        view.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        Drawable drawable = iconCache.get(pkg);
        if (drawable == null) {
            try {
                drawable = getPackageManager().getApplicationIcon(pkg);
            } catch (Exception ignored) {
            }
            if (drawable == null && apkPath != null && !apkPath.isEmpty()) {
                try {
                    android.content.pm.PackageInfo archive =
                            getPackageManager().getPackageArchiveInfo(apkPath, 0);
                    if (archive != null && archive.applicationInfo != null) {
                        ApplicationInfo info = archive.applicationInfo;
                        info.sourceDir = apkPath;
                        info.publicSourceDir = apkPath;
                        drawable = getPackageManager().getApplicationIcon(info);
                    }
                } catch (Exception ignored) {
                }
            }
            if (drawable == null) {
                drawable = defaultIcon;
            }
            if (drawable != null) {
                iconCache.put(pkg, drawable);
            }
        }
        if (drawable != null) {
            view.setImageDrawable(drawable);
        }
        return view;
    }

    private String skipReason(String pkg) {
        if ("android".equals(pkg) || "system".equals(pkg)) {
            return "系统核心";
        }
        if (getPackageName().equals(pkg)) {
            return "本应用";
        }
        if (pkg == null || !SAFE_PKG.matcher(pkg).matches()) {
            return "包名异常";
        }
        return null;
    }

    private boolean addTarget(StopPlan plan, LspRepository.ScopeApp app) {
        String key = key(app);
        if (!plan.seen.add(key)) {
            return false;
        }
        String reason = skipReason(app.pkg);
        if (reason != null) {
            plan.skipped.add(app);
            plan.skipReasons.put(key, reason);
        } else {
            plan.targets.add(app);
        }
        return true;
    }

    private StopPlan collectModulePlan(LspRepository.ModuleInfo module) {
        StopPlan plan = new StopPlan();
        for (LspRepository.ScopeApp app : module.scopes) {
            addTarget(plan, app);
        }
        return plan;
    }

    private StopPlan collectAllPlan() {
        StopPlan plan = new StopPlan();
        for (LspRepository.ModuleInfo module : modules) {
            for (LspRepository.ScopeApp app : module.scopes) {
                addTarget(plan, app);
            }
        }
        return plan;
    }

    private int countExecutable(LspRepository.ModuleInfo module) {
        Set<String> seen = new HashSet<>();
        int count = 0;
        for (LspRepository.ScopeApp app : module.scopes) {
            if (skipReason(app.pkg) == null && seen.add(key(app))) {
                count++;
            }
        }
        return count;
    }

    private void requestStop(LspRepository.ModuleInfo moduleOrNull) {
        if (loading || stopping || !rootConnected) {
            return;
        }
        final StopPlan plan = moduleOrNull == null ? collectAllPlan() : collectModulePlan(moduleOrNull);
        for (LspRepository.ScopeApp app : plan.skipped) {
            statuses.put(key(app), new ScopeStatus(STATUS_SKIP, "跳过",
                    plan.skipReasons.get(key(app))));
        }
        for (LspRepository.ScopeApp app : plan.targets) {
            statuses.remove(key(app));
        }
        lastDetails.clear();
        if (plan.targets.isEmpty()) {
            String who = moduleOrNull == null ? "全部模块" : "「" + moduleOrNull.label + "」";
            for (LspRepository.ScopeApp app : plan.skipped) {
                lastDetails.add("跳过 · " + describeTarget(app) + " · "
                        + plan.skipReasons.get(key(app)));
            }
            bannerText = who + "没有可停止的应用"
                    + (plan.skipped.isEmpty() ? "" : "，已跳过 " + plan.skipped.size() + " 个")
                    + (lastDetails.isEmpty() ? "" : "（点按查看）");
            bannerKind = "warn";
            updateAll();
            return;
        }
        stopping = true;
        stopTotal = plan.targets.size();
        stopDone = 0;
        activeStopKey = moduleOrNull == null ? ALL_KEY : moduleOrNull.pkg;
        activeStopName = moduleOrNull == null ? "全部模块" : "「" + moduleOrNull.label + "」";
        final ConcurrentLinkedQueue<StopResult> resultQueue = new ConcurrentLinkedQueue<>();
        stopResults = resultQueue;
        bannerText = "正在停止" + activeStopName + "的作用域应用 0/" + stopTotal + "…";
        bannerKind = "info";
        updateAll();
        final String script = buildStopScript(plan.targets);
        io.execute(() -> {
            RootShell.Result shellResult = null;
            String error = null;
            try {
                shellResult = RootShell.run(script, 300, line -> {
                    if (line.startsWith("DONE\t")) {
                        StopResult parsed = parseDone(line);
                        if (parsed != null) {
                            resultQueue.add(parsed);
                            ui.post(this::onStopProgress);
                        }
                    }
                });
            } catch (Throwable t) {
                error = t.getMessage();
                if (error == null || error.trim().isEmpty()) {
                    error = t.getClass().getSimpleName();
                }
            }
            final RootShell.Result finalShellResult = shellResult;
            final String finalError = error;
            ui.post(() -> finishStop(moduleOrNull, plan, resultQueue, finalShellResult, finalError));
        });
    }

    private void onStopProgress() {
        if (!stopping) {
            return;
        }
        stopDone++;
        if (stopDone > stopTotal) {
            stopDone = stopTotal;
        }
        bannerText = "正在停止" + activeStopName + "的作用域应用 " + stopDone + "/" + stopTotal + "…";
        styleBanner();
        TextView activeButton = stopButtons.get(activeStopKey);
        if (activeButton != null) {
            activeButton.setText("正在停止 " + stopDone + "/" + stopTotal);
        }
    }

    private void finishStop(LspRepository.ModuleInfo moduleOrNull, StopPlan plan,
                            ConcurrentLinkedQueue<StopResult> resultQueue,
                            RootShell.Result shellResult, String error) {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        stopping = false;
        int ok = 0;
        int fail = 0;
        Set<String> seen = new HashSet<>();
        List<String> details = new ArrayList<>();
        Map<String, LspRepository.ScopeApp> targetMap = new HashMap<>();
        for (LspRepository.ScopeApp app : plan.targets) {
            targetMap.put(key(app), app);
        }
        if (resultQueue != null) {
            for (StopResult result : resultQueue) {
                String key = key(result.userId, result.pkg);
                if (!seen.add(key)) {
                    continue;
                }
                LspRepository.ScopeApp app = targetMap.get(key);
                if (result.ok) {
                    ok++;
                    statuses.put(key, new ScopeStatus(STATUS_SUCCESS, "已停止", null));
                } else {
                    fail++;
                    String message = result.message == null || result.message.trim().isEmpty()
                            ? "am 退出码 " + result.code : result.message.trim();
                    statuses.put(key, new ScopeStatus(STATUS_FAIL, "失败", message));
                    details.add("✗ " + describeTarget(app, result.userId, result.pkg)
                            + " · " + compact(message, 160));
                }
            }
        }
        for (LspRepository.ScopeApp app : plan.targets) {
            String key = key(app);
            if (seen.contains(key)) {
                continue;
            }
            fail++;
            String message;
            if (error != null) {
                message = error;
            } else if (shellResult != null && shellResult.code != 0) {
                message = "root 退出码 " + shellResult.code
                        + (shellResult.output.isEmpty() ? "" : "：" + compact(shellResult.output, 160));
            } else {
                message = "未返回执行结果";
            }
            statuses.put(key, new ScopeStatus(STATUS_FAIL, "失败", message));
            details.add("✗ " + describeTarget(app) + " · " + compact(message, 160));
        }
        for (LspRepository.ScopeApp app : plan.skipped) {
            String reason = plan.skipReasons.get(key(app));
            details.add("跳过 · " + describeTarget(app) + " · " + (reason == null ? "已跳过" : reason));
        }
        int skip = plan.skipped.size();
        String name = moduleOrNull == null ? "全部模块" : "「" + moduleOrNull.label + "」";
        String summary = name + "：已停止 " + ok + " 个"
                + (skip > 0 ? "，跳过 " + skip + " 个" : "")
                + (fail > 0 ? "，失败 " + fail + " 个" : "")
                + (details.isEmpty() ? "" : "（点按查看）");
        lastDetails.clear();
        lastDetails.addAll(details);
        bannerText = summary;
        bannerKind = fail > 0 ? (ok == 0 ? "error" : "warn") : (skip > 0 ? "warn" : "ok");
        activeStopKey = null;
        activeStopName = "";
        stopDone = 0;
        stopTotal = 0;
        stopResults = null;
        updateAll();
    }

    private String describeTarget(LspRepository.ScopeApp app) {
        return describeTarget(app, app == null ? 0 : app.userId, app == null ? "?" : app.pkg);
    }

    private String describeTarget(LspRepository.ScopeApp app, int userId, String pkg) {
        String label = app == null ? pkg : app.label;
        String suffix = userId != currentUserId ? " [用户 " + userId + "]" : "";
        return label + " (" + pkg + ")" + suffix;
    }

    private static StopResult parseDone(String line) {
        String[] parts = line.split("\t", 5);
        if (parts.length < 4) {
            return null;
        }
        try {
            int code = Integer.parseInt(parts[1]);
            int user = Integer.parseInt(parts[2]);
            String pkg = parts[3];
            String message = parts.length > 4 ? parts[4].trim() : "";
            String lower = message.toLowerCase(Locale.ROOT);
            boolean ok = code == 0
                    && !lower.contains("error")
                    && !lower.contains("exception")
                    && !lower.contains("unknown package")
                    && !lower.contains("not found")
                    && !lower.contains("permission denial");
            return new StopResult(code, user, pkg, message, ok);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String buildStopScript(List<LspRepository.ScopeApp> targets) {
        Map<Integer, List<LspRepository.ScopeApp>> groups = new HashMap<>();
        for (LspRepository.ScopeApp app : targets) {
            List<LspRepository.ScopeApp> group = groups.get(app.userId);
            if (group == null) {
                group = new ArrayList<>();
                groups.put(app.userId, group);
            }
            group.add(app);
        }
        StringBuilder script = new StringBuilder();
        script.append("export PATH=/system/bin:/system/xbin:$PATH\n");
        script.append("nl='\n'\n");
        for (Map.Entry<Integer, List<LspRepository.ScopeApp>> entry : groups.entrySet()) {
            int user = entry.getKey();
            StringBuilder pkgs = new StringBuilder();
            for (LspRepository.ScopeApp app : entry.getValue()) {
                if (pkgs.length() > 0) {
                    pkgs.append(' ');
                }
                pkgs.append('\'').append(app.pkg).append('\'');
            }
            script.append("installed=$(/system/bin/pm list packages --user ").append(user)
                    .append(" 2>/dev/null)\n");
            script.append("for pkg in ").append(pkgs).append("; do\n");
            script.append("  case \"$nl$installed$nl\" in\n");
            script.append("    *\"${nl}package:$pkg${nl}\"*) ;;\n");
            script.append("    *) printf 'DONE\\t127\\t").append(user)
                    .append("\\t%s\\t%s\\n' \"$pkg\" \"未安装或该用户不可用\"; continue ;;\n");
            script.append("  esac\n");
            script.append("  msg=$(/system/bin/am force-stop --user ").append(user)
                    .append(" \"$pkg\" 2>&1)\n");
            script.append("  rc=$?\n");
            script.append("  msg=$(printf '%s' \"$msg\" | tr '\\n\\t' '  ')\n");
            script.append("  printf 'DONE\\t%s\\t").append(user)
                    .append("\\t%s\\t%s\\n' \"$rc\" \"$pkg\" \"$msg\"\n");
            script.append("done\n");
        }
        return script.toString();
    }

    private static String key(LspRepository.ScopeApp app) {
        return key(app.userId, app.pkg);
    }

    private static String key(int userId, String pkg) {
        return userId + "|" + pkg;
    }

    private static boolean containsText(String value, String lowerQuery) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(lowerQuery);
    }

    private static String compact(String value, int max) {
        if (value == null) {
            return "";
        }
        String text = value.replace('\n', ' ').replace('\r', ' ').trim();
        return text.length() <= max ? text : text.substring(0, max) + "…";
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private TextView text(String value, float sizeSp, int color, boolean medium) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        view.setTextColor(color);
        view.setIncludeFontPadding(false);
        view.setTypeface(Typeface.create(medium ? "sans-serif-medium" : "sans-serif",
                Typeface.NORMAL));
        return view;
    }

    private ImageView icon(int resId, int color) {
        ImageView view = new ImageView(this);
        view.setImageResource(resId);
        view.setImageTintList(ColorStateList.valueOf(color));
        view.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        return view;
    }

    private GradientDrawable roundRect(int fill, int radiusDp, int strokeColor, int strokeDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setShape(GradientDrawable.RECTANGLE);
        drawable.setColor(fill);
        drawable.setCornerRadius(dp(radiusDp));
        if (strokeDp > 0) {
            drawable.setStroke(dp(strokeDp), strokeColor);
        }
        return drawable;
    }

    private Drawable rippleBg(int fill, int radiusDp, int rippleColor) {
        GradientDrawable shape = roundRect(fill, radiusDp, 0, 0);
        GradientDrawable mask = roundRect(0xFFFFFFFF, radiusDp, 0, 0);
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), shape, mask);
    }

    private int disabledContainer() {
        return blend(pal.onSurface, pal.surface, pal.dark ? 0.12f : 0.10f);
    }

    private int disabledContent(int container) {
        return blend(pal.onSurface, container, 0.38f);
    }

    private static int withAlpha(int color, float alpha) {
        int a = Math.max(0, Math.min(255, Math.round(alpha * 255f)));
        return (color & 0x00FFFFFF) | (a << 24);
    }

    private static int blend(int fg, int bg, float alpha) {
        int r = Math.round(Color.red(fg) * alpha + Color.red(bg) * (1f - alpha));
        int g = Math.round(Color.green(fg) * alpha + Color.green(bg) * (1f - alpha));
        int b = Math.round(Color.blue(fg) * alpha + Color.blue(bg) * (1f - alpha));
        return Color.rgb(r, g, b);
    }

    private static int[] tones(Context ctx, int... ids) {
        int[] out = new int[ids.length];
        try {
            for (int i = 0; i < ids.length; i++) {
                out[i] = ctx.getColor(ids[i]);
            }
            return out;
        } catch (Throwable t) {
            return null;
        }
    }

    private static Palette loadM3Palette(Context ctx, boolean dark) {
        Palette p = new Palette();
        p.dark = dark;
        int[] a1 = null, a2 = null, a3 = null, n1 = null, n2 = null;
        int err = 0, errC = 0;
        boolean hasErr = false;
        if (Build.VERSION.SDK_INT >= 31) {
            a1 = tones(ctx,
                    android.R.color.system_accent1_0, android.R.color.system_accent1_10,
                    android.R.color.system_accent1_50, android.R.color.system_accent1_100,
                    android.R.color.system_accent1_200, android.R.color.system_accent1_300,
                    android.R.color.system_accent1_400, android.R.color.system_accent1_500,
                    android.R.color.system_accent1_600, android.R.color.system_accent1_700,
                    android.R.color.system_accent1_800, android.R.color.system_accent1_900,
                    android.R.color.system_accent1_1000);
            a2 = tones(ctx,
                    android.R.color.system_accent2_0, android.R.color.system_accent2_10,
                    android.R.color.system_accent2_50, android.R.color.system_accent2_100,
                    android.R.color.system_accent2_200, android.R.color.system_accent2_300,
                    android.R.color.system_accent2_400, android.R.color.system_accent2_500,
                    android.R.color.system_accent2_600, android.R.color.system_accent2_700,
                    android.R.color.system_accent2_800, android.R.color.system_accent2_900,
                    android.R.color.system_accent2_1000);
            a3 = tones(ctx,
                    android.R.color.system_accent3_0, android.R.color.system_accent3_10,
                    android.R.color.system_accent3_50, android.R.color.system_accent3_100,
                    android.R.color.system_accent3_200, android.R.color.system_accent3_300,
                    android.R.color.system_accent3_400, android.R.color.system_accent3_500,
                    android.R.color.system_accent3_600, android.R.color.system_accent3_700,
                    android.R.color.system_accent3_800, android.R.color.system_accent3_900,
                    android.R.color.system_accent3_1000);
            n1 = tones(ctx,
                    android.R.color.system_neutral1_0, android.R.color.system_neutral1_10,
                    android.R.color.system_neutral1_50, android.R.color.system_neutral1_100,
                    android.R.color.system_neutral1_200, android.R.color.system_neutral1_300,
                    android.R.color.system_neutral1_400, android.R.color.system_neutral1_500,
                    android.R.color.system_neutral1_600, android.R.color.system_neutral1_700,
                    android.R.color.system_neutral1_800, android.R.color.system_neutral1_900,
                    android.R.color.system_neutral1_1000);
            n2 = tones(ctx,
                    android.R.color.system_neutral2_0, android.R.color.system_neutral2_10,
                    android.R.color.system_neutral2_50, android.R.color.system_neutral2_100,
                    android.R.color.system_neutral2_200, android.R.color.system_neutral2_300,
                    android.R.color.system_neutral2_400, android.R.color.system_neutral2_500,
                    android.R.color.system_neutral2_600, android.R.color.system_neutral2_700,
                    android.R.color.system_neutral2_800, android.R.color.system_neutral2_900,
                    android.R.color.system_neutral2_1000);
            try {
                err = ctx.getColor(dark ? android.R.color.system_error_dark
                        : android.R.color.system_error_light);
                errC = ctx.getColor(dark ? android.R.color.system_error_container_dark
                        : android.R.color.system_error_container_light);
                hasErr = true;
            } catch (Throwable ignored) {
            }
        }
        boolean dynamic = a1 != null && a2 != null && a3 != null && n1 != null && n2 != null;
        if (dynamic) {
            if (dark) {
                p.primary = a1[T200];
                p.onPrimary = a1[T800];
                p.primaryContainer = a1[T700];
                p.onPrimaryContainer = a1[T100];
                p.secondary = a2[T200];
                p.onSecondary = a2[T800];
                p.secondaryContainer = a2[T700];
                p.onSecondaryContainer = a2[T100];
                p.tertiary = a3[T200];
                p.onTertiary = a3[T800];
                p.tertiaryContainer = a3[T700];
                p.onTertiaryContainer = a3[T100];
                p.background = n1[T900];
                p.onBackground = n1[T100];
                p.surface = p.background;
                p.onSurface = p.onBackground;
                p.surfaceVariant = n2[T700];
                p.onSurfaceVariant = n2[T200];
                p.outline = n2[T500];
                p.outlineVariant = n2[T700];
                p.surfaceContainerLow = blend(p.onSurface, p.surface, 0.04f);
                p.surfaceContainer = blend(p.onSurface, p.surface, 0.08f);
                p.surfaceContainerHigh = blend(p.onSurface, p.surface, 0.12f);
                p.surfaceContainerHighest = blend(p.onSurface, p.surface, 0.16f);
            } else {
                p.primary = a1[T600];
                p.onPrimary = a1[T0];
                p.primaryContainer = a1[T100];
                p.onPrimaryContainer = a1[T900];
                p.secondary = a2[T600];
                p.onSecondary = a2[T0];
                p.secondaryContainer = a2[T100];
                p.onSecondaryContainer = a2[T900];
                p.tertiary = a3[T600];
                p.onTertiary = a3[T0];
                p.tertiaryContainer = a3[T100];
                p.onTertiaryContainer = a3[T900];
                p.background = n1[T10];
                p.onBackground = n1[T900];
                p.surface = p.background;
                p.onSurface = p.onBackground;
                p.surfaceVariant = n2[T100];
                p.onSurfaceVariant = n2[T700];
                p.outline = n2[T500];
                p.outlineVariant = n2[T200];
                p.surfaceContainerLow = blend(p.onSurface, p.surface, 0.02f);
                p.surfaceContainer = blend(p.onSurface, p.surface, 0.04f);
                p.surfaceContainerHigh = blend(p.onSurface, p.surface, 0.06f);
                p.surfaceContainerHighest = blend(p.onSurface, p.surface, 0.08f);
            }
        } else if (dark) {
            p.primary = 0xFFD0BCFF;
            p.onPrimary = 0xFF381E72;
            p.primaryContainer = 0xFF4F378B;
            p.onPrimaryContainer = 0xFFEADDFF;
            p.secondary = 0xFFCCC2DC;
            p.onSecondary = 0xFF332D41;
            p.secondaryContainer = 0xFF4A4458;
            p.onSecondaryContainer = 0xFFE8DEF8;
            p.tertiary = 0xFFEFB8C8;
            p.onTertiary = 0xFF492532;
            p.tertiaryContainer = 0xFF633B48;
            p.onTertiaryContainer = 0xFFFFD8E4;
            p.background = 0xFF1C1B1F;
            p.onBackground = 0xFFE6E1E5;
            p.surface = p.background;
            p.onSurface = p.onBackground;
            p.surfaceVariant = 0xFF49454F;
            p.onSurfaceVariant = 0xFFCAC4D0;
            p.outline = 0xFF938F99;
            p.outlineVariant = 0xFF49454F;
            p.surfaceContainerLow = blend(p.onSurface, p.surface, 0.06f);
            p.surfaceContainer = blend(p.onSurface, p.surface, 0.10f);
            p.surfaceContainerHigh = blend(p.onSurface, p.surface, 0.13f);
            p.surfaceContainerHighest = blend(p.onSurface, p.surface, 0.16f);
        } else {
            p.primary = 0xFF6750A4;
            p.onPrimary = 0xFFFFFFFF;
            p.primaryContainer = 0xFFEADDFF;
            p.onPrimaryContainer = 0xFF21005D;
            p.secondary = 0xFF625B71;
            p.onSecondary = 0xFFFFFFFF;
            p.secondaryContainer = 0xFFE8DEF8;
            p.onSecondaryContainer = 0xFF1D192B;
            p.tertiary = 0xFF7D5260;
            p.onTertiary = 0xFFFFFFFF;
            p.tertiaryContainer = 0xFFFFD8E4;
            p.onTertiaryContainer = 0xFF31111D;
            p.background = 0xFFFEF7FF;
            p.onBackground = 0xFF1D1B20;
            p.surface = p.background;
            p.onSurface = p.onBackground;
            p.surfaceVariant = 0xFFE7E0EC;
            p.onSurfaceVariant = 0xFF49454F;
            p.outline = 0xFF79747E;
            p.outlineVariant = 0xFFCAC4D0;
            p.surfaceContainerLow = blend(p.onSurface, p.surface, 0.02f);
            p.surfaceContainer = blend(p.onSurface, p.surface, 0.04f);
            p.surfaceContainerHigh = blend(p.onSurface, p.surface, 0.06f);
            p.surfaceContainerHighest = blend(p.onSurface, p.surface, 0.08f);
        }
        if (hasErr && dynamic) {
            p.error = err;
            p.errorContainer = errC;
            if (dark) {
                p.onError = blend(0xFF000000, err, 0.78f);
                p.onErrorContainer = blend(0xFFFFFFFF, errC, 0.86f);
            } else {
                p.onError = 0xFFFFFFFF;
                p.onErrorContainer = blend(0xFF000000, errC, 0.84f);
            }
        } else if (dark) {
            p.error = 0xFFF2B8B5;
            p.onError = 0xFF601410;
            p.errorContainer = 0xFF8C1D18;
            p.onErrorContainer = 0xFFF9DEDC;
        } else {
            p.error = 0xFFB3261E;
            p.onError = 0xFFFFFFFF;
            p.errorContainer = 0xFFF9DEDC;
            p.onErrorContainer = 0xFF410E0B;
        }
        return p;
    }

    private static Palette loadMiuixPalette(boolean dark) {
        Palette p = new Palette();
        p.dark = dark;
        if (dark) {
            p.primary = 0xFF4C9AFF; p.onPrimary = 0xFFFFFFFF;
            p.primaryContainer = 0xFF0F2E5A; p.onPrimaryContainer = 0xFFA9CFFF;
            p.secondary = 0xFFB8B8BC; p.onSecondary = 0xFF000000;
            p.secondaryContainer = 0xFF2C2C2E; p.onSecondaryContainer = 0xFFE5E5E7;
            p.tertiary = 0xFFFFA94D; p.onTertiary = 0xFF000000;
            p.tertiaryContainer = 0xFF4A2F00; p.onTertiaryContainer = 0xFFFFD8A8;
            p.background = 0xFF000000; p.onBackground = 0xFFFFFFFF;
            p.surface = p.background; p.onSurface = p.onBackground;
            p.surfaceVariant = 0xFF1C1C1E; p.onSurfaceVariant = 0xFF9A9A9E;
            p.outline = 0xFF3A3A3C; p.outlineVariant = 0xFF2A2A2C;
            p.surfaceContainerLow = 0xFF1A1A1C;
            p.surfaceContainer = 0xFF1C1C1E;
            p.surfaceContainerHigh = 0xFF232325;
            p.surfaceContainerHighest = 0xFF2C2C2E;
            p.error = 0xFFFF6B66; p.onError = 0xFF000000;
            p.errorContainer = 0xFF5C1B1B; p.onErrorContainer = 0xFFFFDAD6;
        } else {
            p.primary = 0xFF3482FF; p.onPrimary = 0xFFFFFFFF;
            p.primaryContainer = 0xFFE6F0FF; p.onPrimaryContainer = 0xFF0A5BD3;
            p.secondary = 0xFF5C5C5C; p.onSecondary = 0xFFFFFFFF;
            p.secondaryContainer = 0xFFEFEFEF; p.onSecondaryContainer = 0xFF333333;
            p.tertiary = 0xFFEE8A1A; p.onTertiary = 0xFFFFFFFF;
            p.tertiaryContainer = 0xFFFFF1E0; p.onTertiaryContainer = 0xFF7A4A00;
            p.background = 0xFFF7F7F7; p.onBackground = 0xFF000000;
            p.surface = p.background; p.onSurface = p.onBackground;
            p.surfaceVariant = 0xFFF2F2F2; p.onSurfaceVariant = 0xFF7A7A7A;
            p.outline = 0xFFD9D9D9; p.outlineVariant = 0xFFEDEDED;
            p.surfaceContainerLow = 0xFFFFFFFF;
            p.surfaceContainer = 0xFFFFFFFF;
            p.surfaceContainerHigh = 0xFFF2F2F2;
            p.surfaceContainerHighest = 0xFFEAEAEA;
            p.error = 0xFFE53935; p.onError = 0xFFFFFFFF;
            p.errorContainer = 0xFFFDE7E7; p.onErrorContainer = 0xFFB3261E;
        }
        return p;
    }

    private static Palette loadPaletteForStyle(Context ctx, boolean dark, boolean miuix) {
        return miuix ? loadMiuixPalette(dark) : loadM3Palette(ctx, dark);
    }

    private int cardRadius() {
        return miuix ? 24 : 20;
    }

    private int bannerRadius() {
        return miuix ? 12 : 16;
    }
}

package com.yg.todayusage;

import android.app.Activity;
import android.app.AppOpsManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Process;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 只读原型：打开时从系统 UsageStatsManager 读今天或最近 7 天的数据，按前台时长排序。
 * 不落盘、不常驻、不联网；配色跟随系统明暗模式，不提供应用内开关。
 */
public class MainActivity extends Activity {

    private static final int RANGE_TODAY = 0;
    private static final int RANGE_WEEK = 1;
    private static final int WEEK_DAYS = 7;

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final List<Row> rows = new ArrayList<>();
    private int range = RANGE_TODAY;
    private int requestSeq = 0;
    private int selectedDay = -1;

    private Palette pal;
    private RowAdapter adapter;
    private TextView summaryLabelView;
    private TextView summaryView;
    private TextView summarySubView;
    private TextView dateView;
    private LinearLayout authBar;
    private ListView listView;
    private TextView emptyView;
    private TextView listHeader;
    private TextView backLink;
    private LinearLayout weekCard;
    private LinearLayout dayBars;
    private TextView weekBest;
    private TextView tabToday;
    private TextView tabWeek;
    private SimpleDateFormat dayFmt;
    private SimpleDateFormat shortDayFmt;
    private SimpleDateFormat hmFmt;
    private SimpleDateFormat weekDayFmt;

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(AppLocale.wrap(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) {
            range = savedInstanceState.getInt("range", RANGE_TODAY);
            selectedDay = savedInstanceState.getInt("selectedDay", -1);
        }
        pal = Palette.of(getResources().getConfiguration());
        Locale locale = AppLocale.locale(this);
        dayFmt = new SimpleDateFormat(getString(R.string.day_title_pattern), locale);
        shortDayFmt = new SimpleDateFormat(getString(R.string.short_day_pattern), locale);
        hmFmt = new SimpleDateFormat("HH:mm", locale);
        weekDayFmt = new SimpleDateFormat(getString(R.string.week_day_pattern), locale);
        getWindow().setStatusBarColor(pal.bg);
        getWindow().setNavigationBarColor(pal.bg);
        applySystemBarIcons();
        setContentView(buildUi());
        adapter = new RowAdapter();
        listView.setAdapter(adapter);
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt("range", range);
        outState.putInt("selectedDay", selectedDay);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    @Override
    protected void onDestroy() {
        io.shutdownNow();
        super.onDestroy();
    }

    @SuppressWarnings("deprecation")
    private void applySystemBarIcons() {
        View decor = getWindow().getDecorView();
        int flags = decor.getSystemUiVisibility();
        if (!pal.dark) {
            flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            }
        } else {
            flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                flags &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            }
        }
        decor.setSystemUiVisibility(flags);
    }

    private void refresh() {
        if (!hasUsageAccess()) {
            requestSeq++;
            authBar.setVisibility(View.VISIBLE);
            weekCard.setVisibility(View.GONE);
            backLink.setVisibility(View.GONE);
            rows.clear();
            adapter.notifyDataSetChanged();
            emptyView.setVisibility(View.VISIBLE);
            emptyView.setText(R.string.grant_hint);
            summaryView.setText("—");
            summarySubView.setText("");
            dateView.setText(R.string.subtitle_readonly);
            listHeader.setVisibility(View.GONE);
            return;
        }
        authBar.setVisibility(View.GONE);
        final int seq = ++requestSeq;
        final int requested = range;
        final int requestedDay = range == RANGE_WEEK ? selectedDay : -1;
        io.execute(() -> {
            final Result result = readResult(requested, requestedDay);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || seq != requestSeq) return;
                rows.clear();
                rows.addAll(result.rows);
                adapter.notifyDataSetChanged();

                boolean week = requested == RANGE_WEEK;
                boolean detail = week && result.selectedDay >= 0;
                if (detail) {
                    summaryLabelView.setText(R.string.summary_label_day);
                    summarySubView.setText(getString(R.string.summary_sub_today, result.rows.size()));
                    dateView.setText(getString(R.string.day_detail_at,
                            dayFmt.format(new Date(result.detailStart)),
                            hmFmt.format(new Date(result.now))));
                    listHeader.setText(R.string.list_header_day);
                    backLink.setVisibility(View.VISIBLE);
                } else if (week) {
                    summaryLabelView.setText(R.string.summary_label_week);
                    summarySubView.setText(getString(R.string.summary_sub_week,
                            fmt(result.total / WEEK_DAYS), result.rows.size()));
                    dateView.setText(getString(R.string.refreshed_range,
                            shortDayFmt.format(new Date(result.start)),
                            shortDayFmt.format(new Date(result.now)),
                            hmFmt.format(new Date(result.now))));
                    listHeader.setText(R.string.list_header_week);
                    backLink.setVisibility(View.GONE);
                } else {
                    summaryLabelView.setText(R.string.summary_label);
                    summarySubView.setText(getString(R.string.summary_sub_today, result.rows.size()));
                    dateView.setText(getString(R.string.refreshed_at,
                            dayFmt.format(new Date(result.now)), hmFmt.format(new Date(result.now))));
                    listHeader.setText(R.string.list_header);
                    backLink.setVisibility(View.GONE);
                }
                summaryView.setText(fmt(result.total));
                if (week) {
                    renderWeekCard(result);
                    weekCard.setVisibility(View.VISIBLE);
                } else {
                    weekCard.setVisibility(View.GONE);
                }
                emptyView.setVisibility(result.rows.isEmpty() ? View.VISIBLE : View.GONE);
                if (result.rows.isEmpty()) {
                    emptyView.setText(detail ? R.string.empty_day
                            : (week ? R.string.empty_range : R.string.empty_today));
                }
                listHeader.setVisibility(result.rows.isEmpty() ? View.GONE : View.VISIBLE);
            });
        });
    }

    /**
     * 读指定范围的数据。
     * - 今日：当天 0 点至今；
     * - 最近 7 天汇总：6 天前 0 点至今，共 7 个自然日；
     * - 7 天中的某一天：该日 0 点到次日 0 点（今天是到此刻）。
     * 排行和单日详情用 queryAndAggregateUsageStats 的区间聚合，queryEvents 只补充残留包；
     * 每日分布对 7 天每天单独做区间聚合，保证柱状图和单日详情是同一口径。
     */
    private Result readResult(int requestedRange, int requestedDay) {
        long now = System.currentTimeMillis();
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.HOUR_OF_DAY, 0);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        long todayStart = cal.getTimeInMillis();
        cal.add(Calendar.DAY_OF_YEAR, -(WEEK_DAYS - 1));
        long weekStart = cal.getTimeInMillis();

        int selected = (requestedRange == RANGE_WEEK && requestedDay >= 0) ? requestedDay : -1;
        UsageStatsManager usm = (UsageStatsManager) getSystemService(Context.USAGE_STATS_SERVICE);

        // 每日分布：每天单独做区间聚合，柱状图与单日详情用同一口径
        long[] dayTotals = new long[WEEK_DAYS];
        if (requestedRange == RANGE_WEEK) {
            for (int i = 0; i < WEEK_DAYS; i++) {
                long ds = addDays(weekStart, i);
                long de = i == WEEK_DAYS - 1 ? now : addDays(weekStart, i + 1);
                Map<String, UsageStats> agg = usm.queryAndAggregateUsageStats(ds, de);
                long sum = 0;
                if (agg != null) {
                    for (UsageStats s : agg.values()) sum += s.getTotalTimeInForeground();
                }
                dayTotals[i] = sum;
            }
        }

        long queryStart;
        long queryEnd;
        if (requestedRange == RANGE_WEEK && selected >= 0) {
            queryStart = addDays(weekStart, selected);
            queryEnd = selected == WEEK_DAYS - 1 ? now : addDays(weekStart, selected + 1);
        } else if (requestedRange == RANGE_WEEK) {
            queryStart = weekStart;
            queryEnd = now;
        } else {
            queryStart = todayStart;
            queryEnd = now;
        }
        Map<String, Long> durations = queryByPkg(usm, queryStart, queryEnd);

        PackageManager pm = getPackageManager();
        List<Row> out = new ArrayList<>();
        long max = 0;
        long total = 0;
        for (Map.Entry<String, Long> en : durations.entrySet()) {
            String pkg = en.getKey();
            if (pkg == null || pkg.isEmpty()) continue;
            String label = pkg;
            boolean installed = true;
            try {
                ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
                label = pm.getApplicationLabel(ai).toString();
            } catch (PackageManager.NameNotFoundException e) {
                installed = false;
            }
            out.add(new Row(pkg, label, en.getValue(), installed));
            max = Math.max(max, en.getValue());
            total += en.getValue();
        }
        for (Row r : out) r.ratio = max > 0 ? (float) r.ms / max : 0f;
        Collections.sort(out, (a, b) -> Long.compare(b.ms, a.ms));

        Result res = new Result();
        res.rows = out;
        res.total = total;
        res.start = requestedRange == RANGE_WEEK ? weekStart : todayStart;
        res.now = now;
        res.detailStart = selected >= 0 ? addDays(weekStart, selected) : res.start;
        res.detailEnd = selected >= 0 && selected < WEEK_DAYS - 1
                ? addDays(weekStart, selected + 1) : now;
        res.selectedDay = selected;
        res.dayTotals = dayTotals;
        res.dayLabels = new String[WEEK_DAYS];

        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(weekStart);
        for (int i = 0; i < WEEK_DAYS; i++) {
            res.dayLabels[i] = weekDayFmt.format(c.getTime());
            c.add(Calendar.DAY_OF_YEAR, 1);
        }
        return res;
    }

    private long addDays(long base, int days) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(base);
        c.add(Calendar.DAY_OF_YEAR, days);
        return c.getTimeInMillis();
    }

    /** 区间内按包聚合的前台时长；queryEvents 只用来补充系统统计里没有、但事件仍残留的包。 */
    private Map<String, Long> queryByPkg(UsageStatsManager usm, long start, long end) {
        Map<String, Long> durations = new HashMap<>();
        Map<String, UsageStats> agg = usm.queryAndAggregateUsageStats(start, end);
        if (agg != null) {
            for (Map.Entry<String, UsageStats> en : agg.entrySet()) {
                long ms = en.getValue().getTotalTimeInForeground();
                if (ms > 0) durations.put(en.getKey(), ms);
            }
        }
        Map<String, Long> fromEvents = readEvents(usm, start, end);
        for (Map.Entry<String, Long> en : fromEvents.entrySet()) {
            if (!durations.containsKey(en.getKey()) && en.getValue() > 0) {
                durations.put(en.getKey(), en.getValue());
            }
        }
        return durations;
    }

    /** 事件流配对，仅作补充；未闭合的会话不结算，避免事件缺失时把很久以前开始的会话算到 end。 */
    private Map<String, Long> readEvents(UsageStatsManager usm, long start, long end) {
        Map<String, Long> active = new HashMap<>();
        Map<String, Long> total = new HashMap<>();
        UsageEvents events = usm.queryEvents(start, end);
        if (events != null) {
            UsageEvents.Event e = new UsageEvents.Event();
            while (events.hasNextEvent()) {
                events.getNextEvent(e);
                int type = e.getEventType();
                String pkg = e.getPackageName();
                if (pkg == null) continue;
                long ts = e.getTimeStamp();
                if (type == UsageEvents.Event.ACTIVITY_RESUMED) {
                    if (!active.containsKey(pkg)) active.put(pkg, ts);
                } else if (type == UsageEvents.Event.ACTIVITY_PAUSED) {
                    Long s = active.remove(pkg);
                    if (s != null) total.merge(pkg, Math.max(0, ts - s), Long::sum);
                }
            }
        }
        return total;
    }

    private boolean hasUsageAccess() {
        AppOpsManager ops = (AppOpsManager) getSystemService(Context.APP_OPS_SERVICE);
        int mode = ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(), getPackageName());
        return mode == AppOpsManager.MODE_ALLOWED;
    }

    private View buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(pal.bg);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(dp(22), dp(26), dp(22), dp(10));

        TextView title = new TextView(this);
        title.setText(R.string.app_name);
        title.setTextColor(pal.text);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(title);

        dateView = new TextView(this);
        dateView.setText(R.string.subtitle_readonly);
        dateView.setTextColor(pal.sub);
        dateView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        dateView.setPadding(0, dp(6), 0, dp(14));
        header.addView(dateView);

        // 今日 / 最近 7 天切换
        LinearLayout tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.setBackground(round(pal.card, 14, 0, 0));
        tabs.setPadding(dp(4), dp(4), dp(4), dp(4));
        tabToday = makeTab();
        tabWeek = makeTab();
        tabToday.setText(R.string.tab_today);
        tabWeek.setText(R.string.tab_week);
        tabToday.setOnClickListener(v -> selectRange(RANGE_TODAY));
        tabWeek.setOnClickListener(v -> selectRange(RANGE_WEEK));
        tabs.addView(tabToday, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tabs.addView(tabWeek, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        header.addView(tabs, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        updateTabs();

        // 汇总卡片
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(16), dp(18), dp(16));
        card.setBackground(round(pal.card, 18, 0, 0));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = dp(14);
        card.setLayoutParams(clp);

        summaryLabelView = new TextView(this);
        summaryLabelView.setText(R.string.summary_label);
        summaryLabelView.setTextColor(pal.sub);
        summaryLabelView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        card.addView(summaryLabelView);

        summaryView = new TextView(this);
        summaryView.setText("—");
        summaryView.setTextColor(pal.accent);
        summaryView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26);
        summaryView.setTypeface(Typeface.DEFAULT_BOLD);
        summaryView.setPadding(0, dp(6), 0, 0);
        card.addView(summaryView);

        summarySubView = new TextView(this);
        summarySubView.setTextColor(pal.sub);
        summarySubView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        summarySubView.setPadding(0, dp(4), 0, 0);
        card.addView(summarySubView);

        header.addView(card);

        backLink = new TextView(this);
        backLink.setText(R.string.back_to_week);
        backLink.setTextColor(pal.accent);
        backLink.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        backLink.setTypeface(Typeface.DEFAULT_BOLD);
        backLink.setPadding(0, dp(10), 0, 0);
        backLink.setVisibility(View.GONE);
        backLink.setOnClickListener(v -> {
            selectedDay = -1;
            listView.setSelection(0);
            refresh();
        });
        header.addView(backLink);
        root.addView(header);

        // 最近 7 天的每日分布卡片
        weekCard = new LinearLayout(this);
        weekCard.setOrientation(LinearLayout.VERTICAL);
        weekCard.setPadding(dp(18), dp(14), dp(18), dp(12));
        weekCard.setBackground(round(pal.card, 18, 0, 0));
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wlp.setMargins(dp(22), dp(10), dp(22), dp(4));
        weekCard.setLayoutParams(wlp);
        weekCard.setVisibility(View.GONE);

        LinearLayout weekHead = new LinearLayout(this);
        weekHead.setOrientation(LinearLayout.HORIZONTAL);
        weekHead.setGravity(Gravity.CENTER_VERTICAL);
        TextView weekTitle = new TextView(this);
        weekTitle.setText(R.string.daily_title);
        weekTitle.setTextColor(pal.sub);
        weekTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        weekHead.addView(weekTitle, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        weekBest = new TextView(this);
        weekBest.setTextColor(pal.sub);
        weekBest.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        weekHead.addView(weekBest);
        weekCard.addView(weekHead);

        dayBars = new LinearLayout(this);
        dayBars.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(98));
        dlp.topMargin = dp(10);
        dayBars.setLayoutParams(dlp);
        weekCard.addView(dayBars);
        root.addView(weekCard);

        // 授权引导条
        authBar = new LinearLayout(this);
        authBar.setOrientation(LinearLayout.VERTICAL);
        authBar.setPadding(dp(18), dp(14), dp(18), dp(14));
        authBar.setBackground(round(pal.warnBg, 14, withAlpha(pal.warnText, 0x55), 1));
        LinearLayout.LayoutParams abLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        abLp.setMargins(dp(22), dp(8), dp(22), dp(8));
        authBar.setLayoutParams(abLp);

        TextView authText = new TextView(this);
        authText.setText(R.string.permission_message);
        authText.setTextColor(pal.warnText);
        authText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        authText.setLineSpacing(0, 1.25f);
        authBar.addView(authText);

        TextView authBtn = new TextView(this);
        authBtn.setText(R.string.grant_access);
        authBtn.setTextColor(pal.onWarn);
        authBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        authBtn.setTypeface(Typeface.DEFAULT_BOLD);
        authBtn.setGravity(Gravity.CENTER);
        authBtn.setPadding(dp(18), dp(9), dp(18), dp(9));
        authBtn.setBackground(round(pal.warnText, 10, 0, 0));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(10);
        authBtn.setLayoutParams(blp);
        authBtn.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS));
            } catch (Exception e) {
                Toast.makeText(this, R.string.grant_settings_failed,
                        Toast.LENGTH_LONG).show();
            }
        });
        authBar.addView(authBtn);
        authBar.setVisibility(View.GONE);
        root.addView(authBar);

        listHeader = new TextView(this);
        listHeader.setText(R.string.list_header);
        listHeader.setTextColor(pal.sub);
        listHeader.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        listHeader.setPadding(dp(22), dp(8), dp(22), dp(8));
        listHeader.setVisibility(View.GONE);
        root.addView(listHeader);

        FrameLayout listWrap = new FrameLayout(this);
        listWrap.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        listView = new ListView(this);
        listView.setDivider(null);
        listView.setDividerHeight(0);
        listView.setSelector(android.R.color.transparent);
        listView.setClipToPadding(false);
        listView.setPadding(0, 0, 0, dp(16));
        listView.setVerticalScrollBarEnabled(false);
        listWrap.addView(listView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        emptyView = new TextView(this);
        emptyView.setTextColor(pal.sub);
        emptyView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        emptyView.setGravity(Gravity.CENTER);
        emptyView.setPadding(dp(32), dp(40), dp(32), dp(40));
        emptyView.setText(R.string.loading);
        listWrap.addView(emptyView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        root.addView(listWrap);
        return root;
    }

    private TextView makeTab() {
        TextView t = new TextView(this);
        t.setGravity(Gravity.CENTER);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(dp(8), dp(9), dp(8), dp(9));
        return t;
    }

    private void selectRange(int r) {
        if (range == r) return;
        range = r;
        selectedDay = -1;
        updateTabs();
        listView.setSelection(0);
        refresh();
    }

    /** 7 天模式下点击某一天的柱子：选中该日详情；再点一次同一根柱子回到 7 天汇总。 */
    private void selectDay(int idx) {
        if (range != RANGE_WEEK) return;
        selectedDay = (selectedDay == idx) ? -1 : idx;
        listView.setSelection(0);
        refresh();
    }

    private void updateTabs() {
        styleTab(tabToday, range == RANGE_TODAY);
        styleTab(tabWeek, range == RANGE_WEEK);
    }

    private void styleTab(TextView t, boolean active) {
        t.setBackground(round(active ? pal.accent : pal.card, 11, 0, 0));
        t.setTextColor(active ? pal.onAccent : pal.sub);
    }

    private void renderWeekCard(Result res) {
        dayBars.removeAllViews();
        long max = 0;
        int bestIdx = -1;
        for (int i = 0; i < WEEK_DAYS; i++) {
            if (res.dayTotals[i] > max) {
                max = res.dayTotals[i];
                bestIdx = i;
            }
        }
        if (max <= 0) {
            weekBest.setText("");
        } else {
            weekBest.setText(getString(R.string.daily_best, fmt(max), res.dayLabels[bestIdx]));
        }
        int highlight = res.selectedDay >= 0 ? res.selectedDay : WEEK_DAYS - 1;
        for (int i = 0; i < WEEK_DAYS; i++) {
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setGravity(Gravity.CENTER_HORIZONTAL);
            col.setLayoutParams(new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

            FrameLayout area = new FrameLayout(this);
            area.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(72)));

            View bar = new View(this);
            int h = max > 0 ? Math.max(dp(4), (int) (dp(64) * res.dayTotals[i] / max)) : dp(4);
            FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                    dp(22), h, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            bar.setLayoutParams(blp);
            bar.setBackground(round(i == highlight ? pal.accent : pal.barMuted, 11, 0, 0));
            area.addView(bar);
            col.addView(area);

            TextView label = new TextView(this);
            label.setText(res.dayLabels[i]);
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            label.setGravity(Gravity.CENTER);
            label.setPadding(0, dp(6), 0, 0);
            label.setTextColor(i == highlight ? pal.accent : pal.sub);
            if (i == highlight) label.setTypeface(Typeface.DEFAULT_BOLD);
            col.addView(label);
            final int dayIdx = i;
            col.setOnClickListener(v -> selectDay(dayIdx));
            dayBars.addView(col);
        }
    }

    private class RowAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return rows.size();
        }

        @Override
        public Object getItem(int position) {
            return rows.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            Holder h;
            if (convertView == null) {
                LinearLayout row = new LinearLayout(MainActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(22), dp(12), dp(22), dp(12));

                LinearLayout left = new LinearLayout(MainActivity.this);
                left.setOrientation(LinearLayout.VERTICAL);
                left.setLayoutParams(new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                LinearLayout nameLine = new LinearLayout(MainActivity.this);
                nameLine.setOrientation(LinearLayout.HORIZONTAL);
                nameLine.setGravity(Gravity.CENTER_VERTICAL);

                h = new Holder();
                h.name = new TextView(MainActivity.this);
                h.name.setTextColor(pal.text);
                h.name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
                h.name.setTypeface(Typeface.DEFAULT_BOLD);
                h.name.setSingleLine(true);
                h.name.setEllipsize(android.text.TextUtils.TruncateAt.END);
                h.name.setLayoutParams(new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                nameLine.addView(h.name);

                h.badge = new TextView(MainActivity.this);
                h.badge.setText(R.string.uninstalled);
                h.badge.setTextColor(pal.warnText);
                h.badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
                h.badge.setPadding(dp(6), dp(2), dp(6), dp(2));
                h.badge.setBackground(round(pal.warnBg, 6, 0, 0));
                LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                badgeLp.leftMargin = dp(8);
                h.badge.setLayoutParams(badgeLp);
                nameLine.addView(h.badge);

                left.addView(nameLine);

                h.pkg = new TextView(MainActivity.this);
                h.pkg.setTextColor(pal.sub);
                h.pkg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
                h.pkg.setSingleLine(true);
                h.pkg.setEllipsize(android.text.TextUtils.TruncateAt.END);
                h.pkg.setPadding(0, dp(3), 0, 0);
                left.addView(h.pkg);

                h.bar = new UsageBar(MainActivity.this, pal.track, pal.accent);
                LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(4));
                barLp.topMargin = dp(7);
                h.bar.setLayoutParams(barLp);
                left.addView(h.bar);

                row.addView(left);

                h.time = new TextView(MainActivity.this);
                h.time.setTextColor(pal.accent);
                h.time.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
                h.time.setTypeface(Typeface.DEFAULT_BOLD);
                h.time.setPadding(dp(14), 0, 0, 0);
                row.addView(h.time);

                convertView = row;
                convertView.setTag(h);
            } else {
                h = (Holder) convertView.getTag();
            }

            Row r = rows.get(position);
            h.name.setText(r.label);
            h.pkg.setText(r.pkg);
            h.time.setText(fmt(r.ms));
            h.bar.setRatio(r.ratio);
            h.badge.setVisibility(r.installed ? View.GONE : View.VISIBLE);
            h.name.setTextColor(r.installed ? pal.text : pal.warnText);
            return convertView;
        }
    }

    private static class Holder {
        TextView name;
        TextView pkg;
        TextView time;
        TextView badge;
        UsageBar bar;
    }

    private static class Row {
        final String pkg;
        final String label;
        final long ms;
        final boolean installed;
        float ratio;

        Row(String pkg, String label, long ms, boolean installed) {
            this.pkg = pkg;
            this.label = label;
            this.ms = ms;
            this.installed = installed;
        }
    }

    private static class Result {
        List<Row> rows;
        long total;
        long start;
        long now;
        long detailStart;
        long detailEnd;
        int selectedDay;
        long[] dayTotals;
        String[] dayLabels;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable round(int fill, int radiusDp, int stroke, int strokeWidthDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(radiusDp));
        if (strokeWidthDp > 0) d.setStroke(dp(strokeWidthDp), stroke);
        return d;
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (alpha << 24);
    }

    private String fmt(long ms) {
        long totalSec = Math.max(0, ms) / 1000;
        long h = totalSec / 3600;
        long m = (totalSec % 3600) / 60;
        long s = totalSec % 60;
        if (h > 0) return getString(R.string.dur_hours_minutes, h, m);
        if (m > 0) return getString(R.string.dur_minutes_seconds, m, s);
        return getString(R.string.dur_seconds, s);
    }
}

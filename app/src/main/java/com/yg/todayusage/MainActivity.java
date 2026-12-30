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
 * 只读原型：打开时从系统 UsageStatsManager 读今天的数据，按前台时长排序。
 * 不落盘、不常驻、不联网。
 */
public class MainActivity extends Activity {

    private static final int BG = Color.parseColor("#0E1318");
    private static final int CARD = Color.parseColor("#18212A");
    private static final int TEXT = Color.parseColor("#E8EEF4");
    private static final int SUB = Color.parseColor("#8A98A8");
    private static final int ACCENT = Color.parseColor("#7BD88F");
    private static final int WARN_BG = Color.parseColor("#2B2416");
    private static final int WARN_TEXT = Color.parseColor("#F0C36A");

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final List<Row> rows = new ArrayList<>();

    private RowAdapter adapter;
    private TextView summaryView;
    private TextView dateView;
    private LinearLayout authBar;
    private ListView listView;
    private TextView emptyView;
    private TextView listHeader;
    private SimpleDateFormat dayFmt;
    private SimpleDateFormat hmFmt;

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(AppLocale.wrap(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Locale locale = AppLocale.locale(this);
        dayFmt = new SimpleDateFormat(getString(R.string.day_title_pattern), locale);
        hmFmt = new SimpleDateFormat("HH:mm", locale);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        setContentView(buildUi());
        adapter = new RowAdapter();
        listView.setAdapter(adapter);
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

    private void refresh() {
        if (!hasUsageAccess()) {
            authBar.setVisibility(View.VISIBLE);
            rows.clear();
            adapter.notifyDataSetChanged();
            emptyView.setVisibility(View.VISIBLE);
            emptyView.setText(R.string.grant_hint);
            summaryView.setText("—");
            listHeader.setVisibility(View.GONE);
            return;
        }
        authBar.setVisibility(View.GONE);
        io.execute(() -> {
            final List<Row> result = readToday();
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                rows.clear();
                rows.addAll(result);
                adapter.notifyDataSetChanged();

                long total = 0;
                for (Row r : result) total += r.ms;
                summaryView.setText(getString(R.string.summary_text, fmt(total), result.size()));
                dateView.setText(getString(R.string.refreshed_at,
                        dayFmt.format(new Date()), hmFmt.format(new Date())));
                emptyView.setVisibility(result.isEmpty() ? View.VISIBLE : View.GONE);
                if (result.isEmpty()) emptyView.setText(R.string.empty_today);
                listHeader.setVisibility(result.isEmpty() ? View.GONE : View.VISIBLE);
            });
        });
    }

    /**
     * 读今天 0 点到此刻的数据。
     * 1) queryAndAggregateUsageStats：系统按包聚合的前台时长（有记录的应用）。
     * 2) queryEvents：补充系统统计里没有、但事件里仍残留的包（例如刚卸载、尚未被系统清理的应用）。
     */
    private List<Row> readToday() {
        long now = System.currentTimeMillis();
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.HOUR_OF_DAY, 0);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        long start = cal.getTimeInMillis();

        UsageStatsManager usm = (UsageStatsManager) getSystemService(Context.USAGE_STATS_SERVICE);
        Map<String, Long> durations = new HashMap<>();

        Map<String, UsageStats> stats = usm.queryAndAggregateUsageStats(start, now);
        if (stats != null) {
            for (Map.Entry<String, UsageStats> en : stats.entrySet()) {
                long ms = en.getValue().getTotalTimeInForeground();
                if (ms > 0) durations.put(en.getKey(), ms);
            }
        }

        Map<String, Long> fromEvents = readEvents(usm, start, now);
        for (Map.Entry<String, Long> en : fromEvents.entrySet()) {
            if (!durations.containsKey(en.getKey()) && en.getValue() > 0) {
                durations.put(en.getKey(), en.getValue());
            }
        }

        PackageManager pm = getPackageManager();
        List<Row> out = new ArrayList<>();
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
        }
        Collections.sort(out, (a, b) -> Long.compare(b.ms, a.ms));
        return out;
    }

    /** 从事件流里按包配对 RESUMED/PAUSED（旧版本为 MOVE_TO_FOREGROUND/BACKGROUND，值同为 1/2）。 */
    private Map<String, Long> readEvents(UsageStatsManager usm, long start, long now) {
        Map<String, Long> active = new HashMap<>();
        Map<String, Long> total = new HashMap<>();

        UsageEvents events = usm.queryEvents(start, now);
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
        // 查询时刻仍在前台的会话，结算到 now
        for (Map.Entry<String, Long> en : active.entrySet()) {
            total.merge(en.getKey(), Math.max(0, now - en.getValue()), Long::sum);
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
        root.setBackgroundColor(BG);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(dp(22), dp(26), dp(22), dp(14));

        TextView title = new TextView(this);
        title.setText(R.string.app_name);
        title.setTextColor(TEXT);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(title);

        dateView = new TextView(this);
        dateView.setText(R.string.subtitle_readonly);
        dateView.setTextColor(SUB);
        dateView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        dateView.setPadding(0, dp(6), 0, dp(16));
        header.addView(dateView);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(16), dp(18), dp(16));
        card.setBackground(round(CARD, 18, 0, 0));

        TextView cardLabel = new TextView(this);
        cardLabel.setText(R.string.summary_label);
        cardLabel.setTextColor(SUB);
        cardLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        card.addView(cardLabel);

        summaryView = new TextView(this);
        summaryView.setText("—");
        summaryView.setTextColor(ACCENT);
        summaryView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
        summaryView.setTypeface(Typeface.DEFAULT_BOLD);
        summaryView.setPadding(0, dp(6), 0, 0);
        card.addView(summaryView);

        header.addView(card);
        root.addView(header);

        authBar = new LinearLayout(this);
        authBar.setOrientation(LinearLayout.VERTICAL);
        authBar.setPadding(dp(18), dp(14), dp(18), dp(14));
        authBar.setBackground(round(WARN_BG, 14, Color.parseColor("#4A3B1A"), 1));
        LinearLayout.LayoutParams abLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        abLp.setMargins(dp(22), 0, dp(22), dp(8));
        authBar.setLayoutParams(abLp);

        TextView authText = new TextView(this);
        authText.setText(R.string.permission_message);
        authText.setTextColor(WARN_TEXT);
        authText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        authText.setLineSpacing(0, 1.25f);
        authBar.addView(authText);

        TextView authBtn = new TextView(this);
        authBtn.setText(R.string.grant_access);
        authBtn.setTextColor(Color.parseColor("#1A1408"));
        authBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        authBtn.setTypeface(Typeface.DEFAULT_BOLD);
        authBtn.setGravity(Gravity.CENTER);
        authBtn.setPadding(dp(18), dp(9), dp(18), dp(9));
        authBtn.setBackground(round(WARN_TEXT, 10, 0, 0));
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
        listHeader.setTextColor(SUB);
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
        emptyView.setTextColor(SUB);
        emptyView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        emptyView.setGravity(Gravity.CENTER);
        emptyView.setPadding(dp(32), dp(40), dp(32), dp(40));
        emptyView.setText(R.string.loading);
        listWrap.addView(emptyView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        root.addView(listWrap);
        return root;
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
                h.name.setTextColor(TEXT);
                h.name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
                h.name.setTypeface(Typeface.DEFAULT_BOLD);
                h.name.setSingleLine(true);
                h.name.setEllipsize(android.text.TextUtils.TruncateAt.END);
                h.name.setLayoutParams(new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                nameLine.addView(h.name);

                h.badge = new TextView(MainActivity.this);
                h.badge.setText(R.string.uninstalled);
                h.badge.setTextColor(WARN_TEXT);
                h.badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
                h.badge.setPadding(dp(6), dp(2), dp(6), dp(2));
                h.badge.setBackground(round(WARN_BG, 6, 0, 0));
                LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                badgeLp.leftMargin = dp(8);
                h.badge.setLayoutParams(badgeLp);
                nameLine.addView(h.badge);

                left.addView(nameLine);

                h.pkg = new TextView(MainActivity.this);
                h.pkg.setTextColor(SUB);
                h.pkg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
                h.pkg.setSingleLine(true);
                h.pkg.setEllipsize(android.text.TextUtils.TruncateAt.END);
                h.pkg.setPadding(0, dp(3), 0, 0);
                left.addView(h.pkg);

                row.addView(left);

                h.time = new TextView(MainActivity.this);
                h.time.setTextColor(ACCENT);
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
            h.badge.setVisibility(r.installed ? View.GONE : View.VISIBLE);
            h.name.setTextColor(r.installed ? TEXT : WARN_TEXT);
            return convertView;
        }
    }

    private static class Holder {
        TextView name;
        TextView pkg;
        TextView time;
        TextView badge;
    }

    private static class Row {
        final String pkg;
        final String label;
        final long ms;
        final boolean installed;

        Row(String pkg, String label, long ms, boolean installed) {
            this.pkg = pkg;
            this.label = label;
            this.ms = ms;
            this.installed = installed;
        }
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

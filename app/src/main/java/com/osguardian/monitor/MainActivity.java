package com.osguardian.monitor;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Debug;
import android.os.Environment;
import android.os.StatFs;
import android.os.SystemClock;
import android.net.TrafficStats;
import android.view.Gravity;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** OS Guardian reads local Android telemetry and optionally a read-only desktop agent. */
public class MainActivity extends Activity {
    private static final int BG = Color.rgb(11, 19, 36);
    private static final int PANEL = Color.rgb(20, 31, 51);
    private static final int PANEL2 = Color.rgb(27, 42, 66);
    private static final int FG = Color.rgb(238, 244, 250);
    private static final int MUTED = Color.rgb(153, 171, 193);
    private static final int ACCENT = Color.rgb(56, 217, 197);
    private static final int BLUE = Color.rgb(91, 156, 255);

    private final android.os.Handler handler = new android.os.Handler();
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private LinearLayout content;
    private TextView phoneStatus, cpuText, ramText, storageText, batteryText, tempText, netText, uptimeText, ownProcessText;
    private ProgressBar cpuBar, ramBar, storageBar, batteryBar;
    private EditText hostField, portField, tokenField;
    private TextView pcStatus, pcCpu, pcRam, pcDisk, pcNetwork, pcUptime, pcProcesses;
    private int tab = 0;
    private long oldCpuTotal = -1, oldCpuIdle = -1, oldRx = -1, oldTx = -1;
    private String remoteHost = "", remoteToken = "";
    private int remotePort = 8765;
    private boolean remoteConnected = false;

    private final Runnable refresher = new Runnable() {
        @Override public void run() {
            if (tab == 0) refreshPhone();
            if (tab == 1 && remoteConnected) fetchComputer();
            handler.postDelayed(this, 2500);
        }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(18), dp(18), dp(28));
        root.setBackgroundColor(BG);
        scroll.addView(root);
        setContentView(scroll);

        TextView eyebrow = text("OPERATING SYSTEM TOOLKIT", 10, ACCENT, true);
        root.addView(eyebrow);
        TextView title = text("OS Guardian", 30, FG, true);
        root.addView(title);
        root.addView(text("Process & Resource Monitor", 13, MUTED, false));

        LinearLayout tabs = new LinearLayout(this);
        tabs.setPadding(dp(4), dp(4), dp(4), dp(4));
        tabs.setBackground(round(PANEL, 15));
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-1, dp(50));
        tp.topMargin = dp(20);
        root.addView(tabs, tp);
        Button phone = button("PHONE");
        Button computer = button("COMPUTER");
        tabs.addView(phone, new LinearLayout.LayoutParams(0, -1, 1));
        tabs.addView(computer, new LinearLayout.LayoutParams(0, -1, 1));
        phone.setOnClickListener(v -> showTab(0));
        computer.setOnClickListener(v -> showTab(1));
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-1, -2);
        cp.topMargin = dp(16);
        root.addView(content, cp);
        showTab(0);
    }

    @Override protected void onResume() {
        super.onResume();
        handler.removeCallbacks(refresher);
        handler.post(refresher);
    }

    @Override protected void onPause() {
        handler.removeCallbacks(refresher);
        super.onPause();
    }

    @Override protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        io.shutdownNow();
        super.onDestroy();
    }

    private void showTab(int selected) {
        tab = selected;
        content.removeAllViews();
        if (selected == 0) showPhone(); else showComputer();
    }

    private void showPhone() {
        phoneStatus = text("Reading live metrics from this Android device", 11, MUTED, false);
        LinearLayout hero = card();
        hero.addView(label("LIVE DEVICE OVERVIEW", ACCENT));
        hero.addView(text(Build.MANUFACTURER + " " + Build.MODEL, 18, FG, true));
        hero.addView(phoneStatus);
        content.addView(hero);

        section("Resource usage", "Updated automatically");
        LinearLayout row1 = row();
        cpuText = metric(row1, "CPU LOAD", "--", "System-wide sample");
        ramText = metric(row1, "MEMORY", "--", "RAM in use");
        cpuBar = barFor(row1, 0);
        ramBar = barFor(row1, 1);
        content.addView(row1);
        LinearLayout row2 = row();
        storageText = metric(row2, "STORAGE", "--", "Data partition");
        batteryText = metric(row2, "BATTERY", "--", "Charge level");
        storageBar = barFor(row2, 0);
        batteryBar = barFor(row2, 1);
        content.addView(row2);

        LinearLayout detail = card();
        detail.addView(label("DEVICE DETAILS", ACCENT));
        tempText = detailLine(detail, "Battery temperature", "--");
        netText = detailLine(detail, "Network traffic", "--");
        uptimeText = detailLine(detail, "System uptime", "--");
        content.addView(detail);

        LinearLayout process = card();
        process.addView(label("CURRENT APP PROCESS", BLUE));
        ownProcessText = text("--", 19, FG, true);
        process.addView(ownProcessText);
        process.addView(text("Android limits access to other apps' private processes. This value is OS Guardian's own process memory (PSS). Recent app-use history is not a live process list.", 11, MUTED, false));
        content.addView(process);
        refreshPhone();
    }

    private void showComputer() {
        LinearLayout intro = card();
        intro.addView(label("DESKTOP / LAPTOP MONITOR", BLUE));
        intro.addView(text("Run the Python companion on your computer, then connect both devices to the same trusted Wi-Fi network.", 12, MUTED, false));
        content.addView(intro);

        LinearLayout connection = card();
        connection.addView(label("CONNECTION SETTINGS", ACCENT));
        hostField = edit("Computer LAN IP (example: 192.168.1.20)");
        portField = edit("Port (8765)");
        portField.setInputType(2);
        portField.setText("8765");
        tokenField = edit("Bearer token");
        tokenField.setInputType(129);
        connection.addView(hostField);
        connection.addView(portField);
        connection.addView(tokenField);
        Button connect = button("CONNECT TO COMPUTER");
        connection.addView(connect);
        connect.setOnClickListener(v -> connectComputer());
        content.addView(connection);

        LinearLayout status = card();
        status.addView(label("REMOTE RESOURCE SNAPSHOT", BLUE));
        pcStatus = text("Not connected. No computer metrics are shown until a valid connection is made.", 11, MUTED, false);
        status.addView(pcStatus);
        pcCpu = detailLine(status, "CPU", "--");
        pcRam = detailLine(status, "Memory", "--");
        pcDisk = detailLine(status, "Disk", "--");
        pcNetwork = detailLine(status, "Network totals", "--");
        pcUptime = detailLine(status, "Uptime", "--");
        pcProcesses = text("Process snapshot will appear after connection.", 11, FG, false);
        pcProcesses.setPadding(0, dp(12), 0, 0);
        status.addView(pcProcesses);
        content.addView(status);
        if (remoteConnected) fetchComputer();
    }

    private void connectComputer() {
        String host = hostField.getText().toString().trim();
        String token = tokenField.getText().toString().trim();
        int port;
        try { port = Integer.parseInt(portField.getText().toString().trim()); }
        catch (Exception e) { toast("Enter a valid port number."); return; }
        if (host.isEmpty() || token.length() < 16 || port < 1 || port > 65535) {
            toast("Enter the computer IP, a valid port, and a token of at least 16 characters.");
            return;
        }
        remoteHost = host;
        remotePort = port;
        remoteToken = token;
        remoteConnected = false;
        pcStatus.setText("Connecting...");
        fetchComputer();
    }

    private void fetchComputer() {
        final String host = remoteHost;
        final int port = remotePort;
        final String token = remoteToken;
        io.execute(() -> {
            HttpURLConnection c = null;
            try {
                URL url = new URL("http://" + host + ":" + port + "/metrics");
                c = (HttpURLConnection) url.openConnection();
                c.setRequestMethod("GET");
                c.setConnectTimeout(4500);
                c.setReadTimeout(4500);
                c.setRequestProperty("Authorization", "Bearer " + token);
                int code = c.getResponseCode();
                if (code != 200) throw new IllegalStateException("HTTP " + code + " — check the IP, agent, and token.");
                StringBuilder body = new StringBuilder();
                try (BufferedReader in = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = in.readLine()) != null) body.append(line);
                }
                JSONObject data = new JSONObject(body.toString());
                runOnUiThread(() -> {
                    if (tab == 1) {
                        remoteConnected = true;
                        updateComputer(data);
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    remoteConnected = false;
                    if (pcStatus != null) pcStatus.setText("Disconnected: " + e.getMessage());
                    clearComputerValues();
                });
            } finally {
                if (c != null) c.disconnect();
            }
        });
    }

    private void updateComputer(JSONObject data) {
        JSONObject cpu = data.optJSONObject("cpu");
        JSONObject mem = data.optJSONObject("memory");
        JSONObject disk = data.optJSONObject("disk");
        JSONObject net = data.optJSONObject("network");
        if (cpu == null || mem == null || disk == null || net == null) {
            remoteConnected = false;
            pcStatus.setText("Invalid metrics response. Check companion version.");
            clearComputerValues();
            return;
        }
        pcStatus.setText("Connected to " + data.optString("host", "Computer") + " • " + data.optString("platform", ""));
        pcCpu.setText(String.format(Locale.US, "%.1f%%  (%d logical cores)", cpu.optDouble("percent", 0), cpu.optInt("logical_cores", 0)));
        pcRam.setText(formatBytes(mem.optLong("used_bytes", 0)) + " / " + formatBytes(mem.optLong("total_bytes", 0)) + "  •  " + mem.optDouble("percent", 0) + "%");
        pcDisk.setText(formatBytes(disk.optLong("used_bytes", 0)) + " / " + formatBytes(disk.optLong("total_bytes", 0)) + "  •  " + disk.optDouble("percent", 0) + "%");
        pcNetwork.setText("↓ " + formatBytes(net.optLong("rx_bytes", 0)) + "  ↑ " + formatBytes(net.optLong("tx_bytes", 0)));
        pcUptime.setText(formatDuration(data.optLong("uptime_seconds", 0)));
        JSONArray processes = data.optJSONArray("processes");
        StringBuilder out = new StringBuilder("TOP PROCESSES (desktop snapshot)\n");
        if (processes != null) {
            for (int i = 0; i < Math.min(6, processes.length()); i++) {
                JSONObject p = processes.optJSONObject(i);
                if (p == null) continue;
                out.append(p.optString("name", "Process"))
                   .append("  • CPU ").append(p.optDouble("cpu_percent", 0)).append("%")
                   .append("  • RAM ").append(p.optDouble("memory_percent", 0)).append("%\n");
            }
        }
        pcProcesses.setText(out.toString());
    }

    private void clearComputerValues() {
        if (pcCpu != null) pcCpu.setText("--");
        if (pcRam != null) pcRam.setText("--");
        if (pcDisk != null) pcDisk.setText("--");
        if (pcNetwork != null) pcNetwork.setText("--");
        if (pcUptime != null) pcUptime.setText("--");
        if (pcProcesses != null) pcProcesses.setText("No current computer snapshot.");
    }

    private void refreshPhone() {
        try {
            ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            long usedRam = Math.max(0, mi.totalMem - mi.availMem);
            double ramPercent = mi.totalMem > 0 ? usedRam * 100.0 / mi.totalMem : 0;

            StatFs fs = new StatFs(Environment.getDataDirectory().getAbsolutePath());
            long totalStorage = fs.getTotalBytes();
            long freeStorage = fs.getAvailableBytes();
            long usedStorage = Math.max(0, totalStorage - freeStorage);
            double storagePercent = totalStorage > 0 ? usedStorage * 100.0 / totalStorage : 0;

            Intent battery = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            int level = battery == null ? -1 : battery.getIntExtra("level", -1);
            int scale = battery == null ? -1 : battery.getIntExtra("scale", -1);
            int temp = battery == null ? -1 : battery.getIntExtra("temperature", -1);
            int charge = (level >= 0 && scale > 0) ? Math.round(level * 100f / scale) : -1;

            long rx = TrafficStats.getTotalRxBytes();
            long tx = TrafficStats.getTotalTxBytes();
            double cpu = readCpu();
            Debug.MemoryInfo[] own = am.getProcessMemoryInfo(new int[]{android.os.Process.myPid()});
            int pssKb = own != null && own.length > 0 ? own[0].getTotalPss() : -1;

            cpuText.setText(cpu >= 0 ? String.format(Locale.US, "%.1f%%", cpu) : "Unavailable");
            cpuBar.setProgress(cpu >= 0 ? (int) cpu : 0);
            ramText.setText(formatBytes(usedRam) + " / " + formatBytes(mi.totalMem));
            ramBar.setProgress((int) ramPercent);
            storageText.setText(formatBytes(usedStorage) + " / " + formatBytes(totalStorage));
            storageBar.setProgress((int) storagePercent);
            batteryText.setText(charge >= 0 ? charge + "%" : "Unavailable");
            batteryBar.setProgress(Math.max(0, charge));
            tempText.setText(temp >= 0 ? String.format(Locale.US, "%.1f °C", temp / 10.0) : "Not reported");
            netText.setText("↓ " + formatBytes(rx) + "  ↑ " + formatBytes(tx));
            uptimeText.setText(formatDuration(SystemClock.elapsedRealtime() / 1000));
            ownProcessText.setText(pssKb >= 0 ? formatBytes(pssKb * 1024L) + " PSS" : "Unavailable");
            phoneStatus.setText("Android " + Build.VERSION.RELEASE + " • " + Build.MANUFACTURER + " " + Build.MODEL + " • live");
        } catch (Exception e) {
            if (phoneStatus != null) phoneStatus.setText("Some metrics are restricted on this device: " + e.getClass().getSimpleName());
        }
    }

    private double readCpu() {
        try {
            String line;
            try (BufferedReader in = new BufferedReader(new InputStreamReader(new java.io.FileInputStream("/proc/stat"), StandardCharsets.US_ASCII))) {
                line = in.readLine();
            }
            if (line == null || !line.startsWith("cpu ")) return -1;
            String[] values = line.trim().split("\\s+");
            long total = 0, idle = 0;
            for (int i = 1; i < values.length && i <= 8; i++) {
                long value = Long.parseLong(values[i]);
                total += value;
                if (i == 4 || i == 5) idle += value;
            }
            if (oldCpuTotal < 0) { oldCpuTotal = total; oldCpuIdle = idle; return -1; }
            long td = total - oldCpuTotal, id = idle - oldCpuIdle;
            oldCpuTotal = total; oldCpuIdle = idle;
            return td > 0 ? Math.max(0, Math.min(100, (td - id) * 100.0 / td)) : -1;
        } catch (Exception e) { return -1; }
    }

    private LinearLayout card() {
        LinearLayout x = new LinearLayout(this);
        x.setOrientation(LinearLayout.VERTICAL);
        x.setPadding(dp(15), dp(14), dp(15), dp(14));
        x.setBackground(round(PANEL, 16));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.bottomMargin = dp(12);
        content.addView(x, p);
        return x;
    }

    private void section(String title, String subtitle) {
        TextView t = text(title, 17, FG, true);
        t.setPadding(dp(2), dp(10), 0, 0);
        content.addView(t);
        TextView s = text(subtitle, 10, MUTED, false);
        s.setPadding(dp(2), 0, 0, dp(10));
        content.addView(s);
    }

    private LinearLayout row() {
        LinearLayout x = new LinearLayout(this);
        x.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.bottomMargin = dp(10);
        return x;
    }

    private TextView metric(LinearLayout parent, String title, String initial, String hint) {
        LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setPadding(dp(12), dp(12), dp(12), dp(12));
        tile.setBackground(round(PANEL, 14));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(105), 1);
        if (parent.getChildCount() > 0) p.leftMargin = dp(10);
        parent.addView(tile, p);
        tile.addView(label(title, ACCENT));
        TextView value = text(initial, 18, FG, true);
        tile.addView(value);
        tile.addView(text(hint, 9, MUTED, false));
        ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(ACCENT));
        tile.addView(bar, new LinearLayout.LayoutParams(-1, dp(4)));
        tile.setTag(bar);
        return value;
    }

    private ProgressBar barFor(LinearLayout parent, int index) {
        return (ProgressBar) parent.getChildAt(index).getTag();
    }

    private TextView detailLine(LinearLayout parent, String title, String initial) {
        LinearLayout line = new LinearLayout(this);
        line.setGravity(Gravity.CENTER_VERTICAL);
        TextView left = text(title, 11, MUTED, false);
        TextView right = text(initial, 11, FG, true);
        right.setGravity(Gravity.RIGHT);
        line.addView(left, new LinearLayout.LayoutParams(0, -2, 1));
        line.addView(right, new LinearLayout.LayoutParams(0, -2, 1));
        parent.addView(line);
        return right;
    }

    private TextView label(String s, int color) { return text(s, 10, color, true); }

    private EditText edit(String hint) {
        EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setTextSize(13);
        e.setTextColor(FG);
        e.setHintTextColor(MUTED);
        e.setHint(hint);
        e.setPadding(dp(10), 0, dp(10), 0);
        e.setBackground(round(PANEL2, 10));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, dp(48));
        p.topMargin = dp(8);
        e.setLayoutParams(p);
        return e;
    }

    private Button button(String s) {
        Button b = new Button(this);
        b.setText(s);
        b.setTextSize(11);
        b.setTextColor(BG);
        b.setAllCaps(false);
        b.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
        b.setBackground(round(ACCENT, 12));
        return b;
    }

    private TextView text(String s, int size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) t.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
        return t;
    }

    private android.graphics.drawable.GradientDrawable round(int color, int radius) {
        android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        return d;
    }

    private int dp(float n) { return (int) (n * getResources().getDisplayMetrics().density + 0.5f); }

    private String formatBytes(long value) {
        if (value < 0) return "Unavailable";
        if (value < 1024) return value + " B";
        String[] units = {"KB", "MB", "GB", "TB"};
        double amount = value;
        int i = -1;
        do { amount /= 1024.0; i++; } while (amount >= 1024 && i < units.length - 1);
        return String.format(Locale.US, "%.1f %s", amount, units[i]);
    }

    private String formatDuration(long seconds) {
        long days = seconds / 86400;
        long hours = (seconds % 86400) / 3600;
        long minutes = (seconds % 3600) / 60;
        if (days > 0) return days + "d " + hours + "h " + minutes + "m";
        if (hours > 0) return hours + "h " + minutes + "m";
        return minutes + "m " + (seconds % 60) + "s";
    }

    private void toast(String s) { android.widget.Toast.makeText(this, s, android.widget.Toast.LENGTH_LONG).show(); }
}

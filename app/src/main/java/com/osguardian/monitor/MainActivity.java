package com.osguardian.monitor;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.os.Build;
import android.os.BatteryManager;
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
    private long oldCpuTotal = -1, oldCpuIdle = -1;
    private long oldAppCpuMs = -1, oldAppWallMs = -1;
    private long oldRx = -1, oldTx = -1, oldNetworkWallMs = -1;
    private TextView cpuHint, ramHint, storageHint, batteryHint;
    private TextView systemCpuText, cpuCoreText, networkRateText;
    private TextView cycleCountText, batteryConditionText, batteryHealthText;
    private TextView batteryEtaText, batteryChargeText, batteryCurrentText;
    private boolean pcRequestInFlight = false;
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
        root.setBackgroundColor(BG);
        root.setClipToPadding(false);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            view.setPadding(
                dp(18) + insets.getSystemWindowInsetLeft(),
                dp(18) + insets.getSystemWindowInsetTop(),
                dp(18) + insets.getSystemWindowInsetRight(),
                dp(28) + insets.getSystemWindowInsetBottom()
            );
            return insets;
        });
        scroll.setClipToPadding(false);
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
        oldAppCpuMs = -1;
        oldAppWallMs = -1;
        oldCpuTotal = -1;
        oldCpuIdle = -1;
        oldRx = -1;
        oldTx = -1;
        oldNetworkWallMs = -1;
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
        oldAppCpuMs = -1;
        oldAppWallMs = -1;
        oldCpuTotal = -1;
        oldCpuIdle = -1;
        oldRx = -1;
        oldTx = -1;
        oldNetworkWallMs = -1;
        phoneStatus = text("Reading live metrics from this Android device", 11, MUTED, false);
        LinearLayout hero = card();
        hero.addView(label("LIVE DEVICE OVERVIEW", ACCENT));
        hero.addView(text(Build.MANUFACTURER + " " + Build.MODEL, 18, FG, true));
        hero.addView(phoneStatus);
        content.addView(hero);

        section("Resource usage", "Updated automatically");
        LinearLayout row1 = row();
        cpuText = metric(row1, "APP CPU", "Sampling…", "OS Guardian process");
        ramText = metric(row1, "RAM AVAILABLE", "--", "Kernel-visible memory");
        cpuBar = barFor(row1, 0);
        ramBar = barFor(row1, 1);
        content.addView(row1);
        LinearLayout row2 = row();
        storageText = metric(row2, "STORAGE", "--", "Primary shared storage");
        batteryText = metric(row2, "BATTERY", "--", "Battery charge");
        storageBar = barFor(row2, 0);
        batteryBar = barFor(row2, 1);
        content.addView(row2);

        LinearLayout detail = card();
        detail.addView(label("DEVICE DETAILS", ACCENT));
        systemCpuText = detailLine(detail, "System-wide CPU", "Checking access…");
        cpuCoreText = detailLine(detail, "Logical CPU cores", "--");
        tempText = detailLine(detail, "Battery temperature", "--");
        networkRateText = detailLine(detail, "Network speed", "Sampling…");
        netText = detailLine(detail, "Traffic since boot", "--");
        uptimeText = detailLine(detail, "System uptime", "--");
        content.addView(detail);

        LinearLayout batteryDetails = card();
        batteryDetails.addView(label("BATTERY DIAGNOSTICS", ACCENT));
        cycleCountText = detailLine(batteryDetails, "Full charge cycles", "Checking…");
        batteryConditionText = detailLine(batteryDetails, "Battery condition", "Checking…");
        batteryHealthText = detailLine(batteryDetails, "Battery health (SOH)", "Not exposed by Android");
        batteryEtaText = detailLine(batteryDetails, "Estimated time remaining", "Checking…");
        batteryChargeText = detailLine(batteryDetails, "Remaining charge", "Checking…");
        batteryCurrentText = detailLine(batteryDetails, "Average battery current", "Checking…");
        batteryDetails.addView(text(
            "Cycle count and electrical readings are shown only when the phone firmware provides them. Battery health percentage is not published to ordinary apps by this Android build. Runtime is an estimate, not a guarantee.",
            10, MUTED, false
        ));
        content.addView(batteryDetails);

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
        if (!isPrivateIpv4(host) || token.length() < 16 || port < 1 || port > 65535) {
            toast("Enter a private LAN IPv4 address, a valid port, and a token of at least 16 characters.");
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
        if (pcRequestInFlight) return;
        pcRequestInFlight = true;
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
                    pcRequestInFlight = false;
                    if (tab == 1) {
                        remoteConnected = true;
                        updateComputer(data);
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    pcRequestInFlight = false;
                    remoteConnected = false;
                    if (tab == 1 && pcStatus != null) {
                        pcStatus.setText("Disconnected: " + e.getMessage());
                        clearComputerValues();
                    }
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
        long captured = data.optLong("captured_unix", 0);
        long now = System.currentTimeMillis() / 1000L;
        boolean fresh = captured > 0 && captured <= now + 10 && now - captured <= 20;
        boolean valid = data.optBoolean("ok", false) && fresh
            && cpu != null && cpu.has("percent") && cpu.has("logical_cores")
            && mem != null && mem.has("total_bytes") && mem.has("used_bytes") && mem.has("available_bytes")
            && disk != null && disk.has("total_bytes") && disk.has("used_bytes") && disk.has("free_bytes")
            && net != null && net.has("rx_bytes") && net.has("tx_bytes");
        if (!valid || cpu.optDouble("percent", -1) < 0 || cpu.optDouble("percent", 101) > 100
                || mem.optLong("total_bytes", 0) <= 0 || disk.optLong("total_bytes", 0) <= 0
                || net.optLong("rx_bytes", -1) < 0 || net.optLong("tx_bytes", -1) < 0) {
            remoteConnected = false;
            pcStatus.setText("Invalid or outdated metrics response. No data is being displayed.");
            clearComputerValues();
            return;
        }
        pcStatus.setText("Connected to " + data.optString("host", "Computer") + " • " + data.optString("platform", "")
            + " • Agent " + data.optString("agent_version", "unknown"));
        pcCpu.setText(String.format(Locale.US, "%.1f%%  (%d logical cores)", cpu.optDouble("percent"), cpu.optInt("logical_cores")));
        pcRam.setText(formatBytes(mem.optLong("used_bytes", 0)) + " / " + formatBytes(mem.optLong("total_bytes", 0)) + "  •  " + mem.optDouble("percent", 0) + "%");
        pcDisk.setText(formatBytes(disk.optLong("used_bytes")) + " / " + formatBytes(disk.optLong("total_bytes")) + "  •  " + disk.optDouble("percent") + "%");
        pcNetwork.setText("↓ " + formatBytes(net.optLong("rx_bytes", 0)) + "  ↑ " + formatBytes(net.optLong("tx_bytes", 0)));
        pcUptime.setText(formatDuration(data.optLong("uptime_seconds", 0)));
        JSONArray processes = data.optJSONArray("processes");
        StringBuilder out = new StringBuilder("TOP PROCESSES (desktop snapshot)\n");
        if (processes != null) {
            for (int i = 0; i < Math.min(6, processes.length()); i++) {
                JSONObject p = processes.optJSONObject(i);
                if (p == null) continue;
                out.append(p.optString("name", "Process"))
                   .append("  • CPU ");
                if (p.isNull("cpu_percent") || !p.has("cpu_percent")) out.append("sampling");
                else out.append(String.format(Locale.US, "%.1f%%", p.optDouble("cpu_percent")));
                out.append("  • RAM ").append(String.format(Locale.US, "%.2f%%", p.optDouble("memory_percent", 0))).append("\n");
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
        if (tab != 0 || cpuText == null) return;

        // This app's process CPU is available through Android's public Process API.
        double appCpu = sampleAppCpuPercent();
        cpuText.setText(Double.isNaN(appCpu) ? "Sampling…" :
            appCpu < 0 ? "Unavailable" : String.format(Locale.US, "%.2f%%", appCpu));
        cpuBar.setProgress(appCpu >= 0 ? (int) Math.round(appCpu) : 0);
        if (cpuHint != null) cpuHint.setText("OS Guardian only • share of total CPU capacity");

        // A system-wide percentage is shown only if the device exposes /proc/stat.
        double systemCpu = sampleSystemCpuPercent();
        systemCpuText.setText(Double.isNaN(systemCpu) ? "Sampling…" :
            systemCpu < 0 ? "Restricted by Android" : String.format(Locale.US, "%.1f%%", systemCpu));
        cpuCoreText.setText(String.valueOf(Math.max(1, Runtime.getRuntime().availableProcessors())));

        ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
        if (am != null) {
            try {
                ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
                am.getMemoryInfo(mi);
                long total = Math.max(0, mi.totalMem);
                long available = Math.max(0, Math.min(total, mi.availMem));
                long used = Math.max(0, total - available);
                double usedPercent = total > 0 ? used * 100.0 / total : 0;
                ramText.setText(total > 0 ? formatBytes(available) + " available" : "Unavailable");
                ramBar.setProgress((int) Math.round(usedPercent));
                if (ramHint != null) ramHint.setText("of " + formatBytes(total) + " • Android-visible RAM");
            } catch (Exception e) {
                ramText.setText("Unavailable");
                ramBar.setProgress(0);
                if (ramHint != null) ramHint.setText("Android did not provide memory data");
            }
        }

        try {
            // Prefer the user's primary shared storage rather than the private /data label.
            String path = Environment.getExternalStorageDirectory().getAbsolutePath();
            StatFs fs = new StatFs(path);
            long total = fs.getTotalBytes();
            long available = fs.getAvailableBytes();
            if (total <= 0) throw new IllegalStateException("No storage capacity reported");
            available = Math.max(0, Math.min(total, available));
            long used = total - available;
            storageText.setText(formatBytes(available) + " available");
            storageBar.setProgress((int) Math.round(used * 100.0 / total));
            if (storageHint != null) storageHint.setText("of " + formatBytes(total) + " • shared storage");
        } catch (Exception e) {
            storageText.setText("Unavailable");
            storageBar.setProgress(0);
            if (storageHint != null) storageHint.setText("Storage information is unavailable");
        }

        try {
            Intent battery = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            int level = battery == null ? -1 : battery.getIntExtra("level", -1);
            int scale = battery == null ? -1 : battery.getIntExtra("scale", -1);
            int temp = battery == null ? -1 : battery.getIntExtra("temperature", -1);
            int status = battery == null ? -1 : battery.getIntExtra("status", -1);
            int charge = (level >= 0 && scale > 0) ? Math.round(level * 100f / scale) : -1;
            batteryText.setText(charge >= 0 ? charge + "%" : "Unavailable");
            batteryBar.setProgress(Math.max(0, charge));
            String batteryState = "Charge level";
            if (status == android.os.BatteryManager.BATTERY_STATUS_CHARGING) batteryState = "Charging";
            else if (status == android.os.BatteryManager.BATTERY_STATUS_FULL) batteryState = "Fully charged";
            else if (status == android.os.BatteryManager.BATTERY_STATUS_DISCHARGING) batteryState = "Discharging";
            if (batteryHint != null) batteryHint.setText(batteryState);
            tempText.setText(temp >= 0 ? String.format(Locale.US, "%.1f °C", temp / 10.0) : "Not reported");
            refreshBatteryDiagnostics(battery, status);
        } catch (Exception e) {
            batteryText.setText("Unavailable");
            batteryBar.setProgress(0);
            tempText.setText("Not reported");
            if (batteryHint != null) batteryHint.setText("Battery information unavailable");
            showBatteryDiagnosticsUnavailable();
        }

        long rx = TrafficStats.getTotalRxBytes();
        long tx = TrafficStats.getTotalTxBytes();
        long sampleTime = SystemClock.elapsedRealtime();
        if (rx < 0 || tx < 0) {
            netText.setText("Unavailable");
            networkRateText.setText("Unavailable");
            oldRx = -1; oldTx = -1; oldNetworkWallMs = -1;
        } else {
            netText.setText("↓ " + formatBytes(rx) + "  ↑ " + formatBytes(tx));
            if (oldRx >= 0 && oldTx >= 0 && oldNetworkWallMs >= 0
                    && sampleTime > oldNetworkWallMs && rx >= oldRx && tx >= oldTx) {
                long elapsed = sampleTime - oldNetworkWallMs;
                double rxRate = (rx - oldRx) * 1000.0 / elapsed;
                double txRate = (tx - oldTx) * 1000.0 / elapsed;
                networkRateText.setText("↓ " + formatRate(rxRate) + "  ↑ " + formatRate(txRate));
            } else {
                networkRateText.setText("Sampling…");
            }
            oldRx = rx; oldTx = tx; oldNetworkWallMs = sampleTime;
        }

        uptimeText.setText(formatDuration(SystemClock.elapsedRealtime() / 1000));
        if (am != null) {
            try {
                Debug.MemoryInfo[] own = am.getProcessMemoryInfo(new int[]{android.os.Process.myPid()});
                int pssKb = own != null && own.length > 0 ? own[0].getTotalPss() : -1;
                ownProcessText.setText(pssKb >= 0
                    ? formatBytes(pssKb * 1024L) + " PSS • PID " + android.os.Process.myPid()
                    : "Unavailable");
            } catch (Exception e) {
                ownProcessText.setText("Unavailable");
            }
        }
        phoneStatus.setText("Android " + Build.VERSION.RELEASE + " • " + Build.MANUFACTURER
            + " " + Build.MODEL + " • refresh every 2.5 s");
    }

    private void refreshBatteryDiagnostics(Intent batteryIntent, int status) {
        if (batteryIntent == null) {
            showBatteryDiagnosticsUnavailable();
            return;
        }

        // Android 14+ defines this broadcast extra, but OEM firmware may omit it.
        int cycles = -1;
        if (Build.VERSION.SDK_INT >= 34) {
            cycles = batteryIntent.getIntExtra(BatteryManager.EXTRA_CYCLE_COUNT, -1);
        }
        cycleCountText.setText(cycles >= 0 ? cycles + " cycles" : "Not provided by firmware");

        int health = batteryIntent.getIntExtra(BatteryManager.EXTRA_HEALTH, -1);
        batteryConditionText.setText(batteryHealthLabel(health));

        // EXTRA_HEALTH is a condition enum, not a battery-life percentage.
        // A measured SOH percentage is not part of the ordinary public API here.
        batteryHealthText.setText("Not exposed to this app");

        BatteryManager manager = (BatteryManager) getSystemService(Context.BATTERY_SERVICE);
        if (manager == null) {
            batteryEtaText.setText("Unavailable");
            batteryChargeText.setText("Unavailable");
            batteryCurrentText.setText("Unavailable");
            return;
        }

        int chargeCounterValue = manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER);
        long chargeCounter = chargeCounterValue == Integer.MIN_VALUE ? -1L : chargeCounterValue;
        int averageCurrent = manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE);

        batteryChargeText.setText(chargeCounter > 0
            ? String.format(Locale.US, "%.0f mAh", chargeCounter / 1000.0)
            : "Not provided by fuel gauge");

        if (averageCurrent == Integer.MIN_VALUE) {
            batteryCurrentText.setText("Not provided by fuel gauge");
        } else {
            batteryCurrentText.setText(String.format(Locale.US, "%+.0f mA",
                averageCurrent / 1000.0));
        }

        if (status == BatteryManager.BATTERY_STATUS_CHARGING) {
            long millisToFull;
            try {
                millisToFull = Build.VERSION.SDK_INT >= 28
                    ? manager.computeChargeTimeRemaining() : -1L;
            } catch (Exception e) {
                millisToFull = -1;
            }
            batteryEtaText.setText(millisToFull > 0
                ? formatDuration(millisToFull / 1000) + " to full (estimate)"
                : "Charging • estimate unavailable");
        } else if (status == BatteryManager.BATTERY_STATUS_FULL) {
            batteryEtaText.setText("Fully charged");
        } else if (status == BatteryManager.BATTERY_STATUS_DISCHARGING
                && chargeCounter > 0 && averageCurrent < -1000) {
            // uAh / uA = hours. The fuel gauge's average-current window varies by device.
            double hours = chargeCounter / (double) (-averageCurrent);
            if (Double.isFinite(hours) && hours > 0 && hours < 24.0 * 30.0) {
                batteryEtaText.setText(formatDuration((long) (hours * 3600.0))
                    + " to empty (estimate)");
            } else {
                batteryEtaText.setText("Estimate unavailable");
            }
        } else {
            batteryEtaText.setText("Insufficient fuel-gauge data");
        }
    }

    private String batteryHealthLabel(int health) {
        switch (health) {
            case BatteryManager.BATTERY_HEALTH_GOOD: return "Good (system status)";
            case BatteryManager.BATTERY_HEALTH_OVERHEAT: return "Overheat";
            case BatteryManager.BATTERY_HEALTH_DEAD: return "Dead";
            case BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE: return "Over voltage";
            case BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE: return "Unspecified failure";
            case BatteryManager.BATTERY_HEALTH_COLD: return "Cold";
            default: return "Unknown / not reported";
        }
    }

    private void showBatteryDiagnosticsUnavailable() {
        if (cycleCountText != null) cycleCountText.setText("Not provided by firmware");
        if (batteryConditionText != null) batteryConditionText.setText("Unknown");
        if (batteryHealthText != null) batteryHealthText.setText("Not exposed to this app");
        if (batteryEtaText != null) batteryEtaText.setText("Unavailable");
        if (batteryChargeText != null) batteryChargeText.setText("Unavailable");
        if (batteryCurrentText != null) batteryCurrentText.setText("Unavailable");
    }

    private double sampleAppCpuPercent() {
        try {
            long cpuNow = android.os.Process.getElapsedCpuTime();
            long wallNow = SystemClock.elapsedRealtime();
            if (oldAppCpuMs < 0 || oldAppWallMs < 0) {
                oldAppCpuMs = cpuNow;
                oldAppWallMs = wallNow;
                return Double.NaN;
            }
            long cpuDelta = cpuNow - oldAppCpuMs;
            long wallDelta = wallNow - oldAppWallMs;
            oldAppCpuMs = cpuNow;
            oldAppWallMs = wallNow;
            if (wallDelta <= 0 || cpuDelta < 0) return -1;
            double totalCapacity = wallDelta * (double) Math.max(1, Runtime.getRuntime().availableProcessors());
            return Math.max(0, Math.min(100, cpuDelta * 100.0 / totalCapacity));
        } catch (Exception e) {
            return -1;
        }
    }

    private double sampleSystemCpuPercent() {
        try (BufferedReader in = new BufferedReader(new InputStreamReader(
                new java.io.FileInputStream("/proc/stat"), StandardCharsets.US_ASCII))) {
            String line = in.readLine();
            if (line == null || !line.startsWith("cpu ")) return -1;
            String[] values = line.trim().split("\\s+");
            if (values.length < 5) return -1;
            long total = 0, idle = 0;
            for (int i = 1; i < values.length && i <= 8; i++) {
                long value = Long.parseLong(values[i]);
                total += value;
                if (i == 4 || i == 5) idle += value;
            }
            if (oldCpuTotal < 0 || total < oldCpuTotal || idle < oldCpuIdle) {
                oldCpuTotal = total;
                oldCpuIdle = idle;
                return Double.NaN;
            }
            long totalDelta = total - oldCpuTotal;
            long idleDelta = idle - oldCpuIdle;
            oldCpuTotal = total;
            oldCpuIdle = idle;
            if (totalDelta <= 0) return Double.NaN;
            return Math.max(0, Math.min(100, (totalDelta - idleDelta) * 100.0 / totalDelta));
        } catch (Exception e) {
            return -1;
        }
    }

    private boolean isPrivateIpv4(String host) {
        String[] parts = host.split("\\.", -1);
        if (parts.length != 4) return false;
        int[] octets = new int[4];
        try {
            for (int i = 0; i < 4; i++) {
                if (parts[i].isEmpty() || parts[i].length() > 3) return false;
                octets[i] = Integer.parseInt(parts[i]);
                if (octets[i] < 0 || octets[i] > 255) return false;
            }
        } catch (NumberFormatException e) {
            return false;
        }
        return octets[0] == 10
            || (octets[0] == 192 && octets[1] == 168)
            || (octets[0] == 172 && octets[1] >= 16 && octets[1] <= 31)
            || (octets[0] == 169 && octets[1] == 254);
    }

    private LinearLayout card() {
        LinearLayout x = new LinearLayout(this);
        x.setOrientation(LinearLayout.VERTICAL);
        x.setPadding(dp(15), dp(14), dp(15), dp(14));
        x.setBackground(round(PANEL, 16));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.bottomMargin = dp(12);
        x.setLayoutParams(p);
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
        x.setLayoutParams(p);
        return x;
    }

    private TextView metric(LinearLayout parent, String title, String initial, String hint) {
        LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setPadding(dp(12), dp(12), dp(12), dp(12));
        tile.setBackground(round(PANEL, 14));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(118), 1);
        if (parent.getChildCount() > 0) p.leftMargin = dp(10);
        parent.addView(tile, p);
        tile.addView(label(title, ACCENT));
        TextView value = text(initial, 18, FG, true);
        tile.addView(value);
        TextView hintView = text(hint, 9, MUTED, false);
        tile.addView(hintView);
        if ("APP CPU".equals(title)) cpuHint = hintView;
        if ("RAM EST.".equals(title)) ramHint = hintView;
        if ("STORAGE".equals(title)) storageHint = hintView;
        if ("BATTERY".equals(title)) batteryHint = hintView;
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
        String[] units = {"KiB", "MiB", "GiB", "TiB"};
        double amount = value;
        int i = -1;
        do { amount /= 1024.0; i++; } while (amount >= 1024 && i < units.length - 1);
        return String.format(Locale.US, "%.1f %s", amount, units[i]);
    }

    private String formatRate(double bytesPerSecond) {
        if (!Double.isFinite(bytesPerSecond) || bytesPerSecond < 0) return "Unavailable";
        if (bytesPerSecond < 1024) return String.format(Locale.US, "%.0f B/s", bytesPerSecond);
        String[] units = {"KiB/s", "MiB/s", "GiB/s"};
        double amount = bytesPerSecond;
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

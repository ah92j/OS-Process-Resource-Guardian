# OS Process & Resource Guardian

A native Android monitoring app plus an optional read-only desktop companion for the Operating Systems laboratory.

## Project structure
- `app/` — native Android app (Java).
- `companion/guardian_agent.py` — Python desktop metrics agent using psutil.
- `.github/workflows/android-debug.yml` — automated Android build and test workflow.

## Android telemetry and measurement boundaries

The Phone screen refreshes approximately every 2.5 seconds and distinguishes measurements by scope:

- **App CPU:** calculated from Android's public per-process CPU-time counter across the device's reported logical CPU capacity. This is the CPU share consumed by OS Guardian, not the whole phone.
- **System-wide CPU:** sampled from `/proc/stat` only when the device permits access. Many Android builds restrict this file to ordinary apps; the screen reports that restriction rather than inventing a percentage.
- **Memory:** reads `ActivityManager.MemoryInfo.totalMem` and `availMem`. The in-use figure is an estimate (total minus available), not a count of non-reclaimable memory. Android may reserve physical RAM outside the kernel-visible total.
- **Storage:** reads `StatFs` for the primary shared-storage path and shows user-available free space and reported capacity. This is not a per-file breakdown.
- **Battery:** charge and temperature come from the sticky battery status broadcast. Temperature may be unavailable on some devices.
- **Network:** total RX/TX bytes are device-wide counters since boot. Current RX/TX speed is estimated from the difference between successive counter samples. Android may return unsupported counters.
- **App memory:** PSS for OS Guardian's own process. Android does not grant ordinary apps unrestricted access to other apps' private process memory or controls.

No reading is replaced with a fabricated value. Unsupported or inaccessible telemetry is labelled accordingly.

## Battery diagnostics

- **Charge cycles:** read from Android 14+ `ACTION_BATTERY_CHANGED` `EXTRA_CYCLE_COUNT` when the device firmware supplies it. If the vendor does not publish the value, the app reports that it is unavailable.
- **Battery condition:** the Android `EXTRA_HEALTH` field is a qualitative status such as Good, Overheat, or Cold. It is not a health percentage.
- **Battery health percentage (SOH):** this is not fabricated. The ordinary public API used by this app does not guarantee access to the measured full-charge-capacity percentage or the battery's rated design capacity.
- **Time remaining:** while discharging, the app estimates time to empty from the fuel-gauge remaining charge counter and average current when both are available. While charging, it uses Android's charge-time estimate when supported. Fuel-gauge values and their refresh intervals depend on the device hardware, so this remains an estimate.
- **Remaining charge and average current:** displayed only when the battery fuel gauge supplies the requested properties.

## Desktop companion

1. Install Python 3.9+ and psutil: `python -m pip install psutil`.
2. Run the agent on a trusted private LAN:
   ```bash
   python companion/guardian_agent.py --host 0.0.0.0 --port 8765 --token YOUR_LONG_RANDOM_TOKEN
   ```
3. Connect the phone to the same trusted Wi-Fi network.
4. In the Computer tab, enter the computer's private IPv4 address, port `8765`, and the same token.

The Android client accepts only private IPv4 addresses for this plain-HTTP connection. The endpoint is read-only and token-protected, but HTTP is not encrypted. Do not expose the port to the public internet.

System CPU is sampled with psutil. Per-process CPU percentages require two samples; newly observed processes are marked as sampling until the next request, rather than reported as a misleading zero.

## Build

Requirements: JDK 17, Android SDK Platform 35, Build Tools 35.0.0, Gradle 8.9, and Android Gradle Plugin 8.7.3.

The GitHub Actions workflow builds `app/build/outputs/apk/debug/app-debug.apk`, executes desktop-agent unit tests, and uploads the APK as `os-guardian-debug-apk`.

## Tests

From the project root:
```bash
python -m pip install psutil
python -m unittest discover -s companion -p "test_*.py"
```

## Known platform limits

- Exact whole-device CPU usage is not guaranteed to be available to a normal non-root Android app. OS Guardian always provides its own process CPU share; system-wide CPU is shown only when the kernel exposes the required counter.
- Android restricts third-party applications from enumerating or terminating other apps' private processes.
- Desktop monitoring requires the companion process to be running and reachable on the same trusted LAN.
- This build is a debug-signed APK. The app has not been validated on every Android/OEM model; verify measurements on the target phone.

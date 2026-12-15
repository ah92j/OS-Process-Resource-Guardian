# Device and data-integrity test checklist

## Android phone
1. Install the debug APK on Android 8.0 or later. Expected: the dashboard opens without root.
2. On Android 15/16, confirm the title and first card appear below the status bar and content can scroll above the navigation bar.
3. Leave the Phone screen open for at least two refresh intervals. Expected: **APP CPU** changes based on OS Guardian process CPU time; this is not whole-device CPU usage.
4. Check **System-wide CPU** separately. Expected: a percentage only if `/proc/stat` is readable; otherwise the app explicitly reports Android restriction.
5. Compare RAM total/available with Android system information. Expected: the app labels kernel-visible RAM and calls used RAM an estimate.
6. Compare free shared storage with Android Settings > Storage. Expected: the dashboard shows available space and the primary shared-storage capacity, not a fabricated used value.
7. Check battery percentage and temperature. Expected: percentage appears when supplied by the battery service; temperature may say Not reported.
8. Wait two samples while transferring network data. Expected: speed is calculated from counter deltas; since-boot totals remain separate. Unsupported counters show Unavailable.
9. Confirm current process PSS is labelled as OS Guardian's own process, not as other apps' memory.

## Battery diagnostics

10. On Android 14 or later, check Charge cycles. Expected: the integer appears only if the vendor broadcasts `EXTRA_CYCLE_COUNT`; otherwise the app says Not provided by firmware.
11. Check Battery condition. Expected: a qualitative Android status, not a percentage.
12. Check Battery health (SOH). Expected: Not exposed to this app unless a supported public value is supplied; the current charge percentage must never be reused as health.
13. While unplugged and discharging, check Estimated time remaining. Expected: a fuel-gauge estimate only when both remaining charge and average current are available. While charging, Android may provide time to full. Unsupported data must result in an unavailable message.

## Desktop companion
10. Start `guardian_agent.py` on a trusted private LAN using a token at least 16 characters long.
11. Connect from the phone using the computer's private IPv4 address, port 8765, and the same token.
12. Expected: desktop system CPU, memory, system disk, network totals, uptime, and a process snapshot appear only after a fresh authenticated response.
13. Newly observed process CPU values should initially say sampling; subsequent requests should contain measured per-process percentages.
14. Stop the agent or use an incorrect token. Expected: connection status changes to disconnected and old metrics are cleared.
15. Try a public/non-private address. Expected: the app rejects it before making a plain-HTTP connection.

## Automated checks
- Run `python -m unittest discover -s companion -p "test_*.py"`.
- GitHub Actions must complete Android `assembleDebug`, desktop-agent tests, and artifact upload successfully.
- Installation and live telemetry must still be verified on a physical phone; a successful build alone is not a device test.

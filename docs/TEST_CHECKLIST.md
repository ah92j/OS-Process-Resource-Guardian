# Device test checklist

1. Install the debug APK on an Android 8.0+ phone. Expected: OS Guardian opens without root access.
2. Open Phone. Expected: device model, Android version, RAM, storage, battery, uptime, and network counters are sourced from Android APIs or local system counters. Unsupported metrics must show Unavailable.
3. Wait at least two refresh cycles. Expected: CPU and network rate fields update when the device exposes the underlying counters.
4. Open Usage Access Settings and grant OS Guardian access. Return to the app. Expected: recent foreground-use history may appear; it is not described as a live process list.
5. Open Computer without an agent running. Expected: the app remains in Not connected state and does not show synthetic metrics.
6. On a computer, start `guardian_agent.py` with a long token and bind it to a trusted LAN. Connect the phone to the same Wi-Fi network.
7. Enter the computer's private LAN IP, port 8765, and the same token. Expected: CPU, memory, disk, network, uptime, and process snapshot appear after successful HTTP 200 response.
8. Stop the agent or change the token. Expected: the app reports connection loss or authentication failure rather than retaining a false connected state.
9. Check the desktop agent with an incorrect token. Expected: `/metrics` returns HTTP 401 and no system snapshot.

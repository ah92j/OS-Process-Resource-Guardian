# OS Process & Resource Guardian

A native Android mini-project for the Operating Systems laboratory. The Android app reads telemetry from the phone on which it is installed. A separate, read-only Python companion can expose metrics from a Windows, macOS, or Linux computer over a trusted local network.

## Project structure
- `app/` — native Android application (Java, no third-party Android libraries).
- `companion/guardian_agent.py` — desktop metrics agent (Python + psutil).
- `.github/workflows/android-debug.yml` — GitHub Actions workflow that builds a debug APK and uploads it as a workflow artifact.

## Android build
Requirements: Android SDK Platform 35, Build Tools, JDK 17, Gradle 8.9, Android Gradle Plugin 8.7.3. The source package does not include the Gradle wrapper. Open the project in Android Studio and build with **Build > Build Bundle(s) / APK(s) > Build APK(s)**. The APK is normally at `app/build/outputs/apk/debug/app-debug.apk`.

Alternatively, push to GitHub and run **Build Android debug APK** under Actions. Download the `os-guardian-debug-apk` artifact from the completed workflow run.

## Phone functionality
The Phone tab reads Android device RAM, data-partition storage, battery charge and temperature, total network bytes, estimated throughput, uptime, device model, Android release, and this app process's proportional set size (PSS). CPU use is sampled from `/proc/stat` when permitted; otherwise it displays Unavailable. Optional Usage Access shows recent foreground-use history, not an authoritative live process table.

## Computer functionality
1. Install Python 3.9+ on the computer.
2. Run `python -m pip install psutil`.
3. Start the agent on a trusted local network:
   ```bash
   python companion/guardian_agent.py --host 0.0.0.0 --port 8765 --token YOUR_LONG_RANDOM_TOKEN
   ```
4. Find the computer's private LAN IPv4 address and connect the phone to the same Wi-Fi.
5. In the Computer tab enter the private IP, port `8765`, and same token.

Run tests from project root: `python -m unittest discover -s companion -p "test_*.py"`.

## Security and limitations
Phone telemetry is collected locally. The desktop endpoint is read-only and protected by a bearer token, but this first version uses unencrypted HTTP: trusted LAN only; never expose the port to the public internet. Android restricts third-party access to other apps' processes; the app does not root the phone or terminate other apps. No APK was compiled or installed in the preparation environment because Android SDK/Gradle were unavailable; use the GitHub Actions workflow for a build.

# Contributing to MIxtape_App (Mixtape Beta)

Thank you for helping improve Mixtape!

## Ground Rules
- **License:** Mixtape is licensed under the **GNU General Public License v3.0 (`GPL-3.0`)**. All contributions must be compatible with GPL-3.0. Do not add proprietary binaries or GPL-incompatible code to the repository.
- **No secrets or local files:** Never commit `.env`, `signing.properties`, `*.jks`, `*.keystore`, `local.properties`, API keys, or personal machine paths.
- **Preserve attribution:** Keep existing copyright and license headers on imported/ported files and update `THIRD_PARTY_NOTICES.md` / `third_party_licenses/` when adding third-party dependencies.

## Development Workflow
1. Fork the repository and create a feature branch from `main`.
2. Ensure `local.properties` points to your Android SDK (or let `settings.gradle.kts` auto-detect `ANDROID_HOME`), and generate `debug.keystore` locally as documented in [README.md](README.md).
3. Keep audio/DSP changes covered by unit tests and, when touching `app/src/main/cpp/dsp/` or `dsd/`, run the host C++ test suites (`run_tests.sh`) in addition to Gradle tests.
4. Before opening a pull request, run:
   ```bash
   ./gradlew :app:testDebugUnitTest :app:assembleDebug
   ```
5. Describe what changed, what was tested (and on which Android version/device if applicable), and any known limitations.

# Build dependency licenses

| Dependency | Pinned version | License | Scope |
|---|---:|---|---|
| Android Gradle Plugin | 8.8.2 | Apache-2.0 | APK build |
| Gradle | 8.10.2 | Apache-2.0 | APK build |
| Android SDK Platform / Build Tools | 35 / 35.0.0 | Android SDK license terms | APK build |
| Android NDK | 27.3.13750724 | Android NDK license terms | JNI build |
| CMake | 3.22.1 | BSD-3-Clause | JNI build |
| OpenSSL | 3.5.10 | Apache-2.0 | SHA-256 implementation, built static |
| `actions/checkout` | v4 | MIT | Workflow checkout |
| `actions/setup-java` | v4 | MIT | JDK setup |
| `android-actions/setup-android` | v3 | Apache-2.0 | SDK manager setup |
| `gradle/actions/setup-gradle` | v4 | MIT | Gradle setup |
| `actions/upload-artifact` | v4 | MIT | CI artifact upload |

The workflow uses version-tagged actions. Their source code is not copied into this repository. Android SDK package licenses are accepted by `sdkmanager --licenses` during the CI run. No third-party runtime library is added to the app.

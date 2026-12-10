# Build dependency licenses

| Dependency | Version / resolved commit | License | Scope |
|---|---|---|---|
| Android Gradle Plugin | 8.8.2 | Apache-2.0 | APK build |
| Gradle | 8.10.2 | Apache-2.0 | APK build |
| Android SDK Platform / Build Tools | 35 / 35.0.0 | Android SDK license terms | APK build |
| Android NDK | 27.3.13750724 | Android NDK license terms | JNI build |
| CMake | 3.22.1 | BSD-3-Clause | JNI build |
| OpenSSL | 3.5.10, SHA-256 `809c73022dfbda5dc7c6c6908cb838d59cbbace61c02f4e6b5cbf0b3c456ca03` | Apache-2.0 | SHA-256 implementation, built static |
| `actions/checkout` | v4 resolved `11d5960a326750d5838078e36cf38b85af677262` | MIT | Workflow checkout |
| `actions/setup-java` | v4 resolved `cf277c60eb25467037889841efdb72551f06f6c3` | MIT | JDK setup |
| `android-actions/setup-android` | v3 resolved `9fc6c4e9069bf8d3d10b2204b1fb8f6ef7065407` | MIT | SDK manager setup |
| `gradle/actions/setup-gradle` | v4 resolved `ed408507eac070d1f99cc633dbcf757c94c7933a` | MIT | Gradle setup; workflow does not use its proprietary cache component |
| `actions/upload-artifact` | v4 resolved `ea165f8d65b6e75b540449e92b4886f43607fa02` | MIT | CI artifact upload |

Action licenses were checked from each upstream `LICENSE` file. Resolved commit IDs came from the GitHub Actions job log and are pinned in the workflow. Android SDK package licenses are accepted by `sdkmanager --licenses` during CI. No third-party runtime library is added to the app.

## Repository provenance and transitive dependency notes

| Item | Source / fixed coordinate | License / verification |
|---|---|---|
| Maven Central mirror | `https://maven-central.storage-download.googleapis.com/maven2/`; Google Cloud Buildpacks documents the URL as a Gradle repository example: https://cloud.google.com/docs/buildpacks/java#configure_maven | Read-only repository resolution, original Maven Central fallback; upstream artifacts retain their licenses |
| jsr305 transitive build artifact | `com.google.code.findbugs:jsr305:3.0.2`; prior Gradle error named this exact POM. Maven Central metadata: https://central.sonatype.com/artifact/com.google.code.findbugs/jsr305/3.0.2 | Apache-2.0 per POM metadata; CI records cached POM/JAR SHA-256 when resolved |

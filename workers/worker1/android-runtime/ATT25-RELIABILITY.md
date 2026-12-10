# 첨단2-5 emulator reliability record

## Baseline run

The 첨단2-4 emulator workflow run was cancelled at 07:54:57Z, 45 minutes after the job started. SDK/NDK installation, arm64-v8a and x86_64 JNI builds, and APK assembly succeeded. The emulator step started at 07:13:37Z and was cancelled when the 45-minute job timeout expired. Its logs contained the invocation line and then the cancellation message; there was no confirmed emulator suite pass/fail marker and no artifact. The specific blocked subcommand could not be identified from the retained log, so no narrower cause is asserted.

## 첨단2-5 controls

- Preserve the assembled APK in its own artifact before the emulator step.
- Verify the APK artifact ID before the sole emulator attempt.
- Bound device wait, boot-property polling, install, activity start, and suite polling separately.
- Capture emulator output, ADB device state, full logcat, suite logcat, per-command exit status, and overall exit status.
- Upload the APK and diagnostics from an always-run step.
- Treat emulator output as pending unless the activity emits ATT24_SUITE=PASS and the script exits with status 0.

No physical Android phone test or power/thermal measurement is represented by this workflow.

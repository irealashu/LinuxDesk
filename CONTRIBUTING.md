# Contributing to LinuxDesk

Thank you for contributing to **LinuxDesk**!

## Development Setup

1. Install **JDK 21** and the **Android SDK** (`compileSdk 36.1`, `build-tools 36.0.0`).
2. Install **NDK** + **CMake 3.22.1+** to compile the native POSIX PTY engine (`liblinuxcore_pty.so`).
3. Generate a local `debug.keystore` if one does not exist:
   ```bash
   keytool -genkeypair -v -keystore debug.keystore -storepass android \
     -alias androiddebugkey -keypass android -keyalg RSA -keysize 2048 \
     -validity 10000 -dname "CN=Android Debug,O=Android,C=US"
   ```

## Workflow

- Keep changes focused and scoped to the task.
- Avoid blocking disk or subprocess I/O on the Main Thread / during Compose composition — use `Dispatchers.IO`.
- Never commit APKs, `.keystore`/`.jks` files, `.env`, or local IDE state.
- Add or update unit tests in `app/src/test/java/com/example/` for runtime, parser, and utility changes.

## Verification Checklist

Before opening a pull request:

```bash
./gradlew assembleDebug
./gradlew testDebugUnitTest --tests "com.example.LinuxDeskFixesUnitTest" --tests "com.example.ProotBackendTest"
```

If testing on a device, verify cold launch and no fatal errors via `adb logcat -d -s AndroidRuntime:E *:F`.

## License

By contributing, you agree that your contributions will be licensed under the [MIT License](LICENSE).

# Conduit Android
## Prerequisites
- JAVA_HOME set to a JDK 17 (e.g. `export JAVA_HOME=$HOME/.local/jdk-17`)
- ANDROID_HOME set to your Android SDK (e.g. `export ANDROID_HOME=$HOME/Android/Sdk`)
## Build
Run `./gradlew :app:assembleDebug`.
APK lands at `app/build/outputs/apk/debug/app-debug.apk`.
Install: `adb install -r app/build/outputs/apk/debug/app-debug.apk`

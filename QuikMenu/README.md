# DroidCore QuikMenu 0.2.0

Native optional-package planning and Android settings companion. Build with JDK 17, Android SDK 35 and ./gradlew :app:packageRelease. DCS and QuikMenu must use the same release certificate for the signature-protected companion provider.

Can open DCS Settings, show device/profile status, open developer options and export an optional package install plan. The plan is never silently executed; optional Magisk/microG/MindTheGapps install and recovery/bootloader operations require a separate supported procedure. No third-party APKs, root or firmware are bundled.

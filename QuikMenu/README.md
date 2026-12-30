# DroidCore QuikMenu 0.3.0

**Retired.** DroidCore packages no longer install QuikMenu since 0.3.0. The source stays here for older versions.

A small companion app: a shortcut to DroidCore Settings, shortcuts to two Android settings screens, instructions for restarting into recovery or fastboot, and an optional installation plan saved as JSON.

QuikMenu never downloads or installs anything. The plan is a note for you to follow, and no third-party APKs, root tools or firmware are included.

It uses Android's own preference screens and the colors from [DESIGN.md](../DESIGN.md).

## Build

JDK 17 and Android SDK 35:

    ./gradlew :app:testDebugUnitTest :app:packageRelease

QuikMenu and DroidCore Services must be signed with the same key. Otherwise Android does not let QuikMenu read the DroidCore version and name.

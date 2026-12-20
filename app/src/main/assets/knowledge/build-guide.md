# Build Now offline build knowledge

## Java and Gradle
Termux Java and Ubuntu proot Java can differ. Inspect java -version, command -v java, JAVA_HOME and PATH inside the process that launches Gradle. Compare the Gradle wrapper and Android Gradle Plugin compatibility requirements before changing versions.

## Gradle wrapper and tasks
Check gradle/wrapper/gradle-wrapper.properties and test the distribution URL from the actual proot environment. A failed ZIP download is not a source-code error. Inspect settings.gradle(.kts) for included modules and use the correct task path, such as :app:assembleDebug.

## Android SDK and manifest
Read compileSdk, targetSdk, minSdk, buildToolsVersion and ndkVersion from the project. Install the exact requested platform/build-tools package in the same SDK used by Gradle. Accept SDK licences in that environment. For manifest conflicts, inspect the merger report and resolve the exact attribute or minSdk mismatch.

## Dependency resolution
Start with the first unresolved group:name:version, configuration, repository URL and HTTP/TLS/DNS error. Check pluginManagement separately from dependency repositories. 401/403 means credentials or permissions; 404 may mean a bad coordinate or unavailable version; no matching variant means attributes or target mismatch. Do not upgrade unrelated dependencies.

## Kotlin compilation
Start with the earliest e: path/File.kt:line:column diagnostic. Check Kotlin plugin version, Compose compiler plugin setup, AGP compatibility, JVM target and dependency API. Do not replace real code with stubs or suppress compiler errors to make a build appear green.

## NDK and CMake
Read ndkVersion, CMake version, ABI filters and CMakeLists.txt. Confirm the binary architecture matches the environment running it: x86-64 tools do not run natively in ARM64 Termux. Separate missing package, host-binary incompatibility, configuration, compiler and linker failures.

## Memory and storage
Check free space in Termux and Ubuntu proot. Builds consume checkout, Gradle cache, SDK, intermediates and output space. On a phone, parallel workers can cause the OS to kill Gradle. Identify temporary data before deleting; never delete source projects, signing keys or the only artifact copy.

## Release signing
A successful debug build does not verify release signing. Check keystore path, alias and credentials in the worker environment without printing secrets. Never commit keystores or passwords. Verify APK signature and package identity; validate AAB structure with bundletool or Play Console.

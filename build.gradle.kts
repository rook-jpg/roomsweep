plugins {
    // AGP 9 has Kotlin support built in, so the separate kotlin.android plugin
    // must not be applied as well: it tries to register a second "kotlin"
    // extension and the build fails.
    id("com.android.application") version "9.1.1" apply false
}

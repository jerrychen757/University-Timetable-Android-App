plugins {
    `kotlin-dsl`
}

// AdMobKeys.kt is plain Kotlin. kotlin-dsl compiles it onto the buildscript
// classpath so app/build.gradle.kts can set BuildConfig from the same rules
// the unit tests exercise.

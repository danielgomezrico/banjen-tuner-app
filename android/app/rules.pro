# The ads SDK brings WorkManager 2.7 -> Room 2.2.5. Both instantiate these classes
# reflectively; their own rules keep the classes but, under R8 full mode, not the
# constructors. Without them the app crashes at start (Room) or no work ever runs
# (InputMerger).
-keepclassmembers class * extends androidx.room.RoomDatabase {
    <init>();
}
-keepclassmembers class * extends androidx.work.InputMerger {
    <init>();
}

# Collapse all obfuscated classes into the root package: shorter names,
# better zip compression, smaller string section.
-repackageclasses

# Release builds plant no Timber tree (BuildConfig.DEBUG check), but library
# code still calls android.util.Log directly. Strip non-error log calls.
# -maximumremovedandroidloglevel is the R8-native form: it also folds
# Log.isLoggable() and removes the dead guarded blocks (4 = strip V/D/I).
-maximumremovedandroidloglevel 4
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}

# Compose composition-tracing markers are deliberately NOT covered by the
# Compose runtime's consumer rules (so release tracing stays possible).
# Every restartable composable otherwise embeds an unobfuscated
# "Name (file.kt:line)" string in release dex. Official removal recipe:
# https://developer.android.com/develop/ui/compose/tooling/tracing
-assumenosideeffects public class androidx.compose.runtime.ComposerKt {
    boolean isTraceInProgress();
    void traceEventStart(int,int,int,java.lang.String);
    void traceEventStart(int,java.lang.String);
    void traceEventEnd();
}

# Remove Kotlin null-check intrinsics entirely (AGP 9 R8 global option).
# The default (remove_message) already strips the parameter-name strings,
# so failure messages are gone either way; this drops the residual checks.
-processkotlinnullchecks remove

# Release builds never plant a Timber tree, so these calls are no-ops: drop them
# together with their tags and format strings.
-assumenosideeffects class timber.log.Timber$Forest {
    public *** v(...);
    public *** d(...);
    public *** i(...);
    public *** w(...);
    public *** e(...);
}

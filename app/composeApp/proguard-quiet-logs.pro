# The store build drops what the app writes to the system log below "error": a log line can
# carry a file name or a timing, and a shipped build has no reader for them.
# The `optimized` build (R8, installed on a development phone) leaves this file out, so its
# info and warning lines can still be read over adb.
#
# Signed: Kev + claude-fable-5.2, 2026-12-06
# Prior: the same rule in proguard-rules.pro (author and date unknown), moved here unchanged.
-assumenosideeffects class android.util.Log {
    public static *** d(...);
    public static *** v(...);
    public static *** i(...);
    public static *** w(...);
}

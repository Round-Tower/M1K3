package app.m1k3.ai.assistant.utils

import android.content.Context
import android.content.pm.ApplicationInfo
import app.m1k3.ai.assistant.R

/*
 * Signed: Kev + claude-fable-5.2, 2026-12-06
 * Prior: none (new file). The four checks it replaces each read FLAG_DEBUGGABLE on their own.
 * Context: Kev, 2026-12-06, after the R8 `optimized` build went on his Pixel: "let's review model
 * selection and inference engine as now it's back to just basic namings". That build is not
 * debuggable, so what a Debug build said had gone: the model behind each brain and what runs it.
 * Those rows belong to a developer's build, which is a debuggable one OR the optimized one (it sets
 * the m1k3_dev_build resource). The store's `release` build is neither.
 * Confidence: 0.75. Three things stay on FLAG_DEBUGGABLE alone. The kept log: a Debug build
 * keeps one by default, at every level, and it can hold parts of chats; the optimized build is
 * the one on a phone someone carries, so there it stays off until switched on, as before
 * (pre-push security review, 2026-12-06). The eval harness: it takes prompts
 * from an intent, which is not something to leave open on a phone someone carries. And Big's
 * second engine (LiteRT-LM): it has never run under R8 (ADR 0010), and a pick saved by a Debug
 * build would silently change which engine answers. So on the optimized build the rows name the
 * model and the engine that really answers, and the engine menu (with the fox switch that sits
 * in it) stays away until LiteRT has been run there once.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-07 — two of those three have moved (Kev: "let's test it -
 * LiteRT is a game changer for Android, and we need to ensure it's well supported, testable").
 * LiteRT has now run under R8 on the Pixel, so the engine menu and the fox switch show on any
 * developer's build. The eval harness answers a non-debuggable developer's build too, but only
 * on Android 11 or later and only for a fixtures file already inside the app's own outside eval
 * folder (`EvalAccess`), which adb's shell can write and other apps cannot. That is a narrower
 * door than "not left open", and still a door on a carried phone: Kev's to keep or close. The
 * kept log is unchanged. Confidence 0.7.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-10 — Big's engine rows have left this flag (Kev: "I think
 * we need LiteRT as standard"): every build offers them, the store's included (BigEngineChoice).
 * What [isDev] still decides: the rows that name the model behind each brain, the fox switch,
 * and the eval harness's door. The kept log is unchanged. Confidence 0.7.
 */
object DevBuild {
    /** The build type's own debuggable flag. */
    fun debuggable(context: Context): Boolean = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0

    /** A developer's build: debuggable, or the R8 `optimized` build. Never the store's. */
    fun isDev(context: Context): Boolean = debuggable(context) || context.resources.getBoolean(R.bool.m1k3_dev_build)
}

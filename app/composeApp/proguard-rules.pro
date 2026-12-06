# M1K3 for Android: what R8 must leave alone.
#
# The rule of this file: keep only what is reached by NAME from outside the code R8 can see
# (native code, the system, a library's reflection). Everything else is R8's to shrink, inline
# and rename. Libraries that ship their own rules (Compose, coroutines, kotlinx.serialization,
# WorkManager, Koin, Tink, LiteRT) get none here; the manifest's classes are kept by AAPT.
#
# Signed: Kev + claude-fable-5.2, 2026-12-06
# Prior: "PHASE1.5 APK Optimization" (author and date unknown), which kept all of Compose,
# coroutines, serialization and five app packages whole, and had never built: R8 stopped on
# jvector's desktop-only classes.
# Context: Kev, 2026-12-06: "it's also time to introduce R8 - and get the app as optimized as
# possible". Each keep below names who reaches it. docs/adr/0010 has what was run.
# Confidence: 0.6 (every surface an emulator can run was run on the optimized build; the 3D fox,
# the system brain and the second engine cannot run there and are kept whole instead).
#
# Review: Kev + claude-fable-5.2, 2026-12-06 — the pre-push review: the LiteRT keep named a package
# no class is in (its classes are org.tensorflow.lite.*, covered by the library's own rules), so
# it is gone; engines and exceptions keep their NAMES, because the turn log prints them.

# ---- Crash traces stay readable (mapping.txt maps the rest back) ----
-keepattributes SourceFile,LineNumberTable,Signature,InnerClasses,EnclosingMethod
-keepattributes RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations,AnnotationDefault
-renamesourcefileattribute SourceFile

# ---- Ma, our llama.cpp bridge ----
# libma.so binds MaBridge's natives by name and calls MaTokenCallback.onToken(String) by name
# (ma_bridge.cpp: GetMethodID).
-keep class app.m1k3.ai.assistant.ai.ma.** { *; }
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}

# ---- Libraries whose native code reaches back into Java by name ----
# ONNX Runtime (Kokoro's voice): JNI looks up classes, fields and constructors.
-keep class ai.onnxruntime.** { *; }
# SQLCipher: natives registered against these class names.
-keep class net.zetetic.** { *; }
# Filament (the 3D fox): native code reads Java fields. Cannot be drawn on the emulator, so
# kept whole rather than trusted to its own rules.
-keep class com.google.android.filament.** { *; }
# LiteRT-LM (the second engine, ADR 0008): JNI callbacks. Not runnable on the emulator; kept whole.
-keep class com.google.ai.edge.litertlm.** { *; }

# ---- Names the app prints in its own log lines ----
# The turn log names the engine and a failure by class ("engine=LlamaCppEngine failed=..."), and
# the optimized build is the one whose log is read. Names only: R8 still shrinks these classes.
-keepnames class * implements app.m1k3.ai.domain.ai.LlmEngine
-keepnames class * extends java.lang.Throwable

# ---- jvector (vector search) ----
# Picks its vector provider by reflection and probes desktop-JDK classes Android lacks; the
# probes sit behind checks that fail safely here.
-keep class io.github.jbellis.jvector.** { *; }
-dontwarn java.lang.Module
-dontwarn java.lang.ModuleLayer
-dontwarn java.lang.Runtime$Version
# Its JMX monitoring backend is desktop-only and never bound on Android.
-dontwarn java.lang.management.**
-dontwarn javax.management.**

# ---- ML Kit (the system brain, ADR 0007) ----
# Its component registrars are named in the merged manifest and built by reflection through a
# no-argument constructor, which R8 otherwise removes ("Could not instantiate
# CommonComponentRegistrar", seen on the first optimized run, 2026-12-06).
-keepclassmembers class * implements com.google.firebase.components.ComponentRegistrar {
    <init>();
}

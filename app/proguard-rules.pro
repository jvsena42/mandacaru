# R8 rules for the release build.
#
# Stack traces: keep line numbers, hide source file names. Deobfuscate with
# the mapping.txt attached to each GitHub release (see CONTRIBUTING.md).
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# --- JNA -------------------------------------------------------------------
# JNA finds classes, fields and methods by name at runtime (Structure field
# order, Library/Callback interfaces, native method registration). The JNA AAR
# ships no consumer rules.
-keep class com.sun.jna.** { *; }
-keep class * extends com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-keepattributes *Annotation*
-dontwarn java.awt.**

# --- Floresta node bindings (UniFFI) ---------------------------------------
# The generated bindings use JNA direct mapping (Native.register + external
# funs), which binds by method name, and Structure subclasses whose fields are
# read reflectively.
-keep class com.florestad.** { *; }

# --- BDK (UniFFI + JNA as well; the AAR ships no rules) --------------------
-keep class org.bitcoindevkit.** { *; }

# --- Gson models -------------------------------------------------------------
# Parsed reflectively by FlorestaRpcImpl and AppUpdateRepositoryImpl. Gson
# bundles rules for @SerializedName fields, but some models rely on field names
# and generic field types (List<...>), so keep the models whole.
-keepattributes Signature
-keep class com.github.jvsena42.mandacaru.domain.model.** { *; }

# --- ML Kit ------------------------------------------------------------------
# ML Kit discovers its component registrars by class name from the manifest and
# instantiates them through the no-arg constructor; R8 removes that constructor
# otherwise (seen as NoSuchMethodException in ComponentDiscovery, which breaks
# barcode scanning).
-keep class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }

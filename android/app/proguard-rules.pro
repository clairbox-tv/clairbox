# R8 rules of the release build (minify + resource shrinking), on top of proguard-android-optimize.txt and of the
# consumer rules that the libraries ship themselves (AndroidX, Compose, kotlinx.coroutines, kotlinx.serialization).
# A missing rule shows in CI: :app:assemblePlayRelease fails on missing classes and writes the suggested rules to
# app/build/outputs/mapping/playRelease/missing_rules.txt.

# Readable stack traces in Play Console crash reports (the mapping file is uploaded with the bundle).
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# ---------------------------------------------------------------------------------------------------------------------
# BouncyCastle (bcprov, bcutil, bcpkix, bctls)
#
# tv.clairbox.core uses only BouncyCastle's low-level API: lightweight crypto (AES-GCM, HKDF, SHA-256, BLAKE2b,
# Ed25519) for wireless debugging pairing (adb/pairing) and minisign; asn1 + cert + operator.bc for the self-signed
# certificate; and bctls with BcTlsCrypto (no JSSE provider, no java.security.Provider registered) for TLS 1.3
# (adb/protocol/AdbTls.kt). The jars ship no R8 rules.
#
# The class-by-name lookups (Class.forName, ServiceLoader, provider tables) of BouncyCastle live in its JCA/JSSE
# providers (org.bouncycastle.jce, jcajce, jsse, pqc.jcajce, tls.crypto.impl.jcajce), which Clairbox never registers or
# calls; none was found in the packages below. Conservative anyway: every package on Clairbox's code path is kept
# whole, with its names, so that an internal lookup or a reflective call added by a future BouncyCastle version cannot
# break pairing or TLS on a release build only. The unused providers, PQC, CMS, etc. are left to R8, which removes
# them: keeping all of org.bouncycastle.** would add several MB of dex for code that never runs.
-keep class org.bouncycastle.crypto.** { *; }
-keep class org.bouncycastle.math.** { *; }
-keep class org.bouncycastle.util.** { *; }
-keep class org.bouncycastle.asn1.** { *; }
-keep class org.bouncycastle.internal.** { *; }
-keep class org.bouncycastle.cert.** { *; }
-keep class org.bouncycastle.operator.** { *; }
-keep class org.bouncycastle.tls.** { *; }

# Optional dependencies of kept BouncyCastle code that Android does not have: LDAP certificate stores and DANE fetchers
# (JNDI). Never reached by Clairbox.
-dontwarn javax.naming.**

# ---------------------------------------------------------------------------------------------------------------------
# kotlinx.serialization: the signed catalog (tv.clairbox.core.catalog) and the undo journal (tv.clairbox.core.recipes).
#
# The library ships these rules too; they are repeated here, as published in kotlinx.serialization's README, so that the
# catalog and the journal keep working whatever the library version. Clairbox calls the generated serializers directly
# (Catalog.serializer(), JournalEntry.serializer()) and the RecipeStep sealed hierarchy is resolved at compile time.

# Keep `Companion` object fields of serializable classes.
-if @kotlinx.serialization.Serializable class **
-keepclassmembers class <1> {
    static <1>$Companion Companion;
}

# Keep `serializer()` on companion objects (both default and named) of serializable classes.
-if @kotlinx.serialization.Serializable class ** {
    static **$* *;
}
-keepclassmembers class <2>$<3> {
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep `INSTANCE.serializer()` of serializable objects (CheckInternetStep is a data object).
-if @kotlinx.serialization.Serializable class ** {
    public static ** INSTANCE;
}
-keepclassmembers class <1> {
    public static <1> INSTANCE;
    kotlinx.serialization.KSerializer serializer(...);
}

# @Serializable and @Polymorphic are used at runtime for polymorphic serialization.
-keepattributes RuntimeVisibleAnnotations,AnnotationDefault

# The generated serializers of Clairbox's own models, kept with their descriptors.
-keep,includedescriptorclasses class tv.clairbox.core.**$$serializer { *; }

# ---------------------------------------------------------------------------------------------------------------------
# kotlinx.coroutines: shipped by the library too, repeated from its published rules.

# ServiceLoader support (Dispatchers.Main on Android).
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}

# Most of volatile fields are updated with AtomicFU and should not be mangled/removed.
-keepclassmembers class kotlinx.coroutines.** {
    volatile <fields>;
}
-keepclassmembers class kotlin.coroutines.SafeContinuation {
    volatile <fields>;
}

# JVM-only optional dependencies of kotlinx.coroutines.
-dontwarn java.lang.instrument.ClassFileTransformer
-dontwarn sun.misc.SignalHandler
-dontwarn java.lang.instrument.Instrumentation
-dontwarn sun.misc.Signal
-dontwarn java.lang.ClassValue
-dontwarn org.codehaus.mojo.animal_sniffer.IgnoreJRERequirement

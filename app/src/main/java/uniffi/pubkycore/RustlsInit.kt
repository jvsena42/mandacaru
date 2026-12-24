package uniffi.pubkycore

import android.content.Context

/**
 * Hands the JVM and [Context] to the TLS verifier inside `libpubkycore.so`, which panics on its
 * first handshake without them. The bindings load the library through JNA, so `JNI_OnLoad` never
 * runs and the native side cannot find them alone.
 *
 * The JNI symbol spells out this package, object and method, so none of them can be renamed.
 */
object RustlsInit {

    /** Must run before the first Pubky network call. Calling it again is harmless. */
    fun init(context: Context) {
        // JNA's own loading is not enough: the JVM resolves [initPlatformVerifier] only in
        // libraries it loaded itself.
        System.loadLibrary("pubkycore")
        initPlatformVerifier(context.applicationContext)
    }

    private external fun initPlatformVerifier(context: Context)
}

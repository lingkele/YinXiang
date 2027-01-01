package app.yinxiang.darkroom

/**
 * JNI surface of libyinxiang_jni.so (android/jni/yinxiang_jni.cpp).
 *
 * Methods are registered from JNI_OnLoad (RegisterNatives) on this class;
 * the native exported symbols carry no package name.
 *
 * Threading: open/setParams/render/close from one render thread;
 * [nativeCancel] may be called from any thread while a render is in flight.
 */
object NativeEngine {
    init {
        System.loadLibrary("yinxiang_jni")
    }

    /** Returns `{"ok":true,"capabilities":{...}}` or `{"ok":false,"error":"..."}`. */
    @JvmStatic
    external fun nativeCreate(resDir: String): String

    @JvmStatic
    external fun nativeDestroy()

    /** Raw `spk_params_schema` JSON (fields with type/default/range/live). */
    @JvmStatic
    external fun nativeSchema(): String

    /**
     * Opens a session on RGBA8 sRGB-encoded pixels (w*h*4 bytes) held in a
     * direct [java.nio.ByteBuffer] (zero-copy at the JNI boundary).
     * Returns `{"ok":true,"session":id,"open":{...}}` or an error object.
     */
    @JvmStatic
    external fun nativeOpen(rgba8: java.nio.ByteBuffer, width: Int, height: Int, deltaJson: String): String

    /** Returns `{"ok":true,"reply":{...}}` or an error object. */
    @JvmStatic
    external fun nativeSetParams(sessionId: Int, deltaJson: String): String

    /** Renders one tier ("live" | "preview" | "full"); RGBA8 sRGB pixels or null on failure. */
    @JvmStatic
    external fun nativeRender(sessionId: Int, tier: String): ByteArray?

    /** Metadata of the last successful render of the session (JSON) or error object. */
    @JvmStatic
    external fun nativeLastResult(sessionId: Int): String

    /** Cancels the in-flight render of the session; safe from another thread. */
    @JvmStatic
    external fun nativeCancel(sessionId: Int)

    /** Current progress JSON of the session (`stage`, `pct`, `node_times`, ...). */
    @JvmStatic
    external fun nativeProgress(sessionId: Int): String

    @JvmStatic
    external fun nativeClose(sessionId: Int)

    @JvmStatic
    external fun nativeMemoryReport(): String

    @JvmStatic
    external fun nativeBuildInfo(): String

    @JvmStatic
    external fun nativeLastError(): String
}

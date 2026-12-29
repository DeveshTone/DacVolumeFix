# ProGuard / R8 configuration for DacVolumeFix
# Optimized for R8 Full Mode (android.enableR8.fullMode=true)

# Keep JNI bridge methods called from native libdac_reset.so
-keepclassmembers class com.wrick.DacVolumeFix.usb.NativeBridge {
    public static native int resetDevice(int);
    public final native int resetDevice(int);
}

# Keep Coroutines volatile fields
-keepclassmembers class kotlinx.coroutines.** {
    volatile <fields>;
}

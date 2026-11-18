#include <jni.h>
#include <sys/ioctl.h>
#include <linux/usbdevice_fs.h>

JNIEXPORT jint JNICALL
Java_com_wrick_DacVolumeFix_usb_NativeBridge_resetDevice(JNIEnv *env, jclass clazz, jint fd) {
    return ioctl(fd, USBDEVFS_RESET, 0);
}

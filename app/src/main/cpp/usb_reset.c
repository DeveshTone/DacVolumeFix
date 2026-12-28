#include <errno.h>
#include <jni.h>
#include <linux/usbdevice_fs.h>
#include <sys/ioctl.h>

JNIEXPORT jint JNICALL
Java_com_wrick_DacVolumeFix_usb_NativeBridge_resetDevice(JNIEnv *env, jclass clazz, jint fd) {
    (void)env;
    (void)clazz;
    if (fd < 0) {
        return -EBADF;
    }
    if (ioctl(fd, USBDEVFS_RESET, 0) == 0) {
        return 0;
    }
    return -errno;
}

#include <android/log.h>
#include <jni.h>
#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

#define TAG "blood-vlc"

extern uint32_t bloodvlc_palette_bg(int32_t mode_id);
extern uint32_t bloodvlc_palette_surface(int32_t mode_id);
extern uint32_t bloodvlc_palette_accent(int32_t mode_id);
extern uint32_t bloodvlc_palette_text(int32_t mode_id);
extern uint32_t bloodvlc_default_volume(void);
extern int32_t bloodvlc_core_probe_kind(int32_t code);

void bloodvlc_bridge_anchor(void) {
    /* Keeps this translation unit linked inside libbloodvlc.so. */
}

uint64_t blood_android_open(const uint8_t *snapshot, size_t snapshot_len) {
    (void)snapshot; (void)snapshot_len;
    return 1u;
}

bool blood_android_close(uint64_t handle) {
    (void)handle;
    return true;
}

uint32_t blood_android_event(
    uint64_t handle,
    uint32_t kind,
    uint32_t mods,
    int32_t a,
    int32_t b,
    uint64_t now_ns,
    bool reduce_motion,
    const uint8_t *text,
    size_t text_len) {
    (void)handle; (void)kind; (void)mods; (void)a; (void)b;
    (void)now_ns; (void)reduce_motion; (void)text; (void)text_len;
    return 0u;
}

uint64_t blood_android_snapshot(uint64_t handle, uint8_t *out, size_t cap) {
    (void)handle; (void)out; (void)cap;
    return 0u;
}

JNIEXPORT jint JNICALL
Java_com_vinny_bloodvlc_BloodVlcActivity_nativePaletteBg(JNIEnv *env, jclass cls, jint mode_id) {
    (void)env; (void)cls;
    return (jint)bloodvlc_palette_bg((int32_t)mode_id);
}

JNIEXPORT jint JNICALL
Java_com_vinny_bloodvlc_BloodVlcActivity_nativePaletteSurface(JNIEnv *env, jclass cls, jint mode_id) {
    (void)env; (void)cls;
    return (jint)bloodvlc_palette_surface((int32_t)mode_id);
}

JNIEXPORT jint JNICALL
Java_com_vinny_bloodvlc_BloodVlcActivity_nativePaletteAccent(JNIEnv *env, jclass cls, jint mode_id) {
    (void)env; (void)cls;
    return (jint)bloodvlc_palette_accent((int32_t)mode_id);
}

JNIEXPORT jint JNICALL
Java_com_vinny_bloodvlc_BloodVlcActivity_nativePaletteText(JNIEnv *env, jclass cls, jint mode_id) {
    (void)env; (void)cls;
    return (jint)bloodvlc_palette_text((int32_t)mode_id);
}

JNIEXPORT jint JNICALL
Java_com_vinny_bloodvlc_BloodVlcActivity_nativeDefaultVolume(JNIEnv *env, jclass cls) {
    (void)env; (void)cls;
    return (jint)bloodvlc_default_volume();
}

JNIEXPORT jint JNICALL
Java_com_vinny_bloodvlc_BloodVlcActivity_nativeProbeKind(JNIEnv *env, jclass cls, jint code) {
    (void)env; (void)cls;
    return (jint)bloodvlc_core_probe_kind((int32_t)code);
}

static const JNINativeMethod kBloodVlcMethods[] = {
    { "nativePaletteBg", "(I)I", (void *)Java_com_vinny_bloodvlc_BloodVlcActivity_nativePaletteBg },
    { "nativePaletteSurface", "(I)I", (void *)Java_com_vinny_bloodvlc_BloodVlcActivity_nativePaletteSurface },
    { "nativePaletteAccent", "(I)I", (void *)Java_com_vinny_bloodvlc_BloodVlcActivity_nativePaletteAccent },
    { "nativePaletteText", "(I)I", (void *)Java_com_vinny_bloodvlc_BloodVlcActivity_nativePaletteText },
    { "nativeDefaultVolume", "()I", (void *)Java_com_vinny_bloodvlc_BloodVlcActivity_nativeDefaultVolume },
    { "nativeProbeKind", "(I)I", (void *)Java_com_vinny_bloodvlc_BloodVlcActivity_nativeProbeKind },
};

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *vm, void *reserved) {
    (void)reserved;
    JNIEnv *env = NULL;
    if ((*vm)->GetEnv(vm, (void **)&env, JNI_VERSION_1_6) != JNI_OK || env == NULL) {
        return JNI_ERR;
    }
    jclass cls = (*env)->FindClass(env, "com/vinny/bloodvlc/BloodVlcActivity");
    if (cls == NULL) {
        return JNI_ERR;
    }
    if ((*env)->RegisterNatives(env, cls, kBloodVlcMethods,
            (jint)(sizeof(kBloodVlcMethods) / sizeof(kBloodVlcMethods[0]))) < 0) {
        return JNI_ERR;
    }
    __android_log_print(ANDROID_LOG_INFO, TAG, "libbloodvlc.so loaded (default volume=%u)", bloodvlc_default_volume());
    return JNI_VERSION_1_6;
}

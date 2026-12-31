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
extern uint32_t bloodvlc_palette_text_secondary(int32_t mode_id);
extern uint32_t bloodvlc_palette_border(int32_t mode_id);
extern uint32_t bloodvlc_default_volume(void);
extern int32_t bloodvlc_core_probe_kind(int32_t code);
extern uint32_t bloodvlc_raster_icon(int32_t slot, uint32_t size);

#define ICON_BUF_MAX (64u * 64u)
static uint32_t g_icon_buf[ICON_BUF_MAX];

void bloodvlc_icon_put_px(uint32_t idx, uint32_t argb) {
    if (idx < ICON_BUF_MAX) {
        g_icon_buf[idx] = argb;
    }
}

extern bool bloodvlc_media_start_fd(int fd, int64_t size, JNIEnv *env, jobject surface);
extern void bloodvlc_media_stop(void);
extern void bloodvlc_media_set_paused(bool paused);
extern void bloodvlc_media_seek_ms(int64_t ms);
extern int64_t bloodvlc_media_position_ms(void);
extern int64_t bloodvlc_media_duration_ms(void);
extern int64_t bloodvlc_media_frames_rendered(void);
extern int64_t bloodvlc_media_frames_dropped(void);
extern int32_t bloodvlc_media_video_width(void);
extern int32_t bloodvlc_media_video_height(void);
extern void bloodvlc_media_set_speed(int32_t speed_percent);
extern int32_t bloodvlc_media_get_speed(void);
extern bool bloodvlc_media_is_playing(void);
extern bool bloodvlc_media_is_active(void);
extern void bloodvlc_aaudio_set_volume(int32_t volume_percent);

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

static jint j_palette_bg(JNIEnv *env, jclass cls, jint mode_id) {
    (void)env; (void)cls; return (jint)bloodvlc_palette_bg((int32_t)mode_id);
}
static jint j_palette_surface(JNIEnv *env, jclass cls, jint mode_id) {
    (void)env; (void)cls; return (jint)bloodvlc_palette_surface((int32_t)mode_id);
}
static jint j_palette_accent(JNIEnv *env, jclass cls, jint mode_id) {
    (void)env; (void)cls; return (jint)bloodvlc_palette_accent((int32_t)mode_id);
}
static jint j_palette_text(JNIEnv *env, jclass cls, jint mode_id) {
    (void)env; (void)cls; return (jint)bloodvlc_palette_text((int32_t)mode_id);
}
static jint j_palette_text_secondary(JNIEnv *env, jclass cls, jint mode_id) {
    (void)env; (void)cls; return (jint)bloodvlc_palette_text_secondary((int32_t)mode_id);
}
static jint j_palette_border(JNIEnv *env, jclass cls, jint mode_id) {
    (void)env; (void)cls; return (jint)bloodvlc_palette_border((int32_t)mode_id);
}
static jint j_video_width(JNIEnv *env, jclass cls) {
    (void)env; (void)cls; return (jint)bloodvlc_media_video_width();
}
static jint j_video_height(JNIEnv *env, jclass cls) {
    (void)env; (void)cls; return (jint)bloodvlc_media_video_height();
}
static void j_set_speed(JNIEnv *env, jclass cls, jint speed_percent) {
    (void)env; (void)cls; bloodvlc_media_set_speed((int32_t)speed_percent);
}
static jint j_get_speed(JNIEnv *env, jclass cls) {
    (void)env; (void)cls; return (jint)bloodvlc_media_get_speed();
}
static jint j_default_volume(JNIEnv *env, jclass cls) {
    (void)env; (void)cls; return (jint)bloodvlc_default_volume();
}
static jint j_probe_kind(JNIEnv *env, jclass cls, jint code) {
    (void)env; (void)cls; return (jint)bloodvlc_core_probe_kind((int32_t)code);
}
static jintArray j_raster_icon(JNIEnv *env, jclass cls, jint slot, jint size) {
    (void)cls;
    if (size <= 0 || size > 64) return NULL;
    uint32_t count = bloodvlc_raster_icon((int32_t)slot, (uint32_t)size);
    if (count == 0 || count > ICON_BUF_MAX) return NULL;
    jintArray out = (*env)->NewIntArray(env, (jsize)count);
    if (out == NULL) return NULL;
    (*env)->SetIntArrayRegion(env, out, 0, (jsize)count, (const jint *)g_icon_buf);
    return out;
}
static jboolean j_media_start_fd(JNIEnv *env, jclass cls, jint fd, jlong size, jobject surface) {
    (void)cls; return bloodvlc_media_start_fd((int)fd, (int64_t)size, env, surface) ? JNI_TRUE : JNI_FALSE;
}
static void j_media_stop(JNIEnv *env, jclass cls) {
    (void)env; (void)cls; bloodvlc_media_stop();
}
static void j_media_set_paused(JNIEnv *env, jclass cls, jboolean paused) {
    (void)env; (void)cls; bloodvlc_media_set_paused(paused == JNI_TRUE);
}
static void j_media_seek_ms(JNIEnv *env, jclass cls, jlong ms) {
    (void)env; (void)cls; bloodvlc_media_seek_ms((int64_t)ms);
}
static jlong j_media_position_ms(JNIEnv *env, jclass cls) {
    (void)env; (void)cls; return (jlong)bloodvlc_media_position_ms();
}
static jlong j_media_duration_ms(JNIEnv *env, jclass cls) {
    (void)env; (void)cls; return (jlong)bloodvlc_media_duration_ms();
}
static jlong j_media_frames_rendered(JNIEnv *env, jclass cls) {
    (void)env; (void)cls; return (jlong)bloodvlc_media_frames_rendered();
}
static jlong j_media_frames_dropped(JNIEnv *env, jclass cls) {
    (void)env; (void)cls; return (jlong)bloodvlc_media_frames_dropped();
}
static jboolean j_media_is_playing(JNIEnv *env, jclass cls) {
    (void)env; (void)cls; return bloodvlc_media_is_playing() ? JNI_TRUE : JNI_FALSE;
}
static jboolean j_media_is_active(JNIEnv *env, jclass cls) {
    (void)env; (void)cls; return bloodvlc_media_is_active() ? JNI_TRUE : JNI_FALSE;
}
static void j_set_volume(JNIEnv *env, jclass cls, jint volume_percent) {
    (void)env; (void)cls; bloodvlc_aaudio_set_volume((int32_t)volume_percent);
}

static const JNINativeMethod kBloodVlcMethods[] = {
    { "nativePaletteBg", "(I)I", (void *)j_palette_bg },
    { "nativePaletteSurface", "(I)I", (void *)j_palette_surface },
    { "nativePaletteAccent", "(I)I", (void *)j_palette_accent },
    { "nativePaletteText", "(I)I", (void *)j_palette_text },
    { "nativePaletteTextSecondary", "(I)I", (void *)j_palette_text_secondary },
    { "nativePaletteBorder", "(I)I", (void *)j_palette_border },
    { "nativeMediaVideoWidth", "()I", (void *)j_video_width },
    { "nativeMediaVideoHeight", "()I", (void *)j_video_height },
    { "nativeMediaSetSpeed", "(I)V", (void *)j_set_speed },
    { "nativeMediaGetSpeed", "()I", (void *)j_get_speed },
    { "nativeDefaultVolume", "()I", (void *)j_default_volume },
    { "nativeProbeKind", "(I)I", (void *)j_probe_kind },
    { "nativeRasterIcon", "(II)[I", (void *)j_raster_icon },
    { "nativeMediaStartFd", "(IJLandroid/view/Surface;)Z", (void *)j_media_start_fd },
    { "nativeMediaStop", "()V", (void *)j_media_stop },
    { "nativeMediaSetPaused", "(Z)V", (void *)j_media_set_paused },
    { "nativeMediaSeekMs", "(J)V", (void *)j_media_seek_ms },
    { "nativeMediaPositionMs", "()J", (void *)j_media_position_ms },
    { "nativeMediaDurationMs", "()J", (void *)j_media_duration_ms },
    { "nativeMediaFramesRendered", "()J", (void *)j_media_frames_rendered },
    { "nativeMediaFramesDropped", "()J", (void *)j_media_frames_dropped },
    { "nativeMediaIsPlaying", "()Z", (void *)j_media_is_playing },
    { "nativeMediaIsActive", "()Z", (void *)j_media_is_active },
    { "nativeSetVolume", "(I)V", (void *)j_set_volume },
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

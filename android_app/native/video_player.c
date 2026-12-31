#include <android/log.h>
#include <android/native_window_jni.h>
#include <media/NdkMediaCodec.h>
#include <media/NdkMediaExtractor.h>
#include <media/NdkMediaFormat.h>
#include <pthread.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <unistd.h>

#define TAG "blood-vlc-video"

static pthread_t g_vid_thread;
static volatile bool g_vid_running = false;
static volatile bool g_vid_paused = false;
static volatile bool g_vid_stop = false;
static volatile int64_t g_vid_seek_us = -1;
static volatile int64_t g_vid_pos_us = 0;
static volatile int64_t g_vid_dur_us = 0;
static volatile int32_t g_vid_width = 0;
static volatile int32_t g_vid_height = 0;
static volatile int64_t g_vid_frames_rendered = 0;
static volatile int64_t g_vid_frames_dropped = 0;
static volatile int32_t g_vid_speed_percent = 100;
static volatile bool g_vid_speed_dirty = false;

static int g_vid_fd = -1;
static int64_t g_vid_size = 0;
static ANativeWindow *g_vid_window = NULL;

extern bool bloodvlc_aaudio_open(int32_t sample_rate, int32_t channels);
extern int32_t bloodvlc_aaudio_write(const float *samples, int32_t frames);
extern void bloodvlc_aaudio_set_paused(bool paused);
extern void bloodvlc_aaudio_close(void);

static int64_t now_ns(void) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (int64_t)ts.tv_sec * 1000000000LL + (int64_t)ts.tv_nsec;
}

static AMediaCodec *open_video_decoder(const char *mime, AMediaFormat *fmt, ANativeWindow *win) {
    AMediaCodec *c = AMediaCodec_createDecoderByType(mime);
    if (c != NULL) {
        if (AMediaCodec_configure(c, fmt, win, NULL, 0) == AMEDIA_OK &&
            AMediaCodec_start(c) == AMEDIA_OK) {
            __android_log_print(ANDROID_LOG_INFO, TAG, "Video decoder started (default): %s (%dx%d)",
                mime, (int)g_vid_width, (int)g_vid_height);
            return c;
        }
        __android_log_print(ANDROID_LOG_WARN, TAG, "Default video decoder failed for %s (%dx%d), trying software fallback",
            mime, (int)g_vid_width, (int)g_vid_height);
        AMediaCodec_delete(c);
    }
    const char *sw = NULL;
    if (strcmp(mime, "video/avc") == 0) sw = "c2.android.avc.decoder";
    else if (strcmp(mime, "video/hevc") == 0) sw = "c2.android.hevc.decoder";
    else if (strcmp(mime, "video/x-vnd.on2.vp9") == 0) sw = "c2.android.vp9.decoder";
    else if (strcmp(mime, "video/x-vnd.on2.vp8") == 0) sw = "c2.android.vp8.decoder";
    else if (strcmp(mime, "video/av01") == 0) sw = "c2.android.av1.decoder";
    if (sw != NULL) {
        c = AMediaCodec_createCodecByName(sw);
        if (c != NULL) {
            if (AMediaCodec_configure(c, fmt, win, NULL, 0) == AMEDIA_OK &&
                AMediaCodec_start(c) == AMEDIA_OK) {
                __android_log_print(ANDROID_LOG_INFO, TAG, "Video decoder started (software %s): %s (%dx%d)",
                    sw, mime, (int)g_vid_width, (int)g_vid_height);
                return c;
            }
            __android_log_print(ANDROID_LOG_ERROR, TAG, "Software fallback %s failed for %s (%dx%d)",
                sw, mime, (int)g_vid_width, (int)g_vid_height);
            AMediaCodec_delete(c);
        }
    }
    return NULL;
}

static void *video_loop(void *arg) {
    (void)arg;
    AMediaExtractor *ex = AMediaExtractor_new();
    if (ex == NULL) {
        g_vid_running = false;
        return NULL;
    }

    media_status_t st = AMediaExtractor_setDataSourceFd(ex, g_vid_fd, 0, g_vid_size);
    if (st != AMEDIA_OK) {
        __android_log_print(ANDROID_LOG_ERROR, TAG, "setDataSourceFd failed: %d", st);
        AMediaExtractor_delete(ex);
        g_vid_running = false;
        return NULL;
    }

    int32_t track_count = (int32_t)AMediaExtractor_getTrackCount(ex);
    int32_t video_track = -1;
    int32_t audio_track = -1;
    AMediaFormat *vfmt = NULL;
    AMediaFormat *afmt = NULL;
    const char *vmime = NULL;
    const char *amime = NULL;

    for (int32_t i = 0; i < track_count; i++) {
        AMediaFormat *fmt = AMediaExtractor_getTrackFormat(ex, (size_t)i);
        if (fmt == NULL) continue;
        const char *mime = NULL;
        if (AMediaFormat_getString(fmt, AMEDIAFORMAT_KEY_MIME, &mime) && mime != NULL) {
            if (video_track < 0 && strncmp(mime, "video/", 6) == 0) {
                video_track = i;
                vfmt = fmt;
                vmime = mime;
                continue;
            }
            if (audio_track < 0 && strncmp(mime, "audio/", 6) == 0) {
                audio_track = i;
                afmt = fmt;
                amime = mime;
                continue;
            }
        }
        AMediaFormat_delete(fmt);
    }

    if (video_track >= 0) {
        AMediaExtractor_selectTrack(ex, (size_t)video_track);
        int64_t dur = 0;
        int32_t w = 0, h = 0;
        AMediaFormat_getInt64(vfmt, AMEDIAFORMAT_KEY_DURATION, &dur);
        AMediaFormat_getInt32(vfmt, AMEDIAFORMAT_KEY_WIDTH, &w);
        AMediaFormat_getInt32(vfmt, AMEDIAFORMAT_KEY_HEIGHT, &h);
        g_vid_dur_us = dur;
        g_vid_width = w;
        g_vid_height = h;
    }

    AMediaCodec *vcodec = NULL;
    if (video_track >= 0 && vmime != NULL && g_vid_window != NULL) {
        vcodec = open_video_decoder(vmime, vfmt, g_vid_window);
    }

    AMediaCodec *acodec = NULL;
    int32_t a_rate = 0, a_ch = 0;
    if (audio_track >= 0 && amime != NULL) {
        AMediaExtractor_selectTrack(ex, (size_t)audio_track);
        if (video_track < 0) {
            int64_t dur = 0;
            AMediaFormat_getInt64(afmt, AMEDIAFORMAT_KEY_DURATION, &dur);
            g_vid_dur_us = dur;
        }
        AMediaFormat_getInt32(afmt, AMEDIAFORMAT_KEY_SAMPLE_RATE, &a_rate);
        AMediaFormat_getInt32(afmt, AMEDIAFORMAT_KEY_CHANNEL_COUNT, &a_ch);
        acodec = AMediaCodec_createDecoderByType(amime);
        if (acodec != NULL) {
            if (AMediaCodec_configure(acodec, afmt, NULL, NULL, 0) == AMEDIA_OK &&
                AMediaCodec_start(acodec) == AMEDIA_OK) {
                bloodvlc_aaudio_open(a_rate, a_ch);
                __android_log_print(ANDROID_LOG_INFO, TAG, "Audio decoder started: %s (%d Hz, %d ch)",
                    amime, a_rate, a_ch);
            } else {
                __android_log_print(ANDROID_LOG_ERROR, TAG, "Audio decoder failed: %s", amime);
                AMediaCodec_delete(acodec);
                acodec = NULL;
            }
        }
    }

    bool saw_input_eos = false;
    bool v_eos = (vcodec == NULL);
    bool a_eos = (acodec == NULL);
    int64_t clock_origin_ns = now_ns();
    int64_t pts_origin_us = -1;
    g_vid_frames_rendered = 0;
    g_vid_frames_dropped = 0;
    g_vid_speed_dirty = false;

    float *f32_buf = NULL;
    size_t f32_cap = 0;

    while (!g_vid_stop && !(v_eos && a_eos)) {
        int64_t seek_target = g_vid_seek_us;
        if (seek_target >= 0) {
            g_vid_seek_us = -1;
            AMediaExtractor_seekTo(ex, seek_target, AMEDIAEXTRACTOR_SEEK_PREVIOUS_SYNC);
            if (vcodec != NULL) AMediaCodec_flush(vcodec);
            if (acodec != NULL) AMediaCodec_flush(acodec);
            saw_input_eos = false;
            v_eos = (vcodec == NULL);
            a_eos = (acodec == NULL);
            pts_origin_us = -1;
            clock_origin_ns = now_ns();
            g_vid_pos_us = seek_target;
        }

        if (g_vid_speed_dirty) {
            g_vid_speed_dirty = false;
            pts_origin_us = g_vid_pos_us;
            clock_origin_ns = now_ns();
        }

        if (g_vid_paused) {
            bloodvlc_aaudio_set_paused(true);
            usleep(12000);
            int32_t spd = g_vid_speed_percent;
            int64_t elapsed_ns = (pts_origin_us >= 0)
                ? ((g_vid_pos_us - pts_origin_us) * 1000LL * 100LL) / (int64_t)spd
                : 0;
            clock_origin_ns = now_ns() - elapsed_ns;
            continue;
        }
        bloodvlc_aaudio_set_paused(false);

        if (!saw_input_eos) {
            for (int burst = 0; burst < 6 && !saw_input_eos; burst++) {
                int track_idx = AMediaExtractor_getSampleTrackIndex(ex);
                if (track_idx < 0) {
                    saw_input_eos = true;
                    if (vcodec != NULL) {
                        ssize_t idx = AMediaCodec_dequeueInputBuffer(vcodec, 0);
                        if (idx >= 0) AMediaCodec_queueInputBuffer(vcodec, (size_t)idx, 0, 0, 0, AMEDIACODEC_BUFFER_FLAG_END_OF_STREAM);
                    }
                    if (acodec != NULL) {
                        ssize_t idx = AMediaCodec_dequeueInputBuffer(acodec, 0);
                        if (idx >= 0) AMediaCodec_queueInputBuffer(acodec, (size_t)idx, 0, 0, 0, AMEDIACODEC_BUFFER_FLAG_END_OF_STREAM);
                    }
                    break;
                }
                AMediaCodec *target = (track_idx == video_track) ? vcodec : ((track_idx == audio_track) ? acodec : NULL);
                if (target == NULL) {
                    AMediaExtractor_advance(ex);
                    continue;
                }
                ssize_t in_idx = AMediaCodec_dequeueInputBuffer(target, 0);
                if (in_idx < 0) break;
                size_t buf_size = 0;
                uint8_t *buf = AMediaCodec_getInputBuffer(target, (size_t)in_idx, &buf_size);
                ssize_t sample_size = AMediaExtractor_readSampleData(ex, buf, buf_size);
                if (sample_size < 0) {
                    AMediaCodec_queueInputBuffer(target, (size_t)in_idx, 0, 0, 0, AMEDIACODEC_BUFFER_FLAG_END_OF_STREAM);
                    saw_input_eos = true;
                    break;
                }
                int64_t pts = AMediaExtractor_getSampleTime(ex);
                AMediaCodec_queueInputBuffer(target, (size_t)in_idx, 0, (size_t)sample_size, (uint64_t)(pts < 0 ? 0 : pts), 0);
                AMediaExtractor_advance(ex);
            }
        }

        bool did_work = false;
        if (vcodec != NULL && !v_eos) {
            AMediaCodecBufferInfo info;
            ssize_t out_idx = AMediaCodec_dequeueOutputBuffer(vcodec, &info, 0);
            if (out_idx == AMEDIACODEC_INFO_OUTPUT_FORMAT_CHANGED) {
                AMediaFormat *new_fmt = AMediaCodec_getOutputFormat(vcodec);
                if (new_fmt != NULL) {
                    int32_t nw = 0, nh = 0;
                    if (AMediaFormat_getInt32(new_fmt, AMEDIAFORMAT_KEY_WIDTH, &nw) && nw > 0) g_vid_width = nw;
                    if (AMediaFormat_getInt32(new_fmt, AMEDIAFORMAT_KEY_HEIGHT, &nh) && nh > 0) g_vid_height = nh;
                    AMediaFormat_delete(new_fmt);
                }
                did_work = true;
            } else if (out_idx >= 0) {
                did_work = true;
                if (info.flags & AMEDIACODEC_BUFFER_FLAG_END_OF_STREAM) {
                    v_eos = true;
                }
                if (info.size > 0) {
                    int32_t spd = g_vid_speed_percent;
                    if (spd < 25) spd = 25;
                    if (spd > 400) spd = 400;
                    if (pts_origin_us < 0) {
                        pts_origin_us = info.presentationTimeUs;
                        clock_origin_ns = now_ns();
                    }
                    int64_t rel_pts_ns = ((info.presentationTimeUs - pts_origin_us) * 1000LL * 100LL) / (int64_t)spd;
                    int64_t target_ns = clock_origin_ns + rel_pts_ns;
                    int64_t cur_ns = now_ns();
                    int64_t diff_ns = target_ns - cur_ns;
                    if (diff_ns < -120000000LL) {
                        /* Way behind — drop frame to catch up smoothly. */
                        g_vid_frames_dropped++;
                        AMediaCodec_releaseOutputBuffer(vcodec, (size_t)out_idx, false);
                    } else {
                        /* Schedule exact VSYNC presentation timestamp in SurfaceFlinger! */
                        g_vid_frames_rendered++;
                        AMediaCodec_releaseOutputBufferAtTime(vcodec, (size_t)out_idx,
                            diff_ns > 0 ? target_ns : cur_ns);
                    }
                    g_vid_pos_us = info.presentationTimeUs;
                } else {
                    AMediaCodec_releaseOutputBuffer(vcodec, (size_t)out_idx, false);
                }
            }
        }

        if (acodec != NULL && !a_eos) {
            for (int aburst = 0; aburst < 4 && !a_eos; aburst++) {
                AMediaCodecBufferInfo info;
                ssize_t out_idx = AMediaCodec_dequeueOutputBuffer(acodec, &info, 0);
                if (out_idx == AMEDIACODEC_INFO_OUTPUT_FORMAT_CHANGED) {
                    AMediaFormat *new_afmt = AMediaCodec_getOutputFormat(acodec);
                    if (new_afmt != NULL) {
                        int32_t nr = 0, nc = 0;
                        AMediaFormat_getInt32(new_afmt, AMEDIAFORMAT_KEY_SAMPLE_RATE, &nr);
                        AMediaFormat_getInt32(new_afmt, AMEDIAFORMAT_KEY_CHANNEL_COUNT, &nc);
                        if (nr > 0 && nc > 0 && (nr != a_rate || nc != a_ch)) {
                            a_rate = nr;
                            a_ch = nc;
                            bloodvlc_aaudio_open(a_rate, a_ch);
                        }
                        AMediaFormat_delete(new_afmt);
                    }
                    did_work = true;
                    continue;
                }
                if (out_idx < 0) break;
                did_work = true;
                if (info.flags & AMEDIACODEC_BUFFER_FLAG_END_OF_STREAM) {
                    a_eos = true;
                }
                if (info.size > 0 && a_ch > 0 && g_vid_speed_percent == 100) {
                    size_t buf_size = 0;
                    uint8_t *buf = AMediaCodec_getOutputBuffer(acodec, (size_t)out_idx, &buf_size);
                    if (buf != NULL) {
                        int32_t sample_count = (int32_t)(info.size / 2);
                        int32_t frames = sample_count / a_ch;
                        if ((size_t)sample_count > f32_cap) {
                            free(f32_buf);
                            f32_cap = (size_t)sample_count;
                            f32_buf = (float *)malloc(f32_cap * sizeof(float));
                        }
                        if (f32_buf != NULL) {
                            const int16_t *pcm16 = (const int16_t *)(buf + info.offset);
                            for (int32_t i = 0; i < sample_count; i++) {
                                f32_buf[i] = (float)pcm16[i] / 32768.0f;
                            }
                            bloodvlc_aaudio_write(f32_buf, frames);
                        }
                        if (vcodec == NULL) {
                            g_vid_pos_us = info.presentationTimeUs;
                        }
                    }
                }
                AMediaCodec_releaseOutputBuffer(acodec, (size_t)out_idx, false);
            }
        }

        if (!did_work) {
            usleep(1000);
        }
    }

    free(f32_buf);
    if (vcodec != NULL) { AMediaCodec_stop(vcodec); AMediaCodec_delete(vcodec); }
    if (acodec != NULL) { AMediaCodec_stop(acodec); AMediaCodec_delete(acodec); }
    bloodvlc_aaudio_close();
    if (vfmt != NULL) AMediaFormat_delete(vfmt);
    if (afmt != NULL) AMediaFormat_delete(afmt);
    AMediaExtractor_delete(ex);
    if (g_vid_fd >= 0) { close(g_vid_fd); g_vid_fd = -1; }
    g_vid_running = false;
    __android_log_print(ANDROID_LOG_INFO, TAG, "Playback finished: rendered=%lld dropped=%lld",
        (long long)g_vid_frames_rendered, (long long)g_vid_frames_dropped);
    return NULL;
}

void bloodvlc_media_stop(void) {
    if (g_vid_running) {
        g_vid_stop = true;
        pthread_join(g_vid_thread, NULL);
    }
    if (g_vid_fd >= 0) { close(g_vid_fd); g_vid_fd = -1; }
    if (g_vid_window != NULL) { ANativeWindow_release(g_vid_window); g_vid_window = NULL; }
    g_vid_stop = false;
    g_vid_paused = false;
}

bool bloodvlc_media_start_fd(int fd, int64_t size, JNIEnv *env, jobject surface) {
    bloodvlc_media_stop();
    g_vid_fd = dup(fd);
    if (g_vid_fd < 0) return false;
    g_vid_size = size;
    g_vid_window = (surface != NULL) ? ANativeWindow_fromSurface(env, surface) : NULL;
    g_vid_stop = false;
    g_vid_paused = false;
    g_vid_seek_us = -1;
    g_vid_pos_us = 0;
    g_vid_dur_us = 0;
    g_vid_running = true;
    if (pthread_create(&g_vid_thread, NULL, video_loop, NULL) != 0) {
        g_vid_running = false;
        close(g_vid_fd);
        g_vid_fd = -1;
        return false;
    }
    return true;
}

void bloodvlc_media_set_paused(bool paused) { g_vid_paused = paused; }
void bloodvlc_media_seek_ms(int64_t ms) { g_vid_seek_us = ms * 1000LL; }
int64_t bloodvlc_media_position_ms(void) { return g_vid_pos_us / 1000LL; }
int64_t bloodvlc_media_duration_ms(void) { return g_vid_dur_us / 1000LL; }
int64_t bloodvlc_media_frames_rendered(void) { return g_vid_frames_rendered; }
int64_t bloodvlc_media_frames_dropped(void) { return g_vid_frames_dropped; }
int32_t bloodvlc_media_video_width(void) { return g_vid_width; }
int32_t bloodvlc_media_video_height(void) { return g_vid_height; }
void bloodvlc_media_set_speed(int32_t speed_percent) {
    if (speed_percent < 25) speed_percent = 25;
    if (speed_percent > 400) speed_percent = 400;
    g_vid_speed_percent = speed_percent;
    g_vid_speed_dirty = true;
}
int32_t bloodvlc_media_get_speed(void) { return g_vid_speed_percent; }
bool bloodvlc_media_is_playing(void) { return g_vid_running && !g_vid_paused; }
bool bloodvlc_media_is_active(void) { return g_vid_running; }

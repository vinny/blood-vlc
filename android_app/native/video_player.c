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
static pthread_t g_aud_thread;
static volatile bool g_vid_running = false;
static volatile bool g_aud_running = false;
static volatile bool g_paused = false;
static volatile bool g_stop = false;
static volatile int64_t g_seek_vid_us = -1;
static volatile int64_t g_seek_aud_us = -1;
static volatile int64_t g_pos_us = 0;
static volatile int64_t g_dur_us = 0;
static volatile int32_t g_vid_width = 0;
static volatile int32_t g_vid_height = 0;
static volatile int64_t g_frames_rendered = 0;
static volatile int64_t g_frames_dropped = 0;
static volatile int32_t g_speed_percent = 100;
static volatile bool g_speed_dirty = false;

static int g_vid_fd = -1;
static int g_aud_fd = -1;
static int64_t g_media_size = 0;
static ANativeWindow *g_window = NULL;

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

static void *audio_loop(void *arg) {
    (void)arg;
    AMediaExtractor *ex = AMediaExtractor_new();
    if (ex == NULL || AMediaExtractor_setDataSourceFd(ex, g_aud_fd, 0, g_media_size) != AMEDIA_OK) {
        if (ex != NULL) AMediaExtractor_delete(ex);
        g_aud_running = false;
        return NULL;
    }

    int32_t tc = (int32_t)AMediaExtractor_getTrackCount(ex);
    int32_t audio_track = -1;
    AMediaFormat *afmt = NULL;
    const char *amime = NULL;
    for (int32_t i = 0; i < tc; i++) {
        AMediaFormat *fmt = AMediaExtractor_getTrackFormat(ex, (size_t)i);
        if (fmt == NULL) continue;
        const char *mime = NULL;
        if (AMediaFormat_getString(fmt, AMEDIAFORMAT_KEY_MIME, &mime) && mime != NULL &&
            strncmp(mime, "audio/", 6) == 0) {
            audio_track = i;
            afmt = fmt;
            amime = mime;
            break;
        }
        AMediaFormat_delete(fmt);
    }

    if (audio_track < 0 || amime == NULL) {
        AMediaExtractor_delete(ex);
        g_aud_running = false;
        return NULL;
    }

    AMediaExtractor_selectTrack(ex, (size_t)audio_track);
    int32_t a_rate = 0, a_ch = 0;
    AMediaFormat_getInt32(afmt, AMEDIAFORMAT_KEY_SAMPLE_RATE, &a_rate);
    AMediaFormat_getInt32(afmt, AMEDIAFORMAT_KEY_CHANNEL_COUNT, &a_ch);
    if (g_dur_us <= 0) {
        int64_t dur = 0;
        AMediaFormat_getInt64(afmt, AMEDIAFORMAT_KEY_DURATION, &dur);
        if (dur > 0) g_dur_us = dur;
    }

    AMediaCodec *acodec = AMediaCodec_createDecoderByType(amime);
    if (acodec == NULL || AMediaCodec_configure(acodec, afmt, NULL, NULL, 0) != AMEDIA_OK ||
        AMediaCodec_start(acodec) != AMEDIA_OK) {
        __android_log_print(ANDROID_LOG_ERROR, TAG, "Audio decoder failed: %s", amime);
        if (acodec != NULL) AMediaCodec_delete(acodec);
        AMediaFormat_delete(afmt);
        AMediaExtractor_delete(ex);
        g_aud_running = false;
        return NULL;
    }

    bloodvlc_aaudio_open(a_rate, a_ch);
    __android_log_print(ANDROID_LOG_INFO, TAG, "Audio decoder started: %s (%d Hz, %d ch)", amime, a_rate, a_ch);

    bool in_eos = false, out_eos = false;
    float *f32_buf = NULL;
    size_t f32_cap = 0;

    while (!g_stop && !out_eos) {
        int64_t seek_t = g_seek_aud_us;
        if (seek_t >= 0) {
            g_seek_aud_us = -1;
            AMediaExtractor_seekTo(ex, seek_t, AMEDIAEXTRACTOR_SEEK_PREVIOUS_SYNC);
            AMediaCodec_flush(acodec);
            in_eos = false;
            out_eos = false;
        }
        if (g_paused) {
            bloodvlc_aaudio_set_paused(true);
            usleep(12000);
            continue;
        }
        bloodvlc_aaudio_set_paused(false);

        if (!in_eos) {
            ssize_t in_idx = AMediaCodec_dequeueInputBuffer(acodec, 2000);
            if (in_idx >= 0) {
                size_t bsz = 0;
                uint8_t *buf = AMediaCodec_getInputBuffer(acodec, (size_t)in_idx, &bsz);
                ssize_t ssz = AMediaExtractor_readSampleData(ex, buf, bsz);
                if (ssz < 0) {
                    AMediaCodec_queueInputBuffer(acodec, (size_t)in_idx, 0, 0, 0, AMEDIACODEC_BUFFER_FLAG_END_OF_STREAM);
                    in_eos = true;
                } else {
                    int64_t pts = AMediaExtractor_getSampleTime(ex);
                    AMediaCodec_queueInputBuffer(acodec, (size_t)in_idx, 0, (size_t)ssz, (uint64_t)(pts < 0 ? 0 : pts), 0);
                    AMediaExtractor_advance(ex);
                }
            }
        }

        AMediaCodecBufferInfo info;
        ssize_t out_idx = AMediaCodec_dequeueOutputBuffer(acodec, &info, 2000);
        if (out_idx == AMEDIACODEC_INFO_OUTPUT_FORMAT_CHANGED) {
            AMediaFormat *nf = AMediaCodec_getOutputFormat(acodec);
            if (nf != NULL) {
                int32_t nr = 0, nc = 0;
                AMediaFormat_getInt32(nf, AMEDIAFORMAT_KEY_SAMPLE_RATE, &nr);
                AMediaFormat_getInt32(nf, AMEDIAFORMAT_KEY_CHANNEL_COUNT, &nc);
                if (nr > 0 && nc > 0 && (nr != a_rate || nc != a_ch)) {
                    a_rate = nr; a_ch = nc;
                    bloodvlc_aaudio_open(a_rate, a_ch);
                }
                AMediaFormat_delete(nf);
            }
        } else if (out_idx >= 0) {
            if (info.flags & AMEDIACODEC_BUFFER_FLAG_END_OF_STREAM) out_eos = true;
            if (info.size > 0 && a_ch > 0 && g_speed_percent == 100) {
                size_t bsz = 0;
                uint8_t *buf = AMediaCodec_getOutputBuffer(acodec, (size_t)out_idx, &bsz);
                if (buf != NULL) {
                    int32_t sc = (int32_t)(info.size / 2);
                    int32_t frames = sc / a_ch;
                    if ((size_t)sc > f32_cap) {
                        free(f32_buf);
                        f32_cap = (size_t)sc;
                        f32_buf = (float *)malloc(f32_cap * sizeof(float));
                    }
                    if (f32_buf != NULL) {
                        const int16_t *pcm16 = (const int16_t *)(buf + info.offset);
                        for (int32_t i = 0; i < sc; i++) f32_buf[i] = (float)pcm16[i] / 32768.0f;
                        int32_t written = 0;
                        while (written < frames && !g_stop && !g_paused && g_seek_aud_us < 0) {
                            int32_t w = bloodvlc_aaudio_write(f32_buf + (written * a_ch), frames - written);
                            if (w <= 0) break;
                            written += w;
                        }
                    }
                    if (!g_vid_running) g_pos_us = info.presentationTimeUs;
                }
            }
            AMediaCodec_releaseOutputBuffer(acodec, (size_t)out_idx, false);
        }
    }

    free(f32_buf);
    AMediaCodec_stop(acodec);
    AMediaCodec_delete(acodec);
    bloodvlc_aaudio_close();
    AMediaFormat_delete(afmt);
    AMediaExtractor_delete(ex);
    g_aud_running = false;
    return NULL;
}

static void *video_loop(void *arg) {
    (void)arg;
    AMediaExtractor *ex = AMediaExtractor_new();
    if (ex == NULL || AMediaExtractor_setDataSourceFd(ex, g_vid_fd, 0, g_media_size) != AMEDIA_OK) {
        if (ex != NULL) AMediaExtractor_delete(ex);
        g_vid_running = false;
        return NULL;
    }

    int32_t tc = (int32_t)AMediaExtractor_getTrackCount(ex);
    int32_t video_track = -1;
    AMediaFormat *vfmt = NULL;
    const char *vmime = NULL;
    for (int32_t i = 0; i < tc; i++) {
        AMediaFormat *fmt = AMediaExtractor_getTrackFormat(ex, (size_t)i);
        if (fmt == NULL) continue;
        const char *mime = NULL;
        if (AMediaFormat_getString(fmt, AMEDIAFORMAT_KEY_MIME, &mime) && mime != NULL &&
            strncmp(mime, "video/", 6) == 0) {
            video_track = i;
            vfmt = fmt;
            vmime = mime;
            break;
        }
        AMediaFormat_delete(fmt);
    }

    if (video_track < 0 || vmime == NULL || g_window == NULL) {
        if (vfmt != NULL) AMediaFormat_delete(vfmt);
        AMediaExtractor_delete(ex);
        g_vid_running = false;
        return NULL;
    }

    AMediaExtractor_selectTrack(ex, (size_t)video_track);
    int64_t dur = 0;
    int32_t w = 0, h = 0;
    AMediaFormat_getInt64(vfmt, AMEDIAFORMAT_KEY_DURATION, &dur);
    AMediaFormat_getInt32(vfmt, AMEDIAFORMAT_KEY_WIDTH, &w);
    AMediaFormat_getInt32(vfmt, AMEDIAFORMAT_KEY_HEIGHT, &h);
    if (dur > 0) g_dur_us = dur;
    g_vid_width = w;
    g_vid_height = h;

    AMediaCodec *vcodec = open_video_decoder(vmime, vfmt, g_window);
    if (vcodec == NULL) {
        AMediaFormat_delete(vfmt);
        AMediaExtractor_delete(ex);
        g_vid_running = false;
        return NULL;
    }

    bool in_eos = false, out_eos = false;
    int64_t clock_origin_ns = now_ns();
    int64_t pts_origin_us = -1;
    g_frames_rendered = 0;
    g_frames_dropped = 0;
    g_speed_dirty = false;

    while (!g_stop && !out_eos) {
        int64_t seek_t = g_seek_vid_us;
        if (seek_t >= 0) {
            g_seek_vid_us = -1;
            AMediaExtractor_seekTo(ex, seek_t, AMEDIAEXTRACTOR_SEEK_PREVIOUS_SYNC);
            AMediaCodec_flush(vcodec);
            in_eos = false;
            out_eos = false;
            pts_origin_us = -1;
            clock_origin_ns = now_ns();
            g_pos_us = seek_t;
        }
        if (g_speed_dirty) {
            g_speed_dirty = false;
            pts_origin_us = g_pos_us;
            clock_origin_ns = now_ns();
        }
        if (g_paused) {
            usleep(12000);
            int32_t spd = g_speed_percent;
            int64_t elapsed_ns = (pts_origin_us >= 0)
                ? ((g_pos_us - pts_origin_us) * 1000LL * 100LL) / (int64_t)spd
                : 0;
            clock_origin_ns = now_ns() - elapsed_ns;
            continue;
        }

        if (!in_eos) {
            ssize_t in_idx = AMediaCodec_dequeueInputBuffer(vcodec, 3000);
            if (in_idx >= 0) {
                size_t bsz = 0;
                uint8_t *buf = AMediaCodec_getInputBuffer(vcodec, (size_t)in_idx, &bsz);
                ssize_t ssz = AMediaExtractor_readSampleData(ex, buf, bsz);
                if (ssz < 0) {
                    AMediaCodec_queueInputBuffer(vcodec, (size_t)in_idx, 0, 0, 0, AMEDIACODEC_BUFFER_FLAG_END_OF_STREAM);
                    in_eos = true;
                } else {
                    int64_t pts = AMediaExtractor_getSampleTime(ex);
                    AMediaCodec_queueInputBuffer(vcodec, (size_t)in_idx, 0, (size_t)ssz, (uint64_t)(pts < 0 ? 0 : pts), 0);
                    AMediaExtractor_advance(ex);
                }
            }
        }

        AMediaCodecBufferInfo info;
        ssize_t out_idx = AMediaCodec_dequeueOutputBuffer(vcodec, &info, 3000);
        if (out_idx == AMEDIACODEC_INFO_OUTPUT_FORMAT_CHANGED) {
            AMediaFormat *nf = AMediaCodec_getOutputFormat(vcodec);
            if (nf != NULL) {
                int32_t nw = 0, nh = 0;
                if (AMediaFormat_getInt32(nf, AMEDIAFORMAT_KEY_WIDTH, &nw) && nw > 0) g_vid_width = nw;
                if (AMediaFormat_getInt32(nf, AMEDIAFORMAT_KEY_HEIGHT, &nh) && nh > 0) g_vid_height = nh;
                AMediaFormat_delete(nf);
            }
        } else if (out_idx >= 0) {
            if (info.flags & AMEDIACODEC_BUFFER_FLAG_END_OF_STREAM) out_eos = true;
            if (info.size > 0) {
                int32_t spd = g_speed_percent;
                if (spd < 25) spd = 25;
                if (spd > 400) spd = 400;
                if (pts_origin_us < 0) {
                    pts_origin_us = info.presentationTimeUs;
                    clock_origin_ns = now_ns();
                }
                int64_t rel_ns = ((info.presentationTimeUs - pts_origin_us) * 1000LL * 100LL) / (int64_t)spd;
                int64_t target_ns = clock_origin_ns + rel_ns;
                int64_t cur_ns = now_ns();
                int64_t diff_ns = target_ns - cur_ns;
                if (diff_ns < -150000000LL) {
                    g_frames_dropped++;
                    AMediaCodec_releaseOutputBuffer(vcodec, (size_t)out_idx, false);
                } else {
                    g_frames_rendered++;
                    AMediaCodec_releaseOutputBufferAtTime(vcodec, (size_t)out_idx, diff_ns > 0 ? target_ns : cur_ns);
                }
                g_pos_us = info.presentationTimeUs;
            } else {
                AMediaCodec_releaseOutputBuffer(vcodec, (size_t)out_idx, false);
            }
        }
    }

    AMediaCodec_stop(vcodec);
    AMediaCodec_delete(vcodec);
    AMediaFormat_delete(vfmt);
    AMediaExtractor_delete(ex);
    __android_log_print(ANDROID_LOG_INFO, TAG, "Playback finished: rendered=%lld dropped=%lld",
        (long long)g_frames_rendered, (long long)g_frames_dropped);
    g_vid_running = false;
    return NULL;
}

void bloodvlc_media_stop(void) {
    g_stop = true;
    if (g_vid_running) pthread_join(g_vid_thread, NULL);
    if (g_aud_running) pthread_join(g_aud_thread, NULL);
    if (g_vid_fd >= 0) { close(g_vid_fd); g_vid_fd = -1; }
    if (g_aud_fd >= 0) { close(g_aud_fd); g_aud_fd = -1; }
    if (g_window != NULL) { ANativeWindow_release(g_window); g_window = NULL; }
    g_stop = false;
    g_paused = false;
}

bool bloodvlc_media_start_fd(int fd, int64_t size, JNIEnv *env, jobject surface) {
    bloodvlc_media_stop();
    g_vid_fd = dup(fd);
    g_aud_fd = dup(fd);
    if (g_vid_fd < 0 || g_aud_fd < 0) {
        if (g_vid_fd >= 0) { close(g_vid_fd); g_vid_fd = -1; }
        if (g_aud_fd >= 0) { close(g_aud_fd); g_aud_fd = -1; }
        return false;
    }
    g_media_size = size;
    g_window = (surface != NULL) ? ANativeWindow_fromSurface(env, surface) : NULL;
    g_stop = false;
    g_paused = false;
    g_seek_vid_us = -1;
    g_seek_aud_us = -1;
    g_pos_us = 0;
    g_dur_us = 0;
    g_vid_width = 0;
    g_vid_height = 0;
    g_frames_rendered = 0;
    g_frames_dropped = 0;

    g_vid_running = true;
    if (pthread_create(&g_vid_thread, NULL, video_loop, NULL) != 0) {
        g_vid_running = false;
    }
    g_aud_running = true;
    if (pthread_create(&g_aud_thread, NULL, audio_loop, NULL) != 0) {
        g_aud_running = false;
    }
    return g_vid_running || g_aud_running;
}

void bloodvlc_media_set_paused(bool paused) { g_paused = paused; }
void bloodvlc_media_seek_ms(int64_t ms) {
    int64_t us = ms * 1000LL;
    g_seek_vid_us = us;
    g_seek_aud_us = us;
}
int64_t bloodvlc_media_position_ms(void) { return g_pos_us / 1000LL; }
int64_t bloodvlc_media_duration_ms(void) { return g_dur_us / 1000LL; }
int64_t bloodvlc_media_frames_rendered(void) { return g_frames_rendered; }
int64_t bloodvlc_media_frames_dropped(void) { return g_frames_dropped; }
int32_t bloodvlc_media_video_width(void) { return g_vid_width; }
int32_t bloodvlc_media_video_height(void) { return g_vid_height; }
void bloodvlc_media_set_speed(int32_t speed_percent) {
    if (speed_percent < 25) speed_percent = 25;
    if (speed_percent > 400) speed_percent = 400;
    g_speed_percent = speed_percent;
    g_speed_dirty = true;
}
int32_t bloodvlc_media_get_speed(void) { return g_speed_percent; }
bool bloodvlc_media_is_playing(void) { return (g_vid_running || g_aud_running) && !g_paused; }
bool bloodvlc_media_is_active(void) { return g_vid_running || g_aud_running; }

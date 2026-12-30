#include <aaudio/AAudio.h>
#include <android/log.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdlib.h>

#define TAG "blood-vlc-audio"

typedef struct {
    AAudioStream *stream;
    int32_t sample_rate;
    int32_t channels;
    bool paused;
    float gain;
} AAudioOut;

static AAudioOut g_audio = { NULL, 0, 0, false, 1.0f };

bool bloodvlc_aaudio_open(int32_t sample_rate, int32_t channels) {
    if (g_audio.stream != NULL) {
        AAudioStream_requestStop(g_audio.stream);
        AAudioStream_close(g_audio.stream);
        g_audio.stream = NULL;
    }
    if (sample_rate <= 0 || channels <= 0) {
        return false;
    }

    AAudioStreamBuilder *builder = NULL;
    aaudio_result_t r = AAudio_createStreamBuilder(&builder);
    if (r != AAUDIO_OK || builder == NULL) {
        __android_log_print(ANDROID_LOG_ERROR, TAG, "AAudio_createStreamBuilder failed: %d", r);
        return false;
    }

    AAudioStreamBuilder_setDirection(builder, AAUDIO_DIRECTION_OUTPUT);
    AAudioStreamBuilder_setFormat(builder, AAUDIO_FORMAT_PCM_FLOAT);
    AAudioStreamBuilder_setSampleRate(builder, sample_rate);
    AAudioStreamBuilder_setChannelCount(builder, channels);
    AAudioStreamBuilder_setPerformanceMode(builder, AAUDIO_PERFORMANCE_MODE_LOW_LATENCY);
    AAudioStreamBuilder_setSharingMode(builder, AAUDIO_SHARING_MODE_SHARED);

    AAudioStream *stream = NULL;
    r = AAudioStreamBuilder_openStream(builder, &stream);
    AAudioStreamBuilder_delete(builder);
    if (r != AAUDIO_OK || stream == NULL) {
        __android_log_print(ANDROID_LOG_ERROR, TAG, "AAudioStreamBuilder_openStream failed: %d", r);
        return false;
    }

    r = AAudioStream_requestStart(stream);
    if (r != AAUDIO_OK) {
        AAudioStream_close(stream);
        __android_log_print(ANDROID_LOG_ERROR, TAG, "AAudioStream_requestStart failed: %d", r);
        return false;
    }

    g_audio.stream = stream;
    g_audio.sample_rate = sample_rate;
    g_audio.channels = channels;
    g_audio.paused = false;
    __android_log_print(ANDROID_LOG_INFO, TAG, "AAudio opened: %d Hz, %d ch", sample_rate, channels);
    return true;
}

int32_t bloodvlc_aaudio_write(const float *samples, int32_t frames) {
    if (g_audio.stream == NULL || samples == NULL || frames <= 0 || g_audio.paused) {
        return 0;
    }
    int32_t total_samples = frames * g_audio.channels;
    float gain = g_audio.gain;
    const float *to_write = samples;
    float *scaled = NULL;
    if (gain != 1.0f && total_samples > 0) {
        scaled = (float *)malloc((size_t)total_samples * sizeof(float));
        if (scaled != NULL) {
            for (int32_t i = 0; i < total_samples; i++) {
                float v = samples[i] * gain;
                if (v > 1.0f) v = 1.0f;
                if (v < -1.0f) v = -1.0f;
                scaled[i] = v;
            }
            to_write = scaled;
        }
    }
    aaudio_result_t written = AAudioStream_write(
        g_audio.stream, to_write, frames, 500000000LL /* 500 ms */);
    if (scaled != NULL) {
        free(scaled);
    }
    return written < 0 ? 0 : (int32_t)written;
}

void bloodvlc_aaudio_set_paused(bool paused) {
    g_audio.paused = paused;
    if (g_audio.stream == NULL) {
        return;
    }
    if (paused) {
        AAudioStream_requestPause(g_audio.stream);
    } else {
        AAudioStream_requestStart(g_audio.stream);
    }
}

void bloodvlc_aaudio_set_volume(int32_t volume_percent) {
    if (volume_percent < 0) volume_percent = 0;
    if (volume_percent > 200) volume_percent = 200;
    g_audio.gain = (float)volume_percent / 100.0f;
}

void bloodvlc_aaudio_close(void) {
    if (g_audio.stream != NULL) {
        AAudioStream_requestStop(g_audio.stream);
        AAudioStream_close(g_audio.stream);
        g_audio.stream = NULL;
    }
    g_audio.sample_rate = 0;
    g_audio.channels = 0;
    g_audio.paused = false;
}

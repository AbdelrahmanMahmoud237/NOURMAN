// SPDX-License-Identifier: GPL-3.0-or-later
// Reads technical data and tags with FFmpeg, for the formats TagLib does not know.
#include <jni.h>
#include <sys/stat.h>
#include <unistd.h>

#include <algorithm>
#include <cerrno>
#include <string>
#include <vector>

extern "C" {
#include <libavformat/avformat.h>
}
#include "jni_strings.h"

namespace {
int read_fd(void *opaque, uint8_t *buf, int size) {
    ssize_t n;
    do n = read(*static_cast<int *>(opaque), buf, size); while (n < 0 && errno == EINTR);
    return n > 0 ? static_cast<int>(n) : n == 0 ? AVERROR_EOF : AVERROR(errno);
}
int64_t seek_fd(void *opaque, int64_t offset, int whence) {
    int fd = *static_cast<int *>(opaque);
    if (whence == AVSEEK_SIZE) {
        struct stat64 st {};
        return fstat64(fd, &st) == 0 ? st.st_size : AVERROR(errno);
    }
    off64_t r = lseek64(fd, offset, whence & ~AVSEEK_FORCE);
    return r < 0 ? AVERROR(errno) : r;
}

using Pairs = std::vector<std::string>;
void add(Pairs &out, const char *key, const std::string &value) { out.push_back(key); out.push_back(value); }
void add_all(Pairs &out, const AVDictionary *tags) {
    for (const AVDictionaryEntry *t = nullptr; (t = av_dict_iterate(tags, t));) add(out, t->key, t->value);
}

bool describe(AVFormatContext *f, Pairs &out) {
    if (avformat_find_stream_info(f, nullptr) < 0) return false;
    int index = av_find_best_stream(f, AVMEDIA_TYPE_AUDIO, -1, -1, nullptr, 0);
    if (index < 0) return false;
    const AVStream *s = f->streams[index];
    const AVCodecParameters *p = s->codecpar;
    if (p->sample_rate <= 0) return false;
    int64_t us = f->duration != AV_NOPTS_VALUE ? f->duration
        : s->duration != AV_NOPTS_VALUE ? av_rescale_q(s->duration, s->time_base, AV_TIME_BASE_Q) : 0;
    add(out, "~codec", avcodec_get_name(p->codec_id));
    add(out, "~length", std::to_string(us / 1000));
    add(out, "~rate", std::to_string(p->sample_rate));
    add(out, "~channels", std::to_string(p->ch_layout.nb_channels));
    add(out, "~bits", std::to_string(std::max(p->bits_per_raw_sample, p->bits_per_coded_sample)));
    add(out, "~bitrate", std::to_string((p->bit_rate ? p->bit_rate : f->bit_rate) / 1000));
    add_all(out, f->metadata);
    add_all(out, s->metadata);
    return true;
}
}  // namespace

// Returns key, value, key, value... or null if FFmpeg finds no audio. The descriptor stays open.
extern "C" JNIEXPORT jobjectArray JNICALL Java_io_github_abdelrahmanmahmoud237_nourman_player_MediaProbe_read(
    JNIEnv *env, jclass, jint fd, jstring name) {
    constexpr int kBuffer = 32 * 1024;
    lseek64(fd, 0, SEEK_SET);
    AVFormatContext *f = avformat_alloc_context();
    auto *buffer = static_cast<unsigned char *>(av_malloc(kBuffer));
    AVIOContext *io = f && buffer ? avio_alloc_context(buffer, kBuffer, 0, &fd, read_fd, nullptr, seek_fd) : nullptr;
    if (!io) {
        av_free(buffer);
        avformat_free_context(f);
        return nullptr;
    }
    f->pb = io;
    Pairs pairs;
    // A failed open frees the context but not our reader.
    bool ok = avformat_open_input(&f, from_java(env, name).c_str(), nullptr, nullptr) == 0;
    if (ok) {
        ok = describe(f, pairs);
        avformat_close_input(&f);
    }
    av_freep(&io->buffer);
    avio_context_free(&io);
    if (!ok) return nullptr;
    jobjectArray out = env->NewObjectArray(static_cast<jsize>(pairs.size()), env->FindClass("java/lang/String"), nullptr);
    for (size_t i = 0; out && i < pairs.size(); i++) {
        jstring s = to_java(env, pairs[i].c_str());
        env->SetObjectArrayElement(out, static_cast<jsize>(i), s);
        env->DeleteLocalRef(s);
    }
    return out;
}

// SPDX-License-Identifier: GPL-3.0-or-later
// Thin JNI layer over the libmpv client API. All policy lives in Kotlin.
#include <android/log.h>
#include <jni.h>
#include <sys/stat.h>
#include <unistd.h>

#include <cerrno>
#include <cstdint>
#include <cstring>
#include <string>
#include <vector>

#include <mpv/client.h>
#include <mpv/stream_cb.h>
extern "C" {
#include <libavcodec/jni.h>
}

namespace {
JavaVM *g_vm;
jmethodID g_open, g_event, g_property;

struct Player {
    mpv_handle *mpv = nullptr;
    jobject opener = nullptr;
};

// mpv calls stream callbacks on its own threads.
struct ScopedEnv {
    JNIEnv *env = nullptr;
    bool attached = false;
    ScopedEnv() {
        if (g_vm->GetEnv(reinterpret_cast<void **>(&env), JNI_VERSION_1_6) == JNI_EDETACHED)
            attached = g_vm->AttachCurrentThread(&env, nullptr) == JNI_OK;
    }
    ~ScopedEnv() { if (attached) g_vm->DetachCurrentThread(); }
};

// Tags and names from files may hold invalid UTF-8, and NewStringUTF aborts on it, so decode here.
jstring to_java(JNIEnv *env, const char *s) {
    if (!s) return nullptr;
    std::vector<jchar> out;
    const auto *p = reinterpret_cast<const unsigned char *>(s);
    while (*p) {
        uint32_t c = *p++;
        int extra = c < 0x80 ? 0 : (c & 0xE0) == 0xC0 ? 1 : (c & 0xF0) == 0xE0 ? 2 : (c & 0xF8) == 0xF0 ? 3 : -1;
        if (extra > 0) {
            static constexpr uint32_t kMin[] = {0, 0x80, 0x800, 0x10000};
            uint32_t v = c & (0x3F >> extra);
            int i = 0;
            for (; i < extra && (p[i] & 0xC0) == 0x80; i++) v = v << 6 | (p[i] & 0x3F);
            bool ok = i == extra && v >= kMin[extra] && v <= 0x10FFFF && (v < 0xD800 || v > 0xDFFF);
            p += i;
            c = ok ? v : 0xFFFD;
        } else if (extra < 0) {
            c = 0xFFFD;
        }
        if (c >= 0x10000) {
            c -= 0x10000;
            out.push_back(static_cast<jchar>(0xD800 + (c >> 10)));
            out.push_back(static_cast<jchar>(0xDC00 + (c & 0x3FF)));
        } else {
            out.push_back(static_cast<jchar>(c));
        }
    }
    return env->NewString(out.data(), static_cast<jsize>(out.size()));
}

std::string from_java(JNIEnv *env, jstring s) {
    const char *c = env->GetStringUTFChars(s, nullptr);
    std::string r = c ? c : "";
    if (c) env->ReleaseStringUTFChars(s, c);
    return r;
}

int fd_of(void *cookie) { return static_cast<int>(reinterpret_cast<intptr_t>(cookie)); }

int64_t stream_read(void *cookie, char *buf, uint64_t n) {
    ssize_t r;
    do r = read(fd_of(cookie), buf, n); while (r < 0 && errno == EINTR);
    return r;
}
int64_t stream_seek(void *cookie, int64_t offset) {
    off64_t r = lseek64(fd_of(cookie), offset, SEEK_SET);
    return r < 0 ? MPV_ERROR_GENERIC : r;
}
int64_t stream_size(void *cookie) {
    struct stat64 st {};
    return fstat64(fd_of(cookie), &st) == 0 && S_ISREG(st.st_mode) ? st.st_size : MPV_ERROR_UNSUPPORTED;
}
void stream_close(void *cookie) { close(fd_of(cookie)); }

// Opens nourman://<id>/<name> by asking Kotlin for a file descriptor only when mpv needs it.
int stream_open(void *user, char *uri, mpv_stream_cb_info *info) {
    auto *player = static_cast<Player *>(user);
    ScopedEnv scope;
    if (!scope.env) return MPV_ERROR_LOADING_FAILED;
    const char *id = strstr(uri, "://");
    if (!id) return MPV_ERROR_LOADING_FAILED;
    jint fd = scope.env->CallIntMethod(player->opener, g_open, static_cast<jlong>(strtoll(id + 3, nullptr, 10)));
    if (scope.env->ExceptionCheck()) {
        scope.env->ExceptionDescribe();
        scope.env->ExceptionClear();
        return MPV_ERROR_LOADING_FAILED;
    }
    if (fd < 0) return MPV_ERROR_LOADING_FAILED;
    info->cookie = reinterpret_cast<void *>(static_cast<intptr_t>(fd));
    info->read_fn = stream_read;
    info->size_fn = stream_size;
    info->close_fn = stream_close;
    if (lseek64(fd, 0, SEEK_CUR) >= 0) info->seek_fn = stream_seek;
    return 0;
}

Player *of(jlong h) { return reinterpret_cast<Player *>(h); }

jlong create(JNIEnv *env, jclass, jobject opener) {
    auto *p = new Player;
    p->mpv = mpv_create();
    if (!p->mpv) { delete p; return 0; }
    p->opener = env->NewGlobalRef(opener);
    mpv_request_log_messages(p->mpv, "warn");
    return reinterpret_cast<jlong>(p);
}

jint set_option(JNIEnv *env, jclass, jlong h, jstring name, jstring value) {
    return mpv_set_option_string(of(h)->mpv, from_java(env, name).c_str(), from_java(env, value).c_str());
}

jint initialize(JNIEnv *, jclass, jlong h) {
    int r = mpv_stream_cb_add_ro(of(h)->mpv, "nourman", of(h), stream_open);
    return r < 0 ? r : mpv_initialize(of(h)->mpv);
}

void destroy(JNIEnv *env, jclass, jlong h) {
    auto *p = of(h);
    mpv_terminate_destroy(p->mpv);
    env->DeleteGlobalRef(p->opener);
    delete p;
}

// Returns the playlist entry id a loadfile created, 0 for other commands, or a negative mpv error.
jlong command(JNIEnv *env, jclass, jlong h, jobjectArray args) {
    std::vector<std::string> strings;
    for (jsize i = 0, n = env->GetArrayLength(args); i < n; i++) {
        auto s = static_cast<jstring>(env->GetObjectArrayElement(args, i));
        strings.push_back(from_java(env, s));
        env->DeleteLocalRef(s);
    }
    std::vector<const char *> argv;
    for (auto &s : strings) argv.push_back(s.c_str());
    argv.push_back(nullptr);
    mpv_node result{};
    int r = mpv_command_ret(of(h)->mpv, argv.data(), &result);
    if (r < 0) return r;
    jlong entry = 0;
    if (result.format == MPV_FORMAT_NODE_MAP)
        for (int i = 0; i < result.u.list->num; i++)
            if (!strcmp(result.u.list->keys[i], "playlist_entry_id") &&
                result.u.list->values[i].format == MPV_FORMAT_INT64)
                entry = result.u.list->values[i].u.int64;
    mpv_free_node_contents(&result);
    return entry;
}

jint set_property(JNIEnv *env, jclass, jlong h, jstring name, jstring value) {
    return mpv_set_property_string(of(h)->mpv, from_java(env, name).c_str(), from_java(env, value).c_str());
}

jstring get_property(JNIEnv *env, jclass, jlong h, jstring name) {
    char *v = mpv_get_property_string(of(h)->mpv, from_java(env, name).c_str());
    jstring r = to_java(env, v);
    mpv_free(v);
    return r;
}

jint observe(JNIEnv *env, jclass, jlong h, jstring name) {
    return mpv_observe_property(of(h)->mpv, 0, from_java(env, name).c_str(), MPV_FORMAT_STRING);
}

// Waits for one event and reports it to the sink on the calling thread.
void poll(JNIEnv *env, jclass, jlong h, jdouble timeout, jobject sink) {
    mpv_event *e = mpv_wait_event(of(h)->mpv, timeout);
    jint reason = 0, error = e->error;
    jlong entry = 0;
    switch (e->event_id) {
        case MPV_EVENT_NONE:
            return;
        case MPV_EVENT_LOG_MESSAGE: {
            auto *m = static_cast<mpv_event_log_message *>(e->data);
            __android_log_print(ANDROID_LOG_WARN, "nourman-mpv", "[%s] %s", m->prefix, m->text);
            return;
        }
        case MPV_EVENT_PROPERTY_CHANGE: {
            auto *p = static_cast<mpv_event_property *>(e->data);
            jstring name = to_java(env, p->name);
            jstring value = p->format == MPV_FORMAT_STRING ? to_java(env, *static_cast<char **>(p->data)) : nullptr;
            env->CallVoidMethod(sink, g_property, name, value);
            env->DeleteLocalRef(name);
            if (value) env->DeleteLocalRef(value);
            return;
        }
        case MPV_EVENT_START_FILE:
            entry = static_cast<mpv_event_start_file *>(e->data)->playlist_entry_id;
            break;
        case MPV_EVENT_END_FILE: {
            auto *end = static_cast<mpv_event_end_file *>(e->data);
            entry = end->playlist_entry_id;
            reason = end->reason;
            error = end->error;
            break;
        }
        default:
            break;
    }
    env->CallVoidMethod(sink, g_event, static_cast<jint>(e->event_id), entry, reason, error);
}

jstring error_string(JNIEnv *env, jclass, jint error) { return to_java(env, mpv_error_string(error)); }
}  // namespace

extern "C" JNIEXPORT jint JNI_OnLoad(JavaVM *vm, void *) {
    g_vm = vm;
    JNIEnv *env;
    if (vm->GetEnv(reinterpret_cast<void **>(&env), JNI_VERSION_1_6) != JNI_OK) return JNI_ERR;
    av_jni_set_java_vm(vm, nullptr);
#define PKG "io/github/abdelrahmanmahmoud237/nourman/player/Mpv"
    jclass opener = env->FindClass(PKG "$Opener");
    jclass sink = env->FindClass(PKG "$Sink");
    jclass mpv = env->FindClass(PKG);
    if (!opener || !sink || !mpv) return JNI_ERR;
    g_open = env->GetMethodID(opener, "open", "(J)I");
    g_event = env->GetMethodID(sink, "onEvent", "(IJII)V");
    g_property = env->GetMethodID(sink, "onProperty", "(Ljava/lang/String;Ljava/lang/String;)V");
#define FN(name, sig, fn) {name, sig, reinterpret_cast<void *>(fn)}
    const JNINativeMethod methods[] = {
        FN("create", "(L" PKG "$Opener;)J", create),
        FN("setOption", "(JLjava/lang/String;Ljava/lang/String;)I", set_option),
        FN("initialize", "(J)I", initialize),
        FN("destroy", "(J)V", destroy),
        FN("command", "(J[Ljava/lang/String;)J", command),
        FN("setProperty", "(JLjava/lang/String;Ljava/lang/String;)I", set_property),
        FN("getProperty", "(JLjava/lang/String;)Ljava/lang/String;", get_property),
        FN("observe", "(JLjava/lang/String;)I", observe),
        FN("poll", "(JDL" PKG "$Sink;)V", poll),
        FN("errorString", "(I)Ljava/lang/String;", error_string),
    };
    if (!g_open || !g_event || !g_property ||
        env->RegisterNatives(mpv, methods, sizeof(methods) / sizeof(*methods)) != JNI_OK) return JNI_ERR;
    return JNI_VERSION_1_6;
}

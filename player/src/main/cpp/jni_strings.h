// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once
#include <jni.h>

#include <cstdint>
#include <string>
#include <vector>

// Tags and names from files may hold invalid UTF-8, and NewStringUTF aborts on it, so decode here.
inline jstring to_java(JNIEnv *env, const char *s) {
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

inline std::string from_java(JNIEnv *env, jstring s) {
    const char *c = env->GetStringUTFChars(s, nullptr);
    std::string r = c ? c : "";
    if (c) env->ReleaseStringUTFChars(s, c);
    return r;
}

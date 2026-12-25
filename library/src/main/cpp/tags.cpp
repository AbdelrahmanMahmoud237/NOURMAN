// SPDX-License-Identifier: GPL-3.0-or-later
// Reads tags and audio properties with TagLib.
#include <jni.h>
#include <unistd.h>

#include <string>
#include <utility>
#include <vector>

#include <aifffile.h>
#include <apefile.h>
#include <asffile.h>
#include <dsdifffile.h>
#include <dsffile.h>
#include <fileref.h>
#include <flacfile.h>
#include <id3v2tag.h>
#include <matroskafile.h>
#include <matroskaproperties.h>
#include <mp4file.h>
#include <mpcfile.h>
#include <mpegfile.h>
#include <oggflacfile.h>
#include <opusfile.h>
#include <shortenfile.h>
#include <speexfile.h>
#include <synchronizedlyricsframe.h>
#include <tfilestream.h>
#include <tpropertymap.h>
#include <trueaudiofile.h>
#include <vorbisfile.h>
#include <wavfile.h>
#include <wavpackfile.h>

namespace {
using TagLib::String;

// Some formats are recognized by extension, which a descriptor does not carry.
class NamedStream : public TagLib::FileStream {
public:
    NamedStream(int fd, std::string name) : FileStream(fd, true), name_(std::move(name)) {}
    TagLib::FileName name() const override { return name_.c_str(); }
private:
    std::string name_;
};

using Pairs = std::vector<String>;
void add(Pairs &out, const char *key, const String &value) { out.push_back(key); out.push_back(value); }
void add(Pairs &out, const char *key, int value) { add(out, key, String::number(value)); }

template <class T> const T *as(const TagLib::AudioProperties *p) { return dynamic_cast<const T *>(p); }

String codec(const TagLib::File *file, const TagLib::AudioProperties *p) {
    if (const auto *m = as<TagLib::MPEG::Properties>(p))
        return m->isADTS() ? "aac" : m->layer() == 1 ? "mp1" : m->layer() == 2 ? "mp2" : "mp3";
    if (const auto *m = as<TagLib::MP4::Properties>(p)) {
        using C = TagLib::MP4::Properties::Codec;
        switch (m->codec()) {
            case C::AAC: return "aac";
            case C::ALAC: return "alac";
            case C::AC3: return "ac3";
            case C::EAC3: return "eac3";
            case C::FLAC: return "flac";
            case C::DTS: return "dts";
            case C::Opus: return "opus";
            default: return {};
        }
    }
    if (const auto *a = as<TagLib::ASF::Properties>(p)) {
        using C = TagLib::ASF::Properties::Codec;
        switch (a->codec()) {
            case C::WMA1: return "wmav1";
            case C::WMA2: return "wmav2";
            case C::WMA9Pro: return "wmapro";
            case C::WMA9Lossless: return "wmalossless";
            default: return {};
        }
    }
    if (const auto *w = as<TagLib::RIFF::WAV::Properties>(p))
        return w->format() == 1 ? "pcm" : w->format() == 3 ? "pcm_float" : String();
    if (const auto *w = as<TagLib::WavPack::Properties>(p)) return w->isLossless() ? "wavpack" : "wavpack_lossy";
    if (as<TagLib::FLAC::Properties>(p)) return "flac";  // also FLAC inside Ogg
    if (as<TagLib::Vorbis::Properties>(p)) return "vorbis";
    if (as<TagLib::Ogg::Opus::Properties>(p)) return "opus";
    if (as<TagLib::Ogg::Speex::Properties>(p)) return "speex";
    if (as<TagLib::APE::Properties>(p)) return "ape";
    if (as<TagLib::MPC::Properties>(p)) return "musepack";
    if (as<TagLib::TrueAudio::Properties>(p)) return "tta";
    if (as<TagLib::DSF::Properties>(p) || as<TagLib::DSDIFF::Properties>(p)) return "dsd";
    if (dynamic_cast<const TagLib::RIFF::AIFF::File *>(file)) return "pcm";
    return {};  // the caller asks FFmpeg
}

int bits(const TagLib::AudioProperties *p) {
    if (const auto *x = as<TagLib::FLAC::Properties>(p)) return x->bitsPerSample();
    if (const auto *x = as<TagLib::MP4::Properties>(p)) return x->bitsPerSample();
    if (const auto *x = as<TagLib::ASF::Properties>(p)) return x->bitsPerSample();
    if (const auto *x = as<TagLib::RIFF::WAV::Properties>(p)) return x->bitsPerSample();
    if (const auto *x = as<TagLib::RIFF::AIFF::Properties>(p)) return x->bitsPerSample();
    if (const auto *x = as<TagLib::WavPack::Properties>(p)) return x->bitsPerSample();
    if (const auto *x = as<TagLib::APE::Properties>(p)) return x->bitsPerSample();
    if (const auto *x = as<TagLib::TrueAudio::Properties>(p)) return x->bitsPerSample();
    if (as<TagLib::DSF::Properties>(p) || as<TagLib::DSDIFF::Properties>(p)) return 1;
    return 0;
}

bool encrypted(const TagLib::AudioProperties *p) {
    if (const auto *m = as<TagLib::MP4::Properties>(p)) return m->isEncrypted();
    if (const auto *a = as<TagLib::ASF::Properties>(p)) return a->isEncrypted();
    return false;
}

const TagLib::ID3v2::Tag *id3(TagLib::File *file) {
    if (auto *f = dynamic_cast<TagLib::MPEG::File *>(file)) return f->ID3v2Tag();
    if (auto *f = dynamic_cast<TagLib::RIFF::WAV::File *>(file)) return f->ID3v2Tag();
    if (auto *f = dynamic_cast<TagLib::TrueAudio::File *>(file)) return f->ID3v2Tag();
    return dynamic_cast<TagLib::ID3v2::Tag *>(file->tag());
}

// Lyrics with times, as time, unit separator, text, record separator. TagLib leaves these out of its properties.
void add_synced(Pairs &out, TagLib::File *file, int rate) {
    const auto *tag = id3(file);
    if (!tag) return;
    for (const auto *any : tag->frameList("SYLT")) {
        const auto *frame = dynamic_cast<const TagLib::ID3v2::SynchronizedLyricsFrame *>(any);
        // The first three kinds are "other", lyrics and spoken text. The rest is chords, events and the like.
        if (!frame || frame->type() > 2) continue;
        const bool frames = frame->timestampFormat() == TagLib::ID3v2::SynchronizedLyricsFrame::AbsoluteMpegFrames;
        if (frames && rate <= 0) continue;
        String text;
        for (const auto &part : frame->synchedText()) {
            long long ms = part.time;
            if (frames) ms = ms * (rate >= 32000 ? 1152 : 576) * 1000 / rate;
            text += String(std::to_string(ms)) + "\x1F" + part.text + "\x1E";
        }
        add(out, "~synced", text);
    }
}

Pairs read(int fd, const std::string &name) {
    Pairs out;
    NamedStream stream(fd, name);  // owns fd
    if (!stream.isOpen()) return out;
    stream.seek(0);
    TagLib::FileRef ref(&stream, true, TagLib::AudioProperties::Average);
    if (ref.isNull() || !ref.file()->isValid()) return out;
    if (const auto *p = ref.audioProperties()) {
        add(out, "~codec", codec(ref.file(), p));
        add(out, "~length", p->lengthInMilliseconds());
        add(out, "~rate", p->sampleRate());
        add(out, "~channels", p->channels());
        add(out, "~bits", bits(p));
        add(out, "~bitrate", p->bitrate());
        if (encrypted(p)) add(out, "~encrypted", 1);
    }
    if (ref.complexPropertyKeys().contains("PICTURE")) add(out, "~picture", 1);
    add_synced(out, ref.file(), ref.audioProperties() ? ref.audioProperties()->sampleRate() : 0);
    for (const auto &[key, values] : ref.properties())
        for (const auto &value : values) add(out, key.toCString(true), value);
    return out;
}

TagLib::ByteVector picture(int fd, const std::string &name) {
    NamedStream stream(fd, name);  // owns fd
    if (!stream.isOpen()) return {};
    stream.seek(0);
    TagLib::FileRef ref(&stream, false);
    if (ref.isNull() || !ref.file()->isValid()) return {};
    TagLib::ByteVector best;
    for (const auto &map : ref.complexProperties("PICTURE")) {
        const auto data = map.value("data").toByteVector();
        const bool front = map.value("pictureType").toString() == "Front Cover";
        if (!data.isEmpty() && (best.isEmpty() || front)) best = data;
        if (front && !best.isEmpty()) break;
    }
    return best;
}

std::string utf8(JNIEnv *env, jstring s) {
    const char *chars = env->GetStringUTFChars(s, nullptr);
    std::string out = chars ? chars : "";
    if (chars) env->ReleaseStringUTFChars(s, chars);
    return out;
}

jstring to_java(JNIEnv *env, const String &s) {
    std::vector<jchar> units;
    units.reserve(s.size());
    for (wchar_t c : s) units.push_back(static_cast<jchar>(c));  // TagLib strings hold UTF-16 units
    return env->NewString(units.data(), static_cast<jsize>(units.size()));
}
}  // namespace

// Returns key, value, key, value... or null if TagLib does not know the file. The descriptor stays open.
extern "C" JNIEXPORT jobjectArray JNICALL Java_io_github_abdelrahmanmahmoud237_nourman_library_TagLib_read(
    JNIEnv *env, jclass, jint fd, jstring name) {
    const std::string file_name = utf8(env, name);
    int own = dup(fd);
    if (own < 0) return nullptr;
    Pairs pairs;
    try {
        pairs = read(own, file_name);
    } catch (const std::exception &) {  // damaged files; bad_alloc from absurd sizes included
        return nullptr;
    }
    if (pairs.empty()) return nullptr;
    jobjectArray out = env->NewObjectArray(static_cast<jsize>(pairs.size()), env->FindClass("java/lang/String"), nullptr);
    for (size_t i = 0; out && i < pairs.size(); i++) {
        jstring s = to_java(env, pairs[i]);
        env->SetObjectArrayElement(out, static_cast<jsize>(i), s);
        env->DeleteLocalRef(s);
    }
    return out;
}

// Returns the picture's file content, or null. The descriptor stays open.
extern "C" JNIEXPORT jbyteArray JNICALL Java_io_github_abdelrahmanmahmoud237_nourman_library_TagLib_picture(
    JNIEnv *env, jclass, jint fd, jstring name) {
    const std::string file_name = utf8(env, name);
    int own = dup(fd);
    if (own < 0) return nullptr;
    try {
        const auto data = picture(own, file_name);
        if (data.isEmpty()) return nullptr;
        const auto size = static_cast<jsize>(data.size());
        jbyteArray out = env->NewByteArray(size);
        if (out) env->SetByteArrayRegion(out, 0, size, reinterpret_cast<const jbyte *>(data.data()));
        return out;
    } catch (const std::exception &) {
        return nullptr;
    }
}

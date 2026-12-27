// SPDX-License-Identifier: GPL-3.0-or-later
// Listens to parts of a song and measures tempo, loudness, dynamics, brightness and how much happens.
#include <jni.h>

#include <algorithm>
#include <chrono>
#include <cmath>
#include <memory>
#include <string>
#include <vector>

#include "fd_input.h"
#include "jni_strings.h"
extern "C" {
#include <libavcodec/avcodec.h>
#include <libavutil/mem.h>
#include <libavutil/tx.h>
#include <libswresample/swresample.h>
}

namespace {
// Half of the usual rate has everything these measurements need and costs half as much.
constexpr int kRate = 22050;
constexpr int kFrame = 1024;
constexpr int kHop = 256;
constexpr double kFramesPerSecond = static_cast<double>(kRate) / kHop;
constexpr int kBands = 32;
constexpr int kTenth = kRate / 10;
constexpr double kPi = 3.14159265358979323846;

/** Songs longer than [kWhole] are judged by [kParts] parts of [kPart] seconds. */
constexpr double kPart = 30, kWhole = 100;
constexpr double kParts[] = {0.15, 0.45, 0.75};
/** Slow phones and slow formats must not hold up everything else. */
constexpr auto kPatience = std::chrono::seconds(60);

double mean(const std::vector<double> &v) {
    double sum = 0;
    for (double x : v) sum += x;
    return v.empty() ? 0 : sum / static_cast<double>(v.size());
}
double decibels(double power) { return -0.691 + 10 * std::log10(std::max(power, 1e-12)); }

/** The two filters of ITU-R BS.1770, which make loudness follow the ear. */
class EarFilter {
public:
    EarFilter() {
        double k = std::tan(kPi * 1681.974450955533 / kRate), q = 0.7071752369554196;
        double high = std::pow(10, 3.999843853973347 / 20), band = std::pow(high, 0.4996667741545416), a0 = 1 + k / q + k * k;
        shelf_ = {(high + band * k / q + k * k) / a0, 2 * (k * k - high) / a0, (high - band * k / q + k * k) / a0,
                  2 * (k * k - 1) / a0, (1 - k / q + k * k) / a0};
        k = std::tan(kPi * 38.13547087602444 / kRate), q = 0.5003270373238773, a0 = 1 + k / q + k * k;
        pass_ = {1, -2, 1, 2 * (k * k - 1) / a0, (1 - k / q + k * k) / a0};
    }
    double operator()(double x) { return pass_(shelf_(x)); }

private:
    struct Biquad {
        double b0, b1, b2, a1, a2, z1 = 0, z2 = 0;
        double operator()(double x) {
            double y = b0 * x + z1;
            z1 = b1 * x - a1 * y + z2;
            z2 = b2 * x - a2 * y;
            return y;
        }
    };
    Biquad shelf_{}, pass_{};
};

/** One continuous part of a song. */
struct Part {
    /** Power of each tenth of a second, as the ear hears it. */
    std::vector<double> power;
    /** By how many dB the bands of the spectrum rise from one moment to the next. Drums and new notes make peaks. */
    std::vector<double> rise;
};

/** Takes stereo samples and measures everything that needs them. */
class Listener {
public:
    Listener() {
        float scale = 1;
        av_tx_init(&tx_, &transform_, AV_TX_FLOAT_RDFT, 0, kFrame, &scale, 0);
        in_ = static_cast<float *>(av_malloc(sizeof(float) * (kFrame + 2)));
        out_ = static_cast<AVComplexFloat *>(av_malloc(sizeof(AVComplexFloat) * (kFrame / 2 + 1)));
        for (int i = 0; i < kFrame; i++) window_[i] = static_cast<float>(0.5 - 0.5 * std::cos(2 * kPi * i / kFrame));
        // Bands that are equally wide for the ear.
        auto mel = [](double hz) { return 2595 * std::log10(1 + hz / 700); };
        double low = mel(40), step = (mel(10500) - low) / kBands;
        for (int i = 0; i <= kFrame / 2; i++) {
            double band = (mel(static_cast<double>(i) * kRate / kFrame) - low) / step;
            band_[i] = band < 0 || band >= kBands ? -1 : static_cast<int>(band);
        }
    }
    ~Listener() {
        av_tx_uninit(&tx_);
        av_free(in_);
        av_free(out_);
    }
    Listener(const Listener &) = delete;
    Listener &operator=(const Listener &) = delete;

    bool ready() const { return tx_ && in_ && out_; }

    void begin() {
        parts.emplace_back();
        left_ = right_ = EarFilter();
        mono_.clear();
        started_ = false;
        tenth_ = 0;
        sum_ = 0;
    }

    void hear(const float *stereo, int count) {
        for (int i = 0; i < count; i++) {
            // Damaged files can decode to anything.
            float l = std::isfinite(stereo[2 * i]) ? std::clamp(stereo[2 * i], -8.0f, 8.0f) : 0;
            float r = std::isfinite(stereo[2 * i + 1]) ? std::clamp(stereo[2 * i + 1], -8.0f, 8.0f) : 0;
            double a = left_(l), b = right_(r);
            sum_ += a * a + b * b;
            if (++tenth_ == kTenth) {
                parts.back().power.push_back(sum_ / kTenth);
                tenth_ = 0;
                sum_ = 0;
            }
            mono_.push_back((l + r) / 2);
        }
        size_t at = 0;
        for (; at + kFrame <= mono_.size(); at += kHop) look(&mono_[at]);
        mono_.erase(mono_.begin(), mono_.begin() + static_cast<std::ptrdiff_t>(at));
    }

    std::vector<Part> parts;
    /** The middle of the spectrum in Hz, where loud moments count more. */
    double centroid() const { return weight_ > 0 ? centroid_ / weight_ : 0; }

private:
    void look(const float *samples) {
        for (int i = 0; i < kFrame; i++) in_[i] = samples[i] * window_[i];
        transform_(tx_, out_, in_, sizeof(float));
        double bands[kBands] = {}, sum = 0, moment = 0;
        for (int i = 1; i <= kFrame / 2; i++) {
            double power = (static_cast<double>(out_[i].re) * out_[i].re + static_cast<double>(out_[i].im) * out_[i].im) * (16.0 / kFrame / kFrame);
            double size = std::sqrt(power);
            sum += size;
            moment += size * i;
            if (band_[i] >= 0) bands[band_[i]] += power;
        }
        if (sum > 1e-4) {
            centroid_ += moment * kRate / kFrame;
            weight_ += sum;
        }
        double rise = 0;
        for (int i = 0; i < kBands; i++) {
            double level = 10 * std::log10(bands[i] + 1e-7);
            if (started_) rise += std::max(0.0, level - last_[i]);
            last_[i] = level;
        }
        parts.back().rise.push_back(rise / kBands);
        started_ = true;
    }

    AVTXContext *tx_ = nullptr;
    av_tx_fn transform_ = nullptr;
    float *in_ = nullptr;
    AVComplexFloat *out_ = nullptr;
    float window_[kFrame];
    int band_[kFrame / 2 + 1];
    double last_[kBands] = {};
    bool started_ = false;
    EarFilter left_, right_;
    std::vector<float> mono_;
    int tenth_ = 0;
    double sum_ = 0, centroid_ = 0, weight_ = 0;
};

/** Loudness in LUFS by BS.1770: silence and quiet passages do not count. */
double loudness(const std::vector<Part> &parts) {
    std::vector<double> blocks;
    for (const Part &p : parts)
        for (size_t i = 0; i + 4 <= p.power.size(); i++) blocks.push_back((p.power[i] + p.power[i + 1] + p.power[i + 2] + p.power[i + 3]) / 4);
    auto above = [&](double gate) {
        std::erase_if(blocks, [&](double x) { return decibels(x) < gate; });
        return decibels(mean(blocks));
    };
    double first = above(-70);
    return blocks.empty() ? -70 : above(first - 10);
}

/** How far quiet and loud passages are apart in dB, like the loudness range of EBU Tech 3342. */
double dynamics(const std::vector<Part> &parts) {
    std::vector<double> levels;
    double sum = 0;
    for (const Part &p : parts)
        for (size_t i = 0; i + 30 <= p.power.size(); i += 5) {
            double power = 0;
            for (size_t j = i; j < i + 30; j++) power += p.power[j] / 30;
            if (decibels(power) < -70) continue;
            levels.push_back(decibels(power));
            sum += power;
        }
    if (levels.empty()) return 0;
    double gate = decibels(sum / static_cast<double>(levels.size())) - 20;
    std::erase_if(levels, [&](double x) { return x < gate; });
    std::sort(levels.begin(), levels.end());
    auto at = [&](double share) { return levels[static_cast<size_t>(std::lround(share * static_cast<double>(levels.size() - 1)))]; };
    return at(0.95) - at(0.10);
}

/** Leaves only what stands out from the second around it. */
std::vector<double> peaks(const std::vector<double> &rise) {
    const int reach = static_cast<int>(kFramesPerSecond / 2), n = static_cast<int>(rise.size());
    std::vector<double> sums(n + 1), out(n);
    for (int i = 0; i < n; i++) sums[i + 1] = sums[i] + rise[i];
    for (int i = 0; i < n; i++) {
        int from = std::max(0, i - reach), to = std::min(n, i + reach + 1);
        out[i] = std::max(0.0, rise[i] - (sums[to] - sums[from]) / (to - from));
    }
    return out;
}

struct Beat { double tempo = 0, clarity = 0; };

/** Finds the time after which the peaks repeat best, and prefers tempos people tap to. */
Beat beat(const std::vector<Part> &parts) {
    constexpr int kSlowest = static_cast<int>(60 * kFramesPerSecond / 45), kFastest = static_cast<int>(60 * kFramesPerSecond / 215);
    constexpr int kMultiples = 4, kLongest = 8 * kSlowest;
    std::vector<double> match(kLongest + 2);
    int used = 0;
    for (const Part &p : parts) {
        std::vector<double> x = peaks(p.rise);
        int n = static_cast<int>(x.size());
        if (n < 2 * kMultiples * kSlowest) continue;
        double average = mean(x), power = 0;
        for (double &v : x) { v -= average; power += v * v; }
        // Only steady sound: nothing begins, so nothing repeats.
        if (power / n < 0.05) continue;
        for (int lag = 1; lag < static_cast<int>(match.size()) && lag < n * 3 / 4; lag++) {
            double sum = 0;
            for (int i = lag; i < n; i++) sum += x[i] * x[i - lag];
            match[lag] += sum / power * n / (n - lag);
        }
        used++;
    }
    if (!used) return {};
    for (double &m : match) m /= used;

    // Real beats rarely fall exactly on a frame, so the neighbors count, too.
    auto near = [&](double lag, int reach) {
        int middle = static_cast<int>(std::lround(lag)), best = middle;
        for (int i = std::max(1, middle - reach); i <= std::min(kLongest, middle + reach); i++) if (match[i] > match[best]) best = i;
        return best;
    };
    double bestScore = 0, bestLag = 0, clarity = 0;
    for (int lag = kFastest; lag <= kSlowest; lag++) {
        double sum = 0;
        for (int k = 1; k <= kMultiples; k++) sum += match[near(k * lag, k > 2 ? 2 : 1)];
        double fit = sum / kMultiples, octaves = std::log2(60 * kFramesPerSecond / lag / 120) / 0.9;
        double score = fit * std::exp(-0.5 * octaves * octaves);
        if (score > bestScore) { bestScore = score; bestLag = lag; clarity = std::min(fit, 1.5 * match[near(lag, 1)]); }
    }
    if (bestLag == 0) return {};
    // Several beats together tell the length of one more exactly.
    double lag = bestLag;
    for (int k = 1; k <= 8 && k * lag < kLongest - 2; k++) {
        int i = near(k * lag, k == 1 ? 1 : 2);
        double a = match[i - 1], b = match[i], c = match[i + 1], bend = a - 2 * b + c;
        double exact = i + (bend < 0 ? std::clamp(0.5 * (a - c) / bend, -0.5, 0.5) : 0);
        if (b > 0.5 * match[near(lag, 1)]) lag = exact / k;
    }
    return {60 * kFramesPerSecond / lag, clarity};
}

/** How many notes or drums begin in a second. */
double onsets(const std::vector<Part> &parts) {
    double count = 0, frames = 0;
    for (const Part &p : parts) {
        std::vector<double> x = peaks(p.rise);
        frames += static_cast<double>(x.size());
        for (size_t i = 1; i + 1 < x.size(); i++) if (x[i] > 1.5 && x[i] >= x[i - 1] && x[i] > x[i + 1]) count++;
    }
    return frames > 0 ? count * kFramesPerSecond / frames : 0;
}

/** Decodes the audio of a file to stereo at [kRate]. */
class Decoder {
public:
    explicit Decoder(AVFormatContext *f) : f_(f) {
        f_->flags |= AVFMT_FLAG_FAST_SEEK;
        if (avformat_find_stream_info(f_, nullptr) < 0) return;
        const AVCodec *codec = nullptr;
        index_ = av_find_best_stream(f_, AVMEDIA_TYPE_AUDIO, -1, -1, &codec, 0);
        if (index_ < 0 || !codec) return;
        for (unsigned i = 0; i < f_->nb_streams; i++) if (static_cast<int>(i) != index_) f_->streams[i]->discard = AVDISCARD_ALL;
        c_ = avcodec_alloc_context3(codec);
        if (!c_ || avcodec_parameters_to_context(c_, f_->streams[index_]->codecpar) < 0) return;
        c_->pkt_timebase = f_->streams[index_]->time_base;
        ok_ = avcodec_open2(c_, codec, nullptr) == 0 && packet_ && frame_;
    }
    ~Decoder() {
        swr_free(&swr_);
        avcodec_free_context(&c_);
        av_packet_free(&packet_);
        av_frame_free(&frame_);
        av_channel_layout_uninit(&layout_);
    }
    Decoder(const Decoder &) = delete;
    Decoder &operator=(const Decoder &) = delete;

    bool ok() const { return ok_; }
    double seconds() const { return f_->duration > 0 ? static_cast<double>(f_->duration) / AV_TIME_BASE : 0; }

    /** Goes to [seconds]. If the format cannot do that, decoding just goes on from where it is. */
    void seek(double seconds) {
        AVStream *s = f_->streams[index_];
        int64_t target = std::llround(seconds / av_q2d(s->time_base)) + (s->start_time != AV_NOPTS_VALUE ? s->start_time : 0);
        skipTo_ = av_seek_frame(f_, index_, target, AVSEEK_FLAG_BACKWARD) >= 0 ? target : AV_NOPTS_VALUE;
        avcodec_flush_buffers(c_);
        swr_free(&swr_);
        ended_ = false;
    }

    /** The next samples, or an empty list at the end of the file. */
    const std::vector<float> &next() {
        samples_.clear();
        while (samples_.empty() && receive()) convert();
        return samples_;
    }

private:
    bool receive() {
        while (true) {
            int r = avcodec_receive_frame(c_, frame_);
            if (r == 0) return true;
            if (r != AVERROR(EAGAIN) || ended_) return false;
            do {
                av_packet_unref(packet_);
                r = av_read_frame(f_, packet_);
            } while (r >= 0 && packet_->stream_index != index_);
            // Damaged packets are skipped, but not endlessly.
            if (r < 0) { ended_ = true; avcodec_send_packet(c_, nullptr); }
            else if (avcodec_send_packet(c_, packet_) < 0 && ++damaged_ > 1000) return false;
            av_packet_unref(packet_);
        }
    }

    void convert() {
        // After a jump the file is a little before the place that was asked for.
        if (skipTo_ != AV_NOPTS_VALUE && frame_->best_effort_timestamp != AV_NOPTS_VALUE) {
            AVRational base = f_->streams[index_]->time_base;
            if (frame_->best_effort_timestamp + av_rescale_q(frame_->nb_samples, {1, std::max(1, frame_->sample_rate)}, base) <= skipTo_) return;
            skipTo_ = AV_NOPTS_VALUE;
        }
        if (frame_->nb_samples <= 0 || frame_->sample_rate <= 0) return;
        if (frame_->ch_layout.order == AV_CHANNEL_ORDER_UNSPEC) {
            int channels = frame_->ch_layout.nb_channels;
            av_channel_layout_uninit(&frame_->ch_layout);
            av_channel_layout_default(&frame_->ch_layout, channels);
        }
        if (!swr_ || frame_->sample_rate != rate_ || frame_->format != format_ || av_channel_layout_compare(&frame_->ch_layout, &layout_)) {
            swr_free(&swr_);
            AVChannelLayout stereo = AV_CHANNEL_LAYOUT_STEREO;
            if (swr_alloc_set_opts2(&swr_, &stereo, AV_SAMPLE_FMT_FLT, kRate, &frame_->ch_layout, static_cast<AVSampleFormat>(frame_->format),
                                    frame_->sample_rate, 0, nullptr) < 0 || swr_init(swr_) < 0) {
                swr_free(&swr_);
                return;
            }
            rate_ = frame_->sample_rate;
            format_ = frame_->format;
            av_channel_layout_copy(&layout_, &frame_->ch_layout);
        }
        int room = swr_get_out_samples(swr_, frame_->nb_samples);
        if (room <= 0) return;
        samples_.resize(2 * static_cast<size_t>(room));
        auto *out = reinterpret_cast<uint8_t *>(samples_.data());
        int made = swr_convert(swr_, &out, room, const_cast<const uint8_t **>(frame_->extended_data), frame_->nb_samples);
        samples_.resize(2 * static_cast<size_t>(std::max(0, made)));
    }

    AVFormatContext *f_;
    AVCodecContext *c_ = nullptr;
    SwrContext *swr_ = nullptr;
    AVPacket *packet_ = av_packet_alloc();
    AVFrame *frame_ = av_frame_alloc();
    AVChannelLayout layout_{};
    int index_ = -1, rate_ = 0, format_ = -1, damaged_ = 0;
    int64_t skipTo_ = AV_NOPTS_VALUE;
    bool ok_ = false, ended_ = false;
    std::vector<float> samples_;
};
}  // namespace

// Returns tempo in beats per minute, how clear the beat is, loudness in LUFS, dynamics in dB, the middle of the spectrum in Hz and
// onsets per second. Null if there is nothing to hear or `stop` said so. endMs is 0 for the end of the file. The descriptor stays open.
extern "C" JNIEXPORT jfloatArray JNICALL Java_io_github_abdelrahmanmahmoud237_nourman_player_SoundAnalysis_measure(
    JNIEnv *env, jclass, jint fd, jstring name, jlong startMs, jlong endMs, jobject stop) {
    jmethodID ask = env->GetMethodID(env->GetObjectClass(stop), "getAsBoolean", "()Z");
    if (!ask) return nullptr;
    FdInput input(fd, from_java(env, name));
    if (!input.get()) return nullptr;
    Decoder decoder(input.get());
    auto listener = std::make_unique<Listener>();
    if (!decoder.ok() || !listener->ready()) return nullptr;

    double start = static_cast<double>(startMs) / 1000, end = endMs > 0 ? static_cast<double>(endMs) / 1000 : decoder.seconds();
    double length = end - start;
    std::vector<std::pair<double, double>> plan;
    if (length > kWhole) for (double share : kParts) plan.emplace_back(start + share * length, kPart);
    else plan.emplace_back(start, length > 0 ? length : 3 * kPart);

    auto deadline = std::chrono::steady_clock::now() + kPatience;
    bool late = false;
    for (auto [from, seconds] : plan) {
        if (late) break;
        if (from > 0) decoder.seek(from);
        listener->begin();
        auto left = static_cast<int64_t>(seconds * kRate), check = static_cast<int64_t>(0);
        while (left > 0 && !late) {
            const std::vector<float> &samples = decoder.next();
            if (samples.empty()) break;
            int count = static_cast<int>(std::min<int64_t>(left, static_cast<int64_t>(samples.size() / 2)));
            listener->hear(samples.data(), count);
            left -= count;
            check += count;
            if (check < kRate) continue;
            check = 0;
            bool stopped = env->CallBooleanMethod(stop, ask);
            if (env->ExceptionCheck() || stopped) return nullptr;
            late = std::chrono::steady_clock::now() > deadline;
        }
    }
    size_t tenths = 0;
    for (const Part &p : listener->parts) tenths += p.power.size();
    if (tenths < 10) return nullptr;
    Beat b = beat(listener->parts);
    float values[] = {static_cast<float>(b.tempo), static_cast<float>(b.clarity), static_cast<float>(loudness(listener->parts)),
                      static_cast<float>(dynamics(listener->parts)), static_cast<float>(listener->centroid()), static_cast<float>(onsets(listener->parts))};
    jfloatArray out = env->NewFloatArray(std::size(values));
    if (out) env->SetFloatArrayRegion(out, 0, std::size(values), values);
    return out;
}

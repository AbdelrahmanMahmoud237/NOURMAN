// SPDX-License-Identifier: GPL-3.0-or-later
// Opens a media file through a descriptor, because Android apps rarely get a path.
#pragma once
#include <sys/stat.h>
#include <unistd.h>

#include <cerrno>
#include <string>

extern "C" {
#include <libavformat/avformat.h>
}

/** The descriptor stays open and belongs to the caller. */
class FdInput {
public:
    FdInput(int fd, const std::string &name) : fd_(fd) {
        constexpr int kBuffer = 32 * 1024;
        lseek64(fd_, 0, SEEK_SET);
        AVFormatContext *f = avformat_alloc_context();
        auto *buffer = static_cast<unsigned char *>(av_malloc(kBuffer));
        io_ = f && buffer ? avio_alloc_context(buffer, kBuffer, 0, &fd_, read, nullptr, seek) : nullptr;
        if (!io_) {
            av_free(buffer);
            avformat_free_context(f);
            return;
        }
        f->pb = io_;
        // A failed open frees the context but not our reader.
        if (avformat_open_input(&f, name.c_str(), nullptr, nullptr) == 0) format_ = f;
    }
    ~FdInput() {
        if (format_) avformat_close_input(&format_);
        if (io_) av_freep(&io_->buffer);
        avio_context_free(&io_);
    }
    FdInput(const FdInput &) = delete;
    FdInput &operator=(const FdInput &) = delete;

    /** Null if FFmpeg does not know the file. */
    AVFormatContext *get() const { return format_; }

private:
    static int read(void *opaque, uint8_t *buf, int size) {
        ssize_t n;
        do n = ::read(*static_cast<int *>(opaque), buf, size); while (n < 0 && errno == EINTR);
        return n > 0 ? static_cast<int>(n) : n == 0 ? AVERROR_EOF : AVERROR(errno);
    }
    static int64_t seek(void *opaque, int64_t offset, int whence) {
        int fd = *static_cast<int *>(opaque);
        if (whence == AVSEEK_SIZE) {
            struct stat64 st {};
            return fstat64(fd, &st) == 0 ? st.st_size : AVERROR(errno);
        }
        off64_t r = lseek64(fd, offset, whence & ~AVSEEK_FORCE);
        return r < 0 ? AVERROR(errno) : r;
    }

    int fd_;
    AVIOContext *io_ = nullptr;
    AVFormatContext *format_ = nullptr;
};

#ifndef PERFETTOLAB_DESCRIPTOR_READER_H_
#define PERFETTOLAB_DESCRIPTOR_READER_H_

#include <cerrno>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <fcntl.h>
#include <string>
#include <sys/stat.h>
#include <sys/types.h>
#include <unistd.h>

// A dup is independently owned, while pread avoids changing the shared offset.
class DescriptorReader {
 public:
  using ReadAt = ssize_t (*)(int, void*, size_t, off_t);
  explicit DescriptorReader(ReadAt read_at = ::pread) : read_at_(read_at) {}
  ~DescriptorReader() { if (fd_ >= 0) ::close(fd_); }
  DescriptorReader(const DescriptorReader&) = delete;
  DescriptorReader& operator=(const DescriptorReader&) = delete;
  bool Open(int original, int64_t expected, std::string* error, int64_t limit = 2 * 1024 * 1024) {
    if (original < 0) { *error = "JNI: invalid descriptor"; return false; }
    if (limit != 2 * 1024 * 1024 && limit != 32 * 1024 * 1024 && limit != 120000000) { *error = "JNI: invalid trace size limit"; return false; }
    if (expected <= 0) { *error = "JNI: file size unavailable or empty"; return false; }
    if (expected > limit) { *error = "JNI: trace size " + std::to_string(expected) + " exceeds limit " + std::to_string(limit); return false; }
    do { fd_ = ::fcntl(original, F_DUPFD_CLOEXEC, 0); } while (fd_ < 0 && errno == EINTR);
    if (fd_ < 0) { *error = Error("Descriptor duplication failed", errno); return false; }
    struct stat st {};
    if (::fstat(fd_, &st) != 0) { *error = Error("Descriptor fstat failed", errno); return false; }
    if (!S_ISREG(st.st_mode)) { *error = "Descriptor is not a seekable regular file"; return false; }
    if (st.st_size != expected) { *error = "Trace size mismatch before reading: descriptor=" + std::to_string(st.st_size) + " expected=" + std::to_string(expected); return false; }
    int flags = ::fcntl(fd_, F_GETFL);
    if (flags < 0) { *error = Error("Descriptor flags failed", errno); return false; }
    if ((flags & O_ACCMODE) == O_WRONLY) { *error = "Descriptor is not readable"; return false; }
    expected_ = expected;
    return true;
  }
  // Returns one positive chunk, zero only at expected EOF, or -1 on error.
  ssize_t Read(void* data, size_t capacity, std::string* error) {
    if (offset_ == expected_) return 0;
    size_t remaining = static_cast<size_t>(expected_ - offset_);
    size_t requested = capacity < remaining ? capacity : remaining;
    ssize_t n;
    do { n = read_at_(fd_, data, requested, static_cast<off_t>(offset_)); } while (n < 0 && errno == EINTR);
    if (n < 0) { *error = Error("Trace read failed", errno); return -1; }
    if (n == 0) { *error = "Incomplete trace read: unexpected EOF"; return -1; }
    if (static_cast<size_t>(n) > requested) { *error = "Invalid trace read length"; return -1; }
    offset_ += n;
    return n;
  }
  bool Verify(std::string* error) const {
    struct stat st {};
    if (::fstat(fd_, &st) != 0) { *error = Error("Descriptor final fstat failed", errno); return false; }
    if (offset_ != expected_ || st.st_size != expected_) { *error = "Incomplete trace read or size changed"; return false; }
    return true;
  }
 private:
  static std::string Error(const char* context, int code) {
    char message[256]; std::snprintf(message, sizeof(message), "%s (errno=%d: %s)", context, code, std::strerror(code)); return message;
  }
  ReadAt read_at_;
  int fd_ = -1;
  int64_t expected_ = 0;
  int64_t offset_ = 0;
};
#endif

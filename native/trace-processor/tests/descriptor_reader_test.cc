#include "descriptor_reader.h"
#include <cassert>
#include <cstdlib>
#include <string>
#include <vector>

static int calls = 0;
static ssize_t interrupted_short(int fd, void* data, size_t size, off_t offset) {
  if (calls++ == 0) { errno = EINTR; return -1; }
  return ::pread(fd, data, size > 2 ? 2 : size, offset);
}
static ssize_t broken_read(int, void*, size_t, off_t) { errno = EIO; return -1; }

int main() {
  char path[] = "/tmp/perfettolab-fd-test-XXXXXX";
  int fd = ::mkstemp(path); assert(fd >= 0); ::unlink(path);
  assert(::write(fd, "abcdef", 6) == 6);
  assert(::lseek(fd, 4, SEEK_SET) == 4);
  std::string error;
  {
    DescriptorReader reader(interrupted_short); assert(reader.Open(fd, 6, &error));
    char out[6]; size_t offset=0;
    while (offset < sizeof(out)) { auto n=reader.Read(out+offset, sizeof(out)-offset, &error); assert(n > 0); offset += static_cast<size_t>(n); }
    assert(reader.Read(out, sizeof(out), &error) == 0); assert(reader.Verify(&error));
    assert(std::string(out, 6) == "abcdef"); assert(calls >= 4);
  }
  assert(::fcntl(fd, F_GETFD) != -1); assert(::lseek(fd, 0, SEEK_CUR) == 4);
  char original[6]; assert(::pread(fd, original, 6, 0) == 6); assert(std::string(original, 6) == "abcdef");
  { DescriptorReader invalid; assert(!invalid.Open(-1, 6, &error)); assert(error.find("invalid descriptor") != std::string::npos); }
  { DescriptorReader oversized; assert(!oversized.Open(fd, 2 * 1024 * 1024 + 1, &error)); assert(error.find("trace size") != std::string::npos); }
  { DescriptorReader changed; assert(!changed.Open(fd, 5, &error)); assert(error.find("size mismatch") != std::string::npos); }
  int pipefd[2]; assert(::pipe(pipefd) == 0);
  { DescriptorReader nonseekable; assert(!nonseekable.Open(pipefd[0], 6, &error)); assert(error.find("not a seekable regular file") != std::string::npos); }
  assert(::fcntl(pipefd[0], F_GETFD) != -1); ::close(pipefd[0]); ::close(pipefd[1]);
  { DescriptorReader failed(broken_read); assert(failed.Open(fd, 6, &error)); char out[6]; assert(failed.Read(out, 6, &error) < 0); assert(error.find("errno=5") != std::string::npos); }
  { DescriptorReader short_file; assert(short_file.Open(fd, 6, &error)); assert(::ftruncate(fd, 2) == 0); char out[6]; assert(short_file.Read(out, 6, &error) == 2); assert(short_file.Read(out, 6, &error) < 0); assert(error.find("unexpected EOF") != std::string::npos); }
  { DescriptorReader size_change; assert(size_change.Open(fd, 2, &error)); char out[2]; assert(size_change.Read(out,2,&error)==2); assert(::ftruncate(fd, 3)==0); assert(!size_change.Verify(&error)); assert(error.find("size changed")!=std::string::npos); }
  int closed=::dup(fd); assert(closed>=0); ::close(closed);
  { DescriptorReader invalid; assert(!invalid.Open(closed, 3, &error)); assert(error.find("duplication failed") != std::string::npos); }
  const int64_t synthetic=2LL*1024*1024, test_input=31000000, extraction=32LL*1024*1024;
  for (int64_t size : {synthetic,synthetic+1,test_input,extraction}) {
    assert(::ftruncate(fd,size)==0);
    { DescriptorReader reader; assert(reader.Open(fd,size,&error,extraction)); char byte; assert(reader.Read(&byte,1,&error)==1); }
    { DescriptorReader reader; assert(reader.Open(fd,size,&error,synthetic)==(size<=synthetic)); }
    assert(::fcntl(fd,F_GETFD)!=-1);
  }
  assert(::ftruncate(fd,test_input)==0);
  { DescriptorReader reader; assert(reader.Open(fd,test_input,&error,extraction)); std::vector<char> chunk(1024*1024); int64_t total=0; for (;;) { ssize_t n=reader.Read(chunk.data(),chunk.size(),&error); assert(n>=0); if(n==0) break; total+=n; } assert(total==test_input); assert(reader.Verify(&error)); }
  { DescriptorReader reader; assert(!reader.Open(fd,extraction+1,&error,extraction)); assert(error.find("exceeds limit")!=std::string::npos); }
  { DescriptorReader reader; assert(!reader.Open(fd,0,&error,extraction)); assert(error.find("unavailable")!=std::string::npos); }
  { DescriptorReader reader; assert(!reader.Open(fd,-1,&error,extraction)); }
  { DescriptorReader reader; assert(!reader.Open(fd,INT64_MAX,&error,extraction)); }
  { DescriptorReader reader; assert(!reader.Open(fd,1,&error,INT64_MAX)); }
  assert(::fcntl(fd, F_GETFD) != -1); ::close(fd);
  return 0;
}

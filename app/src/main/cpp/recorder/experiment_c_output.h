#ifndef PERFETTOLAB_C_OUTPUT_H
#define PERFETTOLAB_C_OUTPUT_H
/* Candidate fixed-size seekable sink for a future write_into_file recorder.
 * One sequential writer sharing the original open-file description. Nothing
 * here proves traced accepted the descriptor, finalized, or released it.
 */
#include <errno.h>
#include <fcntl.h>
#include <linux/memfd.h>
#include <sys/syscall.h>
#include <unistd.h>

/* Capacity is independent of the shared file position (valid bytes). */

static int c_output_create(off_t capacity) {
#ifdef __NR_memfd_create
    int fd = (int)syscall(__NR_memfd_create, "plab-c-stage", MFD_CLOEXEC | MFD_ALLOW_SEALING);
    if (fd < 0) return -1;
    if (ftruncate(fd, capacity) == 0
        && fcntl(fd, F_ADD_SEALS, F_SEAL_GROW | F_SEAL_SHRINK) == 0) return fd;
    int saved = errno;
    close(fd);
    errno = saved;
    return -1;
#else
    errno = ENOSYS;
    return -1;
#endif
}

/* Call only after independently establishing writer finalization/closure.
 * A seal is an immutability fence, not evidence of successful finalization.
 * Never infer length from st_size: the seekable object is pre-sized.
 */
static off_t c_output_seal_and_measure(int fd, off_t capacity) {
    int seals = fcntl(fd, F_GET_SEALS);
    if (seals < 0) return -1;
    if ((seals & (F_SEAL_GROW | F_SEAL_SHRINK)) != (F_SEAL_GROW | F_SEAL_SHRINK)) {
        errno = EINVAL;
        return -1;
    }
    if (fcntl(fd, F_ADD_SEALS, F_SEAL_WRITE | F_SEAL_SEAL) < 0) return -1;
    off_t used = lseek(fd, 0, SEEK_CUR);
    if (used <= 0 || used > capacity) {
        errno = EINVAL;
        return -1;
    }
    return used;
}
#endif

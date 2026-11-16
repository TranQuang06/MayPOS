/* Newlib file-descriptor operations are unsupported: USART2 is reserved for
 * the bill protocol, not a standard-input/output console.
 */
#include <errno.h>
#include <sys/types.h>

int _close(int file)
{
  (void)file;
  errno = EBADF;
  return -1;
}

int _read(int file, char *buffer, int length)
{
  (void)file;
  (void)buffer;
  (void)length;
  errno = EBADF;
  return -1;
}

int _write(int file, char *buffer, int length)
{
  (void)file;
  (void)buffer;
  (void)length;
  errno = EBADF;
  return -1;
}

off_t _lseek(int file, off_t offset, int whence)
{
  (void)file;
  (void)offset;
  (void)whence;
  errno = EBADF;
  return (off_t)-1;
}

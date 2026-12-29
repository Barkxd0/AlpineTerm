/* Alpine Terminal PTY relay: runs a command on a fresh pseudo-terminal and
 * multiplexes its master side over stdin/stdout frames. */
#define _GNU_SOURCE
#include <errno.h>
#include <fcntl.h>
#include <poll.h>
#include <signal.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/wait.h>
#include <unistd.h>

extern char **environ;

static int transfer(int fd, void *buffer, size_t count, int writing) {
    unsigned char *p = buffer;
    while (count) {
        ssize_t n = writing ? write(fd, p, count) : read(fd, p, count);
        if (n < 0 && errno == EINTR) continue;
        if (n == 0) errno = EPIPE;
        if (n <= 0) return -1;
        p += n;
        count -= n;
    }
    return 0;
}

static int set_size(int master, unsigned rows, unsigned cols) {
    struct winsize w;
    if (!rows || !cols) { errno = EINVAL; return -1; }
    w.ws_row = rows;
    w.ws_col = cols;
    w.ws_xpixel = 0;
    w.ws_ypixel = 0;
    return ioctl(master, TIOCSWINSZ, &w);
}

static int open_pty(int *master_out, int *slave_out) {
    const int flags = O_RDWR | O_NOCTTY | O_CLOEXEC;
    int master = open("/dev/ptmx", flags);
    if (master < 0) return -1;
    int lock = 0;
    if (ioctl(master, TIOCSPTLCK, &lock) < 0) { close(master); return -1; }
    unsigned index;
    if (ioctl(master, TIOCGPTN, &index) < 0) { close(master); return -1; }
    char path[64];
    snprintf(path, sizeof path, "/dev/pts/%u", index);
    int slave = open(path, flags);
    if (slave < 0) { close(master); return -1; }
    *master_out = master;
    *slave_out = slave;
    return 0;
}

int main(int argc, char **argv) {
    if (argc < 2) {
        dprintf(2, "alpterm: missing command\r\n");
        return 2;
    }

    uint8_t tag, size[4], len_bytes[2], data[8192];
    if (transfer(0, &tag, 1, 0) || tag != 'R' || transfer(0, size, 4, 0)) {
        dprintf(2, "alpterm: missing initial size frame\r\n");
        return 1;
    }

    int master, slave;
    if (open_pty(&master, &slave) < 0) {
        dprintf(2, "alpterm: open pty: %s\r\n", strerror(errno));
        return 1;
    }
    unsigned rows = size[0] * 256u + size[1];
    unsigned cols = size[2] * 256u + size[3];
    if (set_size(master, rows, cols) < 0) {
        dprintf(2, "alpterm: initial size: %s\r\n", strerror(errno));
        return 1;
    }

    pid_t pid = fork();
    if (pid < 0) {
        dprintf(2, "alpterm: fork: %s\r\n", strerror(errno));
        return 1;
    }
    if (pid == 0) {
        close(master);
        if (setsid() < 0) _exit(126);
        if (ioctl(slave, TIOCSCTTY, 0) < 0) _exit(126);
        for (int fd = 0; fd < 3; fd++) {
            if (dup2(slave, fd) < 0) _exit(126);
        }
        if (slave > 2) close(slave);
        execve(argv[1], &argv[1], environ);
        dprintf(2, "alpterm: exec %s: %s\r\n", argv[1], strerror(errno));
        _exit(127);
    }

    close(slave);
    signal(SIGPIPE, SIG_IGN);
    struct pollfd fds[] = {{0, POLLIN, 0}, {master, POLLIN, 0}};
    int exit_code = 0;
    for (;;) {
        int ready = poll(fds, 2, -1);
        if (ready < 0) {
            if (errno == EINTR) continue;
            break;
        }
        if (fds[1].revents & (POLLIN | POLLHUP | POLLERR)) {
            ssize_t n = read(master, data, sizeof data);
            if (n <= 0) break;
            if (transfer(1, data, (size_t) n, 1)) break;
        }
        if (fds[0].revents & (POLLIN | POLLHUP | POLLERR)) {
            if (transfer(0, &tag, 1, 0)) break;
            if (tag == 'K') {
                kill(pid, SIGTERM);
                break;
            }
            if (tag == 'R') {
                if (transfer(0, size, 4, 0)) break;
                set_size(master, size[0] * 256u + size[1], size[2] * 256u + size[3]);
                continue;
            }
            if (tag != 'D') break;
            if (transfer(0, len_bytes, 2, 0)) break;
            size_t len = (size_t) len_bytes[0] * 256u + len_bytes[1];
            if (len > sizeof data || transfer(0, data, len, 0)) break;
            if (transfer(master, data, len, 1)) break;
        }
    }

    kill(pid, SIGHUP);
    int status = 0;
    while (waitpid(pid, &status, 0) < 0 && errno == EINTR) {}
    if (WIFEXITED(status)) exit_code = WEXITSTATUS(status);
    else if (WIFSIGNALED(status)) {
        exit_code = 128 + WTERMSIG(status);
        dprintf(2, "\r\nPRoot terminated by signal %d (%s)\r\n",
                WTERMSIG(status), strsignal(WTERMSIG(status)));
    }
    close(master);
    return exit_code;
}

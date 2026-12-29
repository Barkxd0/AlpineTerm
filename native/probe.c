#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#include <sys/wait.h>
#include <signal.h>

static long raw(long nr, long a, long b, long c, long d, long e) {
    register long x8 __asm__("x8") = nr;
    register long x0 __asm__("x0") = a;
    register long x1 __asm__("x1") = b;
    register long x2 __asm__("x2") = c;
    register long x3 __asm__("x3") = d;
    register long x4 __asm__("x4") = e;
    __asm__ volatile("svc #0" : "+r"(x0) : "r"(x8), "r"(x1), "r"(x2), "r"(x3), "r"(x4) : "memory");
    return x0;
}

static void say(const char *s) {
    raw(64, 1, (long) s, strlen(s), 0, 0);
}

static void run(long nr, long a, long b, long c, long d, long e) {
    pid_t pid = fork();
    if (pid == 0) {
        long r = raw(nr, a, b, c, d, e);
        char buf[128];
        int n = snprintf(buf, sizeof buf, "nr %ld ret %ld\n", nr, r);
        raw(64, 1, (long) buf, n, 0, 0);
        raw(94, 0, 0, 0, 0, 0);
        for (;;) {}
    }
    int st = 0;
    waitpid(pid, &st, 0);
    char buf[128];
    int n;
    if (WIFSIGNALED(st)) n = snprintf(buf, sizeof buf, "nr %ld KILLED sig %d\n", nr, WTERMSIG(st));
    else n = snprintf(buf, sizeof buf, "nr %ld exited %d\n", nr, WEXITSTATUS(st));
    raw(64, 1, (long) buf, n, 0, 0);
}

int main(void) {
    static char buf[4096] __attribute__((aligned(4096)));
    say("probe start\n");
    run(96, 0, 0, 0, 0, 0);                       /* set_tid_address */
    run(99, 0, 0, 0, 0, 0);                       /* set_robust_list */
    run(293, 0, 0, 0, 0, 0);                      /* rseq */
    run(261, 0, 7, 0, 0, 0);                      /* prlimit64 */
    run(78, -100, (long) "/proc/self/exe", (long) buf, 64, 0); /* readlinkat */
    run(278, (long) buf, 1, 0, 0, 0);             /* getrandom */
    run(226, (long) buf, 4096, 0, 0, 0);          /* mprotect */
    run(172, 0, 0, 0, 0, 0);                      /* getpid */
    run(167, 3, 0, 0, 0, 0);                      /* prctl GET_DUMPABLE */
    run(48, -100, (long) "/system/bin/sh", 0, 0, 0); /* faccessat */
    run(56, -100, (long) "/system/bin/sh", 0, 0, 0); /* openat */
    run(117, 0, 0, 0, 0, 0);                      /* ptrace */
    run(220, 0, 0, 0, 0, 0);                      /* clone invalid */
    run(160, (long) buf, 0, 0, 0, 0);             /* uname */
    say("probe done\n");
    return 0;
}

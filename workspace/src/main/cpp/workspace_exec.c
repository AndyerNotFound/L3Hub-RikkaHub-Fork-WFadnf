/*
 * workspace_exec: 工作区命令的启动闸门。
 *
 * 由 Kotlin 侧以
 *   libworkspace_exec.so --deny-network <proot 路径> <proot 参数...>
 * 拉起, 自身只做一件事: 在 exec proot 之前把「这个进程树不许联网」写进内核,
 * 然后用 execv 把自己换成 proot —— 不 fork, 因此 pid、$PPID、ptrace 关系
 * (terminateProot 依赖的 TracerPid) 全部保持原样。
 *
 * 为什么不是 DNS 或命令名黑名单: PRoot 里是假 root, /etc 可写, 改回 resolv.conf
 * 或直接连 IP 都能绕过; Android 侧没有可用的 network namespace。seccomp 过滤器
 * 装在 exec 之前, 会被 proot 及其所有 tracee 继承, 且内核在 ptrace 之前先跑过滤器,
 * 所以 PRoot 的路径翻译不会把它漏掉。
 *
 * 只拦 socket() 的创建, 并放行 AF_UNIX: PRoot 自身的进程间通信、X11、D-Bus、
 * agent 类本地 IPC 都要靠它。io_uring 的 socket 操作不走 socket() 系统调用号,
 * 必须单独拒绝, 否则等于没拦。
 *
 * 失败即拒绝启动 (fail closed): 装了却不确定生效, 比直接报错更危险。
 */
#include <errno.h>
#include <linux/audit.h>
#include <linux/filter.h>
#include <linux/seccomp.h>
#include <stddef.h>
#include <string.h>
#include <sys/prctl.h>
#include <sys/socket.h>
#include <sys/syscall.h>
#include <unistd.h>

#if defined(__aarch64__)
#define WORKSPACE_AUDIT_ARCH AUDIT_ARCH_AARCH64
#elif defined(__x86_64__)
#define WORKSPACE_AUDIT_ARCH AUDIT_ARCH_X86_64
#else
#error "workspace_exec: only arm64-v8a and x86_64 are supported"
#endif

#ifndef __NR_socket
#error "workspace_exec: __NR_socket is unavailable on this ABI"
#endif

#ifndef AF_UNIX
#define AF_UNIX 1
#endif

/* io_uring_setup / pidfd_getfd 在较老的 NDK 头文件里可能没有定义 */
#ifndef __NR_io_uring_setup
#define __NR_io_uring_setup 425
#endif
#ifndef __NR_pidfd_getfd
#define __NR_pidfd_getfd 438
#endif

/* 过滤器里放行之外的返回值: EACCES 比 EPERM 更像「策略拒绝」, 也便于在日志里认出来 */
#define WORKSPACE_DENY (SECCOMP_RET_ERRNO | (EACCES & SECCOMP_RET_DATA))

#ifndef SECCOMP_RET_KILL_PROCESS
#define SECCOMP_RET_KILL_PROCESS 0x80000000U
#endif

#define DENY_NETWORK_FLAG "--deny-network"

/* 用法错误: 参数不符合约定, 不能猜, 否则会退化成「没装过滤器却跑了命令」 */
#define EXIT_USAGE 2
/* 过滤器装不上或自检失败 */
#define EXIT_FILTER 126
/* exec 目标失败 */
#define EXIT_EXEC 127

static void report(const char *message) {
    size_t length = strlen(message);
    ssize_t ignored = write(STDERR_FILENO, message, length);
    (void) ignored;
}

static int install_network_filter(void) {
    /*
     * 指令布局 (索引即偏移, 改动时请一并重算 jt/jf):
     *   0  LD  arch
     *   1  JEQ 本机 ABI 架构        -> 3, 否则 2
     *   2  RET KILL_PROCESS
     *   3  LD  nr
     *   4  JGE 0x40000000 (x32 区间) -> 5, 否则 6
     *   5  RET KILL_PROCESS
     *   6  JEQ io_uring_setup        -> 7, 否则 8
     *   7  RET DENY
     *   8  JEQ pidfd_getfd           -> 9, 否则 10
     *   9  RET DENY
     *  10  JEQ socket                -> 11, 否则 15
     *  11  LD  args[0]
     *  12  JEQ AF_UNIX               -> 14, 否则 13
     *  13  RET DENY
     *  14  RET ALLOW
     *  15  RET ALLOW
     */
    struct sock_filter filter[] = {
            BPF_STMT(BPF_LD | BPF_W | BPF_ABS, offsetof(struct seccomp_data, arch)),
            BPF_JUMP(BPF_JMP | BPF_JEQ | BPF_K, WORKSPACE_AUDIT_ARCH, 1, 0),
            BPF_STMT(BPF_RET | BPF_K, SECCOMP_RET_KILL_PROCESS),

            BPF_STMT(BPF_LD | BPF_W | BPF_ABS, offsetof(struct seccomp_data, nr)),
            BPF_JUMP(BPF_JMP | BPF_JGE | BPF_K, 0x40000000U, 0, 1),
            BPF_STMT(BPF_RET | BPF_K, SECCOMP_RET_KILL_PROCESS),

            BPF_JUMP(BPF_JMP | BPF_JEQ | BPF_K, __NR_io_uring_setup, 0, 1),
            BPF_STMT(BPF_RET | BPF_K, WORKSPACE_DENY),
            BPF_JUMP(BPF_JMP | BPF_JEQ | BPF_K, __NR_pidfd_getfd, 0, 1),
            BPF_STMT(BPF_RET | BPF_K, WORKSPACE_DENY),

            BPF_JUMP(BPF_JMP | BPF_JEQ | BPF_K, __NR_socket, 0, 4),
            BPF_STMT(BPF_LD | BPF_W | BPF_ABS, offsetof(struct seccomp_data, args[0])),
            BPF_JUMP(BPF_JMP | BPF_JEQ | BPF_K, AF_UNIX, 1, 0),
            BPF_STMT(BPF_RET | BPF_K, WORKSPACE_DENY),
            BPF_STMT(BPF_RET | BPF_K, SECCOMP_RET_ALLOW),
            BPF_STMT(BPF_RET | BPF_K, SECCOMP_RET_ALLOW),
    };
    struct sock_fprog program = {
            .len = (unsigned short) (sizeof(filter) / sizeof(filter[0])),
            .filter = filter,
    };

    /* no_new_privs 是安装无特权过滤器的前提; 顺带让 rootfs 里的 setuid 程序也拿不到额外权限 */
    if (prctl(PR_SET_NO_NEW_PRIVS, 1, 0, 0, 0) != 0) return -1;
    if (prctl(PR_SET_SECCOMP, SECCOMP_MODE_FILTER, (unsigned long) &program) != 0) return -1;
    return 0;
}

/**
 * 装完过滤器后双向自检: 联网必须失败、本地 IPC 必须可用。
 * prctl 返回 0 不等于过滤器真的在生效 (叠加顺序、内核差异都可能让结果出乎意料),
 * 这一段把「以为隔离了其实没有」变成启动时的显式失败。
 */
static int verify_network_filter(void) {
    int fd = socket(AF_INET, SOCK_STREAM, 0);
    if (fd >= 0) {
        close(fd);
        return -1;
    }
    if (errno != EACCES) return -1;

    fd = socket(AF_UNIX, SOCK_STREAM, 0);
    if (fd < 0) return -1;
    close(fd);
    return 0;
}

int main(int argc, char **argv) {
    if (argc < 3 || strcmp(argv[1], DENY_NETWORK_FLAG) != 0 || argv[2][0] != '/') {
        report("workspace_exec: usage: libworkspace_exec.so " DENY_NETWORK_FLAG " <absolute executable> [args...]\n");
        return EXIT_USAGE;
    }

    if (install_network_filter() != 0 || verify_network_filter() != 0) {
        report("workspace_exec: cannot enforce network isolation on this device; refusing to start.\n"
               "workspace_exec: turn \"allow workspace network\" back on for this workspace, or report the kernel.\n");
        return EXIT_FILTER;
    }

    /* argv[2] 是目标可执行文件, 之后都是它的参数; 换掉进程后 proot 就是这条命令本身 */
    char **target_argv = &argv[2];
    execv(target_argv[0], target_argv);

    report("workspace_exec: cannot execute the workspace shell.\n");
    return EXIT_EXEC;
}

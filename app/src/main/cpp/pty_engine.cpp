#include <jni.h>
#include <android/log.h>

#include <cerrno>
#include <csignal>
#include <cstdlib>
#include <cstring>
#include <fcntl.h>
#include <poll.h>
#include <string>
#include <sys/ioctl.h>
#include <sys/types.h>
#include <sys/utsname.h>
#include <sys/wait.h>
#include <termios.h>
#include <unistd.h>
#include <vector>

#define LOG_TAG "LinuxCorePTY"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

std::vector<std::string> jstringArrayToVector(JNIEnv* env, jobjectArray array) {
    std::vector<std::string> out;
    if (array == nullptr) return out;
    const jsize count = env->GetArrayLength(array);
    out.reserve(static_cast<size_t>(count));
    for (jsize i = 0; i < count; ++i) {
        auto item = static_cast<jstring>(env->GetObjectArrayElement(array, i));
        if (item != nullptr) {
            const char* chars = env->GetStringUTFChars(item, nullptr);
            if (chars != nullptr) {
                out.emplace_back(chars);
                env->ReleaseStringUTFChars(item, chars);
            }
            env->DeleteLocalRef(item);
        }
    }
    return out;
}

int openMasterPty(std::string& slavePathOut) {
    int masterFd = open("/dev/ptmx", O_RDWR | O_CLOEXEC);
    if (masterFd < 0) {
        LOGE("open(/dev/ptmx) failed: %s", strerror(errno));
        return -1;
    }

    if (grantpt(masterFd) != 0) {
        LOGE("grantpt() failed: %s", strerror(errno));
        close(masterFd);
        return -1;
    }

    if (unlockpt(masterFd) != 0) {
        LOGE("unlockpt() failed: %s", strerror(errno));
        close(masterFd);
        return -1;
    }

    char slaveNameBuf[128] = {0};
    if (ptsname_r(masterFd, slaveNameBuf, sizeof(slaveNameBuf)) != 0) {
        LOGE("ptsname_r() failed: %s", strerror(errno));
        close(masterFd);
        return -1;
    }

    slavePathOut = slaveNameBuf;
    return masterFd;
}

} // namespace

extern "C" JNIEXPORT jstring JNICALL
Java_com_example_linux_nativebridge_NativePtyBridge_nativeKernelRelease(
    JNIEnv* env,
    jobject /* thiz */
) {
    struct utsname info {};
    if (uname(&info) == 0) {
        return env->NewStringUTF(info.release);
    }
    return env->NewStringUTF("Linux");
}

/**
 * Forks a child process attached to a real POSIX PTY with TIOCSWINSZ configured.
 * Returns jintArray { masterFd, childPid } on success, or { -1, -errno } on failure.
 */
extern "C" JNIEXPORT jintArray JNICALL
Java_com_example_linux_nativebridge_NativePtyBridge_nativeCreatePtySession(
    JNIEnv* env,
    jobject /* thiz */,
    jstring jCmd,
    jobjectArray jArgs,
    jobjectArray jEnvVars,
    jstring jCwd,
    jint rows,
    jint cols
) {
    jintArray result = env->NewIntArray(2);
    jint pair[2] = {-1, -1};

    if (jCmd == nullptr) {
        env->SetIntArrayRegion(result, 0, 2, pair);
        return result;
    }

    const char* cmdChars = env->GetStringUTFChars(jCmd, nullptr);
    std::string cmd = cmdChars ? cmdChars : "/system/bin/sh";
    if (cmdChars) env->ReleaseStringUTFChars(jCmd, cmdChars);

    std::string cwd = "/";
    if (jCwd != nullptr) {
        const char* cwdChars = env->GetStringUTFChars(jCwd, nullptr);
        if (cwdChars) {
            cwd = cwdChars;
            env->ReleaseStringUTFChars(jCwd, cwdChars);
        }
    }

    std::vector<std::string> args = jstringArrayToVector(env, jArgs);
    std::vector<std::string> envVars = jstringArrayToVector(env, jEnvVars);

    std::string slavePath;
    int masterFd = openMasterPty(slavePath);
    if (masterFd < 0) {
        pair[1] = -errno;
        env->SetIntArrayRegion(result, 0, 2, pair);
        return result;
    }

    struct winsize ws {};
    ws.ws_row = static_cast<unsigned short>(rows > 0 ? rows : 24);
    ws.ws_col = static_cast<unsigned short>(cols > 0 ? cols : 80);
    ws.ws_xpixel = 0;
    ws.ws_ypixel = 0;
    ioctl(masterFd, TIOCSWINSZ, &ws);

    // Prepare argv and envp arrays before fork (async-signal-safe child path)
    std::vector<char*> argvPtrs;
    argvPtrs.reserve(args.size() + 2);
    argvPtrs.push_back(const_cast<char*>(cmd.c_str()));
    for (auto& a : args) {
        argvPtrs.push_back(const_cast<char*>(a.c_str()));
    }
    argvPtrs.push_back(nullptr);

    std::vector<char*> envPtrs;
    envPtrs.reserve(envVars.size() + 1);
    for (auto& e : envVars) {
        envPtrs.push_back(const_cast<char*>(e.c_str()));
    }
    envPtrs.push_back(nullptr);

    pid_t pid = fork();
    if (pid < 0) {
        LOGE("fork() failed: %s", strerror(errno));
        int err = errno;
        close(masterFd);
        pair[1] = -err;
        env->SetIntArrayRegion(result, 0, 2, pair);
        return result;
    }

    if (pid == 0) {
        // Child process
        close(masterFd);

        if (setsid() < 0) {
            _exit(126);
        }

        int slaveFd = open(slavePath.c_str(), O_RDWR);
        if (slaveFd < 0) {
            _exit(126);
        }

        ioctl(slaveFd, TIOCSCTTY, 0);
        ioctl(slaveFd, TIOCSWINSZ, &ws);

        // Configure UTF-8 & canonical echo defaults for xterm-256color
        struct termios tio {};
        if (tcgetattr(slaveFd, &tio) == 0) {
            tio.c_iflag |= IUTF8;
            tio.c_lflag |= (ICANON | ECHO | ECHOE | ECHOK | ISIG);
            tcsetattr(slaveFd, TCSANOW, &tio);
        }

        dup2(slaveFd, STDIN_FILENO);
        dup2(slaveFd, STDOUT_FILENO);
        dup2(slaveFd, STDERR_FILENO);
        if (slaveFd > STDERR_FILENO) {
            close(slaveFd);
        }

        // Restore default signal dispositions in child
        signal(SIGINT, SIG_DFL);
        signal(SIGQUIT, SIG_DFL);
        signal(SIGTSTP, SIG_DFL);
        signal(SIGCHLD, SIG_DFL);
        signal(SIGPIPE, SIG_DFL);

        if (!cwd.empty()) {
            (void) chdir(cwd.c_str());
        }

        if (!envVars.empty()) {
            execve(cmd.c_str(), argvPtrs.data(), envPtrs.data());
        } else {
            execvp(cmd.c_str(), argvPtrs.data());
        }
        _exit(127);
    }

    // Parent process: set master FD non-blocking for responsive poll() reads
    int flags = fcntl(masterFd, F_GETFL, 0);
    if (flags >= 0) {
        fcntl(masterFd, F_SETFL, flags | O_NONBLOCK);
    }

    LOGI("Started PTY session pid=%d masterFd=%d (%dx%d)", pid, masterFd, cols, rows);
    pair[0] = masterFd;
    pair[1] = static_cast<jint>(pid);
    env->SetIntArrayRegion(result, 0, 2, pair);
    return result;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_example_linux_nativebridge_NativePtyBridge_nativeResizePty(
    JNIEnv* /* env */,
    jobject /* thiz */,
    jint masterFd,
    jint rows,
    jint cols,
    jint pid
) {
    if (masterFd < 0) return -1;
    struct winsize ws {};
    ws.ws_row = static_cast<unsigned short>(rows > 0 ? rows : 24);
    ws.ws_col = static_cast<unsigned short>(cols > 0 ? cols : 80);
    ws.ws_xpixel = 0;
    ws.ws_ypixel = 0;
    int rc = ioctl(masterFd, TIOCSWINSZ, &ws);
    if (rc == 0 && pid > 0) {
        kill(-pid, SIGWINCH);
    }
    return rc;
}

/**
 * Polls masterFd up to timeoutMs and reads available bytes into buffer.
 * Returns >0 bytes read, 0 on timeout, -1 on EOF/HUP/error.
 */
extern "C" JNIEXPORT jint JNICALL
Java_com_example_linux_nativebridge_NativePtyBridge_nativeReadPty(
    JNIEnv* env,
    jobject /* thiz */,
    jint masterFd,
    jbyteArray jBuffer,
    jint timeoutMs
) {
    if (masterFd < 0 || jBuffer == nullptr) return -1;
    const jsize cap = env->GetArrayLength(jBuffer);
    if (cap <= 0) return 0;

    struct pollfd pfd {};
    pfd.fd = masterFd;
    pfd.events = POLLIN;
    int ready = poll(&pfd, 1, timeoutMs);
    if (ready == 0) return 0; // timeout
    if (ready < 0) {
        return (errno == EINTR) ? 0 : -1;
    }

    if ((pfd.revents & POLLIN) != 0) {
        jbyte stackBuf[32768];
        const size_t readCap = (static_cast<size_t>(cap) < sizeof(stackBuf))
            ? static_cast<size_t>(cap)
            : sizeof(stackBuf);
        ssize_t n = read(masterFd, stackBuf, readCap);
        if (n > 0) {
            env->SetByteArrayRegion(jBuffer, 0, static_cast<jsize>(n), stackBuf);
            return static_cast<jint>(n);
        }
        if (n == 0) return -1;
        return (errno == EAGAIN || errno == EWOULDBLOCK || errno == EINTR) ? 0 : -1;
    }

    if ((pfd.revents & (POLLHUP | POLLERR | POLLNVAL)) != 0) {
        return -1;
    }
    return 0;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_example_linux_nativebridge_NativePtyBridge_nativeWritePty(
    JNIEnv* env,
    jobject /* thiz */,
    jint masterFd,
    jbyteArray jData,
    jint length
) {
    if (masterFd < 0 || jData == nullptr || length <= 0) return -1;
    const jsize arrLen = env->GetArrayLength(jData);
    const jsize toWrite = (length < arrLen) ? length : arrLen;

    jbyte* bytes = env->GetByteArrayElements(jData, nullptr);
    if (bytes == nullptr) return -1;

    ssize_t written = write(masterFd, bytes, static_cast<size_t>(toWrite));
    env->ReleaseByteArrayElements(jData, bytes, JNI_ABORT);
    return static_cast<jint>(written);
}

extern "C" JNIEXPORT jint JNICALL
Java_com_example_linux_nativebridge_NativePtyBridge_nativeSendSignal(
    JNIEnv* /* env */,
    jobject /* thiz */,
    jint pid,
    jint sig
) {
    if (pid <= 0) return -1;
    // Signal the child's entire process group first; fall back to direct pid.
    int rc = kill(-pid, sig);
    if (rc != 0) {
        rc = kill(pid, sig);
    }
    return rc;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_example_linux_nativebridge_NativePtyBridge_nativeWaitPid(
    JNIEnv* /* env */,
    jobject /* thiz */,
    jint pid,
    jboolean noHang
) {
    if (pid <= 0) return -1;
    int status = 0;
    pid_t res = waitpid(pid, &status, noHang ? WNOHANG : 0);
    if (res <= 0) return -1;
    if (WIFEXITED(status)) return WEXITSTATUS(status);
    if (WIFSIGNALED(status)) return 128 + WTERMSIG(status);
    return 0;
}

extern "C" JNIEXPORT void JNICALL
Java_com_example_linux_nativebridge_NativePtyBridge_nativeCloseFd(
    JNIEnv* /* env */,
    jobject /* thiz */,
    jint fd
) {
    if (fd >= 0) {
        close(fd);
    }
}

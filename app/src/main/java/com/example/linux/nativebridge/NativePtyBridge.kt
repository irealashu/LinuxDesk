package com.example.linux.nativebridge

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Signal constants matching Linux POSIX signal numbers on ARM64 / x86_64.
 */
object PosixSignals {
    const val SIGHUP = 1
    const val SIGINT = 2
    const val SIGQUIT = 3
    const val SIGKILL = 9
    const val SIGTERM = 15
    const val SIGWINCH = 28
}

/**
 * JNI bridge to liblinuxcore_pty.so (compiled from app/src/main/cpp/pty_engine.cpp).
 * Gracefully degrades to JVM Process PTY fallback when NDK toolchain is absent.
 */
object NativePtyBridge {

    val isNativeLoaded: Boolean = runCatching {
        System.loadLibrary("linuxcore_pty")
        true
    }.getOrDefault(false)

    external fun nativeKernelRelease(): String

    external fun nativeCreatePtySession(
        cmd: String,
        args: Array<String>,
        envVars: Array<String>,
        cwd: String,
        rows: Int,
        cols: Int
    ): IntArray

    external fun nativeResizePty(masterFd: Int, rows: Int, cols: Int, pid: Int): Int

    external fun nativeReadPty(masterFd: Int, buffer: ByteArray, timeoutMs: Int): Int

    external fun nativeWritePty(masterFd: Int, data: ByteArray, length: Int): Int

    external fun nativeSendSignal(pid: Int, signal: Int): Int

    external fun nativeWaitPid(pid: Int, noHang: Boolean): Int

    external fun nativeCloseFd(fd: Int)

    fun queryKernelRelease(): String {
        return if (isNativeLoaded) {
            runCatching { nativeKernelRelease() }.getOrElse { fallbackKernelRelease() }
        } else {
            fallbackKernelRelease()
        }
    }

    private fun fallbackKernelRelease(): String {
        val osVersion = System.getProperty("os.version")
        if (!osVersion.isNullOrBlank()) return osVersion
        return runCatching {
            File("/proc/sys/kernel/osrelease").readText().trim()
        }.getOrElse { "Linux" }
    }
}

/**
 * Unified interactive Linux PTY Session backed either by real C++17 openpty/forkpty
 * or by a live ProcessBuilder stream session if the native library is not built in.
 */
interface InteractivePtySession {
    val pid: Int
    val isNativePty: Boolean
    val isAlive: Boolean
    fun outputStream(): Flow<ByteArray>
    fun write(data: ByteArray): Boolean
    fun writeText(text: String): Boolean = write(text.toByteArray(Charsets.UTF_8))
    fun resize(rows: Int, cols: Int)
    fun sendInterrupt()
    fun terminate()
}

class NativeFdPtySession(
    private val masterFd: Int,
    override val pid: Int
) : InteractivePtySession {

    private val closed = AtomicBoolean(false)
    private val exited = AtomicBoolean(false)

    override val isNativePty: Boolean = true

    override val isAlive: Boolean
        get() {
            if (closed.get() || exited.get()) return false
            val rc = NativePtyBridge.nativeWaitPid(pid, noHang = true)
            if (rc != -1) {
                exited.set(true)
                return false
            }
            return true
        }

    override fun outputStream(): Flow<ByteArray> = flow {
        val buffer = ByteArray(32768)
        while (currentCoroutineContext().isActive && !closed.get()) {
            val readCount = NativePtyBridge.nativeReadPty(masterFd, buffer, timeoutMs = 100)
            if (readCount > 0) {
                emit(buffer.copyOf(readCount))
            } else if (readCount < 0) {
                break
            }
        }
    }.flowOn(Dispatchers.IO)

    override fun write(data: ByteArray): Boolean {
        if (closed.get() || data.isEmpty()) return false
        return NativePtyBridge.nativeWritePty(masterFd, data, data.size) > 0
    }

    override fun resize(rows: Int, cols: Int) {
        if (!closed.get()) {
            NativePtyBridge.nativeResizePty(masterFd, rows, cols, pid)
        }
    }

    override fun sendInterrupt() {
        if (!closed.get()) {
            // Send ETX (^C) to PTY line discipline so cooked mode delivers SIGINT and raw TUI apps receive ^C
            val sent = write(byteArrayOf(0x03))
            if (!sent) {
                NativePtyBridge.nativeSendSignal(pid, PosixSignals.SIGINT)
            }
        }
    }

    override fun terminate() {
        if (closed.compareAndSet(false, true)) {
            if (!exited.get()) {
                NativePtyBridge.nativeSendSignal(pid, PosixSignals.SIGTERM)
                val reaped = NativePtyBridge.nativeWaitPid(pid, noHang = true)
                if (reaped != -1) {
                    exited.set(true)
                } else {
                    NativePtyBridge.nativeSendSignal(pid, PosixSignals.SIGKILL)
                    NativePtyBridge.nativeWaitPid(pid, noHang = true)
                    exited.set(true)
                }
            }
            NativePtyBridge.nativeCloseFd(masterFd)
        }
    }
}

class ProcessFallbackPtySession(
    private val process: Process
) : InteractivePtySession {

    private val closed = AtomicBoolean(false)
    private val stdin: OutputStream = process.outputStream
    private val stdout: InputStream = process.inputStream

    override val pid: Int = -1
    override val isNativePty: Boolean = false
    override val isAlive: Boolean
        get() = !closed.get() && runCatching { process.isAlive }.getOrDefault(false)

    override fun outputStream(): Flow<ByteArray> = flow {
        val buffer = ByteArray(32768)
        while (currentCoroutineContext().isActive && !closed.get()) {
            val count = runCatching { stdout.read(buffer) }.getOrDefault(-1)
            if (count > 0) {
                emit(buffer.copyOf(count))
            } else {
                break
            }
        }
    }.flowOn(Dispatchers.IO)

    override fun write(data: ByteArray): Boolean {
        if (closed.get()) return false
        return runCatching {
            stdin.write(data)
            stdin.flush()
            true
        }.getOrDefault(false)
    }

    override fun resize(rows: Int, cols: Int) {
        // Non-PTY pipe streams cannot receive TIOCSWINSZ; do not inject text into stdin
        // as it would corrupt interactive commands or running programs.
    }

    override fun sendInterrupt() {
        write(byteArrayOf(0x03))
    }

    override fun terminate() {
        if (closed.compareAndSet(false, true)) {
            runCatching { stdin.close() }
            runCatching {
                process.destroy()
                val exited = process.waitFor(300L, java.util.concurrent.TimeUnit.MILLISECONDS)
                if (!exited) {
                    process.destroyForcibly()
                }
            }.onFailure {
                runCatching { process.destroyForcibly() }
            }
        }
    }
}

object PtySessionFactory {
    fun spawn(
        command: String,
        args: List<String>,
        env: Map<String, String>,
        workingDir: File,
        rows: Int = 28,
        cols: Int = 80
    ): Result<InteractivePtySession> {
        val envPairs = env.entries.map { "${it.key}=${it.value}" }

        if (NativePtyBridge.isNativeLoaded) {
            val created = NativePtyBridge.nativeCreatePtySession(
                cmd = command,
                args = args.toTypedArray(),
                envVars = envPairs.toTypedArray(),
                cwd = workingDir.absolutePath,
                rows = rows,
                cols = cols
            )
            if (created.size == 2 && created[0] >= 0 && created[1] > 0) {
                return Result.success(NativeFdPtySession(created[0], created[1]))
            }
        }

        // Seamless JVM Process fallback when liblinuxcore_pty.so is not present
        return runCatching {
            val pb = ProcessBuilder(listOf(command) + args)
            pb.directory(workingDir)
            pb.redirectErrorStream(true)
            val procEnv = pb.environment()
            // Avoid leaking Android host LD_PRELOAD/LD_LIBRARY_PATH into PRoot or Linux guest binaries
            if (!env.containsKey("LD_PRELOAD")) {
                procEnv.remove("LD_PRELOAD")
            }
            if (!env.containsKey("LD_LIBRARY_PATH")) {
                procEnv.remove("LD_LIBRARY_PATH")
            }
            env.forEach { (k, v) -> procEnv[k] = v }
            ProcessFallbackPtySession(pb.start())
        }
    }
}

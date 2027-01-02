package net.ryuya_dev.profiletools

import android.os.SystemClock
import java.io.File
import java.io.IOException
import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/** ジョブの停止と、起動待ちを含む一回のコマンドの中断を連動させる。 */
internal class CommandCancellation {
    private val stopped = AtomicBoolean()
    private val current = AtomicReference<FutureTask<*>?>()
    val isStopped get() = stopped.get()

    fun stop() {
        stopped.set(true)
        current.get()?.cancel(true)
    }

    fun attach(task: FutureTask<*>) {
        current.set(task)
        if (isStopped) task.cancel(true)
    }

    fun detach(task: FutureTask<*>) {
        current.compareAndSet(task, null)
    }
}

internal object RootCommand {
    private val processes = Executors.newCachedThreadPool()

    fun execute(app: ProfileToolsApp, action: String, deadlineMs: Long, cancellation: CommandCancellation): ProfileState.Result {
        val deadlineNanos = TimeUnit.MILLISECONDS.toNanos(deadlineMs)
        fun remaining() = deadlineNanos - SystemClock.elapsedRealtimeNanos()
        fun failed(code: String) = ProfileState.Result(emptyMap(), code)
        if (cancellation.isStopped) return failed("cancelled")
        if (remaining() <= 0) return failed("timeout")

        val activeProcess = AtomicReference<Process?>()
        val outputFile = AtomicReference<File?>()
        val completed = AtomicBoolean()
        fun timeout(): ProfileState.Result {
            if (action != "status" && !completed.get()) {
                // 操作完了後のレポート待ちで期限を迎えたときも、復元要求の解除は確定させる。
                val markerFound = runCatching {
                    outputFile.get()?.useLines { lines -> lines.any { it == "operation_done=true" } }
                }.getOrNull()
                if (markerFound == true) completed.set(true)
            }
            return if (completed.get()) ProfileState.Result(emptyMap(), reportError = "timeout") else failed("timeout")
        }

        // パイプの書き込み待ちを避け、起動前に標準入力を用意する。起動が遅れても期限後は直ちに終了する。
        val task = FutureTask<ProfileState.Result> {
            val input = File.createTempFile("profile-input-", ".sh", app.cacheDir)
            try {
                val output = File.createTempFile("profile-result-", ".txt", app.cacheDir)
                outputFile.set(output)
                try {
                    app.assets.open("profiles.sh").use { source ->
                        input.outputStream().use { source.copyTo(it) }
                    }
                    val directory = File(app.filesDir, "restore").absolutePath.replace("'", "'\\''")
                    val builder = ProcessBuilder("su", "-c", "/system/bin/sh -s -- $action '$directory'")
                        .redirectInput(input).redirectErrorStream(true).redirectOutput(output)
                    if (cancellation.isStopped || Thread.currentThread().isInterrupted) return@FutureTask failed("cancelled")
                    if (remaining() <= 0) return@FutureTask failed("timeout")
                    val process = builder.start()
                    activeProcess.set(process)
                    try {
                        val left = remaining()
                        if (cancellation.isStopped) return@FutureTask failed("cancelled")
                        if (left <= 0 || !process.waitFor(left, TimeUnit.NANOSECONDS)) {
                            process.destroyForcibly()
                            return@FutureTask timeout()
                        }
                        val lines = output.readLines()
                        if (action != "status" && "operation_done=true" in lines) completed.set(true)
                        parse(action, process.exitValue(), lines)
                    } finally {
                        if (process.isAlive) process.destroyForcibly()
                        activeProcess.set(null)
                    }
                } finally {
                    output.delete()
                }
            } finally {
                input.delete()
            }
        }
        cancellation.attach(task)
        return try {
            processes.execute(task)
            task.get(remaining().coerceAtLeast(0L), TimeUnit.NANOSECONDS)
        } catch (_: TimeoutException) {
            activeProcess.get()?.destroyForcibly()
            val result = timeout()
            task.cancel(true)
            result
        } catch (_: CancellationException) {
            failed("cancelled")
        } catch (_: InterruptedException) {
            task.cancel(true)
            Thread.currentThread().interrupt()
            failed("cancelled")
        } catch (error: ExecutionException) {
            failed(if (error.cause is IOException) "root" else "command")
        } finally {
            cancellation.detach(task)
        }
    }

    fun parse(action: String, exit: Int, lines: List<String>): ProfileState.Result {
        val fields = mutableMapOf<String, String>()
        var duplicate = false
        for (line in lines) {
            val split = line.indexOf('=')
            if (split <= 0) continue
            if (fields.put(line.substring(0, split), line.substring(split + 1)) != null) duplicate = true
        }
        val completed = fields.remove("operation_done") == "true"
        val reported = fields.remove("report_done") == "true"
        val error = fields.remove("ERROR") ?: when {
            exit != 0 -> "command"
            !reported || duplicate || !validReport(fields) -> "unreadable"
            else -> null
        }
        if (action != "status" && completed && error != null) {
            return ProfileState.Result(emptyMap(), reportError = error)
        }
        if (error != null) return ProfileState.Result(emptyMap(), error)
        if (action != "status" && !completed) return ProfileState.Result(emptyMap(), "command")
        return ProfileState.Result(fields)
    }

    fun validReport(fields: Map<String, String>): Boolean {
        for (key in listOf("work", "private", "regular", "switchable")) {
            if (fields[key]?.toBooleanStrictOrNull() == null) return false
        }
        if (fields["private_ready"] !in setOf("true", "false", "unknown")) return false
        if (fields["switch"] !in setOf("0", "1", "null")) return false
        if ("private_oem" in fields && fields["private_oem"]?.toBooleanStrictOrNull() == null) return false
        if ("secure_folder_exists" in fields && fields["secure_folder_exists"]?.toBooleanStrictOrNull() == null) return false
        if ("galaxy_store_installed" in fields && fields["galaxy_store_installed"]?.toBooleanStrictOrNull() == null) return false
        if ("galaxy_store_visible" in fields && fields["galaxy_store_visible"]?.toBooleanStrictOrNull() == null) return false
        val max = fields["max"] ?: return false
        return max.all { it in '0'..'9' } && max.toIntOrNull()?.let { it > 0 } == true
    }
}

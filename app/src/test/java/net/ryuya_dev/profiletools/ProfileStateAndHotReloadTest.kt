package net.ryuya_dev.profiletools

import android.content.SharedPreferences
import dev.ryuya.xposedkit.CancelHandle
import dev.ryuya.xposedkit.HookTransaction
import dev.ryuya.xposedkit.HotReloadGate
import dev.ryuya.xposedkit.PendingOldHooks
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Proxy
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import net.ryuya_dev.profiletools.ProfileState.Result as ProfileResult
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

private const val DEADLINE_MS = 12_345L

private inline fun <reified T : Any> stub(handler: InvocationHandler): T =
    Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java), handler) as T

/** 設定の書き込みと外部操作の順序を、端末にアクセスせずに記録する。 */
private class ProfileFixture(vararg initial: Pair<String, Boolean>) {
    val requested = mutableMapOf(*initial)
    val events = mutableListOf<String>()
    var latest = ProfileResult(mapOf(
        "work" to "false", "private" to "false", "regular" to "false",
        "max" to "4", "switch" to "1", "switchable" to "true", "private_ready" to "unknown",
    ))
    var commits = true
    var schedules = true
    var onStatus: () -> Unit = {}

    private val prefs = stub<SharedPreferences> { _, method, args ->
        when (method.name) {
            "getBoolean" -> {
                val (key, fallback) = requireNotNull(args)
                requested[key as String] ?: fallback
            }
            "edit" -> editor()
            else -> error("想定外の設定操作: $method")
        }
    }

    private fun editor(): SharedPreferences.Editor {
        val pending = mutableMapOf<String, Boolean>()
        return stub { editor, method, args ->
            when (method.name) {
                "putBoolean" -> {
                    val (key, value) = requireNotNull(args)
                    pending[key as String] = value as Boolean
                    editor
                }
                "commit" -> {
                    requested.putAll(pending)
                    events += "save"
                    commits
                }
                else -> error("想定外の編集操作: $method")
            }
        }
    }

    fun state(
        overrideSucceeds: Boolean = true,
        needsOem: Boolean = false,
        command: (String) -> ProfileResult = { latest },
    ) = ProfileState(
        prefs = prefs,
        cancelRecoveryJob = { events += "cancel" },
        scheduleRecoveryJob = {
            events += "schedule"
            schedules
        },
        needsOemOverride = { needsOem },
        setOemOverride = { enabled ->
            events += "oem=$enabled"
            overrideSucceeds
        },
        runRoot = { action, deadlineMs, _ ->
            assertEquals(DEADLINE_MS, deadlineMs)
            events += action
            if (action == "status") {
                onStatus()
                latest
            } else command(action)
        },
    )
}

class ProfileStateAndHotReloadTest {
    @Test
    fun failedRestoresPreserveRequestsAndRefreshOnlyAfterLocalFailures() {
        for ((key, error) in listOf(
            "regular" to "users_exist", "private" to "private_exists", "private" to "timeout",
            "private" to "root", "private" to "verify", "work" to "verify",
        )) {
            val fixture = ProfileFixture(key to true)
            val profiles = fixture.state { ProfileResult(emptyMap(), error) }
            val action = "${key}_restore"
            val result = profiles.execute(action, DEADLINE_MS)
            assertEquals(error, result.error)
            assertEquals(mapOf(key to true), fixture.requested)
            if (error in setOf("root", "timeout")) {
                assertEquals(listOf(action), fixture.events)
                assertTrue(result.shouldRetry)
            } else {
                assertEquals("true", result.fields["${key}_requested"])
                assertEquals(listOf(action, "status"), fixture.events)
            }
        }
    }

    @Test
    fun throwingRestoreKeepsRequestAndAllowsRecoveryToBeScheduled() {
        val fixture = ProfileFixture("private" to true)
        val failure = IllegalStateException("復元失敗")
        val profiles = fixture.state { throw failure }
        val thrown = assertThrows(IllegalStateException::class.java) {
            profiles.execute("private_restore", DEADLINE_MS)
        }
        assertSame(failure, thrown)
        assertTrue(profiles.wantsPrivate())
        assertTrue(profiles.scheduleRecovery())
        assertEquals(listOf("private_restore", "schedule"), fixture.events)
    }

    @Test
    fun resumeReappliesPrivateRequestAfterFailedRestore() {
        val fixture = ProfileFixture("private" to true)
        fixture.latest = fixture.latest.copy(fields = fixture.latest.fields + ("max" to "1"))
        val profiles = fixture.state {
            if (it == "private_restore") ProfileResult(emptyMap(), "timeout")
            else fixture.latest.copy(fields = fixture.latest.fields + ("max" to "4"))
        }
        profiles.execute("private_restore", DEADLINE_MS)
        assertEquals("4", profiles.execute("resume", DEADLINE_MS).fields["max"])
        assertEquals(listOf("private_restore", "status", "private_enable"), fixture.events)
    }

    @Test
    fun completedRestoreCancelsOnlyTheLastRequestEvenIfReportFails() {
        for (key in listOf("regular", "work", "private")) {
            val fixture = ProfileFixture(key to true)
            val action = "${key}_restore"
            val profiles = fixture.state {
                RootCommand.parse(it, 1, listOf("operation_done=true", "ERROR=unreadable"))
            }
            val result = profiles.execute(action, DEADLINE_MS)
            assertEquals(null, result.error)
            assertEquals("unreadable", result.reportError)
            profiles.scheduleRecovery()
            assertEquals(mapOf(key to false), fixture.requested)
            assertEquals(listOf(action, "save", "cancel"), fixture.events)
        }
        val fixture = ProfileFixture("private" to true, "regular" to true)
        val profiles = fixture.state()
        profiles.execute("private_restore", DEADLINE_MS)
        profiles.scheduleRecovery()
        assertEquals(mapOf("private" to false, "regular" to true), fixture.requested)
        assertEquals(listOf("private_restore", "save", "schedule"), fixture.events)
    }

    @Test
    fun workRequestCanBeRemovedWithoutSnapshot() {
        val fixture = ProfileFixture("work" to true)
        val profiles = fixture.state()
        val displayed = profiles.execute("status", DEADLINE_MS)
        assertEquals("true", displayed.fields["work_requested"])
        assertFalse("work_changed" in displayed.fields)
        assertEquals("false", profiles.execute("work_restore", DEADLINE_MS).fields["work_requested"])
        assertFalse(profiles.hasRequestedProfiles())
    }

    @Test
    fun enablePersistsOnlyAfterRootSucceeds() {
        for (key in listOf("regular", "work", "private")) {
            val fixture = ProfileFixture(key to false)
            val action = "${key}_enable"
            val failed = fixture.state { ProfileResult(emptyMap(), "root") }
            assertEquals("root", failed.execute(action, DEADLINE_MS).error)
            assertEquals(mapOf(key to false), fixture.requested)
            assertEquals(listOf(action), fixture.events)
            fixture.events.clear()
            val result = fixture.state().execute(action, DEADLINE_MS)
            assertEquals(null, result.error)
            assertEquals(mapOf(key to true), fixture.requested)
            assertEquals(listOf(action, "save"), fixture.events)
        }
    }

    @Test
    fun oemChangesPersistBeforeSyncAndRefreshOnlyAfterSuccess() {
        for (enable in listOf(true, false)) for (accepted in listOf(true, false)) {
            val fixture = ProfileFixture("private" to !enable)
            val action = if (enable) "private_enable" else "private_restore"
            val profiles = fixture.state(overrideSucceeds = accepted, needsOem = true) {
                fixture.latest.copy(fields = fixture.latest.fields + ("private_ready" to "false"))
            }
            val result = profiles.execute(action, DEADLINE_MS)
            assertEquals(enable, profiles.wantsPrivate())
            assertEquals(listOf(action, "save", "oem=$enable"), fixture.events.take(3))
            if (accepted) {
                assertEquals("status", fixture.events.last())
                assertEquals("unknown", result.fields["private_ready"])
                assertTrue(result.sectionErrors.isEmpty())
            } else {
                assertFalse("cancel" in fixture.events)
                assertEquals("oem", result.sectionErrors["private"])
                assertTrue(profiles.hasRequestedProfiles())
                val recovered = fixture.state().execute("status", DEADLINE_MS)
                assertTrue(recovered.sectionErrors.isEmpty())
                assertEquals("status", fixture.events.last())
                assertEquals(false, fixture.requested["oem_pending"])
            }
        }
    }

    @Test
    fun permanentFailureDoesNotStarveLaterProfilesOrForceJobRetry() {
        for (error in listOf("admin", "owner")) {
            val fixture = ProfileFixture("work" to true, "private" to true, "regular" to true)
            fixture.latest = fixture.latest.copy(fields = fixture.latest.fields + mapOf(
                "work" to "true", "private" to "true", "regular" to "true",
            ))
            val result = fixture.state {
                if (it == "work_enable") ProfileResult(emptyMap(), error) else fixture.latest
            }.readState(true, DEADLINE_MS)
            assertEquals(listOf("status", "work_enable", "private_enable", "regular_enable"), fixture.events)
            assertEquals(mapOf("work" to error), result.sectionErrors)
            assertFalse(result.shouldRetry)
        }
    }

    @Test
    fun rootFailureOrCancellationStopsLaterCommands() {
        for (error in listOf("root", "timeout", "cancelled")) {
            val fixture = ProfileFixture("work" to true, "regular" to true)
            val cancellation = CommandCancellation()
            fixture.latest = fixture.latest.copy(fields = fixture.latest.fields + mapOf("work" to "true", "max" to "1"))
            if (error == "cancelled") fixture.onStatus = cancellation::stop
            val result = fixture.state { ProfileResult(emptyMap(), error) }.readState(true, DEADLINE_MS, cancellation)
            assertEquals(error, result.error)
            assertEquals(error != "cancelled", result.shouldRetry)
            assertEquals(if (error == "cancelled") listOf("status") else listOf("status", "work_enable"), fixture.events)
        }
    }

    @Test
    fun invalidReportsDoNotReapplyAnything() {
        for ((key, value) in listOf("max" to "", "max" to "0", "max" to "-1", "max" to "2147483648",
            "private" to "?", "work" to "yes", "regular" to "0", "switch" to "", "switchable" to "unknown",
            "private_ready" to "",
        )) {
            val fixture = ProfileFixture("regular" to true)
            fixture.latest = ProfileResult(fixture.latest.fields + (key to value))
            assertEquals("unreadable", fixture.state().readState(true, DEADLINE_MS).error)
            assertEquals(listOf("status"), fixture.events)
        }
        val fields = ProfileFixture().latest.fields
        for (key in fields.keys) assertFalse(RootCommand.validReport(fields - key))
        for (ready in listOf("unknown", "true", "false")) {
            assertTrue(RootCommand.validReport(fields + ("private_ready" to ready)))
        }
        val lines = fields.map { (key, value) -> "$key=$value" }
        assertEquals("unreadable", RootCommand.parse("status", 0, lines).error)
        assertEquals(null, RootCommand.parse("status", 0, lines + "report_done=true").error)
    }

    @Test
    fun commitFailureDoesNotCancelAndFailedScheduleCanBeRetried() {
        val fixture = ProfileFixture("work" to true)
        fixture.commits = false
        fixture.schedules = false
        val profiles = fixture.state()
        assertEquals("save", profiles.execute("work_restore", DEADLINE_MS).error)
        assertFalse(profiles.scheduleRecovery())
        assertFalse("cancel" in fixture.events)
        fixture.schedules = true
        assertTrue(profiles.scheduleRecovery())
        fixture.commits = true
        profiles.readState(true, DEADLINE_MS)
        assertFalse(profiles.hasRequestedProfiles())
        assertEquals(1, fixture.events.count { it == "cancel" })
        assertFalse("work_enable" in fixture.events)
    }

    @Test
    fun repeatedReloadDuringStabilityWindowDoesNotStartAnotherAttempt() {
        val gate = HotReloadGate()
        gate.addRequiredRetireAction { timer.shutdown() }
        timer.schedule(60_000L) { error("置き換え前の予約です") }
        repeat(4) {
            assertFalse(timer.retireAfterStability(gate) { error("起動確認中です") })
            assertFalse(gate.isRetired)
        }
        val healthy = CountDownLatch(1)
        timer.schedule(0L) { healthy.countDown() }
        assertTrue(healthy.await(5, TimeUnit.SECONDS))
        assertTrue(timer.retireAfterStability(gate) {})
        assertTrue(gate.isFullyRetired)
    }

    @Test
    fun systemHealthCheckDefersRetirementUntilBootCompletesAndFiresOnce() {
        val gate = HotReloadGate()
        gate.addRequiredRetireAction { timer.shutdown() }
        val bootCompleted = AtomicBoolean()
        val firstPoll = CompletableFuture<Long>()
        val secondPoll = CompletableFuture<Long>()
        val healthy = CountDownLatch(1)
        val calls = AtomicInteger()
        val minDelayMs = 20L
        val pollIntervalMs = 20L
        val startedAt = System.nanoTime()
        timer.scheduleSystemHealthy(
            maxDelayMs = 5_000L,
            minDelayMs = minDelayMs,
            pollIntervalMs = pollIntervalMs,
            isBootCompleted = {
                val completed = bootCompleted.get()
                val now = System.nanoTime()
                if (!firstPoll.complete(now)) secondPoll.complete(now)
                completed
            },
        ) {
            calls.incrementAndGet()
            healthy.countDown()
        }

        assertFalse(timer.retireAfterStability(gate) { error("起動確認中です") })
        val firstAt = firstPoll.get(2, TimeUnit.SECONDS)
        val secondAt = secondPoll.get(2, TimeUnit.SECONDS)
        assertTrue(firstAt - startedAt >= TimeUnit.MILLISECONDS.toNanos(minDelayMs))
        assertTrue(secondAt - firstAt >= TimeUnit.MILLISECONDS.toNanos(pollIntervalMs))
        assertFalse(timer.retireAfterStability(gate) { error("起動完了を待っています") })
        assertFalse(gate.isRetired)
        assertEquals(0, calls.get())

        bootCompleted.set(true)
        assertTrue(healthy.await(2, TimeUnit.SECONDS))
        assertFalse(timer.hasQueuedTask)
        assertTrue(timer.retireAfterStability(gate) {})
        assertTrue(gate.isFullyRetired)
        assertEquals(1, calls.get())
    }

    @Test
    fun requiredRetirementWaitsForAnUninterruptibleWriteAndRetriesOnlyShutdown() {
        val gate = HotReloadGate()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val finished = CountDownLatch(1)
        timer.schedule(0L) {
            entered.countDown()
            while (release.count > 0) {
                try {
                    release.await()
                } catch (_: InterruptedException) {
                    // 書き込み中で割り込みを受け付けない状況を再現する。
                }
            }
            finished.countDown()
        }
        gate.addRequiredRetireAction { timer.shutdown(10L) }
        try {
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            assertFalse(timer.retireAfterStability(gate) {})
            assertFalse(gate.isFullyRetired)
            assertFalse(timer.retireAfterStability(gate) { error("保存済みです") })
        } finally {
            release.countDown()
        }
        assertTrue(finished.await(5, TimeUnit.SECONDS))
        assertTrue(timer.retireAfterStability(gate) { error("保存済みです") })
        assertTrue(gate.isFullyRetired)
    }

    @Test
    fun overrideReadsAreAsynchronousAndCoalesced() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val calls = AtomicInteger()
        val cache = OverrideCache {
            calls.incrementAndGet()
            entered.countDown()
            release.await(5, TimeUnit.SECONDS)
            true
        }
        try {
            assertFalse(cache.enabled(1L))
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            repeat(100) { assertFalse(cache.enabled(1L)) }
            assertEquals(1, calls.get())
        } finally {
            release.countDown()
            assertTrue(cache.shutdown())
        }
    }

    private val loader = javaClass.classLoader!!
    private val pending = PendingOldHooks()
    private val events = mutableListOf<String>()
    private val oldHooks = listOf(
        hook { events += "first" },
        hook { events += "second" },
    )

    private fun hook(unhook: () -> Unit) = stub<XposedInterface.HookHandle> { _, method, _ ->
        check(method.name == "unhook")
        unhook()
        null
    }

    @Test
    fun oldHooksAreReleasedAfterBothSuccessfulAndBlockedInstalls() {
        for (installed in listOf(true, false)) {
            events.clear()
            ProfileHook.handleHotReloaded(true, loader, oldHooks, pending) {
                assertSame(loader, it)
                assertEquals(2, pending.pendingCount)
                events += "install"
                installed
            }
            assertEquals(listOf("install", "first", "second"), events)
            assertEquals(0, pending.pendingCount)
        }
    }

    @Test
    fun installFailurePropagatesAfterReleasingAllOldHooks() {
        val failure = IllegalStateException("登録失敗")
        val brokenHook = hook {
            events += "broken"
            error("解除失敗")
        }
        val thrown = assertThrows(IllegalStateException::class.java) {
            ProfileHook.handleHotReloaded(true, loader, listOf(brokenHook) + oldHooks, pending) {
                events += "install"
                throw failure
            }
        }
        assertSame(failure, thrown)
        assertEquals(listOf("install", "broken", "first", "second"), events)
        assertEquals(0, pending.pendingCount)
    }

    @Test
    fun skippedReloadStillReleasesEveryOldHook() {
        val cases = listOf(
            true to null,
            true to "invalid",
            true to emptyArray<Any?>(),
            true to arrayOf("invalid"),
            false to loader,
        )
        for ((systemServer, state) in cases) {
            events.clear()
            ProfileHook.handleHotReloaded(systemServer, state, oldHooks, pending) {
                error("登録は不要です")
            }
            assertEquals(listOf("first", "second"), events)
            assertEquals(0, pending.pendingCount)
        }
    }

    @Test
    fun legacyTimerIsCancelledBeforeInstallEvenIfCancellationThrows() {
        for (cancelFails in listOf(false, true)) {
            events.clear()
            val cancel = Runnable {
                events += "cancel"
                if (cancelFails) error("旧タイマーの取消失敗")
            }
            val state = arrayOf<Any?>(loader, cancel)
            ProfileHook.handleHotReloaded(true, state, oldHooks, pending) {
                assertSame(loader, it)
                events += "install"
                true
            }
            assertEquals(listOf("cancel", "install", "first", "second"), events)
        }
    }

    private val timer = HealthCheckTimer()

    @After
    fun stopTimer() {
        timer.shutdown()
    }

    @Test
    fun retirementStopsWorkerCancelsTaskAndPreventsRestart() {
        val gate = HotReloadGate()
        var shutdowns = 0
        gate.addRequiredRetireAction {
            shutdowns++
            timer.shutdown()
        }
        assertFalse(timer.isRetired)
        assertFalse(timer.hasActiveExecutor)
        timer.cancelPending()
        assertFalse(timer.hasActiveExecutor)

        val started = CompletableFuture<Thread>()
        timer.schedule(0L) { started.complete(Thread.currentThread()) }
        val worker = started.get(5, TimeUnit.SECONDS)
        assertEquals("ProfileTools-Health", worker.name)
        assertTrue(worker.isDaemon)
        val fired = CountDownLatch(1)
        timer.schedule(60_000L) { fired.countDown() }
        assertTrue(timer.hasActiveExecutor)
        assertTrue(timer.hasQueuedTask)

        assertTrue(gate.tryRetire { assertFalse(timer.isRetired) })
        assertTrue(gate.tryRetire { error("退避済みです") })
        assertEquals(1, shutdowns)
        assertTrue(timer.isRetired)
        assertFalse(timer.hasActiveExecutor)
        worker.join(2_000L)
        assertFalse(worker.isAlive)
        assertSame(CancelHandle.NO_OP, timer.schedule(0L) { fired.countDown() })
        assertFalse(timer.hasActiveExecutor)
        assertEquals(1L, fired.count)
    }

    @Test
    fun runningHookAndFailedSaveLeaveTimerActiveUntilSuccessfulRetirement() {
        val gate = HotReloadGate()
        gate.addRequiredRetireAction { timer.shutdown() }
        gate.track()
        timer.schedule(60_000L) {}
        val chain = stub<XposedInterface.Chain> { _, method, args ->
            check(method.name == "proceed" && args == null)
            "original"
        }

        assertEquals("active", gate.invoke(chain) {
            assertFalse(gate.tryRetire { error("フック実行中です") })
            "active"
        })
        assertTrue(timer.hasQueuedTask)
        assertThrows(IllegalStateException::class.java) {
            gate.tryRetire { error("保存失敗") }
        }
        assertFalse(timer.isRetired)
        assertTrue(timer.hasActiveExecutor)
        assertTrue(timer.hasQueuedTask)

        assertTrue(gate.tryRetire {})
        assertTrue(timer.isRetired)
        assertEquals("original", gate.invoke(chain) { error("旧フックの実行") })
    }

    @Test
    fun cancellationImmediatelyRemovesTaskAndLeavesTimerReusable() {
        val handle = timer.schedule(60_000L) {}
        assertTrue(timer.hasQueuedTask)
        handle.cancel()
        handle.cancel()
        assertFalse(timer.hasQueuedTask)

        timer.schedule(60_000L) {}
        assertTrue(timer.hasQueuedTask)
        timer.cancelPending()
        assertFalse(timer.hasQueuedTask)
        assertTrue(timer.hasActiveExecutor)
    }

    @Test
    fun cancellingReplacedHandleDoesNotInvalidateLatestTask() {
        val finished = CountDownLatch(1)
        // 同じワーカー上で予約と取消を済ませ、後続のタスクが先に発火しないようにする。
        timer.schedule(0L) {
            val old = timer.schedule(0L) { events += "old" }
            timer.schedule(0L) {
                events += "latest"
                finished.countDown()
            }
            old.cancel()
        }
        assertTrue(finished.await(5, TimeUnit.SECONDS))
        assertEquals(listOf("latest"), events)
    }

    @Test
    fun rollbackAndShutdownCancelSystemHealthChecks() {
        val fired = CountDownLatch(1)
        fun scheduleCheck() = timer.scheduleSystemHealthy(
            maxDelayMs = 5_000L,
            minDelayMs = 200L,
            isBootCompleted = { true },
        ) { fired.countDown() }

        val tx = HookTransaction()
        tx.addCleanup(scheduleCheck())
        assertTrue(timer.hasQueuedTask)
        tx.rollback()
        assertFalse(timer.hasQueuedTask)
        assertTrue(timer.hasActiveExecutor)
        assertFalse(fired.await(400, TimeUnit.MILLISECONDS))

        scheduleCheck()
        assertTrue(timer.hasQueuedTask)
        assertTrue(timer.shutdown())
        assertFalse(timer.hasQueuedTask)
        assertFalse(timer.hasActiveExecutor)
        assertEquals(1L, fired.count)
    }

    @Test
    fun rollbackCancelsTimerBeforeUnhooking() {
        val queuedAtUnhook = mutableListOf<Boolean>()
        val tx = HookTransaction()
        tx.addHook(hook { queuedAtUnhook += timer.hasQueuedTask })
        tx.addCleanup(timer.schedule(60_000L) {})
        assertTrue(timer.hasQueuedTask)
        tx.rollback()
        tx.rollback()
        assertEquals(listOf(false), queuedAtUnhook)
        assertFalse(timer.hasQueuedTask)
    }
}

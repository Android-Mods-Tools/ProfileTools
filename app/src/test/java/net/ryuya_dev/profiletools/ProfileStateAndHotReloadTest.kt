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
    val latest = ProfileResult(mapOf("max" to "1", "private_oem" to "false"))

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
                    true
                }
                else -> error("想定外の編集操作: $method")
            }
        }
    }

    fun state(
        overrideSucceeds: Boolean = true,
        command: () -> ProfileResult = { ProfileResult(emptyMap()) },
    ) = ProfileState(
        prefs = prefs,
        cancelRecoveryJob = { events += "cancel" },
        scheduleRecoveryJob = { events += "schedule" },
        setOemOverride = { enabled ->
            events += "oem=$enabled"
            overrideSucceeds
        },
        runRoot = { action, deadlineMs ->
            assertEquals(DEADLINE_MS, deadlineMs)
            events += action
            if (action == "status") latest else command()
        },
    )
}

class ProfileStateAndHotReloadTest {
    @Test
    fun failedRestoresKeepRequestsAndRecoveryJobAndReturnLatestFields() {
        val failures = listOf(
            "regular" to "users_exist",
            "private" to "private_exists",
            "private" to "timeout",
            "private" to "root",
            "private" to "verify",
            "work" to "verify",
        )
        for ((key, error) in failures) {
            val fixture = ProfileFixture(key to true)
            val profiles = fixture.state { ProfileResult(emptyMap(), error) }
            val action = "${key}_restore"

            assertEquals(error, fixture.latest.copy(error = error), profiles.execute(action, DEADLINE_MS))
            assertEquals(error, mapOf(key to true), fixture.requested)
            assertEquals(error, listOf(action, "status"), fixture.events)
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
        profiles.scheduleRecovery()
        assertEquals(listOf("private_restore", "schedule"), fixture.events)
    }

    @Test
    fun resumeReappliesPrivateRequestAfterFailedRestore() {
        val fixture = ProfileFixture("private" to true)
        var reply = ProfileResult(emptyMap(), "timeout")
        val profiles = fixture.state { reply }
        profiles.execute("private_restore", DEADLINE_MS)

        reply = ProfileResult(mapOf("max" to "2"))
        assertEquals(reply, profiles.execute("resume", DEADLINE_MS))
        assertEquals(
            listOf("private_restore", "status", "status", "private_enable", "oem=true"),
            fixture.events,
        )
    }

    @Test
    fun successfulRestoreCancelsRecoveryWhenNoRequestsRemain() {
        for (key in listOf("regular", "work", "private")) {
            val fixture = ProfileFixture(key to true)
            val profiles = fixture.state()
            val action = "${key}_restore"
            val expected = mutableListOf(action, "save", "cancel")
            if (key == "private") expected += "oem=false"

            assertEquals(ProfileResult(emptyMap()), profiles.execute(action, DEADLINE_MS))
            profiles.scheduleRecovery()
            assertEquals(mapOf(key to false), fixture.requested)
            assertEquals(expected, fixture.events)
        }
    }

    @Test
    fun restoringOneOfTwoRequestsKeepsRecoveryAvailable() {
        val fixture = ProfileFixture("private" to true, "regular" to true)
        val profiles = fixture.state()
        profiles.execute("private_restore", DEADLINE_MS)
        profiles.scheduleRecovery()
        assertEquals(mapOf("private" to false, "regular" to true), fixture.requested)
        assertEquals(listOf("private_restore", "save", "oem=false", "schedule"), fixture.events)
    }

    @Test
    fun enablePersistsOnlyAfterRootSucceeds() {
        for (key in listOf("regular", "work", "private")) {
            val action = "${key}_enable"
            val fixture = ProfileFixture(key to false)
            val failed = fixture.state { ProfileResult(mapOf("private_oem" to "false"), "root") }
            assertEquals(fixture.latest.copy(error = "root"), failed.execute(action, DEADLINE_MS))
            assertEquals(mapOf(key to false), fixture.requested)
            assertEquals(listOf(action, "status"), fixture.events)

            fixture.events.clear()
            val result = ProfileResult(mapOf("private_oem" to "true"))
            val successful = fixture.state { result }
            assertEquals(result, successful.execute(action, DEADLINE_MS))
            assertEquals(mapOf(key to true), fixture.requested)
            assertEquals(listOf(action, "save"), fixture.events)
        }
    }

    @Test
    fun privateEnableSavesBeforeOverrideAndRefreshesOnlyWhenOverrideSucceeds() {
        val result = ProfileResult(mapOf("private_oem" to "false"))
        for (accepted in listOf(true, false)) {
            val fixture = ProfileFixture("private" to false)
            val profiles = fixture.state(overrideSucceeds = accepted) { result }
            val expected = mutableListOf("private_enable", "save", "oem=true")
            if (accepted) expected += "status"

            assertEquals(if (accepted) fixture.latest else result, profiles.execute("private_enable", DEADLINE_MS))
            assertTrue(profiles.wantsPrivate())
            assertEquals(expected, fixture.events)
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
        gate.addRetireAction {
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
        gate.addRetireAction { timer.shutdown() }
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

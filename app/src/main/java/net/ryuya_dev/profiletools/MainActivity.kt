package net.ryuya_dev.profiletools

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.os.Build
import android.os.UserManager
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.R as MaterialR
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.textview.MaterialTextView
import java.lang.ref.WeakReference

class MainActivity : AppCompatActivity() {
    private data class Section(
        val key: String, val status: TextView, val enable: MaterialButton,
        val restore: MaterialButton
    )

    private val sections = mutableListOf<Section>()
    private lateinit var feedback: TextView
    private lateinit var refresh: MaterialButton
    private lateinit var guardStatus: TextView
    private val samsungDevice = Build.MANUFACTURER.equals("samsung", ignoreCase = true)
    private var secureFolderStatus: TextView? = null
    private var secureFolderEnable: MaterialButton? = null
    private var secureFolderRestore: MaterialButton? = null
    private var secureFolderBusy = false
    private var galaxyStoreStatus: TextView? = null
    private var galaxyStoreShow: MaterialButton? = null
    private var galaxyStoreRestore: MaterialButton? = null
    private var galaxyStoreBusy = false
    private var state = emptyMap<String, String>()
    private var remoteResetEpoch = 0L
    private var primaryUser = false
    private var refreshing = false
    private val pendingSections = mutableSetOf<String>()
    private val sectionErrors = mutableMapOf<String, String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        primaryUser = getSystemService(UserManager::class.java).isSystemUser
        val scroll = ScrollView(this)
        ViewCompat.setOnApplyWindowInsetsListener(scroll) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(20))
        }
        val contentWidth = if (resources.configuration.screenWidthDp >= 680) dp(640) else -1
        scroll.addView(content, FrameLayout.LayoutParams(contentWidth, -2, Gravity.CENTER_HORIZONTAL))
        setContentView(scroll)
        scroll.setBackgroundColor(MaterialColors.getColor(scroll, MaterialR.attr.colorSurface))
        label(content, R.string.app_name, MaterialR.style.TextAppearance_Material3_HeadlineSmall,
            MaterialR.attr.colorOnSurface, heading = true)
        val summary = MaterialCardView(this).apply {
            radius = dp(20).toFloat()
            cardElevation = 0f
            strokeWidth = 0
            setCardBackgroundColor(MaterialColors.getColor(this, MaterialR.attr.colorSurfaceContainer))
        }
        val summaryBody = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(4))
        }
        summary.addView(summaryBody)
        content.addView(summary, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        feedback = label(summaryBody, if (primaryUser) R.string.unknown else R.string.error_primary,
            MaterialR.style.TextAppearance_Material3_BodyLarge, MaterialR.attr.colorOnSurfaceVariant).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            setPadding(0, dp(8), 0, 0)
        }
        refresh = button(summaryBody, R.string.refresh, primary = true) { runAction("status") }
        section(content, "work", R.string.work_title, R.string.work_body)
        if (samsungDevice) {
            secureFolderSection(content)
            galaxyStoreSection(content)
        }
        else section(content, "private", R.string.private_title, R.string.private_warning)
        section(content, "regular", R.string.regular_title, R.string.regular_body)
        crashGuardSection(content)
        content.addView(LicenseDocuments.button(this))
        render()
    }

    override fun onResume() {
        super.onResume()
        if (primaryUser && pendingSections.isEmpty()) runAction("resume")
    }

    private fun section(parent: LinearLayout, key: String, title: Int, description: Int) {
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(16), 0, dp(12))
        }
        parent.addView(body, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        label(body, title, MaterialR.style.TextAppearance_Material3_TitleMedium,
            androidx.appcompat.R.attr.colorPrimary, heading = true)
        if (key != "private") label(body, description, MaterialR.style.TextAppearance_Material3_BodyMedium,
            MaterialR.attr.colorOnSurfaceVariant).apply { setPadding(0, dp(2), 0, 0) }
        val status = label(body, R.string.unknown, MaterialR.style.TextAppearance_Material3_BodyLarge,
            MaterialR.attr.colorOnSurface).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            setPadding(0, dp(8), 0, dp(4))
        }
        val enable = button(body, R.string.enable) {
            if (key == "private") {
                MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.private_warning_title)
                    .setMessage(R.string.private_warning)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.private_enable_confirm) { _, _ -> runAction("private_enable") }
                    .show()
                    .findViewById<android.widget.TextView>(android.R.id.message)
                    ?.apply {
                        setLineSpacing(4 * resources.displayMetrics.density, 1f)
                    }
            } else {
                runAction("${key}_enable")
            }
        }
        val restore = button(body, R.string.restore) { runAction("${key}_restore") }
        sections += Section(key, status, enable, restore)
        when (key) {
            "private" -> button(body, R.string.open_security) { openSettings(Settings.ACTION_SECURITY_SETTINGS) }
            "regular" -> button(body, R.string.open_users) { openSettings("android.settings.USER_SETTINGS") }
        }
    }

    private fun secureFolderSection(parent: LinearLayout) {
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(16), 0, dp(12))
        }
        parent.addView(body, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        label(body, R.string.secure_folder_title, MaterialR.style.TextAppearance_Material3_TitleMedium,
            androidx.appcompat.R.attr.colorPrimary, heading = true)
        label(body, R.string.secure_folder_body, MaterialR.style.TextAppearance_Material3_BodyMedium,
            MaterialR.attr.colorOnSurfaceVariant)
        secureFolderStatus = label(body, R.string.unknown, MaterialR.style.TextAppearance_Material3_BodyLarge,
            MaterialR.attr.colorOnSurface).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            setPadding(0, dp(8), 0, dp(4))
        }
        secureFolderEnable = button(body, R.string.enable) {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.secure_folder_warning_title)
                .setMessage(R.string.secure_folder_warning)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.private_enable_confirm) { _, _ -> setSecureFolderAllowed(true) }
                .show()
        }
        secureFolderRestore = button(body, R.string.restore) { setSecureFolderAllowed(false) }
        button(body, R.string.secure_folder_open) {
            try {
                startActivity(Intent().setClassName("com.samsung.knox.securefolder",
                    "com.samsung.knox.securefolder.presentation.switcher.view.SecureFolderShortcutActivity"))
            } catch (_: ActivityNotFoundException) {
                Snackbar.make(feedback, R.string.secure_folder_unavailable, Snackbar.LENGTH_LONG).show()
            }
        }
    }

    private fun setSecureFolderAllowed(allowed: Boolean) {
        if (!primaryUser || secureFolderBusy) return
        secureFolderBusy = true
        renderSecureFolder()
        val owner = WeakReference(this)
        val app = application as ProfileToolsApp
        ProfileState.commands.execute {
            val update = app.setSecureFolderOverride(allowed)
            app.mainExecutor.execute {
                val activity = owner.get()
                if (activity != null && !activity.isDestroyed && !activity.isFinishing) {
                    activity.secureFolderBusy = false
                    activity.renderSecureFolder()
                    val message = when {
                        !update.saved -> R.string.error_save
                        !update.synced -> R.string.secure_folder_sync_pending
                        !update.restarted -> R.string.secure_folder_restart_needed
                        else -> R.string.secure_folder_restarted
                    }
                    Snackbar.make(activity.feedback, message, Snackbar.LENGTH_LONG).show()
                    activity.runAction("status")
                }
            }
        }
    }

    private fun renderSecureFolder() {
        val app = application as ProfileToolsApp
        val allowed = app.secureFolderRequested()
        secureFolderStatus?.setText(when {
            secureFolderBusy -> R.string.working
            state["secure_folder_exists"] == "true" -> R.string.secure_folder_status_created
            !app.secureFolderConnected() -> R.string.secure_folder_vector_missing
            !app.secureFolderSynced() -> R.string.secure_folder_sync_pending
            allowed -> R.string.secure_folder_status_on
            else -> R.string.secure_folder_status_off
        })
        secureFolderEnable?.isEnabled = primaryUser && !secureFolderBusy && !allowed
        secureFolderRestore?.visibility = if (allowed) View.VISIBLE else View.GONE
        secureFolderRestore?.isEnabled = primaryUser && !secureFolderBusy &&
            state["secure_folder_exists"] != "true"
    }

    private fun galaxyStoreSection(parent: LinearLayout) {
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(16), 0, dp(12))
        }
        parent.addView(body, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        label(body, R.string.galaxy_store_title, MaterialR.style.TextAppearance_Material3_TitleMedium,
            androidx.appcompat.R.attr.colorPrimary, heading = true)
        label(body, R.string.galaxy_store_body, MaterialR.style.TextAppearance_Material3_BodyMedium,
            MaterialR.attr.colorOnSurfaceVariant)
        galaxyStoreStatus = label(body, R.string.unknown, MaterialR.style.TextAppearance_Material3_BodyLarge,
            MaterialR.attr.colorOnSurface).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            setPadding(0, dp(8), 0, dp(4))
        }
        galaxyStoreShow = button(body, R.string.galaxy_store_show) { setGalaxyStoreShown(true) }
        galaxyStoreRestore = button(body, R.string.restore) { setGalaxyStoreShown(false) }
    }

    private fun setGalaxyStoreShown(show: Boolean) {
        if (!primaryUser || galaxyStoreBusy) return
        galaxyStoreBusy = true
        renderGalaxyStore()
        val owner = WeakReference(this)
        val app = application as ProfileToolsApp
        ProfileState.commands.execute {
            val update = app.setGalaxyStoreOverride(show)
            app.mainExecutor.execute {
                val activity = owner.get()
                if (activity != null && !activity.isDestroyed && !activity.isFinishing) {
                    activity.galaxyStoreBusy = false
                    activity.renderGalaxyStore()
                    val message = when {
                        !update.saved -> R.string.error_save
                        !update.synced -> R.string.galaxy_store_sync_pending
                        !update.applied -> R.string.galaxy_store_policy_blocked
                        else -> R.string.galaxy_store_applied
                    }
                    Snackbar.make(activity.feedback, message, Snackbar.LENGTH_LONG).show()
                    activity.runAction("status")
                }
            }
        }
    }

    private fun renderGalaxyStore() {
        val app = application as ProfileToolsApp
        val requested = app.galaxyStoreRequested()
        galaxyStoreStatus?.setText(when {
            galaxyStoreBusy -> R.string.working
            state["galaxy_store_installed"] == "false" -> R.string.galaxy_store_missing
            !app.galaxyStoreConnected() -> R.string.galaxy_store_vector_missing
            !app.galaxyStoreSynced() -> R.string.galaxy_store_sync_pending
            state["galaxy_store_visible"] == "true" -> R.string.galaxy_store_visible
            requested -> R.string.galaxy_store_policy_blocked
            state["galaxy_store_visible"] == "false" -> R.string.galaxy_store_hidden
            else -> R.string.unknown
        })
        galaxyStoreShow?.isEnabled = primaryUser && !galaxyStoreBusy &&
            state["galaxy_store_installed"] == "true" &&
            state["galaxy_store_visible"] != "true"
        galaxyStoreRestore?.visibility = if (requested) View.VISIBLE else View.GONE
        galaxyStoreRestore?.isEnabled = primaryUser && !galaxyStoreBusy && requested
    }

    /** クラッシュ保護の状態表示と解除セクションを追加する。 */
    private fun crashGuardSection(parent: LinearLayout) {
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(16), 0, dp(12))
        }
        parent.addView(body, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        label(body, R.string.guard_section_title, MaterialR.style.TextAppearance_Material3_TitleMedium,
            androidx.appcompat.R.attr.colorPrimary, heading = true)
        label(body, R.string.guard_section_body, MaterialR.style.TextAppearance_Material3_BodyMedium,
            MaterialR.attr.colorOnSurfaceVariant).apply { setPadding(0, dp(2), 0, dp(4)) }
        guardStatus = label(body, R.string.guard_status_unknown, MaterialR.style.TextAppearance_Material3_BodyLarge,
            MaterialR.attr.colorOnSurfaceVariant).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            setPadding(0, dp(6), 0, dp(4))
        }
        button(body, R.string.guard_reset_button) { confirmResetCrashGuard() }
    }

    private fun confirmResetCrashGuard() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.guard_reset_dialog_title)
            .setMessage(R.string.guard_reset_dialog_message)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.guard_reset_confirm) { _, _ ->
                val app = application as ProfileToolsApp
                val owner = WeakReference(this)
                ProfileState.commands.execute {
                    val ok = app.resetCrashGuard()
                    val latestEpoch = app.lastKnownResetEpoch
                    app.mainExecutor.execute {
                        val activity = owner.get()
                        if (activity != null && !activity.isDestroyed && !activity.isFinishing) {
                            activity.remoteResetEpoch = latestEpoch
                            activity.render()
                            val message = if (ok) R.string.guard_reset_done else R.string.guard_reset_unavailable
                            Snackbar.make(activity.feedback, message, Snackbar.LENGTH_LONG).show()
                        }
                    }
                }
            }
            .show()
    }

    private fun openSettings(action: String) {
        try {
            startActivity(Intent(action))
        } catch (_: ActivityNotFoundException) {
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }

    private fun label(parent: LinearLayout, res: Int, style: Int, color: Int, heading: Boolean = false) =
        MaterialTextView(this).apply {
            setText(res)
            setTextAppearance(style)
            setTextColor(MaterialColors.getColor(this, color))
            setLineSpacing(dp(2).toFloat(), 1f)
            isAccessibilityHeading = heading
            parent.addView(this)
        }

    private fun button(parent: LinearLayout, title: Int, primary: Boolean = false, click: () -> Unit) =
        MaterialButton(this, null, if (primary) MaterialR.attr.materialButtonStyle
            else MaterialR.attr.materialButtonOutlinedStyle).apply {
            setText(title)
            minHeight = dp(48)
            minimumHeight = dp(48)
            setOnClickListener { click() }
            parent.addView(this, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) })
        }

    private fun runAction(action: String) {
        if (!primaryUser || refreshing) return
        val key = sections.find { action.startsWith("${it.key}_") }?.key
        if (key == null) {
            if (pendingSections.isNotEmpty()) return
            refreshing = true
            feedback.setText(R.string.working)
        } else {
            if (state.isEmpty() || !pendingSections.add(key)) return
            sectionErrors.remove(key)
        }
        render()
        val owner = WeakReference(this)
        (application as ProfileToolsApp).request(action) { result, epoch ->
            val activity = owner.get() ?: return@request
            if (!activity.isDestroyed && !activity.isFinishing) activity.receive(key, result, epoch)
        }
    }

    private fun receive(key: String?, result: ProfileState.Result, epoch: Long) {
        remoteResetEpoch = epoch
        if (key == null) {
            refreshing = false
            sectionErrors.clear()
        } else {
            pendingSections.remove(key)
            result.error?.let { sectionErrors[key] = it }
        }
        sectionErrors.putAll(result.sectionErrors)
        state = result.fields
        feedback.setText(when {
            result.scheduleFailed -> R.string.error_schedule
            result.error != null -> errorMessage(result.error)
            result.reportError != null -> R.string.error_report
            result.sectionErrors.isNotEmpty() -> R.string.error_partial
            else -> R.string.checked
        })
        render()
    }

    private fun render() {
        if (samsungDevice) {
            renderSecureFolder()
            renderGalaxyStore()
        }
        refresh.isEnabled = primaryUser && !refreshing && pendingSections.isEmpty()
        sections.forEach { section ->
            val value = state[section.key]
            val ready = when (section.key) {
                "private" -> state["private_ready"]?.toBooleanStrictOrNull()
                "regular" -> state["max"]?.toIntOrNull()?.let {
                    it >= 2 && state["switch"] == "1" && state["switchable"] == "true"
                }
                else -> true
            }
            val pending = section.key in pendingSections
            val error = sectionErrors[section.key]
            section.status.setText(when {
                pending -> R.string.working
                error != null -> errorMessage(error)
                value == "true" -> R.string.restricted
                value == null -> R.string.unknown
                ready == null -> R.string.private_unknown
                ready -> R.string.unrestricted
                section.key == "private" && state["private_oem"] == "false" -> R.string.private_oem_disabled
                else -> R.string.additional_limits
            })
            val operable = primaryUser && !refreshing && !pending && value != null
            section.enable.isEnabled = operable && (value == "true" || ready != true)
            val canRestore = state["${section.key}_changed"] == "true" ||
                (section.key == "work" && state["work_requested"] == "true")
            section.restore.visibility = if (canRestore) View.VISIBLE else View.GONE
            section.restore.isEnabled = operable && canRestore
        }
        renderCrashGuardStatus()
    }

    private fun renderCrashGuardStatus() {
        val summary = CrashGuard.evaluateUiStatus(
            reportFields = state,
            remoteResetEpoch = remoteResetEpoch,
        )
        val (text, colorAttr) = when (summary.status) {
            CrashGuard.UiStatus.BLOCKED ->
                getString(R.string.guard_status_blocked) to androidx.appcompat.R.attr.colorError
            CrashGuard.UiStatus.RESET_PENDING ->
                getString(R.string.guard_status_reset_pending) to androidx.appcompat.R.attr.colorPrimary
            CrashGuard.UiStatus.ATTEMPTING ->
                getString(R.string.guard_status_attempting, summary.strikes, CrashGuard.MAX_STRIKES) to
                    MaterialR.attr.colorOnSurface
            CrashGuard.UiStatus.HEALTHY ->
                getString(R.string.guard_status_healthy) to androidx.appcompat.R.attr.colorPrimary
            CrashGuard.UiStatus.MISSING ->
                getString(R.string.guard_status_missing) to MaterialR.attr.colorOnSurfaceVariant
            CrashGuard.UiStatus.UNREADABLE ->
                getString(R.string.guard_status_unreadable) to androidx.appcompat.R.attr.colorError
            CrashGuard.UiStatus.INVALID ->
                getString(R.string.guard_status_invalid) to androidx.appcompat.R.attr.colorError
            CrashGuard.UiStatus.UNKNOWN ->
                getString(R.string.guard_status_unknown) to MaterialR.attr.colorOnSurfaceVariant
        }
        guardStatus.text = text
        guardStatus.setTextColor(MaterialColors.getColor(guardStatus, colorAttr))
    }

    private fun errorMessage(code: String?) = when (code) {
        "unreadable" -> R.string.error_unreadable
        "save" -> R.string.error_save
        "oem" -> R.string.error_oem
        "root" -> R.string.error_root
        "timeout" -> R.string.error_timeout
        "command" -> R.string.error_root_or_command
        "owner" -> R.string.error_owner
        "primary" -> R.string.error_primary
        "admin" -> R.string.error_admin
        "private_exists" -> R.string.error_private_exists
        "users_exist" -> R.string.error_users_exist
        "resetprop" -> R.string.error_resetprop
        else -> if (code == null) R.string.error_root_or_command else R.string.error_change
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}

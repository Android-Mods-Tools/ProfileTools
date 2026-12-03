package net.ryuya_dev.profiletools

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.os.UserManager
import android.provider.Settings
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textview.MaterialTextView

class MainActivity : AppCompatActivity() {
    private data class Section(
        val key: String, val status: TextView, val enable: MaterialButton,
        val restore: MaterialButton
    )

    private val sections = mutableListOf<Section>()
    private lateinit var feedback: TextView
    private lateinit var refresh: MaterialButton
    private var state = emptyMap<String, String>()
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
        scroll.addView(content)
        setContentView(scroll)
        label(content, R.string.app_name, 28)
        feedback = label(content, if (primaryUser) R.string.unknown else R.string.error_primary, 14)
        refresh = button(content, R.string.refresh) { runAction("status") }
        section(content, "work", R.string.work_title, R.string.work_body)
        section(content, "private", R.string.private_title, R.string.private_warning)
        section(content, "regular", R.string.regular_title, R.string.regular_body)
        render()
    }

    override fun onResume() {
        super.onResume()
        if (primaryUser && pendingSections.isEmpty()) runAction("resume")
    }

    private fun section(parent: LinearLayout, key: String, title: Int, description: Int) {
        val card = MaterialCardView(this)
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(13), dp(16), dp(10))
        }
        card.addView(body)
        parent.addView(card, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(12) })
        label(body, title, 21)
        if (key != "private") label(body, description, 13)
        val status = label(body, R.string.unknown, 15).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            setPadding(0, dp(5), 0, dp(5))
        }
        val enable = button(body, R.string.enable, primary = true) {
            if (key == "private") {
                MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.private_title)
                    .setMessage(R.string.private_warning)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.enable) { _, _ -> runAction("private_enable") }
                    .show()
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

    private fun openSettings(action: String) {
        try {
            startActivity(Intent(action))
        } catch (_: ActivityNotFoundException) {
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }

    private fun label(parent: LinearLayout, res: Int, size: Int) =
        MaterialTextView(this).apply {
            setText(res)
            textSize = size.toFloat()
            parent.addView(this)
        }

    private fun button(parent: LinearLayout, title: Int, primary: Boolean = false, click: () -> Unit) =
        MaterialButton(this, null, if (primary) com.google.android.material.R.attr.materialButtonStyle
            else com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            setText(title)
            setOnClickListener { click() }
            parent.addView(this)
        }

    private fun runAction(action: String) {
        if (!primaryUser) return
        val section = sections.find { action.startsWith("${it.key}_") }
        if (section == null) {
            if (refreshing) return
            refreshing = true
            feedback.setText(R.string.working)
        } else {
            if (!pendingSections.add(section.key)) return
            sectionErrors.remove(section.key)
        }
        render()

        val profiles = (application as ProfileToolsApp).profiles
        ProfileState.commands.execute {
            val result = runCatching {
                profiles.execute(action, SystemClock.elapsedRealtime() + 30_000L)
            }.getOrElse { ProfileState.Result(emptyMap(), "command") }
            if (result.error in listOf("timeout", "root", "command")) profiles.scheduleRecovery()
            runOnUiThread {
                if (isDestroyed || isFinishing) return@runOnUiThread
                // A failed shell without a report must not erase the other cards.
                if (result.fields.keys.containsAll(listOf("work", "private", "regular"))) {
                    state = result.fields
                }
                if (section == null) {
                    refreshing = false
                    if (result.error == null) {
                        feedback.setText(R.string.checked)
                        sectionErrors.clear()
                    } else {
                        feedback.setText(errorMessage(result.error))
                    }
                } else {
                    pendingSections.remove(section.key)
                    result.error?.let { sectionErrors[section.key] = it }
                }
                render()
            }
        }
    }

    private fun render() {
        refresh.isEnabled = primaryUser && !refreshing
        sections.forEach { section ->
            val value = state[section.key]
            val ready = when (section.key) {
                "private" -> state["private_ready"] == "true"
                "regular" -> (state["max"]?.toIntOrNull() ?: 0) >= 2 &&
                    state["switch"] == "1" && state["switchable"] == "true"
                else -> true
            }
            val pending = section.key in pendingSections
            val error = sectionErrors[section.key]
            section.status.setText(when {
                pending -> R.string.working
                error != null -> errorMessage(error)
                section.key == "private" && value == "false" && !ready && state["private_oem"] == "false" -> R.string.private_oem_disabled
                value == "true" -> R.string.restricted
                value == "false" && ready -> R.string.unrestricted
                value == "false" -> R.string.additional_limits
                else -> R.string.unknown
            })
            section.enable.isEnabled = primaryUser && !pending && (value != "false" || !ready)
            section.restore.visibility = if (state["${section.key}_changed"] == "true") View.VISIBLE else View.GONE
            section.restore.isEnabled = primaryUser && !pending
        }
    }

    private fun errorMessage(code: String?) = when (code) {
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

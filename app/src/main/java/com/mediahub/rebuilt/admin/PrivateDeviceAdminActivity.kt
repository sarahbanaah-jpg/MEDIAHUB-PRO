package com.mediahub.rebuilt.admin

import android.app.AlertDialog
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.mediahub.rebuilt.auth.SupabaseAuth
import org.json.JSONObject

/** Owner-only installation directory. The Edge Function independently verifies the owner JWT. */
class PrivateDeviceAdminActivity : AppCompatActivity() {
    private lateinit var root: LinearLayout
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val session = SupabaseAuth.currentSession(this)
        if (session == null || !session.email.equals("leonelsquare7@gmail.com", true)) {
            finish()
            return
        }
        window.statusBarColor = 0xFF080607.toInt()
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(24), dp(18), dp(24))
            setBackgroundColor(0xFF080607.toInt())
        }
        page.addView(label("PRIVATE OWNER AREA", 0xFFFF3789.toInt(), 11f, true))
        page.addView(label("Device Community", 0xFFFFFFFF.toInt(), 26f, true))
        page.addView(label("Registered installations · owner access only", 0xFFB8AAB1.toInt(), 13f))
        status = label("Loading private device records…", 0xFFFFFFFF.toInt(), 13f)
        page.addView(status)
        page.addView(button("REFRESH DIRECTORY") { loadDevices() })
        val scroll = ScrollView(this)
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(root)
        page.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        page.addView(button("CLOSE") { finish() })
        setContentView(page)
        loadDevices()
    }

    private fun loadDevices() {
        status.text = "Verifying owner access and loading installations…"
        root.removeAllViews()
        SupabaseAuth.loadPrivateDeviceDirectory(this) { result ->
            if (isFinishing) return@loadPrivateDeviceDirectory
            result.onSuccess { json ->
                val devices = json.optJSONArray("devices")
                val total = json.optInt("total_devices", devices?.length() ?: 0)
                val active = json.optInt("active_90_days", 0)
                status.text = "Total: $total · Active in 90 days: $active · Models: ${json.optInt("model_count", 0)}"
                if (devices == null || devices.length() == 0) {
                    root.addView(label("No registered installations.", 0xFFB8AAB1.toInt(), 13f))
                } else {
                    for (i in 0 until devices.length()) {
                        val item = devices.optJSONObject(i) ?: continue
                        root.addView(deviceCard(item))
                    }
                }
            }.onFailure { error ->
                status.text = "Directory unavailable"
                Toast.makeText(this, error.message ?: "Owner verification failed.", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun deviceCard(item: JSONObject): TextView {
        val id = item.optString("installation_id")
        val title = listOf(item.optString("manufacturer"), item.optString("model"))
            .filter { it.isNotBlank() }.joinToString(" ").ifBlank { "Unknown Android device" }
        val details = "Android ${item.optString("android_version")} · API ${item.optInt("sdk_int")}\n" +
            "MEDIAHUB-PRO ${item.optString("app_version")} (${item.optInt("app_version_code")})\n" +
            "ABI: ${item.optString("primary_abi")}\nLast seen: ${item.optString("last_seen")}\nID: $id"
        return label("$title\n$details\n\nTAP TO REMOVE", 0xFFFFFFFF.toInt(), 13f).apply {
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = GradientDrawable().apply {
                setColor(0xFF191217.toInt()); cornerRadius = dp(16).toFloat()
                setStroke(dp(1), 0x33FF3789)
            }
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
            setOnClickListener {
                AlertDialog.Builder(this@PrivateDeviceAdminActivity)
                    .setTitle("Remove this installation?")
                    .setMessage("$title\n\nThis deletes its device-directory record.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Remove") { _, _ ->
                        SupabaseAuth.deletePrivateDevice(this@PrivateDeviceAdminActivity, id) { result ->
                            if (isFinishing) return@deletePrivateDevice
                            result.onSuccess { loadDevices() }
                                .onFailure { Toast.makeText(this@PrivateDeviceAdminActivity, it.message ?: "Delete failed.", Toast.LENGTH_LONG).show() }
                        }
                    }.show()
            }
        }
    }

    private fun button(text: String, action: () -> Unit) = label(text, 0xFFFFFFFF.toInt(), 12f, true).apply {
        gravity = Gravity.CENTER
        setPadding(dp(14), dp(14), dp(14), dp(14))
        background = GradientDrawable().apply { setColor(0xFF492038.toInt()); cornerRadius = dp(14).toFloat() }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8); bottomMargin = dp(8) }
        setOnClickListener { action() }
    }

    private fun label(textValue: String, color: Int, size: Float, bold: Boolean = false) =
        TextView(this).apply {
            text = textValue; setTextColor(color); textSize = size
            if (bold) setTypeface(null, Typeface.BOLD)
            setPadding(0, dp(5), 0, dp(5))
        }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}

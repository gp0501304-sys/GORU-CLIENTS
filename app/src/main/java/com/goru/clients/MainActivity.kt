package com.goru.clients

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.*
import androidx.webkit.Profile
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import androidx.webkit.WebStorageCompat
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.util.UUID

class MainActivity : Activity() {
    data class Tab(val id: String, var name: String, var url: String, var locked: Boolean,
                   var lockedUrl: String? = null, var web: WebView? = null, var profile: Profile? = null)

    private val tabs = mutableListOf<Tab>()
    private val prefs by lazy { getSharedPreferences("goru_tabs", MODE_PRIVATE) }
    private lateinit var root: FrameLayout
    private lateinit var strip: LinearLayout
    private lateinit var webArea: FrameLayout
    private lateinit var panel: LinearLayout
    private lateinit var address: EditText
    private lateinit var lock: Button
    private lateinit var lockedAddress: TextView
    private var active = 0
    private var profileWarningShown = false
    private val supportsProfiles get() = WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        window.statusBarColor = 0xFF101318.toInt()
        window.navigationBarColor = 0xFF101318.toInt()
        window.decorView.systemUiVisibility = 0
        buildUi()
        restore()
        if (tabs.isEmpty()) addTab()
        showTab()
    }

    private fun buildUi() {
        root = FrameLayout(this).apply {
            setBackgroundColor(0xFF101318.toInt())
            fitsSystemWindows = true
        }
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        strip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(4, 4, 4, 4)
        }
        strip.setBackgroundColor(0xFF202733.toInt())
        val tabsScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = true
            isFillViewport = false
            setBackgroundColor(0xFF202733.toInt())
            addView(strip, ViewGroup.LayoutParams(-2, -1))
        }
        val tabBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(0xFF202733.toInt())
        }
        val newTabButton = Button(this).apply {
            text = "+ New"
            isAllCaps = false
            textSize = 13f
            setOnClickListener { addTab() }
        }
        tabBar.addView(newTabButton, LinearLayout.LayoutParams(78, -1))
        tabBar.addView(tabsScroll, LinearLayout.LayoutParams(0, -1, 1f))
        webArea = FrameLayout(this)
        column.addView(tabBar, LinearLayout.LayoutParams(-1, 58))
        column.addView(webArea, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(column, FrameLayout.LayoutParams(-1, -1))
        val floating = Button(this).apply {
            text = "URL"
            textSize = 14f
            isAllCaps = false
            contentDescription = "Open Address Lock Panel"
            elevation = 12f
            setOnClickListener { panel.visibility = if (panel.visibility == View.VISIBLE) View.GONE else View.VISIBLE }
        }
        root.addView(floating, FrameLayout.LayoutParams(72, 60, Gravity.END or Gravity.BOTTOM).apply {
            setMargins(0, 0, 18, 22)
        })
        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(12, 12, 12, 12)
            setBackgroundColor(0xFF252B35.toInt()); visibility = View.GONE
        }
        panel.addView(TextView(this).apply {
            text = "Address Lock Panel"
            textSize = 18f
            setTextColor(-1)
            setPadding(4, 0, 4, 8)
        })
        address = EditText(this).apply {
            hint = "Website address"; setSingleLine(true); imeOptions = EditorInfo.IME_ACTION_GO
            setTextColor(-1); setHintTextColor(0xFFB0B7C3.toInt())
            setOnEditorActionListener { _, action, _ ->
                if (action == EditorInfo.IME_ACTION_GO) { openAddress(); true } else false
            }
        }
        panel.addView(address)
        lockedAddress = TextView(this).apply {
            textSize = 12f
            setTextColor(0xFFD1D8E0.toInt())
            setPadding(4, 6, 4, 6)
        }
        panel.addView(lockedAddress)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val go = Button(this).apply { text = "Open"; setOnClickListener { openAddress() } }
        lock = Button(this).apply { text = "Lock website"; setOnClickListener { toggleLock() } }
        val rename = Button(this).apply { text = "Rename"; setOnClickListener { renameTab() } }
        val clear = Button(this).apply { text = "Clear ALL data"; setOnClickListener { clearTabData() } }
        row.addView(go, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(lock, LinearLayout.LayoutParams(0, -2, 1f))
        panel.addView(row)
        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row2.addView(rename, LinearLayout.LayoutParams(0, -2, 1f))
        row2.addView(clear, LinearLayout.LayoutParams(0, -2, 1f))
        panel.addView(row2)
        root.addView(panel, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply {
            setMargins(12, 12, 12, 90)
        })
        setContentView(root)
    }

    private fun restore() {
        try {
            val data = JSONArray(prefs.getString("tabs", "[]"))
            for (i in 0 until data.length()) {
                val o = data.getJSONObject(i)
                val savedUrl = o.optString("url", "https://www.google.com")
                val isLocked = o.optBoolean("locked", false)
                tabs += Tab(o.optString("id", UUID.randomUUID().toString()),
                    o.optString("name", "Tab ${i + 1}"),
                    savedUrl, isLocked,
                    o.optString("lockedUrl", "").takeIf { isLocked && it.isNotBlank() } ?: if (isLocked) savedUrl else null)
            }
            active = prefs.getInt("active", 0).coerceIn(0, (tabs.size - 1).coerceAtLeast(0))
        } catch (_: Exception) { tabs.clear() }
    }

    private fun save() {
        val array = JSONArray()
        tabs.forEach { t -> array.put(JSONObject().apply {
            put("id", t.id); put("name", t.name); put("url", t.url); put("locked", t.locked)
            t.lockedUrl?.let { put("lockedUrl", it) }
        }) }
        prefs.edit().putString("tabs", array.toString()).putInt("active", active).apply()
    }

    private fun addTab() {
        tabs += Tab(UUID.randomUUID().toString(), "Tab ${tabs.size + 1}", "https://www.google.com", false)
        active = tabs.lastIndex
        createWeb(tabs[active]); save(); showTab()
    }

    private fun createWeb(tab: Tab) {
        if (tab.web != null) return
        // Never silently fall back to Android's shared default WebView profile.
        if (!supportsProfiles) {
            if (!profileWarningShown) {
                profileWarningShown = true
                Toast.makeText(this,
                    "Separate tab sessions are not supported by this device's WebView. Update Android System WebView or Chrome to continue.",
                    Toast.LENGTH_LONG).show()
            }
            return
        }
        val view = WebView(this)
        view.settings.javaScriptEnabled = true
        view.settings.domStorageEnabled = true
        view.webChromeClient = WebChromeClient()
        view.webViewClient = object : WebViewClient() {
            override fun onPageFinished(v: WebView, url: String) {
                tab.url = url
                if (tab.name.startsWith("Tab ")) {
                    URI(url).host?.takeIf { it.isNotBlank() }?.let { tab.name = it.removePrefix("www.") }
                }
                save(); drawTabs()
                if (tabs.getOrNull(active) === tab) address.setText(url)
            }
        }
        try {
            // Stable profile name is derived from the saved tab ID, so Chromium
            // reopens the same on-disk browsing profile after app restarts.
            val profileName = "goru_" + tab.id.replace("-", "")
            val p = ProfileStore.getInstance().getOrCreateProfile(profileName)
            WebViewCompat.setProfile(view, p.name)
            tab.profile = p
        } catch (_: Exception) {
            view.destroy()
            Toast.makeText(this,
                "Could not create an isolated profile for this tab. The tab was not opened to avoid sharing another tab's login.",
                Toast.LENGTH_LONG).show()
            return
        }
        tab.web = view
        view.loadUrl(tab.url)
    }

    private fun showTab() {
        val tab = tabs.getOrNull(active) ?: return
        createWeb(tab)
        webArea.removeAllViews()
        (tab.web?.parent as? ViewGroup)?.removeView(tab.web)
        tab.web?.let { webArea.addView(it, FrameLayout.LayoutParams(-1, -1)) }
        address.setText(tab.url)
        lock.text = if (tab.locked) "Unlock Website" else "Lock Website"
        lockedAddress.text = if (tab.locked) "Locked address: ${tab.lockedUrl ?: tab.url}" else "No website address is locked for this tab."
        drawTabs(); save()
    }

    private fun drawTabs() {
        strip.removeAllViews()
        tabs.forEachIndexed { index, tab ->
            strip.addView(Button(this).apply {
                text = (if (index == active) "● " else "") + tab.name
                isAllCaps = false
                textSize = 13f
                minWidth = 110
                setPadding(12, 0, 12, 0)
                setOnClickListener { active = index; showTab() }
                setOnLongClickListener { active = index; showTab(); renameTab(); true }
            }, LinearLayout.LayoutParams(-2, 48).apply { setMargins(3, 0, 3, 0) })
        }
    }

    private fun openAddress() {
        val tab = tabs.getOrNull(active) ?: return
        val raw = address.text.toString().trim()
        if (raw.isBlank()) return
        val url = when {
            raw.startsWith("http://", true) || raw.startsWith("https://", true) -> raw
            raw.contains(" ") || !raw.contains(".") ->
                "https://www.google.com/search?q=" + android.net.Uri.encode(raw)
            else -> "https://$raw"
        }
        if (tab.locked && url != tab.lockedUrl) {
            address.setText(tab.lockedUrl ?: tab.url)
            Toast.makeText(this, "Unlock this tab before changing its saved website address.", Toast.LENGTH_SHORT).show()
            return
        }
        tab.url = url; tab.web?.loadUrl(url); panel.visibility = View.GONE; save()
    }

    private fun toggleLock() {
        val tab = tabs.getOrNull(active) ?: return
        tab.locked = !tab.locked
        tab.lockedUrl = if (tab.locked) tab.url else null
        lock.text = if (tab.locked) "Unlock Website" else "Lock Website"
        lockedAddress.text = if (tab.locked) "Locked address: ${tab.lockedUrl ?: tab.url}" else "No website address is locked for this tab."
        save()
        Toast.makeText(this, if (tab.locked) "Website address saved as locked" else "Website unlocked",
            Toast.LENGTH_SHORT).show()
    }

    private fun renameTab() {
        val tab = tabs.getOrNull(active) ?: return
        val field = EditText(this).apply { setText(tab.name); setSelection(text.length) }
        AlertDialog.Builder(this).setTitle("Rename tab").setView(field)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                field.text.toString().trim().takeIf { it.isNotEmpty() }?.let { tab.name = it }
                save(); drawTabs()
            }.show()
    }

    private fun clearTabData() {
        val tab = tabs.getOrNull(active) ?: return
        AlertDialog.Builder(this).setTitle("Clear ALL data for this tab?")
            .setMessage("This clears this tab's isolated profile data: cookies, website login/session storage, local storage, and network cache. Other tabs and their sessions are not affected. The tab name and saved address remain. The page will reload afterward.")
            .setNegativeButton("Cancel", null).setPositiveButton("Clear ALL") { _, _ ->
                val profile = tab.profile
                if (profile == null) {
                    Toast.makeText(this, "This tab has no isolated profile, so its data was not cleared.", Toast.LENGTH_LONG).show()
                } else if (!WebViewFeature.isFeatureSupported(WebViewFeature.DELETE_BROWSING_DATA)) {
                    Toast.makeText(this, "Update Android System WebView/Chrome to support complete per-tab data clearing. No data was cleared.", Toast.LENGTH_LONG).show()
                } else {
                    // DELETE_BROWSING_DATA clears the data belonging to this Profile's
                    // WebStorage, including network cache, cookies and JavaScript storage.
                    WebStorageCompat.deleteBrowsingData(profile.webStorage, Runnable {
                        runOnUiThread {
                            tab.web?.clearHistory()
                            tab.web?.reload()
                            Toast.makeText(this, "This tab's cookies, site data and cache were cleared.", Toast.LENGTH_LONG).show()
                        }
                    })
                }
            }.show()
    }

    @Deprecated("Deprecated in Android, retained for back navigation compatibility")
    override fun onBackPressed() {
        val web = tabs.getOrNull(active)?.web
        if (web?.canGoBack() == true) web.goBack() else super.onBackPressed()
    }

    override fun onPause() {
        tabs.forEach { it.web?.url?.let { url -> it.url = url } }
        save(); super.onPause()
    }

    override fun onDestroy() { save(); super.onDestroy() }
}

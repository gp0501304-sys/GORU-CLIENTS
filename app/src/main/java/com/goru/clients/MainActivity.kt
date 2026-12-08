package com.goru.clients

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.content.Context
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.webkit.WebStorageCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

private data class BrowserTab(
    val id: String,
    var url: String = "about:blank",
    var title: String = "New tab",
    var customName: String? = null,
    var lockedAddress: String? = null,
    var desktopMode: Boolean = false
)

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("goru_browser", MODE_PRIVATE) }
    private val tabs = mutableListOf<BrowserTab>()
    private var selectedIndex = 0
    private var activeWebView: WebView? = null
    private lateinit var tabStrip: LinearLayout
    private lateinit var browserHost: LinearLayout
    private lateinit var addressBar: EditText
    private lateinit var statusText: TextView
    private lateinit var activeTabName: TextView
    private lateinit var desktopViewButton: Button
    private val mobileUserAgent by lazy { android.webkit.WebSettings.getDefaultUserAgent(this) }

    private val profileSupported: Boolean
        get() = WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
    private val clearSupported: Boolean
        get() = WebViewFeature.isFeatureSupported(WebViewFeature.DELETE_BROWSING_DATA)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Keep system bars visible and force content below them, including Android 15+.
        window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN)
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_VISIBLE or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        window.statusBarColor = Color.rgb(245, 247, 250)
        window.navigationBarColor = Color.rgb(245, 247, 250)

        loadTabs()
        buildInterface()
        if (!profileSupported) {
            statusText.text = "Update Android System WebView to enable isolated tab profiles."
            Toast.makeText(this, "This device's WebView does not support separate profiles. Update Android System WebView or Chrome.", Toast.LENGTH_LONG).show()
        } else {
            showTab(selectedIndex)
        }
    }

    private fun loadTabs() {
        val saved = prefs.getString("tabs", null)
        if (saved != null) {
            try {
                val array = JSONArray(saved)
                for (i in 0 until array.length()) {
                    val item = array.getJSONObject(i)
                    tabs.add(BrowserTab(item.getString("id"), item.optString("url", "about:blank"), item.optString("title", "Tab ${i + 1}"), item.optString("customName").takeIf { it.isNotBlank() }, item.optString("lockedAddress").takeIf { it.isNotBlank() }, item.optBoolean("desktopMode", false)))
                }
                selectedIndex = prefs.getInt("selected", 0).coerceIn(0, (tabs.size - 1).coerceAtLeast(0))
            } catch (_: Exception) { tabs.clear() }
        }
        if (tabs.isEmpty()) repeat(10) { tabs.add(newTab()) }
        // On every app launch, restore each locked tab to its saved starting address.
        tabs.forEach { tab -> tab.lockedAddress?.let { tab.url = it } }
        saveTabs()
    }

    private fun newTab(): BrowserTab = BrowserTab(UUID.randomUUID().toString().replace("-", ""))

    private fun saveTabs() {
        val array = JSONArray()
        tabs.forEach { tab ->
            array.put(JSONObject().put("id", tab.id).put("url", tab.url).put("title", tab.title).put("customName", tab.customName ?: "").put("lockedAddress", tab.lockedAddress ?: "").put("desktopMode", tab.desktopMode))
        }
        prefs.edit().putString("tabs", array.toString()).putInt("selected", selectedIndex).apply()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun buildInterface() {
        val root = android.widget.FrameLayout(this).apply {
            setBackgroundColor(Color.rgb(245, 247, 250))
            fitsSystemWindows = true
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }

        val activeTabHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(5), dp(4), dp(5))
        }
        activeTabName = TextView(this).apply {
            text = "Tab 1"
            textSize = 23f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(24, 39, 63))
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        activeTabHeader.addView(activeTabName, LinearLayout.LayoutParams(0, dp(76), 1f))
        val headerActions = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        val clearActiveTabButton = Button(this).apply {
            text = "Clear Data"
            textSize = 10f
            isAllCaps = false
            minWidth = 0
            minimumWidth = 0
            setPadding(dp(5), 0, dp(5), 0)
            setOnClickListener { clearTabData(selectedIndex) }
        }
        headerActions.addView(clearActiveTabButton, LinearLayout.LayoutParams(dp(94), dp(34)))
        desktopViewButton = Button(this).apply {
            text = "Desktop View: OFF"
            textSize = 10f
            isAllCaps = false
            minWidth = 0
            minimumWidth = 0
            setPadding(dp(3), 0, dp(3), 0)
            setOnClickListener { toggleDesktopView() }
        }
        headerActions.addView(desktopViewButton, LinearLayout.LayoutParams(dp(120), dp(34)))
        activeTabHeader.addView(headerActions)
        content.addView(activeTabHeader, LinearLayout.LayoutParams(-1, dp(82)))

        // Address and navigation controls are available from the floating Browser button.
        addressBar = EditText(this).apply {
            hint = "Search or enter website"
            setSingleLine(true)
            textSize = 14f
            setPadding(dp(12), 0, dp(8), 0)
            setBackgroundColor(Color.WHITE)
            imeOptions = EditorInfo.IME_ACTION_GO
            setOnEditorActionListener { _, action, _ ->
                if (action == EditorInfo.IME_ACTION_GO || action == EditorInfo.IME_ACTION_DONE) {
                    navigateFromAddress()
                    true
                } else false
            }
        }

        statusText = TextView(this).apply {
            text = "Each tab has its own isolated browsing profile"
            textSize = 11f
            setTextColor(Color.DKGRAY)
            setPadding(dp(4), dp(2), dp(4), dp(4))
        }
        content.addView(statusText, LinearLayout.LayoutParams(-1, dp(24)))

        browserHost = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.WHITE) }
        content.addView(browserHost, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(content, android.widget.FrameLayout.LayoutParams(-1, -1))

        val floatingTabs = Button(this).apply {
            text = "☷  Tabs"
            textSize = 14f
            isAllCaps = false
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.rgb(35, 95, 175)))
            elevation = dp(8).toFloat()
            setPadding(dp(16), 0, dp(16), 0)
            setOnClickListener { showTabManager() }
        }
        val floatingParams = android.widget.FrameLayout.LayoutParams(-2, dp(52), Gravity.BOTTOM or Gravity.END)
        floatingParams.setMargins(dp(12), dp(12), dp(16), dp(18))
        root.addView(floatingTabs, floatingParams)
        val floatingBrowser = Button(this).apply {
            text = "⌕  Browser"
            textSize = 14f
            isAllCaps = false
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.rgb(30, 135, 105)))
            elevation = dp(8).toFloat()
            setPadding(dp(14), 0, dp(14), 0)
            setOnClickListener { showBrowserControls() }
        }
        // Keep Browser stacked directly above Tabs on the bottom-right.
        val browserParams = android.widget.FrameLayout.LayoutParams(-2, dp(52), Gravity.BOTTOM or Gravity.END)
        browserParams.setMargins(dp(12), dp(12), dp(16), dp(78))
        root.addView(floatingBrowser, browserParams)
        setContentView(root)
    }

    private fun showBrowserControls() {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(4))
        }
        val addressRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        // A dismissed dialog keeps its view hierarchy; detach the shared address field
        // before attaching it to the next Browser Controls dialog.
        (addressBar.parent as? ViewGroup)?.removeView(addressBar)
        addressBar.setText(tabs.getOrNull(selectedIndex)?.url?.takeUnless { it == "about:blank" } ?: "")
        addressRow.addView(addressBar, LinearLayout.LayoutParams(0, dp(48), 1f))
        addressRow.addView(actionButton("GO") { navigateFromAddress() }, LinearLayout.LayoutParams(dp(60), dp(46)))
        panel.addView(addressRow, LinearLayout.LayoutParams(-1, dp(52)))

        val navRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        navRow.addView(actionButton("‹ Back") { activeWebView?.let { if (it.canGoBack()) it.goBack() } }, LinearLayout.LayoutParams(0, dp(48), 1f))
        navRow.addView(actionButton("Next ›") { activeWebView?.let { if (it.canGoForward()) it.goForward() } }, LinearLayout.LayoutParams(0, dp(48), 1f))
        navRow.addView(actionButton("↻ Refresh") { activeWebView?.reload() }, LinearLayout.LayoutParams(0, dp(48), 1f))
        navRow.addView(actionButton("+ New Tab") { addTab() }, LinearLayout.LayoutParams(0, dp(48), 1f))
        panel.addView(navRow, LinearLayout.LayoutParams(-1, dp(52)))

        android.app.AlertDialog.Builder(this)
            .setTitle("Browser Controls")
            .setView(panel)
            .setNegativeButton("Close", null)
            .show()
    }

    private fun weightParams() = LinearLayout.LayoutParams(0, dp(42), 1f)

    private fun actionButton(label: String, action: () -> Unit): Button =
        Button(this).apply {
            text = label
            textSize = 12f
            isAllCaps = false
            setPadding(dp(3), 0, dp(3), 0)
            setOnClickListener { action() }
        }

    private fun renderTabs() {
        // Tabs are managed from the floating Tabs button.
    }

    private fun showTabManager() {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        val scroll = android.widget.ScrollView(this)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        lateinit var dialog: android.app.AlertDialog
        val tabColors = listOf(
            Color.rgb(225, 240, 255), Color.rgb(255, 235, 225),
            Color.rgb(230, 248, 232), Color.rgb(245, 232, 255),
            Color.rgb(255, 246, 215), Color.rgb(222, 244, 244),
            Color.rgb(255, 229, 239), Color.rgb(235, 237, 255),
            Color.rgb(238, 245, 225), Color.rgb(250, 232, 220)
        )
        tabs.forEachIndexed { index, tab ->
            val tabId = tab.id
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(8), dp(8), dp(8), dp(8))
                setBackgroundColor(tabColors[index % tabColors.size])
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    val currentIndex = tabs.indexOfFirst { it.id == tabId }
                    if (currentIndex >= 0) {
                        dialog.dismiss()
                        showTab(currentIndex)
                    }
                }
            }
            val title = TextView(this).apply {
                text = (tab.customName?.takeIf { it.isNotBlank() } ?: tab.title.takeIf { it != "New tab" } ?: "Tab ${index + 1}") + if (index == selectedIndex) "  • Active" else ""
                textSize = 16f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.rgb(25, 35, 55))
                setPadding(dp(4), dp(3), dp(4), dp(7))
                isClickable = true
                setOnClickListener {
                    val currentIndex = tabs.indexOfFirst { it.id == tabId }
                    if (currentIndex >= 0) {
                        dialog.dismiss()
                        showTab(currentIndex)
                    }
                }
            }
            row.addView(title)
            val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            // Each row action resolves its target by the tab's stable ID.
            actions.addView(actionButton("Tab Name") {
                val currentIndex = tabs.indexOfFirst { it.id == tabId }
                dialog.dismiss()
                if (currentIndex >= 0) renameTab(currentIndex)
            }, LinearLayout.LayoutParams(0, dp(42), 1f))
            actions.addView(actionButton("Clear Data") {
                val currentIndex = tabs.indexOfFirst { it.id == tabId }
                dialog.dismiss()
                if (currentIndex >= 0) clearTabData(currentIndex)
            }, LinearLayout.LayoutParams(0, dp(42), 1f))
            actions.addView(actionButton(if (tab.lockedAddress == null) "Lock URL" else "Unlock") {
                if (tab.lockedAddress == null) {
                    val currentAddress = tab.url.takeIf { it.startsWith("http://") || it.startsWith("https://") }
                    if (currentAddress == null) {
                        Toast.makeText(this, "Open a website in this tab before locking its address", Toast.LENGTH_SHORT).show()
                    } else {
                        tab.lockedAddress = currentAddress
                        saveTabs()
                        Toast.makeText(this, "Starting address locked for this tab", Toast.LENGTH_SHORT).show()
                        dialog.dismiss()
                        showTabManager()
                    }
                } else {
                    tab.lockedAddress = null
                    saveTabs()
                    Toast.makeText(this, "Starting address unlocked", Toast.LENGTH_SHORT).show()
                    dialog.dismiss()
                    showTabManager()
                }
            }, LinearLayout.LayoutParams(0, dp(42), 1f))
            actions.addView(actionButton("Delete") {
                val currentIndex = tabs.indexOfFirst { it.id == tabId }
                dialog.dismiss()
                if (currentIndex >= 0) {
                    closeTab(currentIndex)
                    showTabManager()
                }
            }, LinearLayout.LayoutParams(dp(76), dp(42)))
            row.addView(actions)
            val rowParams = LinearLayout.LayoutParams(-1, -2)
            rowParams.setMargins(0, 0, 0, dp(7))
            list.addView(row, rowParams)
        }
        scroll.addView(list)
        panel.addView(scroll, LinearLayout.LayoutParams(-1, dp(380)))
        dialog = android.app.AlertDialog.Builder(this)
            .setTitle("Tab Manager  •  ${tabs.size} tabs")
            .setView(panel)
            .setPositiveButton("+ New Tab") { _, _ -> addTab() }
            .setNegativeButton("Close", null)
            .create()
        dialog.show()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun showTab(index: Int) {
        if (!profileSupported || index !in tabs.indices) return
        activeWebView?.let { old ->
            browserHost.removeView(old)
            old.stopLoading()
            old.destroy()
        }
        selectedIndex = index
        val tab = tabs[index]
        val profileName = "goru_${tab.id}"
        val webView = WebView(this)
        try {
            WebViewCompat.setProfile(webView, profileName)
        } catch (e: Exception) {
            webView.destroy()
            statusText.text = "Could not create an isolated profile: ${e.message ?: "unsupported WebView"}"
            return
        }
        webView.settings.javaScriptEnabled = true
        webView.settings.userAgentString = if (tab.desktopMode) desktopUserAgent() else mobileUserAgent
        webView.settings.useWideViewPort = tab.desktopMode
        webView.settings.loadWithOverviewMode = tab.desktopMode
        webView.settings.domStorageEnabled = true
        webView.settings.databaseEnabled = true
        webView.settings.loadsImagesAutomatically = true
        webView.settings.javaScriptCanOpenWindowsAutomatically = true
        webView.settings.setSupportMultipleWindows(false)
        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String) {
                if (tabs.getOrNull(selectedIndex)?.id == tab.id) {
                    tab.url = url
                    addressBar.setText(url.takeUnless { it == "about:blank" } ?: "")
                    saveTabs()
                }
            }
        }
        webView.webChromeClient = object : WebChromeClient() {
            override fun onReceivedTitle(view: WebView, title: String?) {
                if (!title.isNullOrBlank()) {
                    tab.title = title
                    if (tabs.getOrNull(selectedIndex)?.id == tab.id) updateActiveTabHeader()
                    renderTabs()
                }
            }
        }
        activeWebView = webView
        browserHost.addView(webView, ViewGroup.LayoutParams(-1, -1))
        addressBar.setText(tab.url.takeUnless { it == "about:blank" } ?: "")
        updateActiveTabHeader()
        updateDesktopViewButton()
        renderTabs()
        if (tab.url != "about:blank") webView.loadUrl(tab.url)
        statusText.text = "Tab ${index + 1} • Separate cookies, cache and site storage"
        saveTabs()
    }

    private fun updateActiveTabHeader() {
        if (!::activeTabName.isInitialized) return
        val tab = tabs.getOrNull(selectedIndex) ?: return
        activeTabName.text = tab.customName?.takeIf { it.isNotBlank() }
            ?: tab.title.takeIf { it.isNotBlank() && it != "New tab" }
            ?: "Tab ${selectedIndex + 1}"
    }

    private fun desktopUserAgent(): String =
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    private fun updateDesktopViewButton() {
        if (!::desktopViewButton.isInitialized) return
        val enabled = tabs.getOrNull(selectedIndex)?.desktopMode == true
        desktopViewButton.text = if (enabled) "Desktop View: ON" else "Desktop View: OFF"
    }

    private fun toggleDesktopView() {
        val tab = tabs.getOrNull(selectedIndex) ?: return
        tab.desktopMode = !tab.desktopMode
        activeWebView?.settings?.let { settings ->
            settings.userAgentString = if (tab.desktopMode) desktopUserAgent() else mobileUserAgent
            settings.useWideViewPort = tab.desktopMode
            settings.loadWithOverviewMode = tab.desktopMode
        }
        saveTabs()
        updateDesktopViewButton()
        activeWebView?.reload()
        Toast.makeText(this, if (tab.desktopMode) "Desktop view enabled for this tab" else "Mobile view enabled for this tab", Toast.LENGTH_SHORT).show()
    }

    private fun navigateFromAddress() {
        val raw = addressBar.text.toString().trim()
        if (raw.isEmpty()) return
        val url = when {
            raw.startsWith("http://", true) || raw.startsWith("https://", true) -> raw
            raw.contains(" ") || !raw.contains(".") -> "https://www.google.com/search?q=" + android.net.Uri.encode(raw)
            else -> "https://$raw"
        }
        tabs.getOrNull(selectedIndex)?.url = url
        saveTabs()
        activeWebView?.loadUrl(url)
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
            .hideSoftInputFromWindow(addressBar.windowToken, 0)
    }

    private fun addTab() {
        // No fixed tab-count limit. Actual capacity depends on device memory and storage.
        tabs.add(newTab())
        saveTabs()
        showTab(tabs.lastIndex)
    }

    private fun closeTab(index: Int) {
        if (tabs.size <= 1) {
            Toast.makeText(this, "At least one tab must remain", Toast.LENGTH_SHORT).show()
            return
        }
        val wasSelected = index == selectedIndex
        tabs.removeAt(index)
        if (index < selectedIndex) selectedIndex--
        else if (wasSelected) selectedIndex = index.coerceAtMost(tabs.lastIndex)
        saveTabs()
        if (wasSelected) showTab(selectedIndex) else renderTabs()
    }

    private fun renameTab(index: Int) {
        val tab = tabs.getOrNull(index) ?: return
        val nameInput = EditText(this).apply {
            setSingleLine(true)
            textSize = 16f
            hint = "Enter tab name"
            setText(tab.customName ?: "")
            setSelection(text.length)
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        android.app.AlertDialog.Builder(this)
            .setTitle("Name Tab ${index + 1}")
            .setView(nameInput)
            .setNegativeButton("Cancel", null)
            .setNeutralButton("Reset") { _, _ ->
                tab.customName = null
                saveTabs()
                updateActiveTabHeader()
                renderTabs()
            }
            .setPositiveButton("Save") { _, _ ->
                val name = nameInput.text.toString().trim()
                tab.customName = name.takeIf { it.isNotEmpty() }
                saveTabs()
                updateActiveTabHeader()
                renderTabs()
            }
            .show()
    }

    private fun clearTabData(index: Int) {
        val tab = tabs.getOrNull(index) ?: return
        android.app.AlertDialog.Builder(this)
            .setTitle("Delete Tab ${index + 1} data?")
            .setMessage("This will clear this tab's cookies, cache and website data. You may be signed out of websites in this tab. Other tabs will not be affected.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Delete") { _, _ ->
                if (!profileSupported || !clearSupported) {
                    Toast.makeText(this, "This WebView version does not support complete per-tab data clearing. Update Android System WebView or Chrome.", Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                try {
                    val profile = androidx.webkit.ProfileStore.getInstance().getOrCreateProfile("goru_${tab.id}")
                    statusText.text = "Clearing cookies, cache and site data for Tab ${index + 1}…"

                    // Clear this profile's HTTP cache using a WebView attached to this profile.
                    val cacheView = if (tabs.getOrNull(selectedIndex)?.id == tab.id && activeWebView != null) {
                        activeWebView!!
                    } else {
                        WebView(this).also { WebViewCompat.setProfile(it, "goru_${tab.id}") }
                    }
                    cacheView.clearCache(true)
                    cacheView.clearFormData()
                    cacheView.clearHistory()

                    var finished = 0
                    var failed = false
                    fun finishPart(ok: Boolean) {
                        runOnUiThread {
                            if (!ok) failed = true
                            finished++
                            if (finished == 2) {
                                if (cacheView !== activeWebView) cacheView.destroy()
                                if (tabs.getOrNull(selectedIndex)?.id == tab.id) {
                                    activeWebView?.clearHistory()
                                    activeWebView?.clearCache(true)
                                    activeWebView?.loadUrl(tab.url)
                                }
                                if (failed) {
                                    statusText.text = "Some Tab ${index + 1} data could not be cleared"
                                    Toast.makeText(this, "Could not completely clear tab data. Update Android System WebView and try again.", Toast.LENGTH_LONG).show()
                                } else {
                                    statusText.text = "Tab ${index + 1}: cookies, cache and website data cleared"
                                    Toast.makeText(this, "Tab ${index + 1} data cleared", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    }

                    // CookieManager is profile-specific in AndroidX WebKit multi-profile mode.
                    profile.cookieManager.removeAllCookies { _ -> finishPart(true) }
                    WebStorageCompat.deleteBrowsingData(profile.webStorage, Runnable { finishPart(true) })
                } catch (e: Exception) {
                    statusText.text = "Could not clear tab data: ${e.message ?: "WebView error"}"
                    Toast.makeText(this, statusText.text, Toast.LENGTH_LONG).show()
                }
            }
            .show()
    }

    override fun onBackPressed() {
        val web = activeWebView
        if (web != null && web.canGoBack()) web.goBack() else super.onBackPressed()
    }

    override fun onPause() {
        activeWebView?.onPause()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        activeWebView?.onResume()
    }

    override fun onDestroy() {
        activeWebView?.let {
            browserHost.removeView(it)
            it.destroy()
        }
        activeWebView = null
        super.onDestroy()
    }
}

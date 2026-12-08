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
import java.util.Locale
import java.text.SimpleDateFormat
import java.util.Date

private data class PayEntry(val id: String, val type: String, val date: String, val amount: Double, val note: String)
private data class UserJavaScript(val id: String, val name: String, val code: String, val enabled: Boolean, val autoRun: Boolean)
private data class UserNote(val id: String, val title: String, val body: String, val updatedAt: Long)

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

    private val panelProfileName = "goru_phonyva_panel"
    private var panelWebView: WebView? = null
    private var panelDialogOpen = false
    private val panelDesktopMode: Boolean
        get() = prefs.getBoolean("panel_desktop_mode", false)
    private val panelUrl: String
        get() = prefs.getString("panel_start_url", "https://panel.phonyva.com/") ?: "https://panel.phonyva.com/"
    private val panelUrlLocked: Boolean
        get() = prefs.getBoolean("panel_start_url_locked", true)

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
        val headerTopActions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val excelSheetButton = Button(this).apply {
            text = "▦ Sheet"
            textSize = 10f
            isAllCaps = false
            minWidth = 0
            minimumWidth = 0
            setPadding(dp(3), 0, dp(3), 0)
            setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.rgb(35, 105, 190)))
            setTextColor(Color.WHITE)
            setOnClickListener { showExcelSheet(selectedIndex) }
        }
        headerTopActions.addView(excelSheetButton, LinearLayout.LayoutParams(dp(76), dp(34)))
        val clearActiveTabButton = Button(this).apply {
            text = "Clear Data"
            textSize = 10f
            isAllCaps = false
            minWidth = 0
            minimumWidth = 0
            setPadding(dp(5), 0, dp(5), 0)
            setOnClickListener { clearTabData(selectedIndex) }
        }
        headerTopActions.addView(clearActiveTabButton, LinearLayout.LayoutParams(dp(94), dp(34)))
        headerActions.addView(headerTopActions)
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

        val floatingPanel = Button(this).apply {
            text = "▣  Panel"
            textSize = 14f
            isAllCaps = false
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.rgb(115, 75, 175)))
            elevation = dp(8).toFloat()
            setPadding(dp(14), 0, dp(14), 0)
            setOnClickListener { showPanelTab() }
        }
        // Dedicated one-tab Panel button, stacked above Browser and Tabs.
        val panelParams = android.widget.FrameLayout.LayoutParams(-2, dp(52), Gravity.BOTTOM or Gravity.END)
        panelParams.setMargins(dp(12), dp(12), dp(16), dp(138))
        root.addView(floatingPanel, panelParams)
        val floatingNotes = Button(this).apply {
            text = "✎  Notes"
            textSize = 14f
            isAllCaps = false
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.rgb(205, 125, 35)))
            elevation = dp(8).toFloat()
            setPadding(dp(14), 0, dp(14), 0)
            setOnClickListener { showNotes() }
        }
        // Notes sits at the bottom-left so it does not overlap the Browser/Panel/Tabs stack.
        val notesParams = android.widget.FrameLayout.LayoutParams(-2, dp(52), Gravity.BOTTOM or Gravity.START)
        notesParams.setMargins(dp(16), dp(12), dp(12), dp(18))
        root.addView(floatingNotes, notesParams)
        setContentView(root)
    }

    private fun userNotes(): MutableList<UserNote> {
        val result = mutableListOf<UserNote>()
        val raw = prefs.getString("user_notes", null) ?: return result
        try {
            val array = JSONArray(raw)
            for (i in 0 until array.length()) {
                val item = array.getJSONObject(i)
                result.add(UserNote(item.optString("id"), item.optString("title"), item.optString("body"), item.optLong("updatedAt")))
            }
        } catch (_: Exception) { }
        return result
    }

    private fun saveUserNotes(notes: List<UserNote>) {
        val array = JSONArray()
        notes.forEach { note ->
            array.put(JSONObject().put("id", note.id).put("title", note.title).put("body", note.body).put("updatedAt", note.updatedAt))
        }
        prefs.edit().putString("user_notes", array.toString()).apply()
    }

    private fun showNotes() {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(list)
        var closeNotesDialog: (() -> Unit)? = null
        fun refresh() {
            list.removeAllViews()
            val notes = userNotes().sortedByDescending { it.updatedAt }
            if (notes.isEmpty()) {
                list.addView(TextView(this).apply {
                    text = "No notes yet. Tap + Add Note to create your first note."
                    textSize = 14f
                    setTextColor(Color.GRAY)
                    setPadding(dp(8), dp(20), dp(8), dp(20))
                })
            }
            notes.forEach { note ->
                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(10), dp(8), dp(10), dp(8))
                    setBackgroundColor(Color.rgb(245, 247, 250))
                }
                card.addView(TextView(this).apply {
                    text = note.title.ifBlank { "Untitled note" }
                    textSize = 16f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(Color.rgb(30, 45, 65))
                })
                card.addView(TextView(this).apply {
                    text = note.body
                    textSize = 13f
                    setTextColor(Color.DKGRAY)
                    maxLines = 5
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setPadding(0, dp(4), 0, dp(4))
                })
                val actions = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.END
                }
                actions.addView(actionButton("Edit") {
                    closeNotesDialog?.invoke()
                    showNoteEditor(note)
                }, LinearLayout.LayoutParams(dp(76), dp(36)))
                actions.addView(actionButton("Delete") {
                    android.app.AlertDialog.Builder(this@MainActivity)
                        .setTitle("Delete note?")
                        .setMessage("This note will be permanently deleted.")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Delete") { _, _ ->
                            saveUserNotes(userNotes().filterNot { it.id == note.id })
                            refresh()
                        }.show()
                }, LinearLayout.LayoutParams(dp(82), dp(36)))
                card.addView(actions)
                list.addView(card, LinearLayout.LayoutParams(-1, -2).apply {
                    bottomMargin = dp(8)
                })
            }
        }
        val scroll = android.widget.ScrollView(this).apply {
            addView(content)
        }
        val dialog = android.app.AlertDialog.Builder(this)
            .setTitle("My Notes")
            .setView(scroll)
            .setPositiveButton("+ Add Note", null)
            .setNegativeButton("Close", null)
            .create()
        closeNotesDialog = { dialog.dismiss() }
        dialog.setOnShowListener {
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
                dialog.dismiss()
                showNoteEditor(null)
            }
        }
        refresh()
        dialog.show()
    }

    private fun showNoteEditor(existing: UserNote?) {
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(4))
        }
        val titleInput = EditText(this).apply {
            hint = "Note title (optional)"
            setSingleLine(true)
            setText(existing?.title ?: "")
        }
        form.addView(titleInput, LinearLayout.LayoutParams(-1, dp(50)))
        val bodyInput = EditText(this).apply {
            hint = "Write your note here..."
            gravity = Gravity.TOP or Gravity.START
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            minLines = 6
            setText(existing?.body ?: "")
            setSelection(text.length)
        }
        form.addView(bodyInput, LinearLayout.LayoutParams(-1, dp(190)))
        android.app.AlertDialog.Builder(this)
            .setTitle(if (existing == null) "Add Note" else "Edit Note")
            .setView(form)
            .setNegativeButton("Cancel", null)
            .setPositiveButton(if (existing == null) "Save Note" else "Update Note") { _, _ ->
                val body = bodyInput.text.toString().trim()
                if (body.isBlank()) {
                    Toast.makeText(this, "Write something before saving", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val notes = userNotes()
                val updated = UserNote(
                    existing?.id ?: UUID.randomUUID().toString(),
                    titleInput.text.toString().trim(),
                    body,
                    System.currentTimeMillis()
                )
                val index = notes.indexOfFirst { it.id == updated.id }
                if (index >= 0) notes[index] = updated else notes.add(updated)
                saveUserNotes(notes)
                Toast.makeText(this, "Note saved", Toast.LENGTH_SHORT).show()
                showNotes()
            }
            .show()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun showPanelTab() {
        val isNewPanelView = panelWebView == null
        val webView = panelWebView ?: WebView(this).also { created ->
            try {
                // Android WebView is Chromium-based and uses the system's installed
                // WebView provider (often Chrome on devices configured that way).
                // Apply an isolated profile when the installed provider supports it.
                if (profileSupported) WebViewCompat.setProfile(created, panelProfileName)
                else Toast.makeText(this, "This WebView provider lacks isolated profiles; Panel will use the default profile.", Toast.LENGTH_LONG).show()
                panelWebView = created
            } catch (e: Exception) {
                created.destroy()
                Toast.makeText(this, "Could not initialize Panel WebView: ${e.message ?: "WebView error"}", Toast.LENGTH_LONG).show()
                return
            }
        }
        webView.setBackgroundColor(Color.WHITE)
        webView.visibility = View.VISIBLE
        webView.alpha = 1f
        webView.isFocusable = true
        webView.isFocusableInTouchMode = true
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.settings.databaseEnabled = true
        webView.settings.setSupportZoom(true)
        webView.settings.builtInZoomControls = true
        webView.settings.displayZoomControls = false
        webView.settings.loadsImagesAutomatically = true
        webView.settings.javaScriptCanOpenWindowsAutomatically = true
        webView.settings.setSupportMultipleWindows(false)
        webView.settings.cacheMode = android.webkit.WebSettings.LOAD_DEFAULT
        applyPanelDesktopMode(webView)
        android.webkit.CookieManager.getInstance().setAcceptCookie(true)
        android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(5), dp(5), dp(5), dp(5))
            setBackgroundColor(Color.WHITE)
            minimumHeight = (resources.displayMetrics.heightPixels * 0.72f).toInt()
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        val loadingStatus = TextView(this).apply {
            text = if (isNewPanelView) "Connecting to Panel…" else "Resuming Panel…"
            textSize = 11f
            setTextColor(Color.DKGRAY)
            setPadding(dp(6), dp(2), dp(6), dp(4))
        }
        webView.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                loadingStatus.text = "Loading: ${url ?: panelUrl}"
            }

            override fun onPageCommitVisible(view: WebView?, url: String?) {
                loadingStatus.text = "Displaying: ${url ?: panelUrl}"
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                loadingStatus.text = "Loaded: ${url ?: panelUrl}"
                if (panelDesktopMode && view != null) {
                    // Some responsive sites still use a phone-width CSS viewport even
                    // after receiving a desktop User-Agent. Set a desktop-sized viewport
                    // after each navigation so their desktop breakpoints are activated.
                    view.evaluateJavascript(
                        "(function(){try{var metas=document.querySelectorAll('meta[name=\\\"viewport\\\"]');" +
                            "if(metas.length){metas.forEach(function(m){m.setAttribute('content','width=1280, initial-scale=1.0, user-scalable=yes');});}" +
                            "else{var m=document.createElement('meta');m.name='viewport';m.content='width=1280, initial-scale=1.0, user-scalable=yes';document.head.appendChild(m);}" +
                            "window.dispatchEvent(new Event('resize'));}catch(e){}})();",
                        null
                    )
                }
            }

            override fun onReceivedError(
                view: WebView?,
                request: android.webkit.WebResourceRequest?,
                error: android.webkit.WebResourceError?
            ) {
                if (request?.isForMainFrame == true) {
                    loadingStatus.text = "Could not load Panel: ${error?.description ?: "Network error"}. Check internet and try again."
                }
            }

            override fun onReceivedHttpError(
                view: WebView?,
                request: android.webkit.WebResourceRequest?,
                errorResponse: android.webkit.WebResourceResponse?
            ) {
                if (request?.isForMainFrame == true) {
                    loadingStatus.text = "Website returned HTTP ${errorResponse?.statusCode ?: "error"}"
                }
            }

            override fun onRenderProcessGone(view: WebView?, detail: android.webkit.RenderProcessGoneDetail?): Boolean {
                loadingStatus.text = "Panel display process stopped. Close and reopen Panel."
                if (panelWebView === view) panelWebView = null
                return true
            }
        }
        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                if (newProgress < 100) loadingStatus.text = "Loading Panel… $newProgress%"
            }

            override fun onConsoleMessage(message: android.webkit.ConsoleMessage?): Boolean {
                if (message != null && message.messageLevel() == android.webkit.ConsoleMessage.MessageLevel.ERROR) {
                    loadingStatus.text = "Page script error: ${message.message().take(110)}"
                }
                return true
            }
        }
        panel.addView(loadingStatus, LinearLayout.LayoutParams(-1, dp(24)))
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val changeUrlButton = actionButton("Change URL") {
            if (panelUrlLocked) {
                Toast.makeText(this, "Unlock the Panel URL before changing it", Toast.LENGTH_SHORT).show()
            } else {
                editPanelUrl(webView)
            }
        }
        controls.addView(changeUrlButton, LinearLayout.LayoutParams(0, dp(44), 1f))
        val lockButton = actionButton(if (panelUrlLocked) "URL Locked" else "Lock URL") { }
        lockButton.setOnClickListener {
            val next = !panelUrlLocked
            prefs.edit().putBoolean("panel_start_url_locked", next).apply()
            lockButton.text = if (next) "URL Locked" else "Lock URL"
            changeUrlButton.isEnabled = !next
            changeUrlButton.alpha = if (next) 0.5f else 1f
            Toast.makeText(this, if (next) "Panel starting URL locked" else "Panel starting URL unlocked", Toast.LENGTH_SHORT).show()
        }
        controls.addView(lockButton, LinearLayout.LayoutParams(0, dp(44), 1f))
        val desktopButton = actionButton(if (panelDesktopMode) "Desktop: ON" else "Desktop: OFF") { }
        desktopButton.setOnClickListener {
            val next = !panelDesktopMode
            prefs.edit().putBoolean("panel_desktop_mode", next).apply()
            applyPanelDesktopMode(webView)
            desktopButton.text = if (next) "Desktop: ON" else "Desktop: OFF"
            val currentUrl = webView.url
            if (!currentUrl.isNullOrBlank()) webView.reload()
            Toast.makeText(this, if (next) "Desktop view enabled" else "Mobile view enabled", Toast.LENGTH_SHORT).show()
        }
        controls.addView(desktopButton, LinearLayout.LayoutParams(0, dp(44), 1f))
        panel.addView(controls, LinearLayout.LayoutParams(-1, dp(48)))
        (webView.parent as? ViewGroup)?.removeView(webView)
        panel.addView(webView, LinearLayout.LayoutParams(-1, 0, 1f))

        val dialog = android.app.AlertDialog.Builder(this)
            .setTitle("Phonyva Panel • Single Tab")
            .setView(panel)
            .setNegativeButton("Close", null)
            .create()
        dialog.setOnDismissListener {
            webView.onPause()
            (webView.parent as? ViewGroup)?.removeView(webView)
            // Keep this WebView instance alive so the next open resumes the same page,
            // navigation history, form state and in-memory website session.
            panelDialogOpen = false
        }
        panelDialogOpen = true
        dialog.show()
        dialog.window?.apply {
            setLayout(
                (resources.displayMetrics.widthPixels * 0.98f).toInt(),
                (resources.displayMetrics.heightPixels * 0.88f).toInt()
            )
            panel.layoutParams = panel.layoutParams.apply {
                width = ViewGroup.LayoutParams.MATCH_PARENT
                height = (resources.displayMetrics.heightPixels * 0.78f).toInt()
            }
            clearFlags(android.view.WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM)
            setSoftInputMode(
                android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                    android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
            )
        }
        webView.onResume()
        webView.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        webView.visibility = View.VISIBLE
        webView.requestFocus(View.FOCUS_DOWN)
        if (isNewPanelView || webView.url.isNullOrBlank() || webView.url == "about:blank") {
            webView.loadUrl(panelUrl)
        }
        changeUrlButton.isEnabled = !panelUrlLocked
        changeUrlButton.alpha = if (panelUrlLocked) 0.5f else 1f
    }

    private fun applyPanelDesktopMode(webView: WebView) {
        val desktop = panelDesktopMode
        val chromeVersion = Regex("Chrome/([0-9.]+)")
            .find(mobileUserAgent)?.groupValues?.getOrNull(1) ?: "120.0.0.0"
        // Use a real desktop OS/browser identity. Merely removing "Mobile" from
        // Android's UA still identifies the device as Android to responsive sites.
        webView.settings.userAgentString = if (desktop) {
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$chromeVersion Safari/537.36"
        } else {
            mobileUserAgent
        }
        webView.settings.useWideViewPort = desktop
        webView.settings.loadWithOverviewMode = desktop
        webView.settings.layoutAlgorithm = android.webkit.WebSettings.LayoutAlgorithm.NORMAL
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.settings.loadsImagesAutomatically = true
        webView.settings.blockNetworkImage = false
        webView.settings.useWideViewPort = desktop
        webView.settings.loadWithOverviewMode = desktop
    }

    private fun editPanelUrl(webView: WebView) {
        if (panelUrlLocked) return
        val input = EditText(this).apply {
            hint = "https://example.com"
            setSingleLine(true)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            setText(panelUrl)
            setSelection(text.length)
        }
        android.app.AlertDialog.Builder(this)
            .setTitle("Change Panel starting URL")
            .setView(input)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                val raw = input.text.toString().trim()
                if (raw.isBlank()) {
                    Toast.makeText(this, "Enter a website URL", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val normalized = if (raw.startsWith("https://", true) || raw.startsWith("http://", true)) raw else "https://$raw"
                prefs.edit().putString("panel_start_url", normalized).apply()
                webView.loadUrl(normalized)
                Toast.makeText(this, "Panel starting URL saved", Toast.LENGTH_SHORT).show()
            }
            .show()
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
            val managementActions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            val payButton = actionButton("💰 PAY Management") {
                val currentIndex = tabs.indexOfFirst { it.id == tabId }
                dialog.dismiss()
                if (currentIndex >= 0) showPayDashboard(currentIndex)
            }.apply {
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.rgb(20, 130, 92)))
            }
            managementActions.addView(payButton, LinearLayout.LayoutParams(0, dp(44), 1f).apply { rightMargin = dp(3) })
            val javascriptButton = actionButton("JS  •  JavaScript") {
                val currentIndex = tabs.indexOfFirst { it.id == tabId }
                dialog.dismiss()
                if (currentIndex >= 0) showJavaScriptManager(currentIndex)
            }.apply {
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.rgb(65, 90, 175)))
            }
            managementActions.addView(javascriptButton, LinearLayout.LayoutParams(0, dp(44), 1f).apply { leftMargin = dp(3) })
            val managementParams = LinearLayout.LayoutParams(-1, dp(44))
            managementParams.topMargin = dp(5)
            row.addView(managementActions, managementParams)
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
        // Enable pinch gestures while keeping the on-screen zoom buttons hidden.
        webView.settings.setSupportZoom(true)
        webView.settings.builtInZoomControls = true
        webView.settings.displayZoomControls = false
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
                // Run only scripts that the user explicitly enabled for automatic execution.
                javaScripts(tab).filter { it.enabled && it.autoRun }.forEach { script ->
                    try { view.evaluateJavascript(script.code, null) } catch (_: Exception) { }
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


    private data class SheetData(var columns: Int = 2, val rows: MutableList<MutableList<String>> = mutableListOf())

    private fun loadSheet(): SheetData {
        val data = SheetData()
        val raw = prefs.getString("sheet_data_global", null) ?: return data
        try {
            val obj = JSONObject(raw)
            data.columns = obj.optInt("columns", 2).coerceAtLeast(1)
            val array = obj.optJSONArray("rows") ?: JSONArray()
            for (i in 0 until array.length()) {
                val source = array.optJSONArray(i) ?: JSONArray()
                val row = MutableList(data.columns) { col -> source.optString(col, "") }
                data.rows.add(row)
            }
        } catch (_: Exception) { }
        return data
    }

    private fun saveSheet(data: SheetData) {
        val rows = JSONArray()
        data.rows.forEach { row ->
            val cells = JSONArray()
            repeat(data.columns) { col -> cells.put(row.getOrElse(col) { "" }) }
            rows.put(cells)
        }
        prefs.edit().putString("sheet_data_global", JSONObject()
            .put("columns", data.columns).put("rows", rows).toString()).apply()
    }

    private fun showExcelSheet(tabIndex: Int) {
        if (tabs.getOrNull(tabIndex) == null) return
        val data = loadSheet()
        val colors = listOf(
            Color.rgb(229, 242, 255), Color.rgb(229, 249, 232),
            Color.rgb(255, 242, 218), Color.rgb(244, 232, 255),
            Color.rgb(222, 246, 247), Color.rgb(255, 230, 239),
            Color.rgb(238, 240, 255), Color.rgb(246, 246, 222)
        )
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6), dp(6), dp(6), dp(6))
        }
        val tools = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun sheetButton(label: String, color: Int, action: () -> Unit): Button =
            actionButton(label, action).apply {
                textSize = 10f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                setBackgroundTintList(android.content.res.ColorStateList.valueOf(color))
            }

        // Keep only one sheet dialog alive. Rebuilds must close the previous view
        // so an older, stale sheet cannot remain visible underneath the refreshed one.
        var sheetDialog: android.app.AlertDialog? = null
        fun refreshSheet() {
            saveSheet(data)
            sheetDialog?.dismiss()
            showExcelSheet(tabIndex)
        }

        tools.addView(sheetButton("+ Row", Color.rgb(25, 150, 75)) {
            data.rows.add(MutableList(data.columns) { "" })
            refreshSheet()
        }, LinearLayout.LayoutParams(0, dp(42), 1f))
        tools.addView(sheetButton("+ Column", Color.rgb(35, 105, 205)) {
            data.columns++
            data.rows.forEach { it.add("") }
            refreshSheet()
        }, LinearLayout.LayoutParams(0, dp(42), 1f))
        tools.addView(sheetButton("- Column", Color.rgb(190, 105, 35)) {
            if (data.columns <= 1) {
                Toast.makeText(this, "At least one column must remain", Toast.LENGTH_SHORT).show()
            } else {
                val options = Array(data.columns) { "Column ${it + 1}" }
                android.app.AlertDialog.Builder(this)
                    .setTitle("Remove which column?")
                    .setItems(options) { _, which ->
                        data.columns--
                        data.rows.forEach { if (which < it.size) it.removeAt(which) }
                        refreshSheet()
                    }.show()
            }
        }, LinearLayout.LayoutParams(0, dp(42), 1f))
        tools.addView(sheetButton("- Row", Color.rgb(190, 55, 55)) {
            if (data.rows.isNotEmpty()) {
                android.app.AlertDialog.Builder(this)
                    .setTitle("Remove last row?")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Remove") { _, _ ->
                        data.rows.removeAt(data.rows.lastIndex)
                        saveSheet(data); showExcelSheet(tabIndex)
                    }.show()
            }
        }, LinearLayout.LayoutParams(0, dp(42), 1f))
        panel.addView(tools)

        val horizontal = HorizontalScrollView(this).apply { isFillViewport = false }
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        // Do not add a header row: every spreadsheet cell starts empty and is user-editable.
        data.rows.forEachIndexed { rowIndex, row ->
            val rowView = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            val rowColor = colors[rowIndex % colors.size]
            rowView.addView(TextView(this).apply {
                text = (rowIndex + 1).toString()
                gravity = Gravity.CENTER
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.rgb(35, 45, 65))
                setBackgroundColor(Color.rgb(235, 238, 244))
            }, LinearLayout.LayoutParams(dp(34), dp(48)))
            repeat(data.columns) { col ->
                val cellValue = row.getOrElse(col) { "" }
                val cell = TextView(this).apply {
                    text = cellValue.ifBlank { " " }
                    gravity = Gravity.CENTER_VERTICAL
                    textSize = 13f
                    setTextColor(Color.rgb(30, 40, 55))
                    setPadding(dp(8), 0, dp(5), 0)
                    setBackgroundColor(rowColor)
                    setOnLongClickListener {
                        val editor = EditText(this@MainActivity).apply {
                            setText(data.rows[rowIndex].getOrElse(col) { "" })
                            setSelection(text.length)
                            hint = "Enter cell value"
                        }
                        android.app.AlertDialog.Builder(this@MainActivity)
                            .setTitle("Edit row ${rowIndex + 1}, column ${col + 1}")
                            .setView(editor)
                            .setNegativeButton("Cancel", null)
                            .setPositiveButton("Save") { _, _ ->
                                data.rows[rowIndex][col] = editor.text.toString()
                                refreshSheet()
                            }.show()
                        true
                    }
                }
                var lastTapAt = 0L
                cell.setOnTouchListener { _, event ->
                    if (event.action == android.view.MotionEvent.ACTION_UP) {
                        val now = android.os.SystemClock.elapsedRealtime()
                        if (now - lastTapAt in 1..350) {
                            val value = data.rows[rowIndex].getOrElse(col) { "" }
                            if (value.isNotEmpty()) {
                                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Sheet cell", value))
                                Toast.makeText(this@MainActivity, "Cell copied", Toast.LENGTH_SHORT).show()
                            }
                            lastTapAt = 0L
                        } else lastTapAt = now
                    }
                    false
                }
                rowView.addView(cell, LinearLayout.LayoutParams(dp(128), dp(48)).apply {
                    setMargins(dp(1), dp(1), dp(1), dp(1))
                })
            }
            grid.addView(rowView)
        }
        horizontal.addView(grid)
        val scroll = android.widget.ScrollView(this).apply { addView(horizontal) }
        panel.addView(scroll, LinearLayout.LayoutParams(-1, dp(390), 1f))
        val footer = TextView(this).apply {
            text = "Rows: ${data.rows.size}   •   Double-tap: Copy   •   Long-press: Edit"
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(35, 55, 85))
            setPadding(dp(5), dp(8), dp(5), dp(4))
        }
        panel.addView(footer)
        android.app.AlertDialog.Builder(this)
            .setTitle("Excel Sheet")
            .setView(panel)
            .setPositiveButton("Save Sheet") { _, _ ->
                saveSheet(data)
                Toast.makeText(this, "Sheet saved", Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton("Clear Sheet", null)
            .create().also { dialog ->
                sheetDialog = dialog
                dialog.setOnShowListener {
                    dialog.getButton(android.app.AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
                        android.app.AlertDialog.Builder(this)
                            .setTitle("Clear the shared sheet?")
                            .setMessage("All spreadsheet cells in the app sheet will be cleared.")
                            .setNegativeButton("Cancel", null)
                            .setPositiveButton("Clear") { _, _ ->
                                prefs.edit().remove("sheet_data_global").apply()
                                dialog.dismiss()
                                showExcelSheet(tabIndex)
                            }.show()
                    }
                }
                dialog.show()
            }
    }


    private fun javaScripts(tab: BrowserTab): MutableList<UserJavaScript> {
        val result = mutableListOf<UserJavaScript>()
        val raw = prefs.getString("javascript_scripts_${tab.id}", null) ?: return result
        try {
            val array = JSONArray(raw)
            for (i in 0 until array.length()) {
                val item = array.getJSONObject(i)
                result.add(UserJavaScript(
                    item.optString("id"),
                    item.optString("name", "My Script"),
                    item.optString("code"),
                    item.optBoolean("enabled", true),
                    item.optBoolean("autoRun", false)
                ))
            }
        } catch (_: Exception) { }
        return result
    }

    private fun saveJavaScripts(tab: BrowserTab, scripts: List<UserJavaScript>) {
        val array = JSONArray()
        scripts.forEach { script ->
            array.put(JSONObject()
                .put("id", script.id)
                .put("name", script.name)
                .put("code", script.code)
                .put("enabled", script.enabled)
                .put("autoRun", script.autoRun))
        }
        prefs.edit().putString("javascript_scripts_${tab.id}", array.toString()).apply()
    }

    private fun showJavaScriptManager(tabIndex: Int) {
        val tab = tabs.getOrNull(tabIndex) ?: return
        if (selectedIndex != tabIndex) showTab(tabIndex)
        val scripts = javaScripts(tab)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        val info = TextView(this).apply {
            text = "Add your own JavaScript. Scripts are saved separately for this tab."
            textSize = 12f
            setTextColor(Color.DKGRAY)
            setPadding(dp(4), dp(2), dp(4), dp(8))
        }
        content.addView(info)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun refresh() {
            list.removeAllViews()
            val latest = javaScripts(tab)
            if (latest.isEmpty()) {
                list.addView(TextView(this).apply {
                    text = "No scripts added. Tap + Add JavaScript to paste your code."
                    textSize = 13f
                    setTextColor(Color.GRAY)
                    setPadding(dp(8), dp(18), dp(8), dp(18))
                })
            }
            latest.forEach { script ->
                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(8), dp(7), dp(8), dp(7))
                    setBackgroundColor(Color.rgb(242, 245, 250))
                }
                val heading = TextView(this).apply {
                    text = script.name + if (script.enabled) "  • ON" else "  • OFF"
                    textSize = 14f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(Color.rgb(30, 45, 70))
                }
                card.addView(heading)
                val autoLabel = TextView(this).apply {
                    text = if (script.autoRun) "Auto Run: ON" else "Auto Run: OFF"
                    textSize = 11f
                    setTextColor(Color.DKGRAY)
                }
                card.addView(autoLabel)
                val firstRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                firstRow.addView(actionButton("Run") {
                    val current = tabs.indexOfFirst { it.id == tab.id }
                    if (current >= 0 && selectedIndex == current && activeWebView != null) {
                        activeWebView?.evaluateJavascript(script.code, null)
                        Toast.makeText(this@MainActivity, "Script executed", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(this@MainActivity, "Open this tab before running its script", Toast.LENGTH_SHORT).show()
                    }
                }, LinearLayout.LayoutParams(0, dp(38), 1f))
                firstRow.addView(actionButton(if (script.enabled) "Turn OFF" else "Turn ON") {
                    val updated = javaScripts(tab).map {
                        if (it.id == script.id) it.copy(enabled = !it.enabled) else it
                    }
                    saveJavaScripts(tab, updated)
                    refresh()
                }, LinearLayout.LayoutParams(0, dp(38), 1f))
                firstRow.addView(actionButton(if (script.autoRun) "Auto: ON" else "Auto: OFF") {
                    val updated = javaScripts(tab).map {
                        if (it.id == script.id) it.copy(autoRun = !it.autoRun) else it
                    }
                    saveJavaScripts(tab, updated)
                    refresh()
                }, LinearLayout.LayoutParams(0, dp(38), 1f))
                card.addView(firstRow)
                val secondRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                secondRow.addView(actionButton("Edit") {
                    showJavaScriptEditor(tabIndex, script)
                }, LinearLayout.LayoutParams(0, dp(36), 1f))
                secondRow.addView(actionButton("Delete") {
                    android.app.AlertDialog.Builder(this@MainActivity)
                        .setTitle("Delete script?")
                        .setMessage("Remove \"${script.name}\" from this tab?")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Delete") { _, _ ->
                            saveJavaScripts(tab, javaScripts(tab).filterNot { it.id == script.id })
                            refresh()
                        }.show()
                }, LinearLayout.LayoutParams(0, dp(36), 1f))
                card.addView(secondRow)
                list.addView(card, LinearLayout.LayoutParams(-1, -2).apply {
                    bottomMargin = dp(7)
                })
            }
        }
        content.addView(list)
        val scroll = android.widget.ScrollView(this).apply { addView(content) }
        val dialog = android.app.AlertDialog.Builder(this)
            .setTitle("JavaScript Manager • Tab ${tabIndex + 1}")
            .setView(scroll)
            .setPositiveButton("+ Add JavaScript", null)
            .setNegativeButton("Close", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
                showJavaScriptEditor(tabIndex, null)
            }
        }
        refresh()
        dialog.show()
    }

    private fun showJavaScriptEditor(tabIndex: Int, existing: UserJavaScript?) {
        val tab = tabs.getOrNull(tabIndex) ?: return
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(4))
        }
        val nameInput = EditText(this).apply {
            hint = "Script name"
            setSingleLine(true)
            setText(existing?.name ?: "")
        }
        form.addView(nameInput, LinearLayout.LayoutParams(-1, dp(48)))
        val codeInput = EditText(this).apply {
            hint = "Paste your JavaScript code here"
            gravity = Gravity.TOP or Gravity.START
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            minLines = 8
            setText(existing?.code ?: "")
            setSelection(text.length)
        }
        form.addView(codeInput, LinearLayout.LayoutParams(-1, dp(210)))
        android.app.AlertDialog.Builder(this)
            .setTitle(if (existing == null) "Add your JavaScript" else "Edit JavaScript")
            .setView(form)
            .setNegativeButton("Cancel", null)
            .setPositiveButton(if (existing == null) "Save Script" else "Update Script") { _, _ ->
                val name = nameInput.text.toString().trim().ifBlank { "My Script" }
                val code = codeInput.text.toString().trim()
                if (code.isBlank()) {
                    Toast.makeText(this, "Paste JavaScript code first", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val current = javaScripts(tab)
                val saved = UserJavaScript(
                    existing?.id ?: UUID.randomUUID().toString(),
                    name,
                    code,
                    existing?.enabled ?: true,
                    existing?.autoRun ?: false
                )
                val position = current.indexOfFirst { it.id == saved.id }
                if (position >= 0) current[position] = saved else current.add(saved)
                saveJavaScripts(tab, current)
                Toast.makeText(this, "JavaScript saved for this tab", Toast.LENGTH_SHORT).show()
                showJavaScriptManager(tabIndex)
            }
            .show()
    }

    private fun payEntries(tab: BrowserTab): MutableList<PayEntry> {
        val result = mutableListOf<PayEntry>()
        val raw = prefs.getString("pay_records_${tab.id}", null) ?: return result
        try {
            val array = JSONArray(raw)
            for (i in 0 until array.length()) {
                val item = array.getJSONObject(i)
                result.add(PayEntry(item.optString("id"), item.optString("type"), item.optString("date"), item.optDouble("amount"), item.optString("note")))
            }
        } catch (_: Exception) { }
        return result
    }

    private fun savePayEntries(tab: BrowserTab, entries: List<PayEntry>) {
        val array = JSONArray()
        entries.forEach { entry ->
            array.put(JSONObject().put("id", entry.id).put("type", entry.type).put("date", entry.date).put("amount", entry.amount).put("note", entry.note))
        }
        prefs.edit().putString("pay_records_${tab.id}", array.toString()).apply()
    }

    private fun money(value: Double): String =
        "₹" + String.format(Locale("en", "IN"), "%,.2f", value).removeSuffix(".00")

    private fun todayKey(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    private fun displayPayDate(value: String): String = try {
        SimpleDateFormat("dd MMM yyyy", Locale.US).format(SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(value)!!)
    } catch (_: Exception) { value }

    private fun payMetric(label: String, value: String, color: Int): TextView =
        TextView(this).apply {
            text = "$label\\n$value"
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(30, 40, 55))
            setPadding(dp(12), dp(10), dp(8), dp(10))
            setBackgroundColor(color)
            gravity = Gravity.CENTER_VERTICAL
        }

    private fun addPayMetricRow(parent: LinearLayout, left: View, right: View) {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val lp = LinearLayout.LayoutParams(0, dp(68), 1f).apply {
            setMargins(dp(3), dp(3), dp(3), dp(3))
        }
        row.addView(left, lp)
        row.addView(right, lp)
        parent.addView(row, LinearLayout.LayoutParams(-1, dp(74)))
    }

    private fun showPayDashboard(tabIndex: Int) {
        val tab = tabs.getOrNull(tabIndex) ?: return
        val entries = payEntries(tab)
        val today = todayKey()
        val given = entries.filter { it.type == "GIVEN" }.sumOf { it.amount }
        val returned = entries.filter { it.type == "RETURNED" }.sumOf { it.amount }
        val earned = entries.filter { it.type == "EARN" }.sumOf { it.amount }
        val expenses = entries.filter { it.type == "EXPENSE" }.sumOf { it.amount }
        val todayGiven = entries.filter { it.type == "GIVEN" && it.date == today }.sumOf { it.amount }
        val todayReturned = entries.filter { it.type == "RETURNED" && it.date == today }.sumOf { it.amount }
        val todayEarned = entries.filter { it.type == "EARN" && it.date == today }.sumOf { it.amount }
        val outstanding = given - returned

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        val banner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            setBackgroundColor(Color.rgb(22, 42, 86))
        }
        val heading = TextView(this).apply {
            text = "PAY  •  MONEY DASHBOARD"
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
        }
        banner.addView(heading)
        val tabLabel = TextView(this).apply {
            text = tab.customName?.takeIf { it.isNotBlank() } ?: tab.title.takeIf { it.isNotBlank() } ?: "Tab ${tabIndex + 1}"
            textSize = 12f
            setTextColor(Color.rgb(205, 220, 245))
        }
        banner.addView(tabLabel)
        val outstandingLabel = TextView(this).apply {
            text = "REMAINING MONEY\\n${money(outstanding)}"
            textSize = 23f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            setPadding(0, dp(12), 0, 0)
        }
        banner.addView(outstandingLabel)
        panel.addView(banner, LinearLayout.LayoutParams(-1, -2))

        addPayMetricRow(panel,
            payMetric("Total Money Given", money(given), Color.rgb(225, 240, 255)),
            payMetric("Money Returned", money(returned), Color.rgb(225, 248, 235)))
        addPayMetricRow(panel,
            payMetric("Today's Earn", money(todayEarned), Color.rgb(235, 230, 255)),
            payMetric("Total Earn", money(earned), Color.rgb(245, 235, 255)))
        addPayMetricRow(panel,
            payMetric("Today's Given", money(todayGiven), Color.rgb(255, 242, 220)),
            payMetric("Today's Returned", money(todayReturned), Color.rgb(225, 245, 245)))
        addPayMetricRow(panel,
            payMetric("Total Expenses", money(expenses), Color.rgb(255, 230, 230)),
            payMetric("Net Earn", money(earned - expenses), Color.rgb(235, 245, 225)))

        val addTitle = TextView(this).apply {
            text = "ADD TRANSACTION"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(35, 55, 85))
            setPadding(dp(4), dp(12), dp(4), dp(4))
        }
        panel.addView(addTitle)
        val addRow1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val addRow2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun payAction(label: String, color: Int, type: String): Button = actionButton(label) {
            showPayEntryForm(tabIndex, type, null)
        }.apply {
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            setBackgroundTintList(android.content.res.ColorStateList.valueOf(color))
        }
        listOf(
            Triple("＋ Money Given", Color.rgb(35, 105, 190), "GIVEN"),
            Triple("＋ Money Returned", Color.rgb(25, 145, 90), "RETURNED")
        ).forEach { (label, color, type) ->
            addRow1.addView(payAction(label, color, type), LinearLayout.LayoutParams(0, dp(46), 1f))
        }
        listOf(
            Triple("＋ Add Earn", Color.rgb(115, 75, 185), "EARN"),
            Triple("＋ Add Expense", Color.rgb(190, 75, 75), "EXPENSE")
        ).forEach { (label, color, type) ->
            addRow2.addView(payAction(label, color, type), LinearLayout.LayoutParams(0, dp(46), 1f))
        }
        panel.addView(addRow1)
        panel.addView(addRow2)

        val historyTitle = TextView(this).apply {
            text = "TRANSACTION HISTORY  •  ${entries.size}"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(35, 55, 85))
            setPadding(dp(4), dp(14), dp(4), dp(6))
        }
        panel.addView(historyTitle)
        if (entries.isEmpty()) {
            panel.addView(TextView(this).apply {
                text = "No transactions yet. Add your first record above."
                textSize = 13f
                setTextColor(Color.GRAY)
                setPadding(dp(8), dp(12), dp(8), dp(12))
            })
        } else {
            entries.sortedWith(compareByDescending<PayEntry> { it.date }.thenByDescending { it.id }).forEach { entry ->
                val line = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(9), dp(7), dp(9), dp(7))
                    setBackgroundColor(Color.rgb(246, 248, 251))
                }
                val top = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                val typeLabel = when (entry.type) {
                    "GIVEN" -> "Money Given"
                    "RETURNED" -> "Money Returned"
                    "EARN" -> "Earn"
                    else -> "Expense"
                }
                val amountColor = when (entry.type) {
                    "GIVEN", "EXPENSE" -> Color.rgb(190, 65, 65)
                    else -> Color.rgb(25, 135, 85)
                }
                val name = TextView(this).apply {
                    text = "$typeLabel  •  ${displayPayDate(entry.date)}"
                    textSize = 13f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(Color.rgb(40, 50, 65))
                }
                top.addView(name, LinearLayout.LayoutParams(0, -2, 1f))
                top.addView(TextView(this).apply {
                    text = (if (entry.type == "GIVEN" || entry.type == "EXPENSE") "−" else "+") + money(entry.amount)
                    textSize = 14f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(amountColor)
                })
                line.addView(top)
                if (entry.note.isNotBlank()) line.addView(TextView(this).apply {
                    text = entry.note
                    textSize = 12f
                    setTextColor(Color.DKGRAY)
                })
                val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END }
                controls.addView(actionButton("Edit") { showPayEntryForm(tabIndex, entry.type, entry) }, LinearLayout.LayoutParams(dp(76), dp(36)))
                controls.addView(actionButton("Delete") {
                    android.app.AlertDialog.Builder(this@MainActivity)
                        .setTitle("Delete transaction?")
                        .setMessage("This record will be removed and the totals recalculated.")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Delete") { _, _ ->
                            val latest = payEntries(tab).filterNot { it.id == entry.id }
                            savePayEntries(tab, latest)
                            showPayDashboard(tabIndex)
                        }.show()
                }, LinearLayout.LayoutParams(dp(82), dp(36)))
                line.addView(controls)
                val lineParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(3), 0, dp(3)) }
                panel.addView(line, lineParams)
            }
        }

        val scroll = android.widget.ScrollView(this).apply { addView(panel) }
        val dialog = android.app.AlertDialog.Builder(this)
            .setTitle("PAY • Tab ${tabIndex + 1}")
            .setView(scroll)
            .setPositiveButton("Close", null)
            .setNeutralButton("Clear PAY Data", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(android.app.AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
                android.app.AlertDialog.Builder(this)
                    .setTitle("Clear all PAY records?")
                    .setMessage("This removes every money record for this tab only. Browser cookies and website data are not affected.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Clear Records") { _, _ ->
                        prefs.edit().remove("pay_records_${tab.id}").apply()
                        dialog.dismiss()
                        showPayDashboard(tabIndex)
                    }.show()
            }
        }
        dialog.show()
    }

    private fun showPayEntryForm(tabIndex: Int, type: String, existing: PayEntry?) {
        val tab = tabs.getOrNull(tabIndex) ?: return
        var selectedDate = existing?.date ?: todayKey()
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(8), dp(18), dp(4))
        }
        val dateButton = Button(this).apply {
            text = "Date: ${displayPayDate(selectedDate)}"
            isAllCaps = false
        }
        dateButton.setOnClickListener {
            val parts = selectedDate.split("-")
            val year = parts.getOrNull(0)?.toIntOrNull() ?: 2026
            val month = (parts.getOrNull(1)?.toIntOrNull() ?: 1) - 1
            val day = parts.getOrNull(2)?.toIntOrNull() ?: 1
            android.app.DatePickerDialog(this, { _, y, m, d ->
                selectedDate = String.format(Locale.US, "%04d-%02d-%02d", y, m + 1, d)
                dateButton.text = "Date: ${displayPayDate(selectedDate)}"
            }, year, month, day).show()
        }
        form.addView(dateButton, LinearLayout.LayoutParams(-1, dp(48)))
        val amountInput = EditText(this).apply {
            hint = "Amount in ₹"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
            setSingleLine(true)
            setText(existing?.amount?.let { if (it % 1.0 == 0.0) it.toLong().toString() else it.toString() } ?: "")
        }
        form.addView(amountInput)
        val noteInput = EditText(this).apply {
            hint = "Description / transaction ID (optional)"
            setText(existing?.note ?: "")
        }
        form.addView(noteInput)
        val title = when (type) {
            "GIVEN" -> "Money Given"
            "RETURNED" -> "Money Returned"
            "EARN" -> "Add Earnings"
            else -> "Add Expense"
        }
        android.app.AlertDialog.Builder(this)
            .setTitle(if (existing == null) title else "Edit $title")
            .setView(form)
            .setNegativeButton("Cancel", null)
            .setPositiveButton(if (existing == null) "Save" else "Update") { _, _ ->
                val amount = amountInput.text.toString().trim().toDoubleOrNull()
                if (amount == null || amount <= 0.0 || amount.isNaN() || amount.isInfinite()) {
                    Toast.makeText(this, "Enter a valid amount greater than zero", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val records = payEntries(tab)
                val updated = PayEntry(existing?.id ?: UUID.randomUUID().toString(), type, selectedDate, amount, noteInput.text.toString().trim())
                if (existing == null) records.add(updated)
                else {
                    val position = records.indexOfFirst { it.id == existing.id }
                    if (position >= 0) records[position] = updated else records.add(updated)
                }
                savePayEntries(tab, records)
                showPayDashboard(tabIndex)
            }
            .show()
    }

    override fun onBackPressed() {
        val web = activeWebView
        if (web != null && web.canGoBack()) web.goBack() else super.onBackPressed()
    }

    override fun onPause() {
        activeWebView?.onPause()
        if (panelDialogOpen) panelWebView?.onPause()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        activeWebView?.onResume()
        if (panelDialogOpen) panelWebView?.onResume()
    }

    override fun onDestroy() {
        activeWebView?.let {
            browserHost.removeView(it)
            it.destroy()
        }
        activeWebView = null
        panelWebView?.let {
            (it.parent as? ViewGroup)?.removeView(it)
            it.destroy()
        }
        panelWebView = null
        super.onDestroy()
    }
}

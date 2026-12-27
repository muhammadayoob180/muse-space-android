package com.musespace.app

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Message
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.PopupMenu
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

/**
 * Runs inside its own dedicated Android process (:slot_01 .. :slot_12)
 * with WebView.setDataDirectorySuffix() for 100% OS-level cookie/storage isolation.
 */
abstract class BaseAccountWebActivity : AppCompatActivity() {

    abstract val slotNumber: Int

    private lateinit var webView: WebView
    private lateinit var progressBar: ProgressBar
    private lateinit var accountNameText: TextView
    private lateinit var accountBadge: TextView
    private lateinit var ipChipText: TextView
    private lateinit var ipChipDot: View
    private lateinit var popupContainer: FrameLayout

    private var popupWebView: WebView? = null
    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private var currentAccount: AccountSlot? = null
    private var suffixInitialized = false

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val uris = WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data)
        filePathCallback?.onReceiveValue(uris)
        filePathCallback = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        initIsolatedWebViewSuffix()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_account_web)

        val root = findViewById<View>(R.id.webRoot)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        bindViews()
        loadAccountInfo()
        configureWebView()
        setupBackNavigation()
        checkVpnIpSilently()

        val startUrl = currentAccount?.url?.ifBlank { "https://muse.ai" } ?: "https://muse.ai"
        webView.loadUrl(startUrl)
    }

    private fun initIsolatedWebViewSuffix() {
        if (suffixInitialized) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                WebView.setDataDirectorySuffix("muse_slot_%02d".format(slotNumber))
                suffixInitialized = true
            } catch (_: IllegalStateException) {
                // Already set in this process
                suffixInitialized = true
            }
        }
    }

    private fun bindViews() {
        webView = findViewById(R.id.accountWebView)
        progressBar = findViewById(R.id.webProgress)
        accountNameText = findViewById(R.id.slotTitleText)
        accountBadge = findViewById(R.id.slotBadgeText)
        ipChipText = findViewById(R.id.webIpText)
        ipChipDot = findViewById(R.id.webIpDot)
        popupContainer = findViewById(R.id.popupWebContainer)

        findViewById<View>(R.id.btnBackHome).setOnClickListener {
            startActivity(Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            })
        }

        findViewById<View>(R.id.btnSwitchSlot).setOnClickListener {
            showQuickSwitchDialog()
        }

        findViewById<View>(R.id.webIpChip).setOnClickListener {
            checkVpnIpSilently(showToast = true)
        }

        findViewById<View>(R.id.btnPrompts).setOnClickListener {
            showQuickPromptsDialog()
        }

        findViewById<View>(R.id.btnMoreMenu).setOnClickListener { anchor ->
            showOverflowMenu(anchor)
        }

        findViewById<View>(R.id.btnNavBack).setOnClickListener {
            if (webView.canGoBack()) webView.goBack()
        }

        findViewById<View>(R.id.btnNavReload).setOnClickListener {
            webView.reload()
        }
    }

    private fun tintOrb(badge: TextView, colorHex: String) {
        val c = try {
            Color.parseColor(colorHex)
        } catch (_: Exception) {
            Color.parseColor("#6366F1")
        }
        badge.background.mutate()
        (badge.background as? android.graphics.drawable.LayerDrawable)
            ?.getDrawable(1)?.setTint(c)
            ?: badge.background.setTint(c)
    }

    private fun loadAccountInfo() {
        val data = MuseStore.load(this)
        val slot = data.accounts.find { it.slot == slotNumber }
            ?: AccountSlot(slot = slotNumber, name = "Muse %02d".format(slotNumber))
        slot.lastOpenedMs = System.currentTimeMillis()
        currentAccount = slot
        MuseStore.save(this, data)

        accountNameText.text = slot.name
        accountBadge.text = "%02d".format(slot.slot)
        tintOrb(accountBadge, slot.colorHex)
    }

    override fun onResume() {
        super.onResume()
        val data = MuseStore.load(this)
        data.accounts.find { it.slot == slotNumber }?.let {
            currentAccount = it
            accountNameText.text = it.name
        }
        webView.onResume()
    }

    override fun onPause() {
        CookieManager.getInstance().flush()
        webView.onPause()
        super.onPause()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView() {
        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(webView, true)

        applySettings(webView.settings)

        webView.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                progressBar.visibility = View.VISIBLE
                injectTimezoneShim(view)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                progressBar.visibility = View.GONE
                CookieManager.getInstance().flush()
                injectTimezoneShim(view)
            }

            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val url = request?.url?.toString() ?: return false
                return if (url.startsWith("http://") || url.startsWith("https://")) {
                    false
                } else {
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    } catch (_: Exception) {}
                    true
                }
            }
        }

        webView.webChromeClient = createChromeClient(isPopup = false)

        webView.setDownloadListener(DownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            handleDownload(url, userAgent, contentDisposition, mimeType)
        })
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun applySettings(settings: WebSettings) {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.allowFileAccess = true
        settings.allowContentAccess = true
        settings.javaScriptCanOpenWindowsAutomatically = true
        settings.setSupportMultipleWindows(true)
        settings.mediaPlaybackRequiresUserGesture = false
        settings.loadWithOverviewMode = true
        settings.useWideViewPort = true
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        // Remove "; wv" marker so Meta/Google OAuth sign-in flows work cleanly
        val cleanUa = settings.userAgentString
            .replace("; wv", "")
            .replace(Regex("Version/\\d+\\.\\d+ "), "")
        settings.userAgentString = cleanUa
    }

    private fun createChromeClient(isPopup: Boolean): WebChromeClient = object : WebChromeClient() {
        override fun onProgressChanged(view: WebView?, newProgress: Int) {
            if (!isPopup) {
                progressBar.progress = newProgress
                progressBar.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
            }
        }

        override fun onShowFileChooser(
            webView: WebView?,
            filePathCallback: ValueCallback<Array<Uri>>?,
            fileChooserParams: FileChooserParams?
        ): Boolean {
            this@BaseAccountWebActivity.filePathCallback?.onReceiveValue(null)
            this@BaseAccountWebActivity.filePathCallback = filePathCallback
            return try {
                val intent = fileChooserParams?.createIntent() ?: Intent(Intent.ACTION_GET_CONTENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                }
                fileChooserLauncher.launch(intent)
                true
            } catch (_: Exception) {
                this@BaseAccountWebActivity.filePathCallback = null
                false
            }
        }

        override fun onCreateWindow(
            view: WebView?,
            isDialog: Boolean,
            isUserGesture: Boolean,
            resultMsg: Message?
        ): Boolean {
            val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
            openOAuthPopup(transport, resultMsg)
            return true
        }

        override fun onCloseWindow(window: WebView?) {
            if (isPopup) closeOAuthPopup()
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun openOAuthPopup(transport: WebView.WebViewTransport, resultMsg: Message) {
        closeOAuthPopup()
        val popup = WebView(this)
        applySettings(popup.settings)
        CookieManager.getInstance().setAcceptThirdPartyCookies(popup, true)
        popup.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean = false
        }
        popup.webChromeClient = createChromeClient(isPopup = true)

        val lp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        popupContainer.visibility = View.VISIBLE
        popupContainer.addView(popup, lp)

        val closeBtn = TextView(this).apply {
            text = "✕ Close Popup"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#CC11151E"))
            setPadding(30, 18, 30, 18)
            textSize = 12f
            setOnClickListener { closeOAuthPopup() }
        }
        val btnLp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.END
        ).apply {
            topMargin = 16
            marginEnd = 16
        }
        popupContainer.addView(closeBtn, btnLp)

        popupWebView = popup
        transport.webView = popup
        resultMsg.sendToTarget()
    }

    private fun closeOAuthPopup() {
        popupWebView?.let {
            it.stopLoading()
            it.destroy()
        }
        popupWebView = null
        popupContainer.removeAllViews()
        popupContainer.visibility = View.GONE
    }

    private fun injectTimezoneShim(view: WebView?) {
        val tz = currentAccount?.timezone ?: "America/New_York"
        val offsetMins = when (tz) {
            "America/Chicago" -> 360
            "America/Denver" -> 420
            "America/Los_Angeles" -> 480
            else -> 300
        }
        val js = """
            (function() {
              try {
                const targetTz = "$tz";
                const origResolved = Intl.DateTimeFormat.prototype.resolvedOptions;
                Intl.DateTimeFormat.prototype.resolvedOptions = function() {
                  const res = origResolved.call(this);
                  res.timeZone = targetTz;
                  return res;
                };
                Date.prototype.getTimezoneOffset = function() { return $offsetMins; };
              } catch (e) {}
            })();
        """.trimIndent()
        view?.evaluateJavascript(js, null)
    }

    private fun handleDownload(url: String, userAgent: String, contentDisposition: String, mimeType: String) {
        try {
            val fileName = URLUtil.guessFileName(url, contentDisposition, mimeType)
            val request = DownloadManager.Request(Uri.parse(url)).apply {
                setMimeType(mimeType)
                val cookies = CookieManager.getInstance().getCookie(url)
                if (!cookies.isNullOrEmpty()) addRequestHeader("Cookie", cookies)
                addRequestHeader("User-Agent", userAgent)
                setTitle(fileName)
                setDescription("Downloading from Muse Space…")
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
            }
            val dm = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            dm.enqueue(request)
            Toast.makeText(this, "Downloading: $fileName", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Download failed: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun checkVpnIpSilently(showToast: Boolean = false) {
        ipChipText.text = "Checking…"
        lifecycleScope.launch {
            val res = IpChecker.check()
            if (res.ok) {
                ipChipText.text = if (res.isUs) "US OK" else "${res.country}!"
                ipChipDot.background.mutate().setTint(
                    Color.parseColor(if (res.isUs) "#10B981" else "#F59E0B")
                )
                val data = MuseStore.load(this@BaseAccountWebActivity)
                data.lastIpSummary = res.shortLabel()
                data.lastIpCountry = res.country
                data.lastIpCheckedMs = System.currentTimeMillis()
                MuseStore.save(this@BaseAccountWebActivity, data)

                if (showToast) {
                    Toast.makeText(
                        this@BaseAccountWebActivity,
                        "${res.ip} · ${res.city}, ${res.country}" +
                            if (res.isUs) " (USA VPN Active)" else " (Switch VPN to USA!)",
                        Toast.LENGTH_LONG
                    ).show()
                }
            } else {
                ipChipText.text = "Offline"
                ipChipDot.background.mutate().setTint(Color.parseColor("#EF4444"))
                if (showToast) {
                    Toast.makeText(
                        this@BaseAccountWebActivity,
                        "IP check failed: ${res.error}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    private fun showQuickSwitchDialog() {
        val data = MuseStore.load(this)
        val labels = data.accounts.map { acc ->
            val mark = if (acc.slot == slotNumber) " (Current)" else ""
            "%02d · %s  [%s]%s".format(acc.slot, acc.name, acc.statusLabel(), mark)
        }.toTypedArray()

        AlertDialog.Builder(this, R.style.Theme_MuseSpace_Dialog)
            .setTitle("Switch Muse Account")
            .setItems(labels) { _, which ->
                val picked = data.accounts[which]
                if (picked.slot != slotNumber) {
                    SlotLauncher.openSlot(this, picked.slot)
                }
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun showQuickPromptsDialog() {
        val data = MuseStore.load(this)
        if (data.prompts.isEmpty()) {
            Toast.makeText(this, "No saved prompts yet. Add them on the Dashboard.", Toast.LENGTH_SHORT).show()
            return
        }
        val labels = data.prompts.map { it.title }.toTypedArray()
        AlertDialog.Builder(this, R.style.Theme_MuseSpace_Dialog)
            .setTitle("Quick Video Prompts (Tap to Copy)")
            .setItems(labels) { _, which ->
                val prompt = data.prompts[which]
                val cb = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cb.setPrimaryClip(ClipData.newPlainText("Muse Prompt", prompt.text))
                // Try inserting directly into active textarea/contenteditable as a convenience
                val escaped = org.json.JSONObject.quote(prompt.text)
                webView.evaluateJavascript(
                    """
                    (function(txt) {
                      const el = document.activeElement;
                      if (el && (el.tagName === 'TEXTAREA' || el.tagName === 'INPUT')) {
                        el.value = (el.value || '') + txt;
                        el.dispatchEvent(new Event('input', { bubbles: true }));
                        return true;
                      }
                      if (el && el.isContentEditable) {
                        document.execCommand('insertText', false, txt);
                        return true;
                      }
                      return false;
                    })($escaped);
                    """.trimIndent(),
                    null
                )
                Toast.makeText(this, "Copied: ${prompt.title}", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun showOverflowMenu(anchor: View) {
        val menu = PopupMenu(this, anchor)
        menu.menu.add(0, 1, 0, "Reload Page")
        menu.menu.add(0, 2, 1, "Muse Home")
        menu.menu.add(0, 3, 2, "Mark: Ready")
        menu.menu.add(0, 4, 3, "Mark: Busy")
        menu.menu.add(0, 5, 4, "Mark: Limit Hit")
        menu.menu.add(0, 6, 5, "Copy Current URL")
        menu.menu.add(0, 7, 6, "Open in External Browser")
        menu.menu.add(0, 8, 7, "Reset This Account Session")

        menu.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> webView.reload()
                2 -> webView.loadUrl(currentAccount?.url ?: "https://muse.ai")
                3 -> updateMyStatus(AccountSlot.STATUS_READY)
                4 -> updateMyStatus(AccountSlot.STATUS_BUSY)
                5 -> updateMyStatus(AccountSlot.STATUS_LIMIT)
                6 -> {
                    val cb = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cb.setPrimaryClip(ClipData.newPlainText("URL", webView.url ?: ""))
                    Toast.makeText(this, "URL copied", Toast.LENGTH_SHORT).show()
                }
                7 -> {
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(webView.url ?: "https://muse.ai")))
                    } catch (_: Exception) {}
                }
                8 -> confirmResetSession()
            }
            true
        }
        menu.show()
    }

    private fun updateMyStatus(newStatus: String) {
        val data = MuseStore.load(this)
        val acc = data.accounts.find { it.slot == slotNumber } ?: return
        acc.status = newStatus
        MuseStore.save(this, data)
        Toast.makeText(this, "${acc.name} marked as ${acc.statusLabel()}", Toast.LENGTH_SHORT).show()
    }

    private fun confirmResetSession() {
        AlertDialog.Builder(this, R.style.Theme_MuseSpace_Dialog)
            .setTitle("Reset Slot %02d Session?".format(slotNumber))
            .setMessage("This clears cookies and storage ONLY for this account slot. Your other 11 accounts will stay logged in.")
            .setPositiveButton("Reset") { _, _ ->
                CookieManager.getInstance().removeAllCookies(null)
                CookieManager.getInstance().flush()
                WebStorage.getInstance().deleteAllData()
                webView.clearCache(true)
                webView.clearHistory()
                webView.loadUrl(currentAccount?.url ?: "https://muse.ai")
                Toast.makeText(this, "Session cleared for slot %02d".format(slotNumber), Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    popupWebView != null -> {
                        if (popupWebView?.canGoBack() == true) popupWebView?.goBack()
                        else closeOAuthPopup()
                    }
                    webView.canGoBack() -> webView.goBack()
                    else -> {
                        startActivity(Intent(this@BaseAccountWebActivity, MainActivity::class.java).apply {
                            addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                        })
                    }
                }
            }
        })
    }

    override fun onDestroy() {
        closeOAuthPopup()
        webView.destroy()
        super.onDestroy()
    }
}

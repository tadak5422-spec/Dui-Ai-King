package ai.dui.ui.preview

import ai.dui.data.daemon.IdeDaemonManager
import ai.dui.data.preview.StaticPreviewServer
import ai.dui.data.run.RunManager
import ai.dui.data.run.RunPanel
import ai.dui.data.run.RunStatus
import ai.dui.theme.AppColors
import ai.dui.theme.ClaudeTerracotta
import android.annotation.SuppressLint
import android.net.Uri
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import java.io.ByteArrayInputStream
import java.io.File
import kotlinx.coroutines.delay

/**
 * The bottom bar's Preview tab: the running project's local build in a WebView.
 *
 * It watches the Run panel's live output for an address such as `http://localhost:3000` and loads it
 * automatically as soon as the dev server prints it. When the project is plain HTML instead (a calculator,
 * a landing page, a dist/ build), the folder with the index.html is served by the built-in static server
 * and opened directly, with no dev server needed. The address bar also takes a URL by hand. Like the
 * Mobile Harness preview this was modelled on, only this phone's own loopback addresses are loaded; external
 * links and subresources are blocked so the preview never wanders off the project.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun PreviewScreen(
    isVisible: Boolean,
    onOpenInBrowser: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var address by rememberSaveable { mutableStateOf("localhost:3000") }
    var activeUrl by rememberSaveable { mutableStateOf<String?>(null) }
    var addressError by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    // Once the user types an address of their own, detected server URLs no longer replace it.
    var manualAddress by remember { mutableStateOf(false) }
    var watchedRunName by remember { mutableStateOf<String?>(null) }
    // A plain HTML project (no dev server): its folder is served by the built-in static server.
    var servedFolder by remember { mutableStateOf<String?>(null) }
    var showFolderPicker by remember { mutableStateOf(false) }
    var autoServeTried by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val runs by RunManager.runs.collectAsState()
    val runningRun = runs.firstOrNull { it.status == RunStatus.RUNNING }
    val activeProject by IdeDaemonManager.activeProject.collectAsState()

    fun open(text: String) {
        val normalized = normalizePreviewUrl(text)
        if (normalized == null) {
            addressError = "Use a local address such as localhost:3000"
        } else {
            addressError = null
            address = normalized.removePrefix("http://").trimEnd('/')
            activeUrl = normalized
        }
    }

    /** Serves a folder that holds an index.html (a plain calculator, a dist/ build, a landing page). */
    fun serveFolder(dir: File?) {
        if (dir == null) {
            addressError = "That folder has no index.html"
            return
        }
        val port = StaticPreviewServer.start(dir)
        if (port == null) {
            addressError = "Could not serve ${dir.name}"
            return
        }
        addressError = null
        servedFolder = dir.absolutePath
        address = "127.0.0.1:$port"
        activeUrl = "http://127.0.0.1:$port/"
    }

    // Watch the run's output for a dev-server address ("Local: http://localhost:3000" and friends).
    LaunchedEffect(isVisible, runningRun?.id) {
        val run = runningRun
        if (!isVisible || run == null) {
            watchedRunName = null
            return@LaunchedEffect
        }
        watchedRunName = run.name
        while (true) {
            val entry = RunManager.find(run.id)
            if (entry == null || entry.status != RunStatus.RUNNING) break
            val detected = detectPreviewUrl(RunManager.recentOutput(run.id))
            if (detected != null && (!manualAddress || activeUrl == null)) {
                address = detected.removePrefix("http://").trimEnd('/')
                activeUrl = detected
                addressError = null
            }
            delay(1200)
        }
    }

    // Nothing typed and no dev server URL: if the project is a plain HTML build, serve it and show it.
    LaunchedEffect(isVisible, activeProject?.path) {
        if (!isVisible || autoServeTried) return@LaunchedEffect
        if (activeUrl != null) {
            autoServeTried = true
            return@LaunchedEffect
        }
        val folder = staticIndexFolder(rememberRunFolder(context))
            ?: staticIndexFolder(activeProject?.path)
            ?: staticIndexFolder(runs.firstOrNull()?.folder)
        // Try again when the IDE project arrives; give up only after a folder was actually found or nothing exists.
        if (folder != null) {
            autoServeTried = true
            serveFolder(folder)
        }
    }

    // Leaving the Preview tab's screen for good releases the port; the screen stays alive while switching tabs.
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { StaticPreviewServer.stop() }
    }

    if (showFolderPicker) {
        LocalFolderPickerDialog(
            startPath = servedFolder ?: activeProject?.path,
            onSelect = { dir -> showFolderPicker = false; serveFolder(staticIndexFolder(dir.path)) },
            onDismiss = { showFolderPicker = false }
        )
    }

    LaunchedEffect(activeUrl) {
        val url = activeUrl ?: return@LaunchedEffect
        webView?.loadUrl(url)
    }

    Column(modifier = modifier.fillMaxSize().statusBarsPadding()) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 1.dp
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = address,
                        onValueChange = {
                            address = it
                            manualAddress = true
                            addressError = null
                        },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        label = { Text("Local URL") },
                        placeholder = { Text("localhost:3000") },
                        leadingIcon = {
                            Box(
                                Modifier
                                    .size(8.dp)
                                    .background(
                                        if (activeUrl != null) AppColors.success else MaterialTheme.colorScheme.outline,
                                        CircleShape
                                    )
                            )
                        },
                        trailingIcon = {
                            IconButton(onClick = { open(address) }) {
                                Icon(Icons.Outlined.PlayCircle, contentDescription = "Open preview")
                            }
                        },
                        isError = addressError != null,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Go
                        ),
                        keyboardActions = KeyboardActions(onGo = { open(address) })
                    )
                    IconButton(
                        onClick = { webView?.reload() ?: open(address) },
                        enabled = address.isNotBlank()
                    ) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "Reload preview")
                    }
                    IconButton(
                        onClick = { activeUrl?.let(onOpenInBrowser) },
                        enabled = activeUrl != null
                    ) {
                        Icon(Icons.Outlined.Language, contentDescription = "Open in Browser")
                    }
                }
                if (addressError != null) {
                    Text(
                        addressError.orEmpty(),
                        color = MaterialTheme.colorScheme.error,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(start = 16.dp, top = 3.dp)
                    )
                } else if (loading) {
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 5.dp))
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (servedFolder != null) {
                        Icon(
                            Icons.Outlined.FolderOpen,
                            contentDescription = null,
                            tint = AppColors.textSecondary,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            "Serving ${File(servedFolder.orEmpty()).name}",
                            fontSize = 11.sp,
                            color = AppColors.textSecondary,
                            modifier = Modifier.weight(1f).padding(start = 5.dp)
                        )
                        IconButton(
                            onClick = {
                                StaticPreviewServer.stop()
                                servedFolder = null
                                activeUrl = null
                                address = ""
                            },
                            modifier = Modifier.size(26.dp)
                        ) {
                            Icon(Icons.Outlined.Close, contentDescription = "Stop serving", modifier = Modifier.size(15.dp))
                        }
                    } else {
                        TextButton(onClick = { showFolderPicker = true }) {
                            Icon(Icons.Outlined.FolderOpen, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Serve a project folder (plain HTML)", fontSize = 11.5.sp)
                        }
                    }
                }
            }
        }

        val targetUrl = activeUrl
        if (targetUrl == null) {
            PreviewEmptyState(watchedRunName, onPickFolder = { showFolderPicker = true })
        } else {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { context ->
                    WebView(context).apply {
                        webView = this
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.mediaPlaybackRequiresUserGesture = false
                        // Lay the page out like Chrome on a phone: honour the page's viewport meta, zoom out
                        // wide/desktop-style pages to fit the screen, and let pinch zoom handle the rest.
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = true
                        settings.setSupportZoom(true)
                        settings.builtInZoomControls = true
                        settings.displayZoomControls = false
                        settings.defaultTextEncodingName = "UTF-8"
                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                loading = newProgress < 100
                            }
                        }
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                val page = view ?: return
                                // Some pages focus an input or a results area on load and end up scrolled
                                // down, which cuts the top of the app; a preview always starts at the top.
                                fun resetToTop() {
                                    page.scrollTo(0, 0)
                                    page.evaluateJavascript("window.scrollTo(0, 0)") {}
                                }
                                page.post { resetToTop() }
                                page.postDelayed({ resetToTop() }, 400)
                            }
                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): Boolean {
                                val target = request?.url?.toString() ?: return true
                                if (target.startsWith("about:", ignoreCase = true)) return false
                                if (!isLoopbackUrl(target)) {
                                    addressError = "Preview stays on this phone: external links are blocked."
                                    return true
                                }
                                address = target.removePrefix("http://").trimEnd('/')
                                return false
                            }

                            override fun shouldInterceptRequest(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): WebResourceResponse? {
                                val target = request?.url?.toString() ?: return blockedResponse()
                                return if (isPreviewRequestAllowed(target)) null else blockedResponse()
                            }
                        }
                        loadUrl(targetUrl)
                    }
                },
                update = { current -> webView = current }
            )
        }
    }
}

@Composable
private fun PreviewEmptyState(runningRunName: String?, onPickFolder: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            Icons.Outlined.PlayCircle,
            contentDescription = null,
            tint = ClaudeTerracotta,
            modifier = Modifier.size(44.dp)
        )
        Spacer(Modifier.height(12.dp))
        Text("Preview is not running", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Text(
            if (runningRunName != null) {
                "Watching \"$runningRunName\" for a local address. Start its server (for example npm run dev) and the preview opens here by itself."
            } else {
                "Start your project's server from the Run panel (for example npm run dev), or open a plain HTML project (one with an index.html) and it is served here directly."
            },
            fontSize = 12.5.sp,
            color = AppColors.textSecondary,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TextButton(onClick = onPickFolder) {
                Icon(Icons.Outlined.FolderOpen, contentDescription = null, tint = ClaudeTerracotta, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Open a folder", color = ClaudeTerracotta)
            }
            TextButton(onClick = { RunPanel.show() }) {
                Text("Open Run panel", color = ClaudeTerracotta)
                Spacer(Modifier.width(6.dp))
                Icon(Icons.Outlined.PlayCircle, contentDescription = null, tint = ClaudeTerracotta, modifier = Modifier.size(16.dp))
            }
        }
    }
}

/** The folder the Run panel last worked in (the same preference RunScreen writes). */
private fun rememberRunFolder(context: android.content.Context): String? =
    context.getSharedPreferences("dui_run_panel", android.content.Context.MODE_PRIVATE)
        .getString("folder", null)

/**
 * The folder to serve for a plain build: the folder itself when it has an index.html, otherwise its
 * dist/build/public/out/www subfolder. Null when there is no page to show.
 */
private fun staticIndexFolder(path: String?): File? {
    val base = path?.takeIf { it.isNotBlank() }?.let { File(it) } ?: return null
    if (!base.isDirectory) return null
    if (File(base, "index.html").isFile) return base
    // A single page named something else (calculator.html) is still a page to open.
    if (base.listFiles()?.any { it.isFile && it.extension.equals("html", true) } == true) return base
    for (sub in listOf("dist", "build", "public", "out", "www")) {
        val dir = File(base, sub)
        if (File(dir, "index.html").isFile) return dir
    }
    // A project folder that just holds its page in a subfolder (Calculator/index.html).
    return base.listFiles()
        ?.filter { it.isDirectory && File(it, "index.html").isFile }
        ?.minByOrNull { it.name }
}

private val previewUrlRegex =
    Regex("""https?://(?:localhost|127\.0\.0\.1|0\.0\.0\.0):(\d{2,5})(?:/[^\s]*)?""")

/** The last localhost address a running command printed, as an http(127.0.0.1) URL. */
private fun detectPreviewUrl(output: String): String? {
    val match = previewUrlRegex.findAll(output).lastOrNull() ?: return null
    val port = match.groupValues[1].toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
    return "http://127.0.0.1:$port/"
}

/** "localhost:3000", "127.0.0.1:5173/app" and full URLs become an http loopback URL; anything else is null. */
private fun normalizePreviewUrl(input: String): String? {
    val trimmed = input.trim()
    if (trimmed.isEmpty()) return null
    val withScheme = if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
        trimmed
    } else {
        "http://$trimmed"
    }
    val uri = Uri.parse(withScheme)
    if (!isLoopbackUrl(withScheme)) return null
    val port = if (uri.port > 0) ":${uri.port}" else ""
    val path = uri.encodedPath?.takeIf { it.isNotBlank() } ?: "/"
    val query = uri.encodedQuery?.let { "?$it" }.orEmpty()
    return "http://127.0.0.1$port$path$query"
}

private fun isLoopbackUrl(url: String): Boolean {
    val host = runCatching { Uri.parse(url).host }.getOrNull() ?: return false
    return host == "localhost" || host == "127.0.0.1" || host == "0.0.0.0" || host == "::1"
}

/** Loopback http(s) plus the schemes a page uses internally (inline data, blob workers, about:blank). */
private fun isPreviewRequestAllowed(url: String): Boolean {
    val scheme = runCatching { Uri.parse(url).scheme }.getOrNull()?.lowercase() ?: return false
    return when (scheme) {
        "http", "https" -> isLoopbackUrl(url)
        "data", "blob", "about", "file", "javascript" -> true
        else -> false
    }
}

private fun blockedResponse(): WebResourceResponse = WebResourceResponse(
    "text/plain",
    "utf-8",
    403,
    "Forbidden",
    emptyMap(),
    ByteArrayInputStream(ByteArray(0))
)

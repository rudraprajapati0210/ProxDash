package com.proxdash.ui

import android.content.Intent
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.webkit.CookieManager
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebResourceRequest
import android.webkit.SslErrorHandler
import android.net.http.SslError
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.unit.dp
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import com.proxdash.network.PinnedWebCertificate

@Composable
internal fun AppWebPanel(address: String, title: String, fingerprint: String, onClose: () -> Unit) {
    val context = LocalContext.current
    var webView by remember { mutableStateOf<WebView?>(null) }
    var fileCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    var videoView by remember { mutableStateOf<View?>(null) }
    var videoCallback by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        fileCallback?.onReceiveValue(uri?.let { arrayOf(it) })
        fileCallback = null
    }
    val close = {
        fileCallback?.onReceiveValue(null)
        fileCallback = null
        videoCallback?.onCustomViewHidden()
        videoCallback = null
        videoView = null
        onClose()
    }
    BackHandler { if (videoView != null) {
        videoCallback?.onCustomViewHidden(); videoCallback = null; videoView = null
    } else if (webView?.canGoBack() == true) webView?.goBack() else close() }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = { if (webView?.canGoBack() == true) webView?.goBack() else close() }) { Text("Back") }
            Text(title, Modifier.weight(1f).padding(top = 14.dp), maxLines = 1)
            TextButton(onClick = { webView?.reload() }) { Text("Reload") }
            TextButton(onClick = {
                val current = webView?.url?.toHttpUrlOrNull()
                if (current != null && current.scheme in listOf("http", "https")) {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(current.toString())))
                }
            }) { Text("Browser") }
            TextButton(onClick = close) { Text("Close") }
        }
        if (error != null) Text(error!!, color = MaterialTheme.colorScheme.error)
        Box(Modifier.fillMaxSize()) {
        AndroidView(
            factory = { viewContext ->
                WebView(viewContext).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.allowFileAccess = false
                    CookieManager.getInstance().setAcceptCookie(true)
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                            request.url.scheme !in listOf("http", "https")

                        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, sslError: SslError) {
                            val trusted = PinnedWebCertificate.matches(fingerprint, address, sslError.url,
                                PinnedWebCertificate.x509(sslError.certificate))
                            if (trusted) handler.proceed() else {
                                handler.cancel()
                                error = "Certificate could not be verified. Inspect and pin this app's certificate in Edit."
                            }
                        }
                    }
                    webChromeClient = object : WebChromeClient() {
                        override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                            videoView = view
                            videoCallback = callback
                        }

                        override fun onHideCustomView() {
                            videoView = null
                            videoCallback = null
                        }

                        override fun onShowFileChooser(
                            view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams,
                        ): Boolean {
                            fileCallback?.onReceiveValue(null)
                            fileCallback = callback
                            filePicker.launch(arrayOf("*/*"))
                            return true
                        }
                    }
                    loadUrl(address)
                    webView = this
                }
            },
            modifier = Modifier.fillMaxSize(),
            onRelease = { view ->
                fileCallback?.onReceiveValue(null)
                fileCallback = null
                view.stopLoading()
                view.loadUrl("about:blank")
                view.destroy()
                if (webView === view) webView = null
            },
        )
        if (videoView != null) AndroidView(
            factory = { FrameLayout(it) },
            update = { container ->
                val view = videoView ?: return@AndroidView
                (view.parent as? ViewGroup)?.removeView(view)
                container.removeAllViews()
                container.addView(view, FrameLayout.LayoutParams(-1, -1))
            }, modifier = Modifier.fillMaxSize(),
        )
        }
    }
}

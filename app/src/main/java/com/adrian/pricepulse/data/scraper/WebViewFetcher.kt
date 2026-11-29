package com.adrian.pricepulse.data.scraper

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONTokener
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Fallback pentru pagini care isi construiesc pretul din JavaScript (Jsoup nu le vede).
 * Incarca pagina intr-un WebView ascuns, asteapta putin sa se execute scripturile si
 * returneaza HTML-ul randat.
 */
object WebViewFetcher {

    private const val TIMEOUT_MS = 30_000L
    private const val SETTLE_MS = 3_500L

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun fetch(context: Context, url: String): String =
        withContext(Dispatchers.Main) {
            withTimeout(TIMEOUT_MS) {
                suspendCancellableCoroutine { cont ->
                    val handler = Handler(Looper.getMainLooper())
                    val webView = WebView(context.applicationContext)
                    var finished = false

                    fun cleanup() {
                        webView.stopLoading()
                        webView.destroy()
                    }

                    webView.settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        loadsImagesAutomatically = false
                        blockNetworkImage = true
                        cacheMode = WebSettings.LOAD_NO_CACHE
                        userAgentString =
                            "Mozilla/5.0 (Linux; Android 14; Pixel 7) AppleWebKit/537.36 " +
                                "(KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
                    }

                    webView.webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView, finishedUrl: String) {
                            // lasam scripturile sa construiasca pagina
                            handler.postDelayed({
                                if (finished) return@postDelayed
                                view.evaluateJavascript(
                                    "(function(){return document.documentElement.outerHTML;})()"
                                ) { raw ->
                                    if (finished) return@evaluateJavascript
                                    finished = true
                                    val html = runCatching {
                                        JSONTokener(raw).nextValue() as? String
                                    }.getOrNull().orEmpty()
                                    cleanup()
                                    cont.resume(html)
                                }
                            }, SETTLE_MS)
                        }

                        override fun onReceivedError(
                            view: WebView,
                            request: WebResourceRequest,
                            error: WebResourceError
                        ) {
                            if (request.isForMainFrame && !finished) {
                                finished = true
                                cleanup()
                                cont.resumeWithException(
                                    Exception("WebView error ${error.errorCode}")
                                )
                            }
                        }
                    }

                    cont.invokeOnCancellation {
                        handler.post {
                            if (!finished) {
                                finished = true
                                cleanup()
                            }
                        }
                    }

                    webView.loadUrl(url)
                }
            }
        }
}

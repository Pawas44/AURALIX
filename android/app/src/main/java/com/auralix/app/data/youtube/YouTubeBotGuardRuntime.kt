package com.auralix.app.data.youtube

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.util.Log
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.annotation.Keep
import com.auralix.app.domain.repository.AudioStreamFormat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Resolves full-length (multi-megabyte, unthrottled) YouTube Music `WEB_REMIX` audio streams by
 * running Google's BotGuard WebPO minter and `yt-dlp/ejs` AST cipher/`n` solver inside a single
 * lazily-created headless Android WebView.
 */
object YouTubeBotGuardRuntime {

    private const val TAG = "YouTubeBotGuardRuntime"
    private const val WAA_REQUEST_KEY = "O43z0dpjhgX20SCx4KAo"
    private const val WAA_API_KEY = "AIzaSyDyT5W0Jh49F30Pqqtyfdf7pDLFKLJoAnw"
    private const val WEB_REMIX_CLIENT_VERSION = "1.20250312.01.00"
    private const val WEB_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/133.0.0.0 Safari/537.36"
    private const val ORIGIN_YT = "https://www.youtube.com"
    private const val ORIGIN_MUSIC = "https://music.youtube.com"

    internal data class WaaChallenge(
        val messageId: String?,
        val script: String?,
        val scriptUrl: String?,
        val interpreterHash: String?,
        val program: String,
        val globalName: String
    )

    private data class RawCipherCandidate(
        val rawUrl: String,
        val encryptedSig: String,
        val spParam: String,
        val nParam: String?,
        val contentLength: Long,
        val mimeType: String,
        val bitrate: Int
    )

    @Volatile
    private var appContext: Context? = null

    private val mutex = Mutex()

    @Volatile
    private var webView: WebView? = null

    @Volatile
    private var pageReadyDeferred: CompletableDeferred<Boolean>? = null

    @Volatile
    private var pendingBgScript: String = ""

    @Volatile
    private var pendingPlayerJs: String = ""

    @Volatile
    private var cachedVisitorData: String = ""

    @Volatile
    private var minterReady: Boolean = false

    @Volatile
    private var minterExpiresAtMs: Long = 0L

    @Volatile
    private var cachedPlayerId: String = ""

    @Volatile
    private var cachedSts: Int = 0

    @Volatile
    private var cachedPlayerJs: String = ""

    private val pendingCallbacks = ConcurrentHashMap<String, CompletableDeferred<String?>>()

    fun init(context: Context) {
        if (appContext == null) {
            appContext = context.applicationContext
        }
    }

    /**
     * Descrambles the base64 challenge string returned by `Waa/Create` (`byte + 97`).
     */
    internal fun descrambleWaaChallenge(scrambledBase64: String): String? {
        if (scrambledBase64.isBlank()) return null
        return try {
            val normalized = scrambledBase64.replace('-', '+').replace('_', '/')
            val padded = when (normalized.length % 4) {
                2 -> "$normalized=="
                3 -> "$normalized="
                else -> normalized
            }
            val bytes = Base64.getDecoder().decode(padded)
            if (bytes.isEmpty()) return null
            val out = ByteArray(bytes.size)
            for (i in bytes.indices) {
                out[i] = ((bytes[i].toInt() and 0xFF) + 97).toByte()
            }
            String(out, Charsets.UTF_8)
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Parses the descrambled WAA challenge array `[messageId, wrappedScript, wrappedUrl, interpreterHash, program, globalName, ...]`.
     */
    internal fun parseWaaChallengeJson(descrambledJson: String): WaaChallenge? {
        return try {
            val arr = JSONArray(descrambledJson)
            val messageId = arr.optString(0).takeIf { it.isNotBlank() && it != "null" }
            val script = extractWrappedString(arr.optJSONArray(1))
            val urlRaw = extractWrappedString(arr.optJSONArray(2))
            val scriptUrl = urlRaw?.let { if (it.startsWith("//")) "https:$it" else it }
            val interpreterHash = arr.optString(3).takeIf { it.isNotBlank() && it != "null" }
            val program = arr.optString(4, "")
            val globalName = arr.optString(5, "")
            if (program.isBlank() || globalName.isBlank()) return null
            WaaChallenge(
                messageId = messageId,
                script = script,
                scriptUrl = scriptUrl,
                interpreterHash = interpreterHash,
                program = program,
                globalName = globalName
            )
        } catch (e: Exception) {
            null
        }
    }

    private fun extractWrappedString(arr: JSONArray?): String? {
        if (arr == null) return null
        for (i in 0 until arr.length()) {
            val v = arr.opt(i)
            if (v is String && v.isNotBlank()) return v
        }
        return null
    }

    /**
     * Reconstructs a `googlevideo.com` URL replacing `n` and appending deciphered signature & `&pot=`.
     */
    internal fun buildSolvedStreamUrl(
        rawUrl: String,
        spParam: String,
        solvedSig: String,
        solvedN: String?,
        poToken: String
    ): String {
        val sigKey = spParam.ifBlank { "sig" }
        val qIdx = rawUrl.indexOf('?')
        val base = if (qIdx >= 0) rawUrl.substring(0, qIdx) else rawUrl
        val rawQuery = if (qIdx >= 0) rawUrl.substring(qIdx + 1) else ""
        val preserved = mutableListOf<String>()
        if (rawQuery.isNotBlank()) {
            for (part in rawQuery.split("&")) {
                if (part.isBlank()) continue
                val key = URLDecoder.decode(part.substringBefore('='), "UTF-8")
                if (key == sigKey || (key == "n" && !solvedN.isNullOrBlank()) || (key == "pot" && poToken.isNotBlank())) {
                    continue
                }
                preserved.add(part)
            }
        }
        val encode = { v: String -> URLEncoder.encode(v, "UTF-8").replace("+", "%20") }
        preserved.add("${encode(sigKey)}=${encode(solvedSig)}")
        if (!solvedN.isNullOrBlank()) {
            preserved.add("n=${encode(solvedN)}")
        }
        if (poToken.isNotBlank()) {
            preserved.add("pot=${encode(poToken)}")
        }
        return "$base?${preserved.joinToString("&")}"
    }

    internal fun parseCipherParts(cipherStr: String): Map<String, String> {
        return try {
            cipherStr.split("&").associate { part ->
                val kv = part.split("=", limit = 2)
                if (kv.size == 2) {
                    URLDecoder.decode(kv[0], "UTF-8") to URLDecoder.decode(kv[1], "UTF-8")
                } else {
                    kv[0] to ""
                }
            }
        } catch (e: Exception) {
            emptyMap()
        }
    }

    private fun extractQueryParam(rawUrl: String, name: String): String? {
        val qIdx = rawUrl.indexOf('?')
        if (qIdx < 0) return null
        for (part in rawUrl.substring(qIdx + 1).split("&")) {
            val kv = part.split("=", limit = 2)
            if (kv.size == 2 && URLDecoder.decode(kv[0], "UTF-8") == name) {
                return URLDecoder.decode(kv[1], "UTF-8")
            }
        }
        return null
    }

    /**
     * Resolves playable audio streams via `WEB_REMIX` + BotGuard `poToken` + `yt.solver`.
     * Returns candidates prioritized for [downloadQuality], or emptyList if runtime/network fails.
     */
    suspend fun resolveWebRemixFormats(
        videoId: String,
        downloadQuality: String,
        context: Context? = null
    ): List<AudioStreamFormat> = withContext(Dispatchers.IO) {
        if (context != null) init(context)
        val ctx = appContext ?: return@withContext emptyList()

        mutex.withLock {
            try {
                if (!ensureWebViewLoadedLocked(ctx)) {
                    Log.w(TAG, "WebView runtime initialization failed")
                    return@withContext emptyList()
                }
                if (!ensureMinterReadyLocked()) {
                    Log.w(TAG, "BotGuard minter failed to initialize")
                    return@withContext emptyList()
                }
                val playerInfo = ensurePlayerScriptLocked()
                if (playerInfo == null) {
                    Log.w(TAG, "Failed to fetch YouTube base.js / sts")
                    return@withContext emptyList()
                }
                val (playerId, sts, playerJs) = playerInfo

                var poToken = mintPoTokenLocked(videoId)
                if (poToken.isNullOrBlank()) {
                    Log.w(TAG, "mintPoTokenLocked returned null for $videoId, resetting session")
                    invalidateSessionLocked()
                    if (!ensureWebViewLoadedLocked(ctx)) {
                        Log.w(TAG, "WebView reload failed after mint failure")
                        return@withContext emptyList()
                    }
                    if (!ensureMinterReadyLocked()) {
                        Log.w(TAG, "ensureMinterReadyLocked failed after session reset")
                        return@withContext emptyList()
                    }
                    poToken = mintPoTokenLocked(videoId)
                    if (poToken.isNullOrBlank()) {
                        Log.w(TAG, "mintPoTokenLocked failed twice for $videoId")
                        return@withContext emptyList()
                    }
                }

                val candidates = fetchWebRemixCipherCandidates(videoId, cachedVisitorData, sts, poToken)
                if (candidates.isEmpty()) {
                    Log.w(TAG, "WEB_REMIX returned 0 signatureCipher audio formats for $videoId")
                    return@withContext emptyList()
                }

                val sigs = candidates.map { it.encryptedSig }.distinct()
                val nVals = candidates.mapNotNull { it.nParam }.distinct()
                val solvedJson = solveCipherChallengesLocked(playerId, playerJs, sigs, nVals)
                if (solvedJson.isNullOrBlank()) {
                    Log.w(TAG, "yt.solver returned empty result for $videoId")
                    return@withContext emptyList()
                }

                val solvedRoot = JSONObject(solvedJson)
                if (solvedRoot.optString("type") != "result") {
                    Log.w(TAG, "yt.solver failed: $solvedJson")
                    return@withContext emptyList()
                }
                val responses = solvedRoot.optJSONArray("responses") ?: return@withContext emptyList()
                val sigMap = parseSolvedMap(responses.optJSONObject(0))
                val nMap = if (nVals.isNotEmpty()) parseSolvedMap(responses.optJSONObject(1)) else emptyMap()

                val resolvedFormats = mutableListOf<AudioStreamFormat>()
                for (c in candidates) {
                    val solvedSig = sigMap[c.encryptedSig]
                    if (solvedSig.isNullOrBlank()) continue
                    val solvedN = c.nParam?.let { nMap[it] }
                    val finalUrl = buildSolvedStreamUrl(
                        rawUrl = c.rawUrl,
                        spParam = c.spParam,
                        solvedSig = solvedSig,
                        solvedN = solvedN,
                        poToken = poToken
                    )
                    resolvedFormats.add(
                        AudioStreamFormat(
                            url = finalUrl,
                            contentLength = c.contentLength,
                            mimeType = c.mimeType,
                            bitrate = c.bitrate,
                            userAgent = WEB_UA,
                            clientName = "WEB_REMIX",
                            isMuxed = false,
                            referer = "$ORIGIN_MUSIC/",
                            origin = ORIGIN_MUSIC
                        )
                    )
                }

                val sorted = sortByDownloadQuality(resolvedFormats, downloadQuality)
                Log.d(TAG, "Resolved ${sorted.size} WEB_REMIX formats for $videoId")
                sorted
            } catch (e: Exception) {
                Log.w(TAG, "resolveWebRemixFormats failed for $videoId: ${e.message}")
                emptyList()
            }
        }
    }

    private fun parseSolvedMap(respObj: JSONObject?): Map<String, String> {
        if (respObj == null || respObj.optString("type") != "result") return emptyMap()
        val dataObj = respObj.optJSONObject("data") ?: return emptyMap()
        val out = HashMap<String, String>()
        val keys = dataObj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = dataObj.optString(k, "")
            if (v.isNotBlank()) out[k] = v
        }
        return out
    }

    private fun sortByDownloadQuality(
        formats: List<AudioStreamFormat>,
        downloadQuality: String
    ): List<AudioStreamFormat> {
        val isMp4 = { f: AudioStreamFormat ->
            f.mimeType.contains("mp4", true) || f.mimeType.contains("m4a", true)
        }
        return when (downloadQuality.lowercase()) {
            "low" -> formats.sortedWith(
                compareBy<AudioStreamFormat> { !isMp4(it) }.thenBy { it.bitrate }
            )
            "medium" -> formats.sortedWith(
                compareBy<AudioStreamFormat> { !isMp4(it) }.thenBy { kotlin.math.abs(it.bitrate - 128_000) }
            )
            else -> formats.sortedWith(
                compareBy<AudioStreamFormat> { !isMp4(it) }.thenByDescending { it.bitrate }
            )
        }
    }

    private fun invalidateSessionLocked() {
        minterReady = false
        minterExpiresAtMs = 0L
        cachedVisitorData = ""
    }

    @SuppressLint("SetJavaScriptEnabled", "AddJavascriptInterface")
    private suspend fun ensureWebViewLoadedLocked(ctx: Context): Boolean {
        if (webView != null && pageReadyDeferred?.isCompleted == true) {
            return true
        }
        val ready = CompletableDeferred<Boolean>()
        pageReadyDeferred = ready

        val bootstrapHtml = """
            <!DOCTYPE html>
            <html><head><meta charset="utf-8"></head><body>
            <script src="$ORIGIN_YT/__auralix_lib.js"></script>
            <script>
              window.require = function(m) {
                return (typeof lib !== 'undefined' && lib && lib.lib) ? lib.lib[m] : undefined;
              };
            </script>
            <script src="$ORIGIN_YT/__auralix_core.js"></script>
            <script>
              window.__auralixWebPo = [];
              window.__auralixMinter = null;
              window.__auralixPreprocessed = null;
              window.__auralixPid = '';

              window.__auralixInitBg = function(reqId, globalName, program, scriptSrc) {
                try {
                  var doneLoad = function() {
                    try {
                      var vm = window[globalName];
                      if (!vm || !vm.a) {
                        AndroidBgBridge.onError(reqId, 'VM missing: ' + globalName);
                        return;
                      }
                      window.__auralixWebPo = [];
                      var asyncFn = null;
                      var loggerFns = [function(){}, function(){}, function(){}, function(){}, function(){}];
                      vm.a(
                        program,
                        function(fn) {
                          asyncFn = fn;
                          try {
                            asyncFn(function(bgResp) {
                              AndroidBgBridge.onResult(reqId, String(bgResp || ''));
                            }, [undefined, undefined, window.__auralixWebPo, undefined]);
                          } catch (errSnap) {
                            AndroidBgBridge.onError(reqId, 'snap: ' + errSnap);
                          }
                        },
                        true,
                        undefined,
                        function(){},
                        [[], []],
                        undefined,
                        false,
                        loggerFns
                      );
                    } catch (errRun) {
                      AndroidBgBridge.onError(reqId, 'vmRun: ' + errRun);
                    }
                  };
                  var existing = document.getElementById('__auralix_bg_script');
                  if (existing) existing.remove();
                  var s = document.createElement('script');
                  s.id = '__auralix_bg_script';
                  s.onload = doneLoad;
                  s.onerror = function() { AndroidBgBridge.onError(reqId, 'bg script load failed'); };
                  s.src = scriptSrc;
                  document.head.appendChild(s);
                } catch (e) {
                  AndroidBgBridge.onError(reqId, 'initBg: ' + e);
                }
              };

              window.__auralixBuildMinter = async function(reqId, integrityToken) {
                try {
                  var getMinter = window.__auralixWebPo && window.__auralixWebPo[0];
                  if (!getMinter) {
                    AndroidBgBridge.onError(reqId, 'webPo empty');
                    return;
                  }
                  var norm = integrityToken.split('-').join('+').split('_').join('/');
                  var bin = atob(norm);
                  var bytes = new Uint8Array(bin.length);
                  for (var i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
                  var minter = await getMinter(bytes);
                  if (typeof minter !== 'function') {
                    AndroidBgBridge.onError(reqId, 'minter not function');
                    return;
                  }
                  window.__auralixMinter = minter;
                  AndroidBgBridge.onResult(reqId, 'ok');
                } catch (e) {
                  AndroidBgBridge.onError(reqId, 'buildMinter: ' + e);
                }
              };

              window.__auralixMint = async function(reqId, binding) {
                try {
                  if (!window.__auralixMinter) {
                    AndroidBgBridge.onError(reqId, 'minter not ready');
                    return;
                  }
                  var raw = await window.__auralixMinter(new TextEncoder().encode(binding));
                  var s = '';
                  for (var i = 0; i < raw.length; i++) s += String.fromCharCode(raw[i]);
                  var b64 = btoa(s).split('+').join('-').split('/').join('_');
                  AndroidBgBridge.onResult(reqId, b64);
                } catch (e) {
                  AndroidBgBridge.onError(reqId, 'mint: ' + e);
                }
              };

              window.__auralixSolve = async function(reqId, pid, requestsJson) {
                try {
                  if (typeof jsc === 'undefined' || !jsc || !jsc.default) {
                    AndroidBgBridge.onError(reqId, 'jsc solver unavailable');
                    return;
                  }
                  var reqs = JSON.parse(requestsJson);
                  var out;
                  if (window.__auralixPreprocessed && window.__auralixPid === pid) {
                    out = jsc.default({
                      type: 'preprocessed',
                      preprocessed_player: window.__auralixPreprocessed,
                      requests: reqs
                    });
                  } else {
                    var resp = await fetch('$ORIGIN_YT/__auralix_player.js?pid=' + encodeURIComponent(pid));
                    var playerText = await resp.text();
                    out = jsc.default({
                      type: 'player',
                      player: playerText,
                      requests: reqs,
                      output_preprocessed: true
                    });
                    if (out && out.preprocessed_player) {
                      window.__auralixPreprocessed = out.preprocessed_player;
                      window.__auralixPid = pid;
                    }
                  }
                  AndroidBgBridge.onResult(reqId, JSON.stringify({
                    type: out.type,
                    responses: out.responses
                  }));
                } catch (e) {
                  AndroidBgBridge.onError(reqId, 'solve: ' + (e && e.message ? e.message : e));
                }
              };
            </script>
            </body></html>
        """.trimIndent()

        withContext(Dispatchers.Main) {
            val wv = webView ?: WebView(ctx).apply {
                setWillNotDraw(true)
                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    cacheMode = WebSettings.LOAD_DEFAULT
                    userAgentString = WEB_UA
                }
                webChromeClient = object : WebChromeClient() {
                    override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                        if (consoleMessage != null && consoleMessage.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                            Log.w(TAG, "WebView console ERROR: ${consoleMessage.message()} (${consoleMessage.lineNumber()})")
                        }
                        return true
                    }
                }
                addJavascriptInterface(AndroidBgBridge(), "AndroidBgBridge")
                webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: WebResourceRequest?
                    ): WebResourceResponse? {
                        val path = request?.url?.path ?: return null
                        return when {
                            path == "/__auralix_lib.js" -> assetJsResponse(ctx, "yt/yt.solver.lib.min.js")
                            path == "/__auralix_core.js" -> assetJsResponse(ctx, "yt/yt.solver.core.min.js")
                            path == "/__auralix_bg.js" -> utf8JsResponse(pendingBgScript)
                            path == "/__auralix_player.js" -> utf8JsResponse(pendingPlayerJs)
                            else -> super.shouldInterceptRequest(view, request)
                        }
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        pageReadyDeferred?.complete(true)
                    }

                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?
                    ): Boolean = true

                    override fun onRenderProcessGone(
                        view: WebView?,
                        detail: RenderProcessGoneDetail?
                    ): Boolean {
                        Log.e(TAG, "WebView render process gone (didCrash=${if (Build.VERSION.SDK_INT >= 26) detail?.didCrash() else null})")
                        invalidateSessionLocked()
                        webView = null
                        pageReadyDeferred = null
                        return true
                    }
                }
                webView = this
            }
            if (pageReadyDeferred?.isCompleted != true) {
                wv.loadDataWithBaseURL(ORIGIN_YT, bootstrapHtml, "text/html", "UTF-8", null)
            }
        }

        val ok = withTimeoutOrNull(12_000L) { ready.await() } ?: false
        if (!ok) {
            withContext(Dispatchers.Main) {
                try { webView?.destroy() } catch (_: Exception) {}
                webView = null
            }
        }
        return ok
    }

    @Keep
    private class AndroidBgBridge {
        @JavascriptInterface
        fun onResult(reqId: String, value: String?) {
            pendingCallbacks.remove(reqId)?.complete(value)
        }

        @JavascriptInterface
        fun onError(reqId: String, error: String?) {
            Log.w(TAG, "JS bridge error [$reqId]: $error")
            pendingCallbacks.remove(reqId)?.complete(null)
        }
    }

    private fun assetJsResponse(ctx: Context, assetPath: String): WebResourceResponse {
        val stream = ctx.assets.open(assetPath)
        return WebResourceResponse(
            "text/javascript",
            "UTF-8",
            200,
            "OK",
            mapOf("Access-Control-Allow-Origin" to ORIGIN_YT),
            stream
        )
    }

    private fun utf8JsResponse(js: String): WebResourceResponse {
        val stream = ByteArrayInputStream(js.toByteArray(Charsets.UTF_8))
        return WebResourceResponse(
            "text/javascript",
            "UTF-8",
            200,
            "OK",
            mapOf("Access-Control-Allow-Origin" to ORIGIN_YT),
            stream
        )
    }

    private suspend fun evalJsWithCallback(jsCall: (reqId: String) -> String, timeoutMs: Long): String? {
        val wv = webView ?: return null
        val reqId = UUID.randomUUID().toString()
        val deferred = CompletableDeferred<String?>()
        pendingCallbacks[reqId] = deferred
        val script = "try { ${jsCall(reqId)} } catch(e) { if (typeof AndroidBgBridge !== 'undefined') AndroidBgBridge.onError(${JSONObject.quote(reqId)}, String(e)); }"
        withContext(Dispatchers.Main) {
            try {
                wv.onResume()
                wv.resumeTimers()
            } catch (_: Exception) {}
            wv.evaluateJavascript(script, null)
        }
        val res = withTimeoutOrNull(timeoutMs) { deferred.await() }
        if (res == null) {
            val wasPending = pendingCallbacks.remove(reqId) != null
            if (wasPending) {
                Log.w(TAG, "JS call timed out after ${timeoutMs}ms: ${script.take(80)}")
            }
            // Drop wedged WebView so next call recreates a clean Chromium renderer
            withContext(Dispatchers.Main) {
                try { webView?.destroy() } catch (_: Exception) {}
                webView = null
                pageReadyDeferred = null
            }
            invalidateSessionLocked()
        } else {
            pendingCallbacks.remove(reqId)
        }
        return res
    }

    private suspend fun ensureMinterReadyLocked(): Boolean {
        val now = System.currentTimeMillis()
        if (minterReady && now < minterExpiresAtMs && cachedVisitorData.isNotBlank()) {
            return true
        }

        val visitorData = cachedVisitorData.ifBlank { fetchVisitorData() ?: "" }
        if (visitorData.isBlank()) return false
        cachedVisitorData = visitorData

        val challenge = fetchWaaChallenge() ?: return false
        val interpJs = challenge.script
            ?: challenge.scriptUrl?.let { httpGetText(it) }
            ?: return false

        pendingBgScript = interpJs
        val bgResp = evalJsWithCallback({ reqId ->
            "window.__auralixInitBg(${JSONObject.quote(reqId)}, ${JSONObject.quote(challenge.globalName)}, ${JSONObject.quote(challenge.program)}, ${JSONObject.quote("$ORIGIN_YT/__auralix_bg.js?r=$reqId")});"
        }, 12_000L) ?: return false

        if (bgResp.isBlank()) return false
        val (integrityToken, ttlSecs) = generateIntegrityToken(bgResp) ?: return false

        val ok = evalJsWithCallback({ reqId ->
            "window.__auralixBuildMinter(${JSONObject.quote(reqId)}, ${JSONObject.quote(integrityToken)});"
        }, 10_000L)
        if (ok != "ok") return false

        minterReady = true
        val safeTtlMs = (ttlSecs.coerceIn(60L, 3600L) * 500L)
        minterExpiresAtMs = System.currentTimeMillis() + safeTtlMs
        return true
    }

    private suspend fun mintPoTokenLocked(videoId: String): String? {
        return evalJsWithCallback({ reqId ->
            "window.__auralixMint(${JSONObject.quote(reqId)}, ${JSONObject.quote(videoId)});"
        }, 8_000L)?.takeIf { it.isNotBlank() }
    }

    private suspend fun solveCipherChallengesLocked(
        playerId: String,
        playerJs: String,
        sigs: List<String>,
        nVals: List<String>
    ): String? {
        pendingPlayerJs = playerJs
        val requestsArr = JSONArray().apply {
            if (sigs.isNotEmpty()) {
                put(JSONObject().apply {
                    put("type", "sig")
                    put("challenges", JSONArray(sigs))
                })
            }
            if (nVals.isNotEmpty()) {
                put(JSONObject().apply {
                    put("type", "n")
                    put("challenges", JSONArray(nVals))
                })
            }
        }
        return evalJsWithCallback({ reqId ->
            "window.__auralixSolve(${JSONObject.quote(reqId)}, ${JSONObject.quote(playerId)}, ${JSONObject.quote(requestsArr.toString())});"
        }, 25_000L)
    }

    private fun fetchVisitorData(): String? {
        val body = JSONObject().apply {
            put("context", JSONObject().apply {
                put("client", JSONObject().apply {
                    put("clientName", "WEB")
                    put("clientVersion", "2.20250312.04.00")
                })
            })
        }
        val resp = httpPostJson(
            urlStr = "https://www.youtube.com/youtubei/v1/visitor_id",
            body = body.toString(),
            headers = mapOf("User-Agent" to WEB_UA)
        ) ?: return null
        return try {
            JSONObject(resp).optJSONObject("responseContext")?.optString("visitorData")
                ?.takeIf { it.isNotBlank() }
        } catch (e: Exception) {
            null
        }
    }

    private fun fetchWaaChallenge(): WaaChallenge? {
        val payload = JSONArray().apply { put(WAA_REQUEST_KEY) }.toString()
        val resp = httpPostJson(
            urlStr = "https://jnn-pa.googleapis.com/\$rpc/google.internal.waa.v1.Waa/Create",
            body = payload,
            headers = mapOf(
                "Content-Type" to "application/json+protobuf",
                "x-goog-api-key" to WAA_API_KEY,
                "x-user-agent" to "grpc-web-javascript/0.1",
                "Origin" to ORIGIN_YT,
                "Referer" to "$ORIGIN_YT/",
                "User-Agent" to WEB_UA
            )
        ) ?: return null
        return try {
            val arr = JSONArray(resp)
            val descrambled = if (arr.length() > 1 && arr.opt(1) is String) {
                descrambleWaaChallenge(arr.getString(1))
            } else {
                arr.optJSONArray(0)?.toString()
            } ?: return null
            parseWaaChallengeJson(descrambled)
        } catch (e: Exception) {
            null
        }
    }

    private fun generateIntegrityToken(bgResp: String): Pair<String, Long>? {
        val payload = JSONArray().apply {
            put(WAA_REQUEST_KEY)
            put(bgResp)
        }.toString()
        val resp = httpPostJson(
            urlStr = "https://jnn-pa.googleapis.com/\$rpc/google.internal.waa.v1.Waa/GenerateIT",
            body = payload,
            headers = mapOf(
                "Content-Type" to "application/json+protobuf",
                "x-goog-api-key" to WAA_API_KEY,
                "x-user-agent" to "grpc-web-javascript/0.1",
                "Origin" to ORIGIN_YT,
                "Referer" to "$ORIGIN_YT/",
                "User-Agent" to WEB_UA
            )
        ) ?: return null
        return try {
            val arr = JSONArray(resp)
            val tok = arr.optString(0).takeIf { it.isNotBlank() && it != "null" }
            ?: arr.optString(3).takeIf { it.isNotBlank() && it != "null" }
            ?: return null
            val ttl = arr.optLong(1, 3600L)
            tok to ttl
        } catch (e: Exception) {
            null
        }
    }

    private fun ensurePlayerScriptLocked(): Triple<String, Int, String>? {
        if (cachedPlayerId.isNotBlank() && cachedSts > 0 && cachedPlayerJs.isNotBlank()) {
            return Triple(cachedPlayerId, cachedSts, cachedPlayerJs)
        }
        val iframeJs = httpGetText("https://www.youtube.com/iframe_api") ?: return null
        val pid = Regex("""player\\?/([a-zA-Z0-9_-]+)\\?/""").find(iframeJs)?.groupValues?.get(1)
            ?: return null
        val playerUrl = "https://www.youtube.com/s/player/$pid/player_ias.vflset/en_US/base.js"
        val baseJs = httpGetText(playerUrl) ?: return null
        val sts = Regex("""signatureTimestamp:(\d+)""").find(baseJs)?.groupValues?.get(1)?.toIntOrNull()
            ?: return null
        cachedPlayerId = pid
        cachedSts = sts
        cachedPlayerJs = baseJs
        return Triple(pid, sts, baseJs)
    }

    private fun fetchWebRemixCipherCandidates(
        videoId: String,
        visitorData: String,
        sts: Int,
        poToken: String
    ): List<RawCipherCandidate> {
        val payload = JSONObject().apply {
            put("videoId", videoId)
            put("context", JSONObject().apply {
                put("client", JSONObject().apply {
                    put("clientName", "WEB_REMIX")
                    put("clientVersion", WEB_REMIX_CLIENT_VERSION)
                    put("visitorData", visitorData)
                    put("hl", "en")
                    put("gl", "US")
                })
            })
            put("playbackContext", JSONObject().apply {
                put("contentPlaybackContext", JSONObject().apply {
                    put("signatureTimestamp", sts)
                })
            })
            put("serviceIntegrityDimensions", JSONObject().apply {
                put("poToken", poToken)
            })
            put("contentCheckOk", true)
            put("racyCheckOk", true)
        }

        val resp = httpPostJson(
            urlStr = "$ORIGIN_MUSIC/youtubei/v1/player",
            body = payload.toString(),
            headers = mapOf(
                "User-Agent" to WEB_UA,
                "X-YouTube-Client-Name" to "67",
                "X-YouTube-Client-Version" to WEB_REMIX_CLIENT_VERSION,
                "X-Goog-Visitor-Id" to visitorData,
                "Origin" to ORIGIN_MUSIC,
                "Referer" to "$ORIGIN_MUSIC/"
            )
        ) ?: return emptyList()

        return try {
            val root = JSONObject(resp)
            val adap = root.optJSONObject("streamingData")?.optJSONArray("adaptiveFormats") ?: return emptyList()
            val out = mutableListOf<RawCipherCandidate>()
            for (i in 0 until adap.length()) {
                val fmt = adap.optJSONObject(i) ?: continue
                val mime = fmt.optString("mimeType", "")
                if (!mime.startsWith("audio/")) continue
                val cipher = fmt.optString("signatureCipher", "")
                if (cipher.isBlank()) continue
                val parts = parseCipherParts(cipher)
                val rawUrl = parts["url"] ?: continue
                val encSig = parts["s"] ?: continue
                val spParam = parts["sp"] ?: "sig"
                if (!rawUrl.startsWith("http")) continue
                out.add(
                    RawCipherCandidate(
                        rawUrl = rawUrl,
                        encryptedSig = encSig,
                        spParam = spParam,
                        nParam = extractQueryParam(rawUrl, "n"),
                        contentLength = fmt.optLong("contentLength", 0L),
                        mimeType = mime,
                        bitrate = fmt.optInt("bitrate", 0)
                    )
                )
            }
            out
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun httpGetText(urlStr: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 15_000
                setRequestProperty("User-Agent", WEB_UA)
            }
            if (conn.responseCode in 200..299) {
                conn.inputStream.bufferedReader().use { it.readText() }
            } else null
        } catch (e: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun httpPostJson(
        urlStr: String,
        body: String,
        headers: Map<String, String>
    ): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 10_000
                readTimeout = 15_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                headers.forEach { (k, v) -> setRequestProperty(k, v) }
            }
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode in 200..299) {
                conn.inputStream.bufferedReader().use { it.readText() }
            } else {
                Log.w(TAG, "POST $urlStr HTTP ${conn.responseCode}")
                null
            }
        } catch (e: Exception) {
            Log.w(TAG, "POST $urlStr failed: ${e.message}")
            null
        } finally {
            conn?.disconnect()
        }
    }
}

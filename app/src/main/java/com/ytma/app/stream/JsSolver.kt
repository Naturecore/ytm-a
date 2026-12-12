package com.ytma.app.stream

import android.content.Context
import android.util.Log
import androidx.javascriptengine.IsolateStartupParameters
import androidx.javascriptengine.JavaScriptIsolate
import androidx.javascriptengine.JavaScriptSandbox
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.ExecutionException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Solves the challenges on the signed-in web player's stream URLs: the `sig` signature and the `n`
 * throttling parameter. Like ytm-rs (src/jsc.rs) it runs yt-dlp's EJS solver (assets/ejs) against
 * YouTube's player script, here in androidx JavaScriptSandbox: an isolated V8 provided by the system
 * WebView, with no DOM and no network, so the app bundles no JS engine.
 *
 * The player script (~2.5 MB) is preprocessed once per player version into a small standalone solver
 * and kept on disk; the isolate holding it closes after [IDLE] without use to give its memory back.
 */
class JsSolver(private val context: Context, private val http: OkHttpClient) {

    data class Player(val id: String, val sts: Int)

    private val dir = File(context.filesDir, "ejs")
    private val mutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var player: Player? = null
    private var playerAt = 0L
    private var failedAt = 0L

    private var sandbox: JavaScriptSandbox? = null
    private var isolate: JavaScriptIsolate? = null
    private var loadedId: String? = null
    private var idleJob: Job? = null

    /** A player is prepared, so a solve will not wait for a ~2.5 MB download and a preprocess. */
    val ready: Boolean get() = player != null

    /** The current player version, preprocessed and ready to solve with (version re-checked hourly). */
    suspend fun player(): Player = mutex.withLock {
        player?.takeIf { System.currentTimeMillis() - playerAt < PLAYER_TTL }?.let { return it }
        if (System.currentTimeMillis() - failedAt < RETRY_AFTER) throw IOException("the player could not be prepared a moment ago")
        try {
            prepare().also { player = it; playerAt = System.currentTimeMillis() }
        } catch (e: Exception) {
            failedAt = System.currentTimeMillis()
            throw e
        }
    }

    /** Prepare the current player in the background, ahead of the first song that needs it. */
    fun warm() {
        scope.launch { runCatching { player() }.onFailure { Log.w(TAG, "warm-up failed: $it") } }
    }

    /** Solves `n` and/or the signature `sig` with [p]'s solver. */
    suspend fun solve(p: Player, n: String?, sig: String?): Pair<String?, String?> = mutex.withLock {
        withTimeout(JS_LIMIT) {
            val iso = loaded(p)
            suspend fun run(kind: String, input: String?): String? =
                input?.let { iso.evaluateJavaScriptAsync("String(_r.$kind(${JsonPrimitive(it)}))").await() }
            (run("n", n) to run("sig", sig)).also { scheduleIdleClose() }
        }
    }

    private suspend fun prepare(): Player = withContext(Dispatchers.IO) {
        val iframe = get("https://www.youtube.com/iframe_api")
        val id = PLAYER_ID.find(iframe)?.groupValues?.get(1) ?: throw IOException("no player version in iframe_api")
        val script = File(dir, "$id.js")
        val stsFile = File(dir, "$id.sts")
        stsFile.takeIf { script.exists() && it.exists() }?.readText()?.trim()?.toIntOrNull()?.let { return@withContext Player(id, it) }

        val started = System.currentTimeMillis()
        val base = get("https://www.youtube.com/s/player/$id/player_ias.vflset/en_US/base.js")
        val sts = STS.find(base)?.groupValues?.get(1)?.toInt() ?: throw IOException("no signatureTimestamp in player $id")
        val input = buildJsonObject {
            put("type", "player")
            put("player", base)
            put("output_preprocessed", true)
            putJsonArray("requests") {}
        }
        val code = "${asset("yt.solver.lib.min.js")}\nObject.assign(globalThis, lib);\n${asset("yt.solver.core.min.js")}\n" +
            "JSON.stringify(jsc($input))"
        val out = withTimeout(JS_LIMIT) {
            val iso = newIsolate()
            try { iso.evaluateJavaScriptAsync(code).await() } finally { iso.close() }
        }
        val pre = Json.parseToJsonElement(out).let { (it as? kotlinx.serialization.json.JsonObject)?.get("preprocessed_player") }
            ?.let { (it as? JsonPrimitive)?.content } ?: throw IOException("solver returned no player: ${out.take(200)}")
        // Keep only the current player: each is a few MB.
        dir.listFiles()?.forEach { it.delete() }
        dir.mkdirs()
        script.writeText(pre)
        stsFile.writeText(sts.toString())
        Log.i(TAG, "player $id preprocessed in ${System.currentTimeMillis() - started} ms")
        Player(id, sts)
    }

    /** The isolate with [p]'s solver loaded as the global `_r`. Called under [mutex]. */
    private suspend fun loaded(p: Player): JavaScriptIsolate {
        isolate?.takeIf { loadedId == p.id }?.let { return it }
        closeIsolate()
        val pre = withContext(Dispatchers.IO) { File(dir, "${p.id}.js").readText() }
        val iso = newIsolate()
        try {
            iso.evaluateJavaScriptAsync("var _r = {n: null, sig: null};\n(function (_result) {\n$pre\n})(_r);\n'ok'").await()
        } catch (e: Exception) {
            iso.close()
            throw IOException("player ${p.id}: solver failed to load", e)
        }
        isolate = iso
        loadedId = p.id
        return iso
    }

    private suspend fun newIsolate(): JavaScriptIsolate {
        val sb = sandbox ?: run {
            if (!JavaScriptSandbox.isSupported()) throw IOException("JavaScriptSandbox is not supported by this WebView")
            JavaScriptSandbox.createConnectedInstanceAsync(context.applicationContext).await().also { sandbox = it }
        }
        // The player script and its preprocessed solver are megabytes: needs evaluation past the Binder limit.
        if (!sb.isFeatureSupported(JavaScriptSandbox.JS_FEATURE_EVALUATE_WITHOUT_TRANSACTION_LIMIT)) {
            throw IOException("this WebView cannot evaluate large scripts in JavaScriptSandbox")
        }
        val params = IsolateStartupParameters()
        if (sb.isFeatureSupported(JavaScriptSandbox.JS_FEATURE_ISOLATE_MAX_HEAP_SIZE)) params.maxHeapSizeBytes = MAX_HEAP
        return sb.createIsolate(params)
    }

    private fun scheduleIdleClose() {
        idleJob?.cancel()
        idleJob = scope.launch {
            delay(IDLE)
            mutex.withLock { closeIsolate(); sandbox?.close(); sandbox = null }
        }
    }

    private fun closeIsolate() {
        isolate?.close()
        isolate = null
        loadedId = null
    }

    private fun get(url: String): String =
        http.newCall(Request.Builder().url(url).header("User-Agent", WEB_UA).build()).execute().use {
            if (!it.isSuccessful) throw IOException("$url: HTTP ${it.code}")
            it.body!!.string()
        }

    private fun asset(name: String): String = context.assets.open("ejs/$name").bufferedReader().use { it.readText() }

    companion object {
        private const val TAG = "JsSolver"
        private const val WEB_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Safari/537.36"
        /** YouTube rolls out new player versions every few days. */
        private const val PLAYER_TTL = 60 * 60_000L
        /** After a failed prepare: otherwise every song would download base.js again. */
        private const val RETRY_AFTER = 10 * 60_000L
        private const val IDLE = 30_000L
        /** Far longer than a preprocess or a solve takes, even on a slow phone. */
        private const val JS_LIMIT = 60_000L
        private const val MAX_HEAP = 256L * 1024 * 1024

        /** `player\/5203c085\/` in iframe_api's script. */
        internal val PLAYER_ID = Regex("""player\\?/([0-9a-f]{8})\\?/""")
        /** `signatureTimestamp:20732` (or `sts:20732`) in the player script. */
        internal val STS = Regex("""(?:signatureTimestamp|sts)\s*:\s*(\d{5})(?!\d)""")
    }
}

/** Awaits a Guava future without blocking a thread. */
internal suspend fun <T> ListenableFuture<T>.await(): T = suspendCancellableCoroutine { c ->
    addListener({
        try {
            c.resume(get())
        } catch (e: ExecutionException) {
            c.resumeWithException(e.cause ?: e)
        } catch (e: Exception) {
            c.resumeWithException(e)
        }
    }, Runnable::run)
    c.invokeOnCancellation { cancel(false) }
}

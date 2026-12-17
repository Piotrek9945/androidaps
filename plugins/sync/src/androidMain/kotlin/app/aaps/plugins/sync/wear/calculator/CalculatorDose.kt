package app.aaps.plugins.sync.wear.calculator

import android.content.Context
import app.aaps.core.interfaces.logging.AAPSLogger
import app.aaps.core.interfaces.logging.LTag
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.JsonParser
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import kotlin.coroutines.resume
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit

/** `GET /diabetes-calculator/bolus/now` of the diabetes-calculator backend. */
internal data class BolusNow(val dose: Double? = null, val state: String? = null, val readingAt: Long? = null, val computedAt: Long? = null)

/**
 * The dose to give now from the diabetes-calculator backend, for the `calc_dose` view of the AAPS (Custom) watch face
 * (local patch, branch calculator-dose). Off - an empty text - when the build has no backend URL.
 */
@SingleIn(AppScope::class)
@Inject
class CalculatorDose(private val context: Context, private val aapsLogger: AAPSLogger) {

    init {
        current = this
    }

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(false) // a Cloudflare Access login redirect is an error, not a dose
            .build()
    }

    /** Asked by [CalculatorDoseRefreshReceiver]: a meal was added outside AAPS (the Cukrzyca app). */
    val externalRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** For the long poll of [mealChanges]: the server holds a request up to [CHANGES_WAIT_SECONDS]. */
    private val pollClient: OkHttpClient by lazy {
        client.newBuilder().readTimeout((CHANGES_WAIT_SECONDS + 15).toLong(), TimeUnit.SECONDS).callTimeout(0, TimeUnit.SECONDS).build()
    }

    @Volatile private var last: BolusNow? = null
    @Volatile private var lastAt: Long = 0

    val enabled: Boolean get() = CalculatorConfig.BASE_URL.isNotEmpty()

    /** What the watch face shows now. */
    fun text(now: Long = System.currentTimeMillis()): String = if (enabled) format(last, lastAt, now) else ""

    /** What the home screen widget shows now. */
    fun widget(now: Long = System.currentTimeMillis()): Widget =
        if (enabled) widget(last, lastAt, now) else Widget("?", Widget.Tone.UNKNOWN)

    /** The text and its kind for [CalculatorDoseWidget]. */
    data class Widget(val text: String, val tone: Tone) {
        enum class Tone { GIVE, NOTHING, BLOCKED, UNKNOWN }
    }

    /**
     * Asks the backend for the dose now.
     *
     * @return the time of the CGM reading the backend used, or null when the request failed or it had no reading
     */
    suspend fun refresh(): Long? = withContext(Dispatchers.IO) {
        if (!enabled) return@withContext null
        val request = Request.Builder()
            .url("${CalculatorConfig.BASE_URL}/diabetes-calculator/bolus/now")
            .apply {
                if (CalculatorConfig.CF_ACCESS_CLIENT_ID.isNotEmpty()) {
                    header("CF-Access-Client-Id", CalculatorConfig.CF_ACCESS_CLIENT_ID)
                    header("CF-Access-Client-Secret", CalculatorConfig.CF_ACCESS_CLIENT_SECRET)
                }
            }
            .build()
        try {
            client.newCall(request).execute().use { response ->
                val body = response.body.string()
                if (!response.isSuccessful) {
                    aapsLogger.warn(LTag.WEAR, "Calculator dose: HTTP ${response.code}")
                    return@withContext null
                }
                val parsed = parse(body) ?: run {
                    aapsLogger.warn(LTag.WEAR, "Calculator dose: unreadable reply")
                    return@withContext null
                }
                val widgetBefore = widget()
                last = parsed
                lastAt = System.currentTimeMillis()
                if (widget() != widgetBefore) updateWidget()
                aapsLogger.debug(LTag.WEAR, "Calculator dose: $parsed")
                parsed.readingAt
            }
        } catch (e: IOException) {
            aapsLogger.warn(LTag.WEAR, "Calculator dose: ${e.message}")
            null
        }
    }

    /**
     * Emits when a meal changed on the backend, whoever changed it (Cukrzyca app, watch, Home Assistant): a long poll of
     * `GET /bolus/changes`, one request per [CHANGES_WAIT_SECONDS] while nothing happens. Quiet after a failure for a while.
     */
    fun mealChanges(): Flow<Unit> = flow {
        var known: Long? = null
        while (true) {
            val version = fetchVersion(known)
            if (version == null) {
                delay(CHANGES_RETRY_MS)
                continue
            }
            if (known != null && version != known) emit(Unit)
            known = version
        }
    }

    /** One long poll; null on any failure. Cancelling the collector cancels the call. */
    private suspend fun fetchVersion(since: Long?): Long? = suspendCancellableCoroutine { cont ->
        val request = Request.Builder()
            .url("${CalculatorConfig.BASE_URL}/diabetes-calculator/bolus/changes?waitSeconds=$CHANGES_WAIT_SECONDS" + (since?.let { "&since=$it" } ?: ""))
            .apply {
                if (CalculatorConfig.CF_ACCESS_CLIENT_ID.isNotEmpty()) {
                    header("CF-Access-Client-Id", CalculatorConfig.CF_ACCESS_CLIENT_ID)
                    header("CF-Access-Client-Secret", CalculatorConfig.CF_ACCESS_CLIENT_SECRET)
                }
            }
            .build()
        val call = pollClient.newCall(request)
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (!cont.isCancelled) aapsLogger.warn(LTag.WEAR, "Calculator changes: ${e.message}")
                cont.resume(null)
            }

            override fun onResponse(call: Call, response: Response) {
                val version = response.use {
                    if (it.isSuccessful) parseVersion(it.body.string()) else null
                }
                cont.resume(version)
            }
        })
    }

    /** Redraws the home screen widget, if any is placed (local patch). */
    fun updateWidget() {
        try {
            CalculatorDoseWidget.updateAll(context)
        } catch (e: RuntimeException) {
            aapsLogger.warn(LTag.WEAR, "Calculator dose widget: ${e.message}")
        }
    }

    internal companion object {

        /** The app's instance, for [CalculatorDoseWidget] (a receiver the system creates, outside the graph). */
        @Volatile var current: CalculatorDose? = null

        /** The widget writes numbers the Polish way, as the AAPS widget does ("6,1 U"). */
        private val POLISH: Locale = Locale.forLanguageTag("pl-PL")

        /** A dose older than this is not shown as current. */
        const val MAX_AGE_MS = 15 * 60 * 1000L

        const val CHANGES_WAIT_SECONDS = 50
        const val CHANGES_RETRY_MS = 30_000L

        fun parseVersion(body: String): Long? = try {
            JsonParser.parseString(body).takeIf { it.isJsonObject }?.asJsonObject?.primitive("version")?.asLong
        } catch (_: JsonParseException) {
            null
        } catch (_: IllegalStateException) {
            null
        } catch (_: NumberFormatException) {
            null
        }

        /** Without reflection, so R8 in a release build cannot break it. */
        fun parse(body: String): BolusNow? {
            return try {
                val json = JsonParser.parseString(body).takeIf { it.isJsonObject }?.asJsonObject ?: return null
                val state = json.primitive("state")?.asString ?: return null
                BolusNow(json.primitive("dose")?.asDouble, state, json.primitive("readingAt")?.asLong, json.primitive("computedAt")?.asLong)
            } catch (_: JsonParseException) {
                null
            } catch (_: IllegalStateException) {
                null
            } catch (_: NumberFormatException) {
                null
            }
        }

        private fun JsonObject.primitive(name: String) = get(name)?.takeIf { it.isJsonPrimitive }?.asJsonPrimitive

        /**
         * "podaj 2.3U" give it, "-" nothing to give, "0!" a glucose rule says no bolus now, "?" unknown or older than
         * [MAX_AGE_MS]. Plain ASCII: the fonts of a custom watch face may lack other glyphs.
         */
        /** "6,1 U" give it (white), "0 U" nothing to give (grey), "0 U" a glucose rule says no bolus now (amber), "?" unknown or old. */
        fun widget(dose: BolusNow?, fetchedAt: Long, now: Long): Widget {
            if (dose == null || now - fetchedAt > MAX_AGE_MS) return Widget("?", Widget.Tone.UNKNOWN)
            return when (dose.state) {
                "OK"      -> dose.dose?.let { Widget(String.format(POLISH, "%.1f U", it), Widget.Tone.GIVE) } ?: Widget("?", Widget.Tone.UNKNOWN)
                "NONE"    -> Widget("0 U", Widget.Tone.NOTHING)
                "BLOCKED" -> Widget("0 U", Widget.Tone.BLOCKED)
                else      -> Widget("?", Widget.Tone.UNKNOWN)
            }
        }

        fun format(dose: BolusNow?, fetchedAt: Long, now: Long): String {
            if (dose == null || now - fetchedAt > MAX_AGE_MS) return "?"
            return when (dose.state) {
                "OK"      -> dose.dose?.let { String.format(Locale.ROOT, "podaj %.1fU", it) } ?: "?"
                "NONE"    -> "-"
                "BLOCKED" -> "0!"
                else      -> "?"
            }
        }
    }
}

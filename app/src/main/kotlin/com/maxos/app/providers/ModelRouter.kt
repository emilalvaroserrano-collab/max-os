package com.maxos.app.providers

import com.maxos.app.coworkers.OperatorBrain
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

fun interface Transport {
    suspend fun send(call: HttpCall): HttpReply
}

/** A message safe to show: it never carries a response body, which could echo a prompt or a key. */
class ModelException(message: String) : IOException(message)

private fun fail(message: String): Nothing = throw ModelException(message)

/** Sends a role's request to the chosen model, then the fallback, within the free-only and private-only limits. */
class ModelRouter(
    val settings: ProviderSettings,
    private val transport: Transport,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
    private val onEvent: (kind: String, detail: String) -> Unit = { _, _ -> },
    private val onSpend: (usd: Double) -> Unit = {}
) {
    private val resting = ConcurrentHashMap<ModelRef, Long>()

    /** The built-in model runs in the cloud on a key whose price the app can't see. */
    val builtInAllowed: Boolean get() = !settings.freeOnly && !settings.privateOnly

    fun allows(ref: ModelRef): Boolean {
        val provider = Providers.find(ref.provider) ?: return false
        if (!settings.usable(provider)) return false
        val private = settings.isPrivate(provider)
        if (settings.privateOnly && !private) return false
        return !settings.freeOnly || private || settings.models(provider.id).any { it.id == ref.model && it.free }
    }

    /** The models to try for [roles], in order, ending with the fallback. */
    fun candidates(roles: List<Role>): List<ModelRef> = (roles + Role.FALLBACK).mapNotNull(settings::choice).distinct().filter(::allows)

    /** Fetches and remembers a provider's model list. Also serves as its connection test. */
    suspend fun discover(provider: Provider): List<Model> {
        val base = settings.baseUrl(provider)
        if (!Network.allowed(base)) fail("Enter an https address, or an http one on your own network.")
        val key = settings.key(provider.id)
        if (provider.needsKey && key == null) fail("Add a key for ${provider.name} first.")
        val reply = send(provider, Wire.models(provider.protocol, base, key))
        val found = runCatching { Wire.parseModels(provider.protocol, reply.body) }.getOrElse { fail("${provider.name} sent an answer that isn't a model list.") }
        // A model on the user's own hardware costs nothing.
        val models = if (provider.private) found.map { it.copy(inputPrice = 0.0, outputPrice = 0.0) } else found
        settings.setModels(provider.id, models)
        return models
    }

    /** Null when there is nothing to try; throws the last failure when everything failed. */
    suspend fun chat(refs: List<ModelRef>, prompt: String, image: ByteArray?): String? {
        var failure: ModelException? = null
        val now = clock()
        val able = refs.filter { ref -> image == null || settings.models(ref.provider).firstOrNull { it.id == ref.model }?.vision != false }
        // Models that just failed go last rather than away: they are still better than nothing.
        for (ref in able.sortedBy { (resting[it] ?: Long.MIN_VALUE) > now }) {
            val provider = Providers.find(ref.provider) ?: continue
            try {
                val call = Wire.chat(provider.protocol, settings.baseUrl(provider), settings.key(provider.id), ref.model, prompt, image)
                val reply = Wire.reply(provider.protocol, send(provider, call).body)
                if (reply.text.isBlank()) fail("${provider.name} sent an empty answer.")
                record(provider, ref, reply)
                return reply.text
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failure = e as? ModelException ?: ModelException("${provider.name} sent an answer Max couldn't read.")
                resting[ref] = clock() + REST_MS
                onEvent("failed", "${ref.provider} ${ref.model}: ${failure.message}")
            }
        }
        return failure?.let { throw it }
    }

    private suspend fun send(provider: Provider, call: HttpCall): HttpReply {
        val reply = try {
            withTimeoutOrNull(CALL_MS) { transport.send(call) } ?: fail("${provider.name} took too long.")
        } catch (e: ModelException) {
            throw e
        } catch (e: IOException) {
            fail("Couldn't reach ${provider.name}.")
        }
        if (reply.code in 200..299) return reply
        val why = when (reply.code) {
            401, 403 -> "refused the key"
            402 -> "says the account is out of credit"
            429 -> "is limiting requests"
            else -> "returned an error"
        }
        fail("${provider.name} $why (HTTP ${reply.code}).")
    }

    private fun record(provider: Provider, ref: ModelRef, reply: Reply) {
        val model = settings.models(provider.id).firstOrNull { it.id == ref.model }
        val tokens = reply.inputTokens + reply.outputTokens
        val input = model?.inputPrice
        val output = model?.outputPrice
        val usd = when {
            settings.isPrivate(provider) -> 0.0
            input != null && output != null -> (reply.inputTokens * input + reply.outputTokens * output) / 1_000_000
            else -> tokens / 1_000.0 * UNKNOWN_PRICE_PER_THOUSAND
        }
        settings.record(ref, reply, usd)
        onSpend(usd)
    }

    companion object {
        const val REST_MS = 5 * 60_000L
        private const val CALL_MS = 90_000L

        /** The rough figure the app uses elsewhere (0.02 PHP per thousand tokens) when a price isn't published, so the cap still bites. */
        private const val UNKNOWN_PRICE_PER_THOUSAND = 0.02 / 58
    }
}

/** The text brain for one role: the user's chosen models, then the built-in one when the limits allow it. */
class RoutedBrain(
    private val router: ModelRouter,
    private val role: Role,
    private val builtIn: OperatorBrain?,
    private val deep: () -> Boolean = { false }
) : OperatorBrain {
    override suspend fun decide(prompt: String, screenshot: ByteArray?): String {
        val settings = router.settings
        val special = when {
            screenshot != null && settings.choice(Role.VISION) != null -> Role.VISION
            deep() && settings.choice(Role.REASONING) != null -> Role.REASONING
            else -> null
        }
        var failure: ModelException? = null
        try {
            router.chat(router.candidates(listOfNotNull(special, role)), prompt, screenshot)?.let { return it }
        } catch (e: ModelException) {
            failure = e
        }
        if (builtIn != null && router.builtInAllowed) return builtIn.decide(prompt, screenshot)
        val limit = when {
            settings.privateOnly -> " Private-only mode is on."
            settings.freeOnly -> " Free-only mode is on."
            else -> ""
        }
        throw ModelException((failure?.message ?: "No model can be used for this. Pick one in AI Providers.") + limit)
    }
}

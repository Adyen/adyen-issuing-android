package com.adyen.issuing.exampleapp.cardreveal.sessions

import android.content.Context
import com.adyen.issuing.card.reveal.ExperimentalCardRevealApi
import com.adyen.issuing.card.reveal.sessions.CardSession
import com.adyen.issuing.card.reveal.sessions.CardSessionConfiguration
import com.adyen.issuing.card.reveal.sessions.SessionEnvironment
import com.adyen.issuing.card.reveal.sessions.SessionToken
import com.adyen.issuing.card.reveal.sessions.results.CardSessionCreateResult
import com.adyen.issuing.card.reveal.sessions.results.ChangePinResult
import com.adyen.issuing.card.reveal.sessions.results.RevealCardDetailsResult
import com.adyen.issuing.card.reveal.sessions.results.RevealPinResult
import com.adyen.issuing.exampleapp.cardreveal.CardRevealRepository
import com.adyen.issuing.exampleapp.cardreveal.model.RevealResult
import com.adyen.issuing.exampleapp.common.backend.SessionsBackend
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * Demonstrates card-details reveal, PIN reveal and PIN change through a [CardSession].
 *
 * A session is created lazily for one payment instrument and reused for that ID. Reusing the SDK
 * session does not mean caching credentials: its token provider calls [SessionsBackend.fetchToken]
 * on every invocation. Backend authorization must still enforce user, instrument and role scope.
 *
 * Successful reveal results are copied into closeable UI-owned arrays, then the SDK results are
 * closed. PIN-change success means request acceptance, so the UI uses [RevealResult.PinChangeAccepted].
 *
 * A `TamperError` from any operation immediately blocks this repository, discards the local session
 * and requests backend revocation, even if the UI is no longer visible. Revocation failure leaves
 * operations blocked. A production backend must ensure reliable revocation; discarding a local SDK
 * object alone is not sufficient. Create fresh application state after reauthentication.
 *
 * @param applicationContext Application context, not an Activity retained across rotation.
 * @param applicationCertificateBytes DER-encoded application certificate issued by Adyen for your app.
 * @param backend Authenticated token and revocation adapter implemented by your app.
 * @param environment Must match the backend session host; select Live explicitly for production.
 */
@OptIn(ExperimentalCardRevealApi::class)
class CardRevealSessionsRepository(
    private val applicationContext: Context,
    private val applicationCertificateBytes: ByteArray,
    private val backend: SessionsBackend,
    private val environment: SessionEnvironment = SessionEnvironment.Test
) : CardRevealRepository {
    private var cachedSession: CardSession? = null
    private var cachedId: String? = null

    @Volatile
    override var isSessionInvalidated = false
        private set

    private fun session(paymentInstrumentId: String): CardSession? {
        if (isSessionInvalidated) return null
        if (cachedId == paymentInstrumentId) return cachedSession
        val result = CardSession.create(
            context = applicationContext,
            configuration = CardSessionConfiguration(
                appCertificate = applicationCertificateBytes,
                paymentInstrumentIds = setOf(paymentInstrumentId),
                environment = environment
            ),
            tokenProvider = { ids -> SessionToken(backend.fetchToken(ids)) }
        )
        cachedSession = (result as? CardSessionCreateResult.Success)?.session
        cachedId = paymentInstrumentId.takeIf { cachedSession != null }
        return cachedSession
    }

    override suspend fun revealCardDetails(paymentInstrumentId: String): RevealResult {
        val session = session(paymentInstrumentId) ?: return unavailable()
        return when (val result = session.revealCardDetails(paymentInstrumentId)) {
            is RevealCardDetailsResult.Success -> result.use {
                RevealResult.CardDetails(it.pan.copyOf(), it.cvc.copyOf(), it.expiryMonth, it.expiryYear)
            }
            is RevealCardDetailsResult.Failure.TamperError -> invalidateSession()
            is RevealCardDetailsResult.Failure.SessionTokenRetrievalFailed -> tokenFailure()
            is RevealCardDetailsResult.Failure -> RevealResult.Error("Could not reveal card details")
        }
    }

    override suspend fun revealPin(paymentInstrumentId: String): RevealResult {
        val session = session(paymentInstrumentId) ?: return unavailable()
        return when (val result = session.revealPin(paymentInstrumentId)) {
            is RevealPinResult.Success -> result.use { RevealResult.Pin(it.pin.copyOf()) }
            is RevealPinResult.Failure.TamperError -> invalidateSession()
            is RevealPinResult.Failure.SessionTokenRetrievalFailed -> tokenFailure()
            is RevealPinResult.Failure -> RevealResult.Error("Could not reveal the PIN")
        }
    }

    override suspend fun changePin(paymentInstrumentId: String, newPin: CharArray): RevealResult = try {
        val session = session(paymentInstrumentId)
        if (session == null) {
            unavailable()
        } else {
            when (val result = session.changePin(paymentInstrumentId, newPin)) {
                ChangePinResult.Success -> RevealResult.PinChangeAccepted
                is ChangePinResult.Failure.TamperError -> invalidateSession()
                is ChangePinResult.Failure.InvalidPin -> RevealResult.Error("Choose a different four-digit PIN")
                is ChangePinResult.Failure.SessionTokenRetrievalFailed -> tokenFailure()
                is ChangePinResult.Failure -> RevealResult.Error("Could not submit the PIN change")
            }
        }
    } finally {
        newPin.fill('\u0000')
    }

    private fun unavailable(): RevealResult = if (isSessionInvalidated) {
        RevealResult.SessionInvalidated
    } else {
        RevealResult.Error("Could not create Card Reveal session. Configure your application certificate.")
    }

    private fun tokenFailure() = RevealResult.Error(
        "Could not retrieve a token. Configure your Card Reveal Sessions backend."
    )

    private suspend fun invalidateSession(): RevealResult {
        isSessionInvalidated = true
        cachedSession = null
        cachedId = null
        // UI cancellation must not interrupt server-side revocation after a detected threat.
        withContext(NonCancellable) {
            try {
                backend.invalidateSession()
            } catch (_: Exception) {
                // Stay blocked. Production backends must arrange reliable revocation.
            }
        }
        return RevealResult.SessionInvalidated
    }
}

# card:reveal:sessions

High-level session-based API that orchestrates `card:reveal:sdk` behind a single `CardSession` interface. This is the module consumers depend on directly.

**Maven coordinates:** `com.adyen.issuing.card:reveal-sessions`

## Experimental API

Both Android Card Reveal SDKs are new and may not yet be fully stable. Public APIs are marked with
`com.adyen.issuing.card.reveal.ExperimentalCardRevealApi`, defined in `card:reveal:sdk`.
Kotlin consumers should use `@OptIn(ExperimentalCardRevealApi::class)` on their integration
class or function, or `@file:OptIn(com.adyen.issuing.card.reveal.ExperimentalCardRevealApi::class)`
before the package declaration. Unacknowledged use produces a warning, not an error unless
the consumer treats warnings as errors. Java callers do not receive Kotlin opt-in diagnostics.
API and behavior may change in future releases, including changes requiring caller updates.
The sessions SDK exposes `card:reveal:sdk` as an `api` dependency, so sessions consumers do
not need a direct `reveal` dependency to import the marker.

## Module overview

| Package | Responsibility |
|---------|---------------|
| `sessions` | `CardSession` interface, `CardSessionConfiguration`, `SessionEnvironment`, `SessionToken`, and `SessionTokenProvider` types |
| `sessions.results` | Sealed result types for each operation |

## Prerequisites

- **Android `Context`** — `CardSession.create()` requires an application `Context`.
- **Application certificate** — an application certificate provided by Adyen, unique to each client app, supplied as DER-encoded bytes (`ByteArray`) via `CardSessionConfiguration`. The SDK parses it internally using BouncyCastle; bytes that cannot be parsed yield `CardSessionCreateResult.Failure.ApplicationCertificateError`.

## Public API entry points

```kotlin
CardSession.create(
    context: Context,
    configuration: CardSessionConfiguration,
    tokenProvider: SessionTokenProvider
): CardSessionCreateResult
```

`CardSessionConfiguration` groups the creation inputs:

```kotlin
CardSessionConfiguration(
    appCertificate: ByteArray,                       // DER-encoded application certificate
    paymentInstrumentIds: Set<String>,
    environment: SessionEnvironment = SessionEnvironment.Live
)
```

### `CardSessionCreateResult` subtypes

| Subtype | Description |
|---------|-------------|
| `Success(val session: CardSession)` | Session created; use `session` to call operations |
| `Failure.ApplicationCertificateError` | The `appCertificate` bytes could not be parsed as X.509 |
| `Failure.Error(val message: String?)` | Any other creation error (e.g. internal exception) |

On success, the `CardSession` exposes three suspend functions:

- `revealCardDetails(paymentInstrumentId: String)` → `RevealCardDetailsResult`
- `revealPin(paymentInstrumentId: String)` → `RevealPinResult`
- `changePin(paymentInstrumentId: String, newPin: CharArray)` → `ChangePinResult`

> **Note:** `changePin` takes `newPin` as a **`CharArray`**, not `String`. The session takes ownership and zeros the array before returning — the caller must not read from it afterwards.

### `tokenProvider` contract

The `tokenProvider` parameter is a `SessionTokenProvider` — a `fun interface` with `suspend fun retrieveToken(paymentInstrumentIds: Set<String>): SessionToken` — that the host app must implement (a lambda works, since the interface is SAM-convertible). It must:

1. Call the host app's backend, which in turn calls the Adyen session authentication endpoint (`POST {sessionHost}/authe/api/v1/sessions`).
2. Return a fresh session token wrapped in a `SessionToken` on every invocation; do not cache or reuse tokens.

If the provider throws, retrieval is retried up to two times (three invocations in total). Returned tokens that fail local validation are not retried.

Token policy roles are checked per request, matching iOS. Request only the roles needed by the integration:

| Operation | Required token policy role |
|-----------|----------------------------|
| `revealCardDetails` | `PaymentInstrument: Card Reveal` |
| `revealPin` | `PaymentInstrument: Pin Reveal` |
| `changePin` | `PaymentInstrument: Pin Change` |

Both public-key retrieval and the subsequent operation check the corresponding role. Additional roles are allowed. A missing role returns `SessionTokenRetrievalFailed("Required roles not found")`. Core requires roles on every request, not at data-source creation. Provisioning supplies `Network Token: Create` on each GET and POST.

`SessionToken` is an opaque wrapper: its constructor is public so the host app can wrap the raw token its backend returns, but the wrapped value is internal to the SDK, so client code cannot read it back — keeping the token out of integrator logs and crash reports.

Each `SessionEnvironment` variant implies a corresponding session host that the **integrator's backend** must use when calling the Adyen session endpoint. These hosts are **not part of the `SessionEnvironment` interface** — the SDK never uses them directly. They are listed here for integrator backend reference only:

| `SessionEnvironment` variant | Session host (for integrator backend) |
|------------------------------|---------------------------------------|
| `SessionEnvironment.Live` | `https://authe-live.adyen.com/` |
| `SessionEnvironment.Test` | `https://test.adyen.com/` |
| `SessionEnvironment.Beta` | `https://authe-beta.adyen.com/` |

The `Set<String>` parameter passed to the provider contains the payment instrument IDs for the session.

### `SessionEnvironment` variants

| Variant | Description |
|---------|-------------|
| `SessionEnvironment.Live` | Production (default) |
| `SessionEnvironment.Test` | Test environment |
| `SessionEnvironment.Beta` | Beta environment |
| `SessionEnvironment.Debug(host: String)` | Debug builds only — points to a custom host (e.g. mock server). Not available in release builds. |

## Field types reference

All sensitive fields use `CharArray` (not `String`) so they can be zeroed after display.

### `RevealCardDetailsResult.Success`

| Field | Type | Notes |
|-------|------|-------|
| `pan` | `CharArray` | Primary account number |
| `cvc` | `CharArray` | Card verification code |
| `expiryMonth` | `String` | e.g. `"03"` — use `.toInt()` for numeric comparison |
| `expiryYear` | `String` | e.g. `"2030"` — use `.toInt()` for numeric comparison |

### `RevealPinResult.Success`

| Field | Type | Notes |
|-------|------|-------|
| `pin` | `CharArray` | The PIN digits |

## Migrating from card:reveal:sdk to card:reveal:sessions

If you are currently using `card:reveal:sdk` directly and want to migrate to the sessions API:

### 1. Replace the dependency

```kotlin
// Before
implementation("com.adyen.issuing.card:reveal:$version")

// After
implementation("com.adyen.issuing.card:reveal-sessions:$version")
```

You no longer need the SDK dependency — sessions includes it transitively.

### 2. Replace manual orchestration with CardSession

**Before** (SDK — manual flow):
```kotlin
val cardReveal = CardReveal.create()
try {
    val encryptedKey = cardReveal.generateEncryptedKey(publicKeyBytes)
    // ... fetch encrypted data from backend yourself ...
    val result = cardReveal.decryptCardDetails(encryptedData)
} finally {
    cardReveal.close()
}
```

**After** (Sessions — single call):
```kotlin
val createResult = CardSession.create(
    context = applicationContext,
    configuration = CardSessionConfiguration(
        appCertificate = appCertificateBytes,   // DER-encoded certificate bytes
        paymentInstrumentIds = setOf("PI_123"),
        environment = SessionEnvironment.Live   // default
    ),
    tokenProvider = { ids -> SessionToken(fetchToken(ids)) }
)
val session = (createResult as CardSessionCreateResult.Success).session
val result = session.revealCardDetails("PI_123")
```

### 3. Update result type handling

| SDK type | Sessions type |
|----------|--------------|
| `CardDetailsResult.Success` → `.cardDetails.pan` (`CharArray`) | `RevealCardDetailsResult.Success` → `.pan` (`CharArray`) |
| `CardDetailsResult.Success` → `.cardDetails.cvc` (`CharArray`) | `RevealCardDetailsResult.Success` → `.cvc` (`CharArray`) |
| `CardDetailsResult.Success` → `.cardDetails.expiration` | `RevealCardDetailsResult.Success` → `.expiryMonth` / `.expiryYear` |
| `CardDetails.Expiration(month: String, year: String)` | `RevealCardDetailsResult.Success` → `expiryMonth: String`, `expiryYear: String` (flattened; the nested `Expiration` type no longer exists) |
| `PinResult.Success` → `.pin` (`CharArray`) | `RevealPinResult.Success` → `.pin` (`CharArray`) |
| `EncryptPinResult.Success` | `ChangePinResult.Success` |

### 4. Handle failures via sealed interfaces

Sessions provides failure types that cover the full flow (token retrieval, session establishment, network, cryptographic operations, RASP):

```kotlin
when (result) {
    is RevealCardDetailsResult.Success -> result.use {
        displayCard(String(it.pan), String(it.cvc), it.expiryMonth, it.expiryYear)
    }
    is RevealCardDetailsResult.Failure.HttpError -> when (result) {
        is RevealCardDetailsResult.Failure.HttpError.Authentication ->
            handleAuthenticationError(result.message, result.traceId)
        is RevealCardDetailsResult.Failure.HttpError.Validation ->
            handleValidationError(result.message, result.traceId)
        is RevealCardDetailsResult.Failure.HttpError.Server ->
            handleServerError(result.message, result.traceId)
    }
    is RevealCardDetailsResult.Failure.TamperError -> handleTamper(result.tamperCode)
    is RevealCardDetailsResult.Failure -> handleGenericFailure(result)
}
```

`RevealCardDetailsResult.Failure` and `RevealPinResult.Failure` have exactly these six variants; `ChangePinResult.Failure` adds `InvalidPin(message)` (the new PIN was rejected):

| Failure subtype | Description |
|-----------------|-------------|
| `SessionTokenRetrievalFailed(message)` | The `tokenProvider` threw an exception or returned an unusable token |
| `CouldNotEstablishSession(message, traceId)` | The secure session could not be established (e.g. rejected application certificate, unusable backend public key) |
| `OperationFailed(message, traceId)` | The session was established but the operation failed (e.g. encryption, decryption, serialization) |
| `HttpError` — sealed: `Authentication(traceId, message?)` for 401/403, `Validation(traceId, message?)` for 422, `Server` for 500 and other unexpected codes | An HTTP error occurred communicating with the Adyen backend; `message` contains decrypted backend error text when available |
| `PaymentInstrumentNotAllowed` | The payment instrument ID is not in the session's allowed set |
| `TamperError(tamperCode)` | A RASP violation was detected and the request was blocked |

`CouldNotEstablishSession`, `OperationFailed`, and `HttpError` carry a `traceId` field: the trace-id segment extracted from the W3C `traceparent` response header of the Adyen backend response associated with the failure. Expired or invalid public-key failures carry the public-key response trace ID, even when that response was successful (2xx). Reveal-data decryption failures carry the operation response trace ID, not the public-key response trace ID. Local encryption failures have no associated response trace ID and return `null`. Forward it to Adyen support or your own telemetry so a failure can be correlated with Adyen backend logs. It is `null` when the response carried no valid header (for example an edge-proxy error that never reached the app tier); a malformed header is reported as `null` rather than forwarded as garbage. `HttpError` is a sealed class with three variants: `Authentication` covers HTTP 401 and 403, `Validation` covers 422, and `Server` covers 500 plus any other unexpected non-2xx status. `Authentication` and `Validation` carry an optional decrypted error `message`, or `null` when the encrypted body is unavailable or cannot be decrypted. `Server` derives its `message` from fixed guidance text — "Contact Adyen Support" for HTTP 500, "Contact Adyen Support unexpected response code: {httpCode}" otherwise — and does not expose the HTTP code. `SessionTokenRetrievalFailed`, `PaymentInstrumentNotAllowed`, and `TamperError` deliberately do not carry a `traceId` — token retrieval is client-side and there is no backend response to correlate against.

### 5. Zeroing sensitive data

Both APIs use `Closeable` for zeroing. The pattern is the same:

```kotlin
result.use { success ->
    // display success.pan, success.cvc, etc.
}
// CharArrays are now zeroed
```

Only the original arrays are cleared. `String` copies in the display examples cannot be explicitly wiped, and `close()` does not clear UI state. Minimise copies, clear sensitive UI state when hidden, dismissed, or backgrounded, and never retain PAN, CVC, or PIN in saved state, logs, analytics, or crash reports.

## Complete integration example

Self-contained example showing session creation, environment mapping, token provider, and exhaustive error handling:

```kotlin
suspend fun revealCard(
    context: Context,
    appCertificateBytes: ByteArray,
    paymentInstrumentId: String,
    environment: SessionEnvironment = SessionEnvironment.Live
) {
    // 1. Create session
    val createResult = CardSession.create(
        context = context.applicationContext,
        configuration = CardSessionConfiguration(
            appCertificate = appCertificateBytes,
            paymentInstrumentIds = setOf(paymentInstrumentId),
            environment = environment
        ),
        tokenProvider = { ids ->
            // Call your backend, which calls POST {sessionHost}/authe/api/v1/sessions
            // and returns the session token; wrap it in SessionToken.
            SessionToken(yourBackend.fetchSessionToken(ids))
        }
    )

    val session = when (createResult) {
        is CardSessionCreateResult.Success -> createResult.session
        is CardSessionCreateResult.Failure.ApplicationCertificateError -> {
            showError("Invalid application certificate")
            return
        }
        is CardSessionCreateResult.Failure.Error -> {
            showError("Session creation failed: ${createResult.message}")
            return
        }
    }

    // 2. Reveal card details
    when (val result = session.revealCardDetails(paymentInstrumentId)) {
        is RevealCardDetailsResult.Success -> result.use { card ->
            // card.pan: CharArray, card.cvc: CharArray
            // card.expiryMonth: String, card.expiryYear: String
            displayCard(
                pan = String(card.pan),
                cvc = String(card.cvc),
                expiryMonth = card.expiryMonth,
                expiryYear = card.expiryYear
            )
        }
        // CharArrays are now zeroed after use {} block

        is RevealCardDetailsResult.Failure.SessionTokenRetrievalFailed ->
            showError("Session token retrieval failed: ${result.message}")
        is RevealCardDetailsResult.Failure.CouldNotEstablishSession -> {
            // Forward result.traceId to Adyen support / your telemetry
            showError("Could not establish session: ${result.message}")
        }
        is RevealCardDetailsResult.Failure.OperationFailed -> {
            // Forward result.traceId to Adyen support / your telemetry
            showError("Operation failed: ${result.message}")
        }
        is RevealCardDetailsResult.Failure.HttpError -> when (result) {
            is RevealCardDetailsResult.Failure.HttpError.Authentication -> {
                // Forward result.traceId to Adyen support / your telemetry
                showError("Authentication failed: ${result.message ?: "credentials rejected"}")
            }
            is RevealCardDetailsResult.Failure.HttpError.Validation -> {
                // Forward result.traceId to Adyen support / your telemetry
                showError("Invalid request: ${result.message ?: "rejected by the Adyen backend"}")
            }
            is RevealCardDetailsResult.Failure.HttpError.Server -> {
                // Forward result.traceId to Adyen support / your telemetry
                showError(result.message)
            }
        }
        is RevealCardDetailsResult.Failure.PaymentInstrumentNotAllowed ->
            showError("Payment instrument not in session")
        is RevealCardDetailsResult.Failure.TamperError ->
            showError("Security violation (code ${result.tamperCode})")
    }
}
```

# Card Provisioning (Offline) — Agent Integration Guide

Add Adyen-issued payment cards to Google Wallet from an Android app.

## When to use this SDK

Use the **offline provisioning SDK** (`provisioning-sdk`) when your backend already exposes the two `networkTokenActivationData` endpoints and you need step-by-step control over the provisioning flow. For new integrations, prefer the **Card Provisioning Sessions SDK** (`provisioning-sessions`) which has a smaller backend surface area.

## Dependency

```kotlin
// build.gradle.kts
dependencies {
    implementation("com.adyen.issuing.provisioning:provisioning-sdk:<version>")
}
```

From release `0.6.0` the published `provisioning-sdk` artifact bundles `com.google.android.gms:play-services-tapandpay` — the app does not need to declare or host it, and can drop a previously declared direct dependency if nothing else in the app uses it. Earlier releases still require the Tap and Pay artifact setup. The app must still be allowlisted by Google for the Push Provisioning API.

## Prerequisites

- `minSdk` 26, `compileSdk` 36+.
- Adyen Configuration API credential with the **Bank Issuing PaymentInstrument Network Token Activation Data** role (used by your backend for the `networkTokenActivationData` calls).
- App ID allowlisted by Google for Push Provisioning API.

## Integration flow (4 steps)

### Step 1 — Fetch activation data from your backend

Your backend calls `GET /paymentInstruments/{id}/networkTokenActivationData` on the Adyen API and returns the opaque `sdkInput` string to the app. The app never parses this value.

### Step 2 — Create a CardProvisioning instance

```kotlin
val result = CardProvisioning.create(
    sdkInput = sdkInput,
    activityProvider = { hostActivity },
)
val cardProvisioning = when (result) {
    is CardProvisioningCreateResult.Success -> result.cardProvisioning
    is CardProvisioningCreateResult.Failed.GooglePayNotSupported -> return // hide button
    is CardProvisioningCreateResult.Failed.InvalidSdkInput -> return       // surface error
}
```

`activityProvider` must return the currently-resumed Activity hosting the card-issuing UI.

### Step 3 — Check eligibility

```kotlin
val canProvision = cardProvisioning.canProvision() == CanProvisionResult.CanBeProvisioned
```

`canProvision()` is a `suspend` function. Re-check if the user revisits the screen.

Handle all `CanProvisionResult` branches:

| Result | Meaning |
|---|---|
| `CanBeProvisioned` | Card is eligible and not already in the wallet. |
| `CannotBeProvisioned.AlreadyExistsInWallet` | Card already added — hide the button. |
| `CannotBeProvisioned.ApiError(statusCode)` | Tap & Pay API error. |
| `CannotBeProvisioned.Error(throwable)` | Exception during check. |
| `CannotBeProvisioned.UnknownFailure` | Failed with no exception. |

### Step 4 — Provision the card

Implement an `OpcProvider` that fetches Opaque Payment Card data from your backend:

```kotlin
val opcProvider = OpcProvider { paymentInstrumentId, sdkOutput ->
    // POST /paymentInstruments/{paymentInstrumentId}/networkTokenActivationData
    // Body: { "sdkOutput": sdkOutput }
    backend.fetchOpc(paymentInstrumentId, sdkOutput)
}
```

`fetchOpc` is a `suspend` function running on a background dispatcher. If it throws, the SDK surfaces the exception as `ProvisionResult.Failure`.

**`fetchOpc` must return within 20 seconds.** The Google Tap & Pay SDK cannot complete its request until your callback returns; after 20 seconds, the Adyen provisioning SDK stops waiting and fails the attempt with `ProvisionResult.Failure.OpcFetchError`. Keep client timeouts inside that budget. Do not retry inside `fetchOpc`: the `sdkOutput` is single-use and re-sending it risks a second network-token activation.

**Prefer an HTTP client that provides `suspend` functions, for example Retrofit or Ktor, over a blocking client.** The SDK cancels the call when the budget expires, and only a suspending client can act on that and abort the request. A blocking call cannot be interrupted: it runs to completion in the background holding a thread, result discarded. Blocking is still supported and the budget is enforced either way — the work just outlives the attempt.

Then call `provision()`:

```kotlin
val result = cardProvisioning.provision(
    cardDisplayName = "Adyen Business Card",
    opcProvider = opcProvider,
)
when (result) {
    is ProvisionResult.Success -> handleSuccess(result.tokenId)
    is ProvisionResult.Failure -> handleFailure(result)
}
```

`provision()` is a `suspend` function and presents Google's native "Add to Wallet" UI. Call it from `lifecycleScope.launch { }`.

## Bounce provisioning (1.1.0+)

Bounce provisioning starts in Google Wallet, which opens the integrator's app to add a card. The app owns the receiving Activity, authentication, card selection and navigation; the SDK only forwards the attempt's `isBounceProvisioned` flag. This is not app-to-app verification of an existing token. Use the [public bounce provisioning guide](https://adyen.github.io/adyen-issuing-android/AdyenIssuingSdks/latest/network-token-provisioning/bounce-provisioning/) as the integration reference.

### Allowlisting and manifest

- Start with a working in-app provisioning integration using SDK version `1.1.0` or later.
- Obtain **UPP Push Provisioning API allowlisting** for every package name and SHA-256 signing certificate used by the build. Legacy Tap and Pay allowlisting does not carry over to UPP.
- Then obtain **separate bounce provisioning allowlisting** in the same environment, supplying the package name(s) and Google Pay Merchant ID. Bounce allowlisting does not require signing certificate fingerprints. The manifest alone does not make the app appear in Google Wallet. See [Google Push Provisioning API Access](https://adyen.github.io/adyen-issuing-android/AdyenIssuingSdks/latest/network-token-provisioning/google-push-provisioning-access/) for the request forms and production Issuer Console.
- Declare the filter on the app's exported Activity that shows eligible cards, not on the SDK's internal `ProvisioningActivity`:

```xml
<activity
    android:name=".CardsActivity"
    android:exported="true">
    <intent-filter>
        <action android:name="com.google.android.gms.tapandpay.issuer.ACTION_INITIATE_PROVISIONING" />
        <category android:name="android.intent.category.DEFAULT" />
    </intent-filter>
</activity>
```

The `DEFAULT` category is required for Google Wallet to offer the app.

### Launch handling and cardholder UX

- Compare `intent.action` with `com.google.android.gms.tapandpay.issuer.ACTION_INITIATE_PROVISIONING`. Handle a new launch in `onCreate` and a running Activity in `onNewIntent`; call `setIntent(intent)` for the latter. Do not treat Activity recreation as a new launch.
- Keep launch-source state separate from the one-shot request to show cards. Preserve both across rotation and process death, for example with a `ViewModel` backed by `SavedStateHandle`. Consume the navigation request only after showing the cards while the host is resumed. Restore metadata, not a provisioning operation; re-check eligibility after process death.
- Authenticate the cardholder as usual. The action selects a flow, not a trusted caller or authenticated user. Never use intent extras as card data or payment instrument IDs; identify cards from the authenticated session and authorize them on the backend.
- After any required sign-in, go straight to eligible cards with their "Add to Google Wallet" buttons. A single card may open directly. Do not add intervening navigation, promotions, pop-ups or overlays. Close PIN screens and clear revealed details.
- If sign-in uses another Activity, retain the pending Wallet launch in shared flow state until authentication completes. Activity-scoped ViewModels are not automatically shared.
- Check `canProvision()` before enabling the button and wait for the cardholder's tap. Never start provisioning automatically. Show already-added cards as added, explain when no cards are eligible, and handle eligibility failures using the existing result guidance.
- Keep the source `true` for retries and card selection within the same bounce flow. Clear it on a normal launch, leaving the card flow, abandoning sign-in or signing out. Do not clear it merely because an attempt failed or was cancelled.

### Provisioning call and result

Capture the launch source in the button's tap handler, before starting a coroutine. `viewModel.launchedFromWallet` below is application-owned flow state, not an SDK property:

```kotlin
val launchedFromWallet = viewModel.launchedFromWallet
lifecycleScope.launch {
    val result = cardProvisioning.provision(
        cardDisplayName = "Adyen Business Card",
        opcProvider = opcProvider,
        isBounceProvisioned = launchedFromWallet,
    )
    // Handle the result on the card screen.
}
```

Use `true` only for Wallet-started attempts and `false` for in-app attempts. A new launch or flow exit during the suspend call must not change the captured value. `cardAddress: CardAddress? = null` and the `OpcProvider` contract, including its 20-second budget and single-use `sdkOutput`, remain unchanged.

The flag applies only to a new token; resuming an existing inactive token ignores it. The overload without the flag behaves as `false`. Keep the app open after success and show the card as added; `AlreadyProvisioned` also means added. On `Canceled`, remain on the card screen for retry. Handle other failures normally, fixing configuration or allowlisting errors before retrying. Do not call `finish()` or return a banking-app activation result to send the cardholder back to Wallet: Google's provisioning screens already confirm success and return control to the app.

### Validate your client app

- Integrate the published `provisioning-sdk` dependency and call its public API. Do not modify SDK internals or run SDK-repository tasks in your client project.
- Test your app's launch-state and button-handling code with a fake or mock `CardProvisioning`. Verify that Wallet-started attempts pass `true`, normal launches and new card flows pass `false`, retries retain their source, and a new launch cannot change an in-flight attempt's flag. Cover eligibility, optional addresses, result handling and the existing `OpcProvider` timeout/error behavior.
- Run your app module's build, unit tests and lint from your client project root, for example `./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug`. Replace `:app` and `Debug` with your module and variant names; the public example uses `:example`. These checks validate client code, not Google Wallet behavior.
- Validate launch handling on a physical device with `adb shell am start -a com.google.android.gms.tapandpay.issuer.ACTION_INITIATE_PROVISIONING -c android.intent.category.DEFAULT -p your.application.id`; add `-f 0x20000000` to exercise `onNewIntent` when the Activity is on top. Check PIN-screen cleanup, rotation, process restore, normal launches, flow exits, retries and an unchanged in-flight flag.
- `adb` navigation checks and mocked tests do not validate Google allowlisting or provisioning. Before release, test an allowlisted release build starting in Google Wallet, including success, cancellation, failures and inactive-token resumption. Follow Google's bounce testing exit criteria linked from the public guide.

## Key types

| Type | Package | Purpose |
|---|---|---|
| `CardProvisioning` | `com.adyen.issuing.mobile.provisioning.client` | Entry point — factory + operations. |
| `CardProvisioningCreateResult` | `com.adyen.issuing.mobile.provisioning.client.results` | Factory result (Success / Failed). |
| `CanProvisionResult` | `com.adyen.issuing.mobile.provisioning.client.results` | Eligibility check result. |
| `ProvisionResult` | `com.adyen.issuing.mobile.provisioning.client.results` | Provision result (Success / Failure.*). |
| `OpcProvider` | `com.adyen.issuing.mobile.provisioning.client.data` | SAM interface for OPC callback. |
| `CardAddress` | `com.adyen.issuing.mobile.provisioning.client.data` | Billing address (all fields nullable). |

## CardAddress fields

Omit the address argument or pass `null` to send no address to Google Wallet. If you have verified cardholder information, supply `CardAddress` with only the fields you know. All fields are optional: `cardholderName`, `addressLine1`, `addressLine2`, `locality`, `administrativeArea`, `countryCode` (ISO 3166), `postalCode`, and `phoneNumber`. A complete valid address and phone number can avoid manual entry; Google Wallet may prompt for missing or invalid information. Never use the card label as `cardholderName`. The model masks personal data in `toString()`, but its properties remain readable, so do not log them.

- `cardholderName`, `addressLine1`, `addressLine2`, `locality`, `administrativeArea`, `countryCode` (ISO 3166), `postalCode`, `phoneNumber`

## ProvisionResult.Failure variants

All failure variants (sealed subtypes of `ProvisionResult.Failure`):

| Variant | Retryable? | Action |
|---|---|---|
| `Canceled` | — | User cancelled; no action needed. |
| `ProvisioningInProgress` | — | Another provisioning or wallet-creation operation is running in the application process, possibly for a different card. Wait for it to complete. |
| `AlreadyProvisioned` | No | Card already in wallet. |
| `OpcFetchError(errorMessage)` | Maybe | OPC callback failed — depends on whether the error message indicates a temporary or permanent error. |
| `NetworkError` | Yes | Retry after connectivity is restored. |
| `Unavailable` | No | App not allowlisted for Tap & Pay API. |
| `InvalidSdkInput(errorMessage)` | No | The sdkInput string is malformed. |
| `AttestationError` | No | Device failed a compatibility check. |
| `ApiNotConnected` | Yes | Could not connect to Google Play services. |
| `ConnectionSuspendedDuringCall` | Yes | Connection dropped mid-call — retry. |
| `DeveloperError` | No | App misconfigured (check setup). |
| `Error` | Maybe | Generic failure with no details. |
| `InternalError` | Maybe | Internal Google Play services error. |
| `Interrupted` | Yes | Blocking call was interrupted — retry. |
| `InvalidAccount` | No | Invalid Google account specified. |
| `ReconnectionTimedOut` | Yes | Timed out reconnecting — retry. |
| `ReconnectionTimedOutDuringUpdate` | Yes | Timed out waiting for Play update. |
| `RemoteException` | Maybe | Non-DeadObject RemoteException. |
| `ResolutionRequired` | — | Resolution step needed (rare). |
| `SignInRequired` | — | User not signed in to Google. |
| `Timeout` | Yes | Operation timed out — retry. |
| `NoActiveWallet` | No | No active wallet on device. |
| `TokenNotFound` | No | Specified token not in wallet. |
| `InvalidTokenState` | No | Token exists but in wrong state. |
| `UnknownStatusCode(statusCode)` | Maybe | Unmapped status code — log and surface. |
| `Other(error)` | Maybe | Catch-all — log and surface. |

> **Note for `when` expressions:** This is a sealed interface with many subtypes. Use an
> `else ->` branch or `is ProvisionResult.Failure ->` catch-all to stay forward-compatible.

## `when` expression guidance

All result types are sealed interfaces. When handling results in `when` expressions:

- **Match the branches you care about explicitly**, then use `else ->` or a broad `is Failure ->` branch for the rest.
- Do **not** attempt exhaustive matching without `else` — new variants may be added in future SDK versions.

```kotlin
when (result) {
    is ProvisionResult.Success -> handleSuccess(result.tokenId)
    is ProvisionResult.Failure.Canceled -> { /* no-op */ }
    is ProvisionResult.Failure.OpcFetchError -> showRetry(result.errorMessage)
    is ProvisionResult.Failure -> logAndShowError(result) // catch-all for other failures
}
```

## Common pitfalls

- **Stale `activityProvider`**: Both `{ this }` and a stored reference capture one Activity. Recreate the SDK client with its host, or use a lifecycle-aware provider that resolves the resumed provisioning host dynamically.
- **`create()` is synchronous**: `CardProvisioning.create()` is **not** a `suspend` function. Only `canProvision()` and `provision()` are `suspend`.
- **Missing Google allowlist**: The app must be allowlisted by Google for the Push Provisioning API, or `provision()` fails with `Unavailable` and `canProvision()` fails with `CannotBeProvisioned.ApiError`.

## Constraints

- **Emulator**: SDK operations return errors. Test on a physical device.
- **One instance per card**: Each `CardProvisioning` instance handles a single payment instrument.
- **Thread safety**: Safe to call from coroutines — `canProvision()` and `provision()` are `suspend`; `create()` is synchronous.

## Backend endpoints required

1. `GET /paymentInstruments/{id}/networkTokenActivationData` → returns `sdkInput`
2. `POST /paymentInstruments/{id}/networkTokenActivationData` with `{ "sdkOutput": "..." }` → returns OPC string

Both are Adyen Issuing API endpoints; your backend proxies them and handles authentication.

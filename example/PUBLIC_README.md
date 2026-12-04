# Example App

This app shows how a banking app can add two Adyen Issuing features to one screen:

- **Card Provisioning** adds a card to Google Wallet.
- **Card Reveal** shows the card details and PIN, and changes the PIN.

Each feature has a Sessions integration and a direct SDK integration. The segmented
buttons switch both features between them. Sessions is selected by default and is
recommended for new integrations.

| Feature | Sessions | Direct SDK |
|---|---|---|
| Card Provisioning | [Card Provisioning Sessions](https://adyen.github.io/adyen-issuing-android/AdyenIssuingSdks/latest/network-token-provisioning/provisioning-sessions/) | [Card Provisioning (Offline)](https://adyen.github.io/adyen-issuing-android/AdyenIssuingSdks/latest/network-token-provisioning/provisioning-sdk/) |
| Card Reveal | [Card Reveal Sessions](https://adyen.github.io/adyen-issuing-android/AdyenIssuingSdks/latest/card-reveal/card-reveal-sessions/) | [Card Reveal SDK](https://adyen.github.io/adyen-issuing-android/AdyenIssuingSdks/latest/card-reveal/card-reveal-sdk/) |

> **Non-functional reference.** This app shows how to add these features to your own
> app. It uses in-memory fakes and a placeholder certificate, and does not connect to a
> backend. It cannot provision cards, reveal card details or PINs, or change PINs. Your
> integration uses your own backend and the application certificate Adyen issues for
> your app.

The example is illustrative, not a prescribed production architecture. Structure the
backend calls, state handling and screens to fit your app.

## Where to start

`AppContainer` holds everything you replace when adapting the example:

- `sessionsBackend`: one `FakeSessionsBackend`, shared by provisioning and Card Reveal
  Sessions.
- `sdkBackend`: the provisioning direct SDK fake.
- `cardRevealSdkBackend`: the Card Reveal direct SDK fake.
- `paymentInstrumentId`: the signed-in user's card. Your backend must authorize access to
  it; an ID sent by the app is not proof of ownership.
- `applicationCertificateBytes`: the certificate Adyen issues for your app's
  `applicationId`. The bundled `res/raw/fake_app_cert.cer` is a placeholder;
  `AppContainer` converts the certificate to the DER bytes the Sessions SDKs accept.

The fakes deliberately fail instead of simulating success. Keep your Adyen API key on
your backend, never in the app.

## Card Provisioning

### Card Provisioning Sessions

`provisioning/sessions/ProvisioningSessionsRepository.kt` demonstrates:

1. Creating a session with an application `Context` and `ProvisioningSessionConfiguration`
   containing DER-encoded certificate bytes, payment-instrument IDs and `SessionEnvironment.Test`.
2. Wrapping each fresh backend token in `SessionToken` inside the `SessionTokenProvider`
   callback. Tokens must not be cached. The SDK retries provider exceptions up to twice;
   a returned token that fails local validation is not retried.
3. Calling `provisioningState(paymentInstrumentId)` and handling `CanProvision`,
   `Provisioned` and `CannotProvision`.
4. Calling `provisionCard(paymentInstrumentId, cardDisplayName, cardAddress)` without
   a per-step OPC callback. The display name is a card label, not the cardholder's name.
5. Handling `TamperError` from either operation, as described in
   [Tamper handling](#tamper-handling).

Scope the session token to the requested payment instruments and the
`Network Token: Create` role.

### Card Provisioning (Offline)

`provisioning/sdk/ProvisioningSdkRepository.kt` demonstrates fetching
activation data from your backend, creating a `CardProvisioning` client, calling
`canProvision()` and then `provision(...)` with an `OpcProvider`.
The provider sends the opaque `sdkOutput` to your backend and returns the matching
opaque card data. Return within 20 seconds and do not retry a single-use `sdkOutput`.
`FakeSdkBackend` illustrates the payload shape but cannot provision a real card.

## Card Reveal

The Card Reveal section shows three actions: **Reveal card details**, **Reveal PIN** and
**Change PIN**. “Change PIN” opens a separate screen with a masked four-digit keypad.

### Card Reveal Sessions

`cardreveal/sessions/CardRevealSessionsRepository.kt` demonstrates:

1. Creating a `CardSession` with the DER application certificate, the payment instrument ID
   and explicit `SessionEnvironment.Test`. The session is created on first use and reused
   for that payment instrument.
2. Fetching a fresh backend token on every token-provider invocation. Scope it to the
   requested IDs and the roles your app uses: `PaymentInstrument: Card Reveal`,
   `PaymentInstrument: Pin Reveal` and `PaymentInstrument: Pin Change`.
3. Calling `revealCardDetails`, `revealPin` and `changePin`, then closing each SDK result
   after copying the values the UI needs.
4. Treating `ChangePinResult.Success` as acceptance of the request. The example displays
   “PIN change request accepted”, not confirmation that the new PIN is already active.
5. Handling `TamperError` from any operation, as described in
   [Tamper handling](#tamper-handling).

### Card Reveal SDK

`cardreveal/sdk/CardRevealSdkRepository.kt` shows the manual exchange with your
authenticated backend:

1. Fetch an operation-specific public key (`panReveal`, `pinReveal` or `pinChange`) using
   `format=jwk`, and pass the bytes of the base64-encoded `publicKey` value to the SDK.
2. For a reveal, create one closeable `CardReveal` or `PinReveal` instance per operation.
   Your backend exchanges the encrypted key for encrypted card data, or for an encrypted
   PIN block and token, which the same instance decrypts.
3. For a PIN change, encrypt the new PIN with `PinChange` and send the encrypted PIN
   block, encrypted key and token to your backend.

Local encryption does not complete a PIN change. The example shows “PIN changed” only
when `SdkBackend.changePin` returns `true` because your backend confirmed the change.
If the backend reports the change as not completed, or the response is lost or times
out, the example tells the user to check the status with your backend. Never resubmit a
PIN change automatically: it may already have reached the backend.

The direct Card Reveal SDK does not report tamper signals.

## Shared Sessions setup

Both Sessions integrations need two backend operations:

- Fetch a fresh session token on demand. Each SDK session requests its own token, so
  configure your backend's token policy for the features your app supports and the
  user's permissions. Production apps should request only the roles they need.
- Invalidate or revoke the user's session on your backend after a `TamperError`.

The example groups these operations in `common/backend/SessionsBackend.kt`. This is
application code, not an Adyen SDK type or a required set of method names. See the
Getting Started guides for
[Card Provisioning Sessions](https://adyen.github.io/adyen-issuing-android/AdyenIssuingSdks/latest/network-token-provisioning/provisioning-sessions/essentials/getting-started/)
and [Card Reveal Sessions](https://adyen.github.io/adyen-issuing-android/AdyenIssuingSdks/latest/card-reveal/card-reveal-sessions/essentials/getting-started/)
for the session request body, host URLs and complete result-type guidance.

Match `SessionEnvironment` to your backend's session host. This example explicitly uses
`Test`; use `Live` for production.

Debugger-assisted sessions testing is tolerated only when the host app has
`ApplicationInfo.FLAG_DEBUGGABLE` set and the session uses the exact Test or Beta API host.
Use Test for debugger-assisted integration; use Beta only when directed by Adyen.
Live and other custom hosts, or missing/unreadable app context, fail closed with `TamperError`.
Because a debuggable app is detected even with no debugger attached, any debuggable build
targeting Live returns `TamperError`. A non-debuggable build signed with the Android debug
certificate is not blocked by debugger detection. Other RASP detections always block.

Backend failures can carry an optional `traceId` for support. This example displays
generic messages rather than exposing raw backend errors; production diagnostics should
retain only safe result categories and correlation IDs, never tokens or payloads.

### Tamper handling

A `TamperError` from any Sessions operation, in either feature, blocks both features:

- Revealed card details and PINs are cleared immediately, and a pending reveal result is
  discarded.
- The screen shows a neutral message without the tamper code: “Unable to continue. Sign
  in again to start a new session.”
- The example asks your backend to revoke the user's session. Revocation keeps running
  even if the screen is hidden or the request that detected the threat is cancelled.

If revocation fails, the example stays blocked. A production backend must make
revocation reliable, even if the device loses connectivity. Discarding the local SDK
session alone is not enough.

## Sensitive data and lifecycle

The Activity sets `FLAG_SECURE`. The PIN keypad does not use a text field, clipboard,
autofill or saved state, and it scrolls in short or landscape windows while the submit
button stays visible.

Revealed values and PIN entry are cleared on “Hide”, when leaving the PIN screen, when the
app goes to the background, on rotation and on an integration switch. Original SDK
results are closed after copying into wipeable UI-owned arrays; those arrays are zeroed
when hidden. Compose display text still creates temporary immutable strings that cannot
be explicitly wiped. Never log, persist or send these values to analytics or crash
reporting.

Repeated taps and integration switching are blocked while an operation runs. Hiding or
backgrounding the app does not cancel an in-flight Card Reveal request, but its late
result is discarded instead of shown. Cancellation propagates rather than being shown as
an error.

`MainViewModel` holds the repositories across rotation. `ResumedActivityProvider` keeps
only a weak reference to the currently resumed Activity, updated from
`MainActivity.onResume()` and cleared in `onPause()`. The SDKs resolve the host on demand
rather than retaining the Activity that created the ViewModel.

## Build and run

1. Open the project in Android Studio. Use JDK 17 or a newer JDK supported by the
   project's [Gradle version](https://docs.gradle.org/9.5.0/userguide/compatibility.html#java_runtime).
   The Java and Kotlin compilation targets remain Java 17.
2. Build with `./gradlew :example:assembleDebug`.
3. Run on a **physical Android device** with Google Play services. The app requires
   Android 12 (API 31) or later. This minimum applies to the example app; the SDKs
   support Android 8.0 (API 26) or later. Emulators are not supported for SDK operations.

For Card Provisioning, your own app must also be
[allowlisted by Google](https://adyen.github.io/adyen-issuing-android/AdyenIssuingSdks/latest/network-token-provisioning/google-push-provisioning-access/).
Card Reveal does not need Google allowlisting.

The public example resolves `provisioning-sdk`, `provisioning-sessions`, `reveal` and
`reveal-sessions` from Maven Central at the coordinated SDK version. From version `0.6.0`
onward, `provisioning-sdk` includes Google's Tap and Pay library, so you do not need to
download or host that library separately.

Run example checks with `./gradlew :example:testDebugUnitTest :example:lintDebug`.
Never log or hardcode real tokens, activation data or API credentials. Review the
[Security Guide](https://adyen.github.io/adyen-issuing-android/AdyenIssuingSdks/latest/security/security-guide/)
before adapting the example to your banking app.

## License

This example app uses the MIT License. See [LICENSE](https://github.com/Adyen/adyen-issuing-android/blob/main/example/LICENSE).

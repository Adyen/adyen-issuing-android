package com.adyen.issuing.exampleapp

import android.content.Context
import com.adyen.issuing.exampleapp.cardreveal.sdk.backend.FakeSdkBackend as FakeCardRevealSdkBackend
import com.adyen.issuing.exampleapp.cardreveal.sdk.backend.SdkBackend as CardRevealSdkBackend
import com.adyen.issuing.exampleapp.common.backend.FakeSessionsBackend
import com.adyen.issuing.exampleapp.common.backend.SessionsBackend
import com.adyen.issuing.exampleapp.provisioning.sdk.backend.FakeSdkBackend
import com.adyen.issuing.exampleapp.provisioning.sdk.backend.SdkBackend
import java.security.cert.CertificateFactory

/**
 * Starting point for adapting the example to your banking app.
 *
 * Start with [sessionsBackend] for new integrations. The direct-SDK backends are included
 * for comparison; keep only the integration your app uses.
 *
 * Replace the fake backends with authenticated calls to your own backend, and obtain
 * [paymentInstrumentId] for the signed-in user's card. Your backend must authorize access to
 * that instrument; an ID supplied by the app is not proof of ownership. Keep Adyen API keys
 * on the backend, never in this container or elsewhere in the app.
 *
 * Replace the placeholder certificate with the application certificate Adyen issues for your
 * application's `applicationId`. [applicationCertificateBytes] supplies DER-encoded X.509 bytes,
 * not PEM text. Configure the Sessions repositories' environment to match your backend:
 * this example defaults to Test, not Live.
 *
 * This container is example application code, not a required SDK abstraction.
 * [com.adyen.issuing.exampleapp.ui.main.MainViewModelFactory] creates stateful repositories per
 * ViewModel so they survive rotation without retaining an Activity.
 */
class AppContainer(context: Context) {
    val applicationContext: Context = context.applicationContext

    val paymentInstrumentId: String = "PAYMENT_INSTRUMENT_ID"

    val sdkBackend: SdkBackend = FakeSdkBackend()

    /** Shared token and revocation adapter for both provisioning and Card Reveal Sessions. */
    val sessionsBackend: SessionsBackend = FakeSessionsBackend()

    val cardRevealSdkBackend: CardRevealSdkBackend = FakeCardRevealSdkBackend()

    /**
     * Use the application certificate provided to you by Adyen for your app here.
     * Replace `R.raw.fake_app_cert` with your certificate resource, not the bundled placeholder.
     * This converts the X.509 certificate to the DER-encoded bytes required by the Sessions APIs.
     */
    val applicationCertificateBytes: ByteArray by lazy {
        applicationContext.resources.openRawResource(R.raw.fake_app_cert).use {
            CertificateFactory.getInstance("X.509").generateCertificate(it).encoded
        }
    }
}

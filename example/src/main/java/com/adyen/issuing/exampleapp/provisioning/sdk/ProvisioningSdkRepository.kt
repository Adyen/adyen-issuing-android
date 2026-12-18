package com.adyen.issuing.exampleapp.provisioning.sdk

import android.app.Activity
import com.adyen.issuing.exampleapp.provisioning.ProvisioningRepository
import com.adyen.issuing.exampleapp.provisioning.model.CardState
import com.adyen.issuing.exampleapp.provisioning.sdk.backend.SdkBackend
import com.adyen.issuing.exampleapp.provisioning.sdk.backend.model.CardActivationResult
import com.adyen.issuing.mobile.provisioning.client.CardProvisioning
import com.adyen.issuing.mobile.provisioning.client.data.CardAddress
import com.adyen.issuing.mobile.provisioning.client.results.CanProvisionResult
import com.adyen.issuing.mobile.provisioning.client.results.CardProvisioningCreateResult
import com.adyen.issuing.mobile.provisioning.client.results.ProvisionResult
import kotlinx.coroutines.CancellationException

/**
 * Demonstrates direct (offline) provisioning with activation data supplied by your backend.
 *
 * [getCardState] fetches opaque activation data, creates [CardProvisioning] and checks Wallet
 * eligibility. [provisionCard] then exchanges the SDK's opaque output for OPC data through your
 * backend. Neither payload should be decoded or logged by the app.
 *
 * @param sdkBackend Authenticated banking-backend adapter; Adyen credentials stay server-side.
 * @param activityProvider Resolves the currently resumed Activity when the SDK needs it.
 * Do not capture the Activity that originally created the ViewModel.
 */
class ProvisioningSdkRepository(private val sdkBackend: SdkBackend, private val activityProvider: () -> Activity) :
    ProvisioningRepository {

    private var cardProvisioning: CardProvisioning? = null

    /**
     * Calls the backend to get the card activation data, uses that to initialize a
     * [CardProvisioning] instance and then requests the card state from the SDK.
     */
    override suspend fun getCardState(paymentInstrumentId: String): CardState {
        // Reset on each call so a stale client from a previous successful fetch cannot be
        // reused if this invocation ends on a Failed or Disabled branch.
        cardProvisioning = null
        return try {
            sdkBackend.requestCardActivation(paymentInstrumentId).let { cardActivationResult ->
                when (cardActivationResult) {
                    is CardActivationResult.Active -> CardProvisioning.create(
                        cardActivationResult.sdkInput,
                        activityProvider
                    ).let { provisioningCreateResult ->
                        when (provisioningCreateResult) {
                            is CardProvisioningCreateResult.Success -> {
                                cardProvisioning = provisioningCreateResult.cardProvisioning
                                getCardStateFromProvisioningSdk()
                            }

                            is CardProvisioningCreateResult.Failed.GooglePayNotSupported -> CardState.NotSupported
                            is CardProvisioningCreateResult.Failed.InvalidSdkInput -> CardState.Error(
                                message = "Activation data is invalid"
                            )
                        }
                    }

                    CardActivationResult.Disabled -> CardState.Disabled
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            CardState.Error(message = "Could not fetch activation data")
        }
    }

    private suspend fun getCardStateFromProvisioningSdk(): CardState = cardProvisioning?.canProvision()?.let {
        when (it) {
            is CanProvisionResult.CanBeProvisioned -> CardState.NotAddedToWallet
            is CanProvisionResult.CannotBeProvisioned.AlreadyExistsInWallet -> CardState.AddedToWallet
            is CanProvisionResult.CannotBeProvisioned.ApiError -> CardState.Error(
                message = "A Google Tap and Pay API error occurred, Error Code: ${it.statusCode}"
            )
            is CanProvisionResult.CannotBeProvisioned.Error -> CardState.Error(
                message = "Could not check provisioning eligibility"
            )
            is CanProvisionResult.CannotBeProvisioned.UnknownFailure -> CardState.Error(
                message = "Unknown failure"
            )
        }
    } ?: CardState.Error(message = "Provisioning client not set")

    /**
     * Use the [CardProvisioning] instance created in the [getCardState] method to provision a payment
     * instrument using opaque card data from the backend.
     *
     * [getCardState] must be called before this method to initialize [cardProvisioning].
     * Use the same payment instrument for both calls. The OPC callback must return within
     * 20 seconds; do not retry its single-use `sdkOutput`. Throw backend failures so the SDK
     * can return a failure result. Coroutine cancellation propagates to the caller.
     */
    override suspend fun provisionCard(
        paymentInstrumentId: String,
        cardDisplayName: String,
        cardAddress: CardAddress?,
        isBounceProvisioned: Boolean
    ): CardState {
        val provisioning = cardProvisioning
            ?: return CardState.Error("Must call getCardState before provisionCard")

        return try {
            when (
                provisioning.provision(
                    cardDisplayName = cardDisplayName,
                    cardAddress = cardAddress,
                    isBounceProvisioned = isBounceProvisioned,
                    opcProvider = { paymentInstrumentId, sdkOutput ->
                        // Throw on failure; return within 20 seconds and never retry the single-use sdkOutput.
                        val opcResponse =
                            sdkBackend.requestOpaquePaymentCardData(paymentInstrumentId, sdkOutput)
                        opcResponse.sdkInput
                    }
                )
            ) {
                is ProvisionResult.Success -> CardState.AddedToWallet
                ProvisionResult.Failure.AlreadyProvisioned -> CardState.AddedToWallet
                ProvisionResult.Failure.Canceled -> CardState.NotAddedToWallet
                is ProvisionResult.Failure -> CardState.Error("Could not provision the card")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            CardState.Error(message = "Could not provision the card")
        }
    }
}

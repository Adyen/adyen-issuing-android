package com.adyen.issuing.exampleapp.provisioning.sdk

import android.app.Activity
import com.adyen.issuing.exampleapp.provisioning.model.CardState
import com.adyen.issuing.exampleapp.provisioning.sdk.backend.SdkBackend
import com.adyen.issuing.exampleapp.provisioning.sdk.backend.model.CardActivationResult
import com.adyen.issuing.mobile.provisioning.client.CardProvisioning
import com.adyen.issuing.mobile.provisioning.client.results.CanProvisionResult
import com.adyen.issuing.mobile.provisioning.client.results.CardProvisioningCreateResult
import com.adyen.issuing.mobile.provisioning.client.results.ProvisionResult
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/**
 * When adapting the direct SDK integration, preserve the launch-source flag through the adapter.
 * Wallet needs to distinguish bounce provisioning from provisioning started inside the issuer app.
 */
class ProvisioningSdkRepositoryTest {
    private val activity = mockk<Activity>()
    private val backend = mockk<SdkBackend>()
    private val provisioning = mockk<CardProvisioning>()
    private lateinit var repository: ProvisioningSdkRepository

    @Before
    fun setUp() {
        mockkObject(CardProvisioning.Companion)
        every { CardProvisioning.create("fake-activation", any()) } returns
            CardProvisioningCreateResult.Success(provisioning)
        coEvery { backend.requestCardActivation("PI-example") } returns
            CardActivationResult.Active("fake-activation")
        coEvery { provisioning.canProvision() } returns CanProvisionResult.CanBeProvisioned
        repository = ProvisioningSdkRepository(backend) { activity }
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    /**
     * Checks that the direct SDK adapter passes the launch source to the SDK unchanged, for both normal and
     * Wallet launches. If the adapter dropped the flag, bounce provisioning would break without any error.
     */
    @Test
    fun `normal and bounce flags are forwarded to the SDK`() = runTest {
        assertEquals(CardState.NotAddedToWallet, repository.getCardState("PI-example"))
        for (isBounceProvisioned in listOf(false, true)) {
            coEvery { provisioning.provision("Business Card", null, any(), isBounceProvisioned) } returns
                ProvisionResult.Success("example-token-id")
            assertEquals(
                CardState.AddedToWallet,
                repository.provisionCard("PI-example", "Business Card", null, isBounceProvisioned)
            )
            coVerify(exactly = 1) {
                provisioning.provision("Business Card", null, any(), isBounceProvisioned)
            }
        }
    }
}

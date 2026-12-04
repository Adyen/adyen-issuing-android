package com.adyen.issuing.exampleapp.ui.main

import android.app.Activity
import com.adyen.issuing.exampleapp.cardreveal.CardRevealRepository
import com.adyen.issuing.exampleapp.cardreveal.model.RevealResult
import com.adyen.issuing.exampleapp.common.IntegrationVariant
import com.adyen.issuing.exampleapp.common.ResumedActivityProvider
import com.adyen.issuing.exampleapp.provisioning.ProvisioningRepository
import com.adyen.issuing.exampleapp.provisioning.model.CardState
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val sdkRepository = mockk<ProvisioningRepository>()
    private val sessionsRepository = mockk<ProvisioningRepository>()
    private val revealRepository = mockk<CardRevealRepository>()
    private val activity = mockk<Activity>()
    private val activityProvider = ResumedActivityProvider()
    private val invalidation = MutableStateFlow(false)
    private lateinit var viewModel: MainViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        coEvery { sessionsRepository.getCardState("PI-example") } returns CardState.NotAddedToWallet
        coEvery { sdkRepository.getCardState("PI-example") } returns CardState.AddedToWallet
        every { sessionsRepository.isSessionInvalidated } returns false
        every { sessionsRepository.sessionInvalidation } returns invalidation
        every { sdkRepository.isSessionInvalidated } returns false
        every { revealRepository.isSessionInvalidated } returns false
        viewModel = MainViewModel(
            "PI-example",
            sdkRepository,
            sessionsRepository,
            activityProvider,
            revealRepository,
            revealRepository
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `sessions is selected by default and checking waits for a resumed Activity`() = runTest {
        runCurrent()
        coVerify(exactly = 0) { sessionsRepository.getCardState(any()) }
        viewModel.onHostResumed(activity)
        runCurrent()
        assertEquals(IntegrationVariant.SESSIONS, viewModel.integrationVariant.value)
        assertEquals(CardState.NotAddedToWallet, viewModel.cardState.value)
        coVerify(exactly = 0) { sdkRepository.getCardState(any()) }
    }

    @Test
    fun `rotation replaces the host without retaining or refetching the old Activity`() = runTest {
        viewModel.onHostResumed(activity)
        runCurrent()
        viewModel.onHostPaused(activity)
        val replacement = mockk<Activity>()
        viewModel.onHostResumed(replacement)
        viewModel.onHostPaused(activity)
        assertSame(replacement, activityProvider.requireActivity())
        coVerify(exactly = 1) { sessionsRepository.getCardState(any()) }
    }

    @Test
    fun `duplicate taps mode switching and retry cannot interrupt active provisioning`() = runTest {
        val result = CompletableDeferred<CardState>()
        coEvery { sessionsRepository.provisionCard(any(), any(), any()) } coAnswers { result.await() }
        viewModel.onHostResumed(activity)
        runCurrent()
        viewModel.provisionCard()
        runCurrent()
        assertEquals(CardState.Provisioning, viewModel.cardState.value)
        viewModel.provisionCard()
        viewModel.onIntegrationVariantSelected(IntegrationVariant.SDK)
        viewModel.retry()
        runCurrent()
        assertEquals(IntegrationVariant.SESSIONS, viewModel.integrationVariant.value)
        coVerify(exactly = 1) { sessionsRepository.provisionCard("PI-example", "Adyen Business Card", any()) }
        result.complete(CardState.AddedToWallet)
        runCurrent()
        assertEquals(CardState.AddedToWallet, viewModel.cardState.value)
    }

    @Test
    fun `switching to direct SDK checks state through its repository`() = runTest {
        viewModel.onHostResumed(activity)
        runCurrent()
        viewModel.onIntegrationVariantSelected(IntegrationVariant.SDK)
        runCurrent()
        assertEquals(CardState.AddedToWallet, viewModel.cardState.value)
        coVerify(exactly = 1) { sdkRepository.getCardState("PI-example") }
    }

    @Test
    fun `variant switch clears new PIN entry`() = runTest {
        viewModel.onHostResumed(activity)
        runCurrent()
        viewModel.cardReveal.enterDigit('1')
        assertEquals(1, viewModel.cardReveal.state.value.pinLength)
        viewModel.onIntegrationVariantSelected(IntegrationVariant.SDK)
        assertEquals(0, viewModel.cardReveal.state.value.pinLength)
        runCurrent()
    }

    @Test
    fun `Card Reveal tamper also blocks provisioning retry and variant switch`() = runTest {
        viewModel.onHostResumed(activity)
        runCurrent()
        every { revealRepository.isSessionInvalidated } returns true
        viewModel.onIntegrationVariantSelected(IntegrationVariant.SDK)
        viewModel.retry()
        viewModel.provisionCard()
        viewModel.revealCardDetails()
        runCurrent()
        assertEquals(IntegrationVariant.SESSIONS, viewModel.integrationVariant.value)
        coVerify(exactly = 0) { sessionsRepository.provisionCard(any(), any(), any()) }
        coVerify(exactly = 0) { revealRepository.revealCardDetails(any()) }
        coVerify(exactly = 1) { sessionsRepository.getCardState(any()) }
    }

    @Test
    fun `provisioning prevents Card Reveal operations and clears PIN entry`() = runTest {
        val result = CompletableDeferred<CardState>()
        coEvery { sessionsRepository.provisionCard(any(), any(), any()) } coAnswers { result.await() }
        viewModel.onHostResumed(activity)
        runCurrent()
        "1234".forEach(viewModel.cardReveal::enterDigit)
        viewModel.provisionCard()
        viewModel.revealCardDetails()
        viewModel.revealPin()
        viewModel.changePin()
        runCurrent()
        assertEquals(0, viewModel.cardReveal.state.value.pinLength)
        coVerify(exactly = 0) { revealRepository.revealCardDetails(any()) }
        coVerify(exactly = 0) { revealRepository.revealPin(any()) }
        coVerify(exactly = 0) { revealRepository.changePin(any(), any()) }
        result.complete(CardState.AddedToWallet)
        runCurrent()
    }

    @Test
    fun `invalidated session cannot be retried or bypassed by switching SDKs`() = runTest {
        coEvery { sessionsRepository.getCardState("PI-example") } returns CardState.SessionInvalidated
        viewModel.onHostResumed(activity)
        runCurrent()
        viewModel.retry()
        viewModel.onIntegrationVariantSelected(IntegrationVariant.SDK)
        viewModel.provisionCard()
        runCurrent()
        assertEquals(CardState.SessionInvalidated, viewModel.cardState.value)
        assertEquals(IntegrationVariant.SESSIONS, viewModel.integrationVariant.value)
        coVerify(exactly = 1) { sessionsRepository.getCardState(any()) }
        coVerify(exactly = 0) { sdkRepository.getCardState(any()) }
        coVerify(exactly = 0) { sessionsRepository.provisionCard(any(), any(), any()) }
    }

    @Test
    fun `switching SDKs and retry are blocked while tamper invalidation is still revoking`() = runTest {
        var invalidated = false
        val revocation = CompletableDeferred<Unit>()
        every { sessionsRepository.isSessionInvalidated } answers { invalidated }
        coEvery { sessionsRepository.getCardState("PI-example") } coAnswers {
            invalidated = true
            revocation.await()
            CardState.SessionInvalidated
        }
        viewModel.onHostResumed(activity)
        runCurrent()
        assertEquals(CardState.Loading, viewModel.cardState.value)
        viewModel.onIntegrationVariantSelected(IntegrationVariant.SDK)
        viewModel.retry()
        runCurrent()
        assertEquals(IntegrationVariant.SESSIONS, viewModel.integrationVariant.value)
        coVerify(exactly = 0) { sdkRepository.getCardState(any()) }
        revocation.complete(Unit)
        runCurrent()
        assertEquals(CardState.SessionInvalidated, viewModel.cardState.value)
        coVerify(exactly = 1) { sessionsRepository.getCardState(any()) }
    }

    @Test
    fun `provisioning invalidation wipes displayed details before revocation completes`() = runTest {
        val revoked = CompletableDeferred<Unit>()
        coEvery { sessionsRepository.getCardState(any()) } coAnswers {
            revoked.await()
            CardState.SessionInvalidated
        }
        val details = RevealResult.CardDetails("12345678".toCharArray(), "123".toCharArray(), "03", "2030")
        coEvery { revealRepository.revealCardDetails(any()) } returns details
        viewModel.onHostResumed(activity)
        viewModel.revealCardDetails()
        runCurrent()
        assertSame(details, viewModel.cardReveal.state.value.result)

        invalidation.value = true
        runCurrent()

        assertEquals(CardState.SessionInvalidated, viewModel.cardState.value)
        assertNull(viewModel.cardReveal.state.value.result)
        assertArrayEquals(CharArray(8), details.pan)
        assertArrayEquals(CharArray(3), details.cvc)
        assertTrue(viewModel.cardReveal.isSessionInvalidated)
        viewModel.cardReveal.enterDigit('1')
        assertEquals(0, viewModel.cardReveal.state.value.pinLength)
        assertTrue(!revoked.isCompleted)
        revoked.complete(Unit)
        runCurrent()
    }

    @Test
    fun `provisioning invalidation suppresses a pending reveal before revocation completes`() = runTest {
        val revoked = CompletableDeferred<Unit>()
        val response = CompletableDeferred<RevealResult>()
        coEvery { sessionsRepository.getCardState(any()) } coAnswers {
            revoked.await()
            CardState.SessionInvalidated
        }
        coEvery { revealRepository.revealPin(any()) } coAnswers { response.await() }
        viewModel.onHostResumed(activity)
        viewModel.revealPin()
        runCurrent()

        invalidation.value = true
        runCurrent()
        val pin = RevealResult.Pin("1234".toCharArray())
        response.complete(pin)
        runCurrent()

        assertEquals(CardState.SessionInvalidated, viewModel.cardState.value)
        assertNull(viewModel.cardReveal.state.value.result)
        assertArrayEquals(CharArray(4), pin.pin)
        assertTrue(!revoked.isCompleted)
        revoked.complete(Unit)
        runCurrent()
    }
}

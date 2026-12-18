package com.adyen.issuing.exampleapp.ui.provisioning

import com.adyen.issuing.exampleapp.common.IntegrationVariant
import com.adyen.issuing.exampleapp.provisioning.ProvisioningRepository
import com.adyen.issuing.exampleapp.provisioning.model.CardState
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ProvisioningStateHolderTest {
    private val sdk = mockk<ProvisioningRepository>()
    private val sessions = mockk<ProvisioningRepository>()
    private val invalidation = MutableStateFlow(false)

    private fun TestScope.holder(): ProvisioningStateHolder {
        every { sessions.isSessionInvalidated } returns false
        every { sessions.sessionInvalidation } returns invalidation
        coEvery { sessions.getCardState("PI-example") } returns CardState.NotAddedToWallet
        return ProvisioningStateHolder(backgroundScope, "PI-example", sdk, sessions)
    }

    @Test
    fun `load runs once and reload uses the selected integration`() = runTest {
        val holder = holder()
        coEvery { sdk.getCardState("PI-example") } returns CardState.AddedToWallet
        holder.loadOnce(IntegrationVariant.SESSIONS)
        runCurrent()
        holder.loadOnce(IntegrationVariant.SESSIONS)
        runCurrent()
        coVerify(exactly = 1) { sessions.getCardState("PI-example") }
        assertTrue(holder.canProvision)

        holder.reload(IntegrationVariant.SDK)
        assertEquals(CardState.Loading, holder.state.value)
        runCurrent()
        assertEquals(CardState.AddedToWallet, holder.state.value)
        assertFalse(holder.canProvision)
        coVerify(exactly = 1) { sdk.getCardState("PI-example") }
    }

    @Test
    fun `eligibility alone shows an already-added card without provisioning`() = runTest {
        val holder = holder()
        coEvery { sessions.getCardState(any()) } returns CardState.AddedToWallet
        holder.loadOnce(IntegrationVariant.SESSIONS)
        runCurrent()
        holder.provision(IntegrationVariant.SESSIONS, "Example card", null, true)
        runCurrent()
        assertEquals(CardState.AddedToWallet, holder.state.value)
        coVerify(exactly = 0) { sessions.provisionCard(any(), any(), any(), any()) }
    }

    @Test
    fun `cancellation and failure allow another provisioning attempt`() = runTest {
        val holder = holder()
        coEvery { sessions.provisionCard(any(), any(), any(), true) } returnsMany listOf(
            CardState.NotAddedToWallet,
            CardState.Error("Could not provision the card"),
            CardState.AddedToWallet
        )
        holder.loadOnce(IntegrationVariant.SESSIONS)
        runCurrent()
        holder.provision(IntegrationVariant.SESSIONS, "Example card", null, true)
        runCurrent()
        assertEquals(CardState.NotAddedToWallet, holder.state.value)
        holder.provision(IntegrationVariant.SESSIONS, "Example card", null, true)
        runCurrent()
        assertTrue(holder.state.value is CardState.Error)
        holder.reload(IntegrationVariant.SESSIONS)
        runCurrent()
        holder.provision(IntegrationVariant.SESSIONS, "Example card", null, true)
        runCurrent()
        assertEquals(CardState.AddedToWallet, holder.state.value)
        coVerify(exactly = 3) { sessions.provisionCard("PI-example", "Example card", null, true) }
    }

    @Test
    fun `duplicate attempts and reload cannot interrupt provisioning`() = runTest {
        val holder = holder()
        val result = CompletableDeferred<CardState>()
        coEvery { sessions.provisionCard(any(), any(), any(), false) } coAnswers { result.await() }
        holder.loadOnce(IntegrationVariant.SESSIONS)
        runCurrent()
        holder.provision(IntegrationVariant.SESSIONS, "Example card", null, false)
        assertEquals(CardState.Provisioning, holder.state.value)
        assertTrue(holder.isBusy)
        holder.provision(IntegrationVariant.SESSIONS, "Example card", null, false)
        holder.reload(IntegrationVariant.SDK)
        runCurrent()
        coVerify(exactly = 1) { sessions.provisionCard("PI-example", "Example card", null, false) }
        coVerify(exactly = 0) { sdk.getCardState(any()) }
        result.complete(CardState.AddedToWallet)
        runCurrent()
        assertFalse(holder.isBusy)
        assertEquals(CardState.AddedToWallet, holder.state.value)
    }

    @Test
    fun `repository exceptions become retryable errors`() = runTest {
        val holder = holder()
        coEvery { sessions.getCardState(any()) } throws IllegalStateException()
        holder.loadOnce(IntegrationVariant.SESSIONS)
        runCurrent()
        assertEquals(CardState.Error("Could not check the card state"), holder.state.value)
        coEvery { sessions.getCardState(any()) } returns CardState.NotAddedToWallet
        holder.reload(IntegrationVariant.SESSIONS)
        runCurrent()
        coEvery { sessions.provisionCard(any(), any(), any(), any()) } throws IllegalStateException()
        holder.provision(IntegrationVariant.SESSIONS, "Example card", null, false)
        runCurrent()
        assertEquals(CardState.Error("Could not provision the card"), holder.state.value)
        assertFalse(holder.isBusy)
    }

    @Test
    fun `invalidation blocks reload and provisioning through either integration`() = runTest {
        val holder = holder()
        holder.loadOnce(IntegrationVariant.SESSIONS)
        runCurrent()
        invalidation.value = true
        runCurrent()
        assertEquals(CardState.SessionInvalidated, holder.state.value)
        assertTrue(holder.isSessionInvalidated)
        assertFalse(holder.canProvision)
        for (variant in IntegrationVariant.entries) {
            holder.reload(variant)
            holder.provision(variant, "Example card", null, true)
        }
        runCurrent()
        coVerify(exactly = 1) { sessions.getCardState(any()) }
        coVerify(exactly = 0) { sdk.getCardState(any()) }
        coVerify(exactly = 0) { sessions.provisionCard(any(), any(), any(), any()) }
        coVerify(exactly = 0) { sdk.provisionCard(any(), any(), any(), any()) }
    }
}

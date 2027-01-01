package com.moriafly.salt.ui.lazy

import kotlin.test.Test
import kotlin.test.assertEquals

class ReorderableLazyColumnTest {
    private class Card(
        override val index: Int,
        override val offset: Int,
        override val size: Int = 64,
    ) : LazyListItemInfo {
        override val key = index
    }

    private val rows = listOf(Card(0, 0), Card(1, 72), Card(2, 144))

    @Test
    fun previewMatchesOneMoveForEverySourceAndDestination() {
        val keys = listOf(7L, 13L, 19L, 23L, 29L)
        for (from in keys.indices) {
            for (to in keys.indices) {
                val move = ReorderMove(Card(from, 0), to)
                val expected = keys.toMutableList()
                expected.removeAt(from)
                expected.add(to, keys[from])
                assertEquals(expected, keys.indices.map { keys[move.sourceIndex(it)] })
            }
        }
    }

    @Test
    fun theLeadingEdgeCrossesTheNeighboursCenterInEitherDirection() {
        assertEquals(0, reorderDropIndex(rows, rows[0], 0, 39f, 8))
        assertEquals(1, reorderDropIndex(rows, rows[0], 0, 41f, 8))
        assertEquals(2, reorderDropIndex(rows, rows[2], 2, 105f, 8))
        assertEquals(1, reorderDropIndex(rows, rows[2], 2, 103f, 8))
    }

    @Test
    fun rapidMovesAndReversalUseTheLastPositionBeforeRemeasurement() {
        val firstSwap = reorderDropIndex(rows, rows[0], 0, 80f, 8)
        val secondSwap = reorderDropIndex(rows, rows[0], firstSwap, 150f, 8)
        assertEquals(1, firstSwap)
        assertEquals(2, secondSwap)
        assertEquals(0, reorderDropIndex(rows, rows[0], secondSwap, 0f, 8))
        assertEquals(0, reorderDropIndex(rows, rows[2], 2, -20f, 8))
    }

    @Test
    fun changingLayoutDoesNotUndoASwapWhileTheFingerHoldsStill() {
        val before = listOf(Card(5, -24), Card(6, 48, 160), Card(7, 216))
        val after = listOf(Card(5, -24, 160), Card(6, 144), Card(7, 216))
        assertEquals(5, reorderDropIndex(before, before[0], 5, 63f, 8))
        assertEquals(6, reorderDropIndex(before, before[0], 5, 65f, 8))
        for (top in listOf(65f, 60f)) {
            assertEquals(6, reorderDropIndex(before, before[0], 6, top, 8))
            assertEquals(6, reorderDropIndex(after, after[1], 6, top, 8))
        }
        assertEquals(5, reorderDropIndex(after, after[1], 6, 55f, 8))
    }

    @Test
    fun edgeScrollStepActsAsSmoothFloorCarriesAlternatingCreditAndYieldsToReverseScroll() {
        assertEquals(6f, computeEdgeScrollStep(6f, 0f).supplement, 0.001f)
        assertEquals(4f, computeEdgeScrollStep(6f, 2f).supplement, 0.001f)
        assertEquals(0f, computeEdgeScrollStep(6f, -4f).supplement, 0.001f)
        assertEquals(0f, computeEdgeScrollStep(6f, 0f, latchedExternalDir = -1).supplement, 0.001f)

        val eventFrame =
            computeEdgeScrollStep(edgeAmount = 6f, externalScrollPx = 12f, latchedExternalDir = 1)
        assertEquals(0f, eventFrame.supplement, 0.001f)
        assertEquals(6f, eventFrame.nextCredit, 0.001f)
        val idleFrame = computeEdgeScrollStep(
            edgeAmount = 6f,
            externalScrollPx = 0f,
            carryCreditPx = eventFrame.nextCredit,
            latchedExternalDir = 1,
        )
        assertEquals(0f, idleFrame.supplement, 0.001f)
        assertEquals(0f, idleFrame.nextCredit, 0.001f)

        val slowEvent =
            computeEdgeScrollStep(edgeAmount = 6f, externalScrollPx = 8f, latchedExternalDir = 1)
        val slowIdle = computeEdgeScrollStep(
            edgeAmount = 6f,
            externalScrollPx = 0f,
            carryCreditPx = slowEvent.nextCredit,
            latchedExternalDir = 1,
        )
        assertEquals(0f, slowEvent.supplement, 0.001f)
        assertEquals(4f, slowIdle.supplement, 0.001f)

        val upEvent =
            computeEdgeScrollStep(
                edgeAmount = -6f,
                externalScrollPx = -12f,
                latchedExternalDir = -1
            )
        assertEquals(0f, upEvent.supplement, 0.001f)
        assertEquals(-6f, upEvent.nextCredit, 0.001f)
        assertEquals(0f, computeEdgeScrollStep(-6f, 0f, upEvent.nextCredit, -1).supplement, 0.001f)
        assertEquals(0f, computeEdgeScrollStep(-6f, 0f, latchedExternalDir = 1).supplement, 0.001f)
    }
}

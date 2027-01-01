@file:OptIn(UnstableSaltUiApi::class)

package com.moriafly.salt.ui.lazy

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.LocalPinnableContainer
import androidx.compose.ui.layout.PinnableContainer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.moriafly.salt.ui.UnstableSaltUiApi
import com.moriafly.salt.ui.gestures.cupertino.rememberCupertinoOverscrollEffect
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** Controls for one occurrence of an item in a [ReorderableLazyColumn]. */
@UnstableSaltUiApi
class ReorderableItemScope internal constructor(
    handle: Modifier,
    /** True only for the row currently held by a pointer. */
    val isDragging: Boolean,
    /** True for every row while a drag is in progress. */
    val isDragInProgress: Boolean,
    /** Move up one position, or null at the boundary or while reordering is unavailable. */
    val moveUp: (() -> Boolean)?,
    /** Move down one position, or null at the boundary or while reordering is unavailable. */
    val moveDown: (() -> Boolean)?,
) {
    /** Attach to the whole row or to one handle. Supports long press and Alt + Up/Down. */
    val dragHandle: Modifier = handle.onPreviewKeyEvent { event ->
        if (!event.isAltPressed) return@onPreviewKeyEvent false
        val move = when (event.key) {
            Key.DirectionUp -> moveUp
            Key.DirectionDown -> moveDown
            else -> null
        } ?: return@onPreviewKeyEvent false
        when (event.type) {
            KeyEventType.KeyDown -> move()
            KeyEventType.KeyUp -> true
            else -> false
        }
    }
}

/**
 * A vertical list with long-press reordering. Attach [ReorderableItemScope.dragHandle]
 * to a row or to its handle. Rows without a handle can still move out of the way.
 *
 * Supply a stable, unique [key] per occurrence, saveable in a Bundle on Android.
 * Moving previews the order locally. A changed drop or a keyboard move calls [onReorder]
 * with the entire list of keys. Publish the new order in [items] even if saving it is
 * asynchronous. A later edit can start before that update reaches the list.
 *
 * Setting [enabled] to false disables reordering and leaves scrolling available.
 */
@UnstableSaltUiApi
@Composable
fun <T, K : Any> ReorderableLazyColumn(
    items: List<T>,
    key: (T) -> K,
    onReorder: (List<K>) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    state: LazyListState = rememberLazyListState(),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    itemContent: @Composable ReorderableItemScope.(T) -> Unit,
) {
    val feedback = rememberReorderFeedback()
    val overscroll = rememberCupertinoOverscrollEffect()
    val drag = remember(state, feedback, overscroll) {
        ReorderDragState(state, feedback, overscroll)
    }
    val published by remember(items, key) { derivedStateOf { items.map(key) } }
    var submitted by remember(state) { mutableStateOf<SubmittedOrder<K>?>(null) }
    val order by remember(state, items, key) {
        derivedStateOf { submitted?.afterPublication(published) }
    }
    val keys = order?.keys ?: published
    val canReorder = enabled && keys.size > 1
    val submit: (List<K>) -> Unit = { ids ->
        submitted = SubmittedOrder(published, order?.awaiting.orEmpty() + listOf(ids))
        onReorder(ids)
    }
    val outstanding = order
    if (submitted !== outstanding) SideEffect { submitted = outstanding }
    drag.TrackDragEffects()

    LazyColumn(
        modifier = with(drag) {
            modifier
                .nestedScroll(externalScrollObserver)
                .trackPointers(keys, canReorder, submit)
                .onPlaced { listCoordinates = it }
        },
        state = state,
        overscrollEffect = overscroll,
        contentPadding = contentPadding,
        verticalArrangement = verticalArrangement,
    ) {
        // Read the same move for keys and content during remeasurement.
        val proposal = order
        val visibleKeys = proposal?.keys ?: published
        val move = drag.move?.takeIf {
            it.to in visibleKeys.indices && visibleKeys.getOrNull(it.item.index) == it.item.key
        }

        fun idAt(index: Int) = visibleKeys[move?.sourceIndex(index) ?: index]
        items(count = visibleKeys.size, key = ::idAt) { index ->
            val id = idAt(index)
            val original = proposal?.sourceIndex(id) ?: move?.sourceIndex(index) ?: index
            val canMove = canReorder && move == null

            fun moveAction(to: Int): (() -> Boolean)? {
                if (!canMove || to !in visibleKeys.indices) return null
                return {
                    if (drag.move != null) {
                        false
                    } else {
                        submit(visibleKeys.moving(index, to))
                        true
                    }
                }
            }

            val row = ReorderableItemScope(
                handle = with(drag) { Modifier.dragHandle(id, visibleKeys, canReorder) },
                isDragging = id == move?.item?.key,
                isDragInProgress = move != null,
                moveUp = moveAction(index - 1),
                moveDown = moveAction(index + 1)
            )
            val motion = with(drag) { Modifier.itemMotion(index, id) }
            val placement = if (drag.tracksContent) {
                Modifier.onPlaced(drag::onRowPlaced)
            } else {
                Modifier
            }
            Box(placement.then(motion)) {
                row.itemContent(items[original])
            }
        }
    }
}

private fun <K> List<K>.moving(from: Int, to: Int): List<K> =
    toMutableList().apply { add(to, removeAt(from)) }

// Only the dragged row and its neighbours change index during a preview.
internal class ReorderMove(
    val item: LazyListItemInfo,
    val to: Int = item.index
) {
    fun sourceIndex(index: Int): Int = when {
        index == to -> item.index
        index in item.index until to -> index + 1
        index > to && index <= item.index -> index - 1
        else -> index
    }
}

internal fun reorderDropIndex(
    visible: List<LazyListItemInfo>,
    moving: LazyListItemInfo,
    currentIndex: Int,
    top: Float,
    spacing: Int,
): Int {
    // Keep using the pickup height when fast scrolling puts the original slot offscreen.
    val measured = visible.firstOrNull { it.key == moving.key }
    val index = measured?.index ?: currentIndex
    val size = measured?.size ?: moving.size
    var target = currentIndex
    for (item in visible) {
        if (item.index == index) continue
        val below = item.index > index
        val slot = if (below) item.index - 1 else item.index
        val centerWithoutMovingCard =
            item.offset + item.size / 2f - if (below) size + spacing else 0
        if (slot < currentIndex && top <= centerWithoutMovingCard) return slot
        if (slot >= currentIndex && top > centerWithoutMovingCard + spacing) target = slot + 1
    }
    return target
}

private class RowPlacement(
    var index: Int
) : RememberObserver {
    var anchor: Int? = null
    var top = 0f
    var offset = Animatable(0f, visibilityThreshold = 0.5f)
    var animation: Job? = null

    override fun onRemembered() = Unit

    override fun onForgotten() = reset()

    override fun onAbandoned() = reset()

    private fun reset() {
        animation?.cancel()
        animation = null
        anchor = null
        top = 0f
        offset = Animatable(0f, visibilityThreshold = 0.5f)
    }
}

@Composable
private fun Modifier.animateReorder(index: Int, state: LazyListState): Modifier {
    val row = remember { RowPlacement(index) }
    val scope = rememberCoroutineScope()
    return layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        layout(placeable.width, placeable.height) {
            val y = coordinates?.positionInParent()?.y
            if (y != null) {
                // Compare within one scroll anchor so a simultaneous scroll is not animated twice.
                val anchor = state.firstVisibleItemIndex
                val top = y + state.firstVisibleItemScrollOffset
                if (row.anchor == anchor && index != row.index) {
                    val delta = row.top - top + row.offset.value
                    val velocity = row.offset.velocity
                    row.animation?.cancel()
                    val anim = Animatable(delta, visibilityThreshold = 0.5f)
                    row.offset = anim
                    row.animation = if (delta != 0f || velocity != 0f) {
                        scope.launch {
                            anim.animateTo(
                                0f,
                                spring(stiffness = Spring.StiffnessMediumLow),
                                velocity
                            )
                        }
                    } else {
                        null
                    }
                }
                row.index = index
                row.top = top
                row.anchor = anchor
            }
            val anim = row.offset
            placeable.placeWithLayer(0, 0) { translationY = anim.value }
        }
    }
}

private class DragHandleBounds {
    var coordinates: LayoutCoordinates? = null
}

private class DropAnimation(
    val id: Any,
    displacement: Float
) {
    val offset = Animatable(displacement, visibilityThreshold = 0.5f)
}

// Keep the visible order while the caller publishes one or more consecutive edits.
private class SubmittedOrder<K : Any>(
    private val base: List<K>,
    val awaiting: List<List<K>>
) {
    val keys get() = awaiting.last()

    private val indices by lazy(LazyThreadSafetyMode.NONE) {
        base.withIndex().associate { (index, id) -> id to index }
    }

    fun sourceIndex(id: K): Int = indices.getValue(id)

    fun afterPublication(published: List<K>): SubmittedOrder<K>? {
        if (published == base) return this
        // An intermediate publication acknowledges edits up to that order.
        val confirmed = awaiting.indexOfLast { it == published }
        if (confirmed < 0 || confirmed == awaiting.lastIndex) return null
        return SubmittedOrder(published, awaiting.drop(confirmed + 1))
    }
}

internal enum class ReorderFeedback { Start, Tick, End }

@Composable
internal expect fun rememberReorderFeedback(): (ReorderFeedback) -> Unit

internal data class EdgeScrollStep(
    val supplement: Float,
    val nextCredit: Float,
)

// Top up slower scrolling at the edge. Carry at most one frame of excess speed when
// input is slower than redraw, and yield completely to scrolling in the opposite direction.
internal fun computeEdgeScrollStep(
    edgeAmount: Float,
    externalScrollPx: Float,
    carryCreditPx: Float = 0f,
    latchedExternalDir: Int = 0,
): EdgeScrollStep {
    if (edgeAmount == 0f) return EdgeScrollStep(0f, 0f)
    return if (edgeAmount > 0f) {
        if (externalScrollPx < 0f || (externalScrollPx == 0f && latchedExternalDir < 0)) {
            EdgeScrollStep(0f, 0f)
        } else {
            val effective = externalScrollPx + carryCreditPx.coerceAtLeast(0f)
            val supplement = (edgeAmount - effective).coerceAtLeast(0f)
            val nextCredit = (effective - edgeAmount).coerceIn(0f, edgeAmount)
            EdgeScrollStep(supplement, nextCredit)
        }
    } else {
        if (externalScrollPx > 0f || (externalScrollPx == 0f && latchedExternalDir > 0)) {
            EdgeScrollStep(0f, 0f)
        } else {
            val effective = externalScrollPx + carryCreditPx.coerceAtMost(0f)
            val supplement = (edgeAmount - effective).coerceAtMost(0f)
            val nextCredit = (effective - edgeAmount).coerceIn(edgeAmount, 0f)
            EdgeScrollStep(supplement, nextCredit)
        }
    }
}

private val TickInterval = 50.milliseconds

private class ReorderDragState(
    private val listState: LazyListState,
    private val feedback: (ReorderFeedback) -> Unit,
    private val overscroll: OverscrollEffect,
) {
    private val dragScroll = LazyLayoutScrollScope(
        listState,
        object : ScrollScope {
            override fun scrollBy(pixels: Float) = listState.dispatchRawDelta(pixels)
        }
    )
    var listCoordinates: LayoutCoordinates? = null
    var move by mutableStateOf<ReorderMove?>(null)
        private set
    private val draggedId get() = move?.item?.key
    private var settling by mutableStateOf<DropAnimation?>(null)

    private var top by mutableFloatStateOf(0f)
    private var fingerY = 0f
    private var contentOffsetY by mutableFloatStateOf(0f)
    private var owner: PointerId? = null

    val tracksContent by derivedStateOf {
        move != null || listState.isScrollInProgress || overscroll.isInProgress ||
            contentOffsetY != 0f
    }
    private var pin: PinnableContainer.PinnedHandle? = null
    private var lastTick: TimeMark? = null
    private var externalScrollPxSinceFrame = 0f
    private var latchedExternalScrollDir = 0

    // Raw edge scrolling bypasses nested scroll. Observe only the distance consumed by
    // other fingers or a fling, leaving the event available to ancestors.
    val externalScrollObserver = object : NestedScrollConnection {
        override fun onPostScroll(
            consumed: Offset,
            available: Offset,
            source: NestedScrollSource,
        ): Offset {
            if (draggedId != null) {
                val delta = -consumed.y
                if (delta != 0f) {
                    externalScrollPxSinceFrame += delta
                    latchedExternalScrollDir = if (delta > 0f) 1 else -1
                }
            }
            return Offset.Zero
        }
    }

    @Composable
    fun TrackDragEffects() {
        val density = LocalDensity.current
        LaunchedEffect(this, settling) {
            val drop = settling ?: return@LaunchedEffect
            drop.offset.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow))
            if (settling === drop) settling = null
        }
        LaunchedEffect(this, draggedId, density) {
            val activeId = draggedId ?: return@LaunchedEffect
            externalScrollPxSinceFrame = 0f
            latchedExternalScrollDir = 0
            var sameDirCreditPx = 0f
            var previousFrame = withFrameNanos { it }
            while (draggedId == activeId) {
                val frame = withFrameNanos { it }
                val seconds = (frame - previousFrame).coerceIn(0L, 50_000_000L) / 1_000_000_000f
                previousFrame = frame
                if (draggedId != activeId) break

                val externalScrollPx = externalScrollPxSinceFrame
                externalScrollPxSinceFrame = 0f
                if (!listState.isScrollInProgress && externalScrollPx == 0f) {
                    latchedExternalScrollDir = 0
                    sameDirCreditPx = 0f
                }
                val activeExternalDir = if (listState.isScrollInProgress) {
                    latchedExternalScrollDir
                } else {
                    0
                }

                val edgeAmount = edgeScrollSpeed(density) * seconds
                val canScrollInEdgeDir = if (edgeAmount > 0f) {
                    listState.canScrollForward
                } else {
                    listState.canScrollBackward
                }
                if (!overscroll.isInProgress && contentOffsetY == 0f && edgeAmount != 0f &&
                    canScrollInEdgeDir
                ) {
                    val step = computeEdgeScrollStep(
                        edgeAmount = edgeAmount,
                        externalScrollPx = externalScrollPx,
                        carryCreditPx = sameDirCreditPx,
                        latchedExternalDir = activeExternalDir,
                    )
                    sameDirCreditPx = step.nextCredit
                    if (step.supplement != 0f) {
                        dragScroll.scrollBy(step.supplement)
                    }
                } else {
                    sameDirCreditPx = 0f
                }
                reorderOnCrossing()
            }
        }
    }

    @Composable
    fun Modifier.dragHandle(
        id: Any,
        keys: List<Any>,
        enabled: Boolean,
    ): Modifier {
        val grabArea = remember { DragHandleBounds() }
        val pinContainer = LocalPinnableContainer.current

        return this
            .onGloballyPositioned { grabArea.coordinates = it }
            .pointerInput(this@ReorderDragState, id, keys, enabled, pinContainer) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    // Let the list brake first, then let the row process its press.
                    val down = awaitFirstDown(pass = PointerEventPass.Initial)
                    if (owner != null) return@awaitEachGesture
                    awaitPointerEvent(PointerEventPass.Final)
                    val press = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
                    if (press.id == down.id &&
                        start(id, press.position, grabArea.coordinates, pinContainer)
                    ) {
                        owner = press.id
                        feedback(ReorderFeedback.Start)
                    }
                }
            }
    }

    @Composable
    fun <K : Any> Modifier.trackPointers(
        keys: List<K>,
        enabled: Boolean,
        onReorder: (List<K>) -> Unit,
    ): Modifier {
        val latestKeys by rememberUpdatedState(keys)
        val saveOrder by rememberUpdatedState(onReorder)
        LifecycleEventEffect(Lifecycle.Event.ON_STOP) { finish(keys, latestKeys, saveOrder) }
        return pointerInput(this@ReorderDragState, keys, enabled) {
            if (!enabled) return@pointerInput
            try {
                awaitPointerEventScope {
                    while (true) {
                        val changes = awaitPointerEvent(PointerEventPass.Initial).changes
                        val held = owner ?: continue
                        if (draggedId == null) continue
                        val finger = changes.firstOrNull { it.id == held } ?: continue
                        if (!finger.pressed || finger.isConsumed) {
                            if (finger.changedToUp()) {
                                top += finger.positionChange().y
                                reorderOnCrossing(emitHaptic = false)
                                finger.consume()
                                feedback(ReorderFeedback.End)
                            }
                            finish(keys, latestKeys, saveOrder)
                            continue
                        }
                        val delta = finger.positionChange().y
                        finger.consume()
                        top += delta
                        fingerY += delta
                        if (delta != 0f) reorderOnCrossing()
                    }
                }
            } finally {
                finish(keys, latestKeys, saveOrder)
            }
        }
    }

    @Composable
    fun Modifier.itemMotion(index: Int, id: Any): Modifier {
        val drop = settling
        return when {
            id == draggedId -> this.zIndex(1f).layout { measurable, constraints ->
                val row = measurable.measure(constraints)
                layout(row.width, row.height) {
                    // Keep the held row under the pointer while the list rebounds.
                    val y = coordinates?.let {
                        listCoordinates?.localPositionOf(it, Offset.Zero)?.y
                    }
                    val base = (y ?: 0f) - listState.layoutInfo.beforeContentPadding
                    row.placeWithLayer(0, 0) { translationY = top - base }
                }
            }
            drop != null && id == drop.id -> this.zIndex(1f).graphicsLayer {
                translationY = drop.offset.value
            }
            else -> animateReorder(index, listState)
        }
    }

    private fun start(
        id: Any,
        point: Offset,
        grabArea: LayoutCoordinates?,
        pinnable: PinnableContainer?,
    ): Boolean {
        val list = listCoordinates ?: return false
        if (draggedId != null || grabArea?.isAttached != true || !list.isAttached) return false
        if (point.x < 0f || point.y < 0f || point.x >= grabArea.size.width ||
            point.y >= grabArea.size.height
        ) {
            return false
        }
        val layout = listState.layoutInfo
        val item = layout.visibleItemsInfo.firstOrNull { it.key == id } ?: return false
        // Use the row for its top and the handle for the actual contact point.
        top = item.offset + contentOffsetY + (settling?.takeIf { it.id == id }?.offset?.value ?: 0f)
        fingerY = list.localPositionOf(grabArea, point).y - layout.beforeContentPadding
        pin = pinnable?.pin()
        move = ReorderMove(item)
        settling = null
        lastTick = null
        externalScrollPxSinceFrame = 0f
        latchedExternalScrollDir = 0
        return true
    }

    fun onRowPlaced(row: LayoutCoordinates) {
        val content = row.parentLayoutCoordinates ?: return
        // The overscroll layer translates content without changing lazy item offsets.
        contentOffsetY = listCoordinates?.localPositionOf(content, Offset.Zero)?.y ?: 0f
    }

    private fun reorderOnCrossing(emitHaptic: Boolean = true) {
        val current = move ?: return
        val layout = listState.layoutInfo
        val from = current.to
        val to = reorderDropIndex(
            layout.visibleItemsInfo,
            current.item,
            from,
            top - contentOffsetY,
            layout.mainAxisItemSpacing,
        )
        if (to == from || to !in 0 until layout.totalItemsCount) return
        val first = dragScroll.firstVisibleItemIndex
        move = ReorderMove(current.item, to)
        if (first in minOf(from, to)..maxOf(from, to)) {
            // Preserve the first slot without cancelling a second finger or a fling.
            dragScroll.snapToItem(first, dragScroll.firstVisibleItemScrollOffset)
        }
        if (emitHaptic) {
            performTickHaptic()
        }
    }

    private fun performTickHaptic() {
        val previous = lastTick
        if (previous != null && previous.elapsedNow() < TickInterval) return
        lastTick = TimeSource.Monotonic.markNow()
        feedback(ReorderFeedback.Tick)
    }

    private fun edgeScrollSpeed(density: Density): Float = with(density) {
        val layout = listState.layoutInfo
        // Exclude content padding from both edge zones.
        val contentTop = layout.viewportStartOffset + layout.beforeContentPadding
        val contentBottom = layout.viewportEndOffset - layout.afterContentPadding
        val zone = 48.dp.toPx().coerceAtMost((contentBottom - contentTop) / 2f)
        if (zone <= 0f) return 0f

        val distance = fingerY - fingerY.coerceIn(contentTop + zone, contentBottom - zone)
        // Scale speed with height, approaching an upper bound of 540 dp/s.
        val height = layout.viewportSize.height
        val maxSpeed = 540.dp.toPx() * height / (height + 280.dp.toPx())
        (distance / zone).coerceIn(-1f, 1f) * maxSpeed
    }

    private fun <K : Any> finish(keys: List<K>, latestKeys: List<K>, saveOrder: (List<K>) -> Unit) {
        val completed = move ?: return
        val id = completed.item.key
        val index = completed.to
        move = null
        owner = null
        externalScrollPxSinceFrame = 0f
        latchedExternalScrollDir = 0
        pin?.release()
        pin = null
        if (keys != latestKeys) return
        if (index != completed.item.index) {
            saveOrder(keys.moving(completed.item.index, index))
        }
        val visible = listState.layoutInfo.visibleItemsInfo
        val moving = visible.firstOrNull { it.key == id }
        val target = visible.firstOrNull { it.index == index }
        if (target == null) return
        val movingSize = moving?.size ?: completed.item.size
        val landingTop = when {
            moving != null -> if (index >
                moving.index
            ) {
                target.offset + target.size - movingSize
            } else {
                target.offset
            }
            completed.item.index < (visible.firstOrNull()?.index ?: 0) ->
                target.offset +
                    target.size -
                    movingSize
            else -> target.offset
        }
        val displacement = top - contentOffsetY - landingTop
        if (displacement != 0f) settling = DropAnimation(id, displacement)
    }
}

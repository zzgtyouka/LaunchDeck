package com.gregg.launchdeck.ui

import android.content.ComponentName
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerInputScope
import com.gregg.launchdeck.apps.AppEntry
import kotlinx.coroutines.withTimeoutOrNull

/** 正在拖拽的图标。position 是窗口坐标；app 非空表示从桌面拖出，fromSide 非空表示从侧窗标题拖出。 */
data class DragInfo(
    val component: ComponentName,
    val app: AppEntry?,
    val fromSide: Int?,
    val position: Offset,
)

/**
 * 桌面图标和侧窗标题的统一手势：
 * 快速点按 → [onTap]；长按后松手（没有移动）→ [onMenu]；长按后移动 → 拖拽。
 * 长按确立之前不消费事件，移动超过触摸阈值就放弃，让外层列表正常滚动。
 */
suspend fun PointerInputScope.iconGestures(
    onTap: () -> Unit,
    onMenu: () -> Unit,
    onDragStart: (Offset) -> Unit,
    onDrag: (Offset) -> Unit,
    onDragEnd: () -> Unit,
) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val slop = viewConfiguration.touchSlop
        var tapped = false
        var scrolled = false
        withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == down.id } ?: continue
                if (!change.pressed) {
                    tapped = true
                    break
                }
                if (change.isConsumed || (change.position - down.position).getDistance() > slop) {
                    scrolled = true
                    break
                }
            }
        }
        when {
            tapped -> onTap()
            scrolled -> Unit
            else -> {
                // 长按确立：接管后续事件。移动超过阈值进入拖拽，否则松手时弹出菜单。
                var dragging = false
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: continue
                    change.consume()
                    if (!change.pressed) break
                    if (!dragging && (change.position - down.position).getDistance() > slop) {
                        dragging = true
                        onDragStart(change.position)
                    }
                    if (dragging) onDrag(change.position)
                }
                if (dragging) onDragEnd() else onMenu()
            }
        }
    }
}
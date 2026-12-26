package com.meikou.live.ui

import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.meikou.live.Fit
import com.meikou.live.Placement
import com.meikou.live.StreamController
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 在預覽畫面上直接調整圖層：單指拖曳移動、兩指縮放。
 * 預覽是依輸出比例置中顯示（上下或左右有黑邊），這裡用同樣的方式換算座標。
 */
@Composable
fun LayerEditOverlay(c: StreamController, id: String, onDone: () -> Unit) {
  val layer = c.layer(id)
  if (layer == null) { androidx.compose.runtime.LaunchedEffect(Unit) { onDone() }; return }
  val density = LocalDensity.current
  BoxWithConstraints(Modifier.fillMaxSize()) {
    val sw = constraints.maxWidth.toFloat()
    val sh = constraints.maxHeight.toFloat()
    val outW = c.quality.outWidth
    val outH = c.quality.outHeight
    // 預覽「完整」＝等比例放進螢幕；「填滿」＝等比例放大到蓋滿螢幕（超出的裁掉）
    val k = if (c.controls.fill) kotlin.math.max(sw / outW, sh / outH) else min(sw / outW, sh / outH)
    val rw = outW * k; val rh = outH * k
    val rx = (sw - rw) / 2f; val ry = (sh - rh) / 2f
    val (pw, ph) = c.layerSize(layer)
    val p = c.placementOf(layer)
    val hFrac = Fit.heightOf(p.w, pw, ph, outW, outH)

    // 工具放在圖層的另一邊，不擋住正在調的東西；手指放開才換邊，拖曳時不會跳
    fun barLow(l: com.meikou.live.Layer): Boolean {
      val q = c.placementOf(l)
      val (w0, h0) = c.layerSize(l)
      return (ry + (q.y + Fit.heightOf(q.w, w0, h0, outW, outH) / 2f) * rh) < sh / 2f
    }
    var low by remember(id, sw) { mutableStateOf(barLow(layer)) }
    var open by remember { mutableStateOf(true) }

    // 畫面範圍外稍微變暗，讓輸出範圍清楚
    Box(Modifier.fillMaxSize().background(Color(0x33000000)))
    Box(
      Modifier.offset { IntOffset(rx.roundToInt(), ry.roundToInt()) }
        .size(with(density) { rw.toDp() }, with(density) { rh.toDp() })
        .border(1.dp, Color(0x66FFFFFF)),
    )
    // 圖層外框
    Box(
      Modifier.offset { IntOffset((rx + p.x * rw).roundToInt(), (ry + p.y * rh).roundToInt()) }
        .size(with(density) { (p.w * rw).toDp() }, with(density) { (hFrac * rh).toDp() })
        .border(2.dp, C.Green, RoundedCornerShape(2.dp)),
    )

    // 手勢：整個畫面都可以拖，兩指縮放以手指中心為基準
    Box(
      Modifier.fillMaxSize()
        .pointerInput(id, outW, outH, sw, sh) {
          detectTransformGestures { centroid, pan, zoom, _ ->
            val l = c.layer(id) ?: return@detectTransformGestures
            val cur = c.placementOf(l)
            val cx = (centroid.x - rx) / rw
            val cy = (centroid.y - ry) / rh
            val nw = cur.w * zoom
            val nx = cx - (cx - cur.x) * zoom + pan.x / rw
            val ny = cy - (cy - cur.y) * zoom + pan.y / rh
            c.previewPlacement(id, Placement(nx, ny, nw))
          }
        }
        .pointerInput(id) {
          // 手指全部放開時存檔
          awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            do {
              val e = awaitPointerEvent(PointerEventPass.Final)
            } while (e.changes.any { it.pressed })
            c.commitPlacement()
            c.layer(id)?.let { low = barLow(it) }
          }
        },
    )

    val bar = Modifier.align(if (low) Alignment.BottomCenter else Alignment.TopCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(12.dp)
    if (!open) Row(bar, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      EditChip("打開工具") { open = true }
      EditChip("完成", primary = true, onClick = onDone)
    } else Column(bar, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Text("${layer.name} · 單指拖曳、兩指縮放", color = C.Text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(C.Glass).padding(horizontal = 14.dp, vertical = 5.dp))
      Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        EditChip("滿版") {
          c.previewPlacement(id, Fit.fill(pw, ph, outW, outH)); c.commitPlacement()
        }
        EditChip("置中") {
          c.previewPlacement(id, Fit.center(c.placementOf(layer), pw, ph, outW, outH)); c.commitPlacement()
        }
        EditChip("自動") { c.resetPlacement(id); c.layer(id)?.let { low = barLow(it) } }
        EditChip("收起") { open = false }
        EditChip("完成", primary = true, onClick = onDone)
      }
    }
  }
}

@Composable
private fun EditChip(text: String, primary: Boolean = false, onClick: () -> Unit) {
  Text(
    text, color = if (primary) C.Bg else C.Text, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false,
    modifier = Modifier.clip(RoundedCornerShape(18.dp)).background(if (primary) C.Text else C.Glass)
      .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 11.dp, vertical = 9.dp),
  )
}

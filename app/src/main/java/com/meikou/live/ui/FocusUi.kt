package com.meikou.live.ui

import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Handler
import android.os.HandlerThread
import android.view.PixelCopy
import android.view.SurfaceView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.meikou.live.FocusMath
import com.meikou.live.FocusPeaking
import com.meikou.live.StreamController
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.min
import kotlin.math.roundToInt

/** 停止調整多久後收起放大鏡和邊緣上色（省電，也不擋畫面） */
private const val ASSIST_MS = 6000L

/** 手動對焦調整條：回到自動、遠近滑桿、微調、大約距離。自動對焦或定焦鏡頭時不顯示 */
@Composable
fun FocusBar(c: StreamController, modifier: Modifier = Modifier) {
  if (!c.manualFocusOn) return
  val f = c.controls.focus
  Column(
    modifier.widthIn(max = 460.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color(0xB80E0F12))
      .padding(horizontal = 10.dp, vertical = 4.dp),
  ) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
      Text(
        "AF", color = C.Text, fontSize = 13.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(Color(0x33FFFFFF))
          .clickable(role = Role.Button) { c.setManualFocus(false) }
          .semantics { contentDescription = "回到自動對焦" }.padding(horizontal = 12.dp, vertical = 9.dp),
      )
      Nudge("−", "對焦往遠一點") { c.previewFocus(f - 0.005f); c.commitFocus() }
      Slider(
        f, { c.previewFocus(it) }, onValueChangeFinished = { c.commitFocus() },
        modifier = Modifier.weight(1f).height(40.dp).semantics { contentDescription = "手動對焦，左邊遠、右邊近" },
        colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = C.Green, inactiveTrackColor = C.Border),
      )
      Nudge("＋", "對焦往近一點") { c.previewFocus(f + 0.005f); c.commitFocus() }
    }
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 3.dp), horizontalArrangement = Arrangement.SpaceBetween) {
      Text("手動對焦 · ${FocusMath.distanceLabel(f, c.camInfo.minFocus)}", color = C.Text, fontSize = 11.sp, maxLines = 1)
      Text("綠色＝清楚 · 點畫面選位置", color = C.Muted, fontSize = 11.sp, maxLines = 1)
    }
  }
}

@Composable
private fun Nudge(text: String, desc: String, onClick: () -> Unit) {
  Box(
    Modifier.size(36.dp).clip(CircleShape).background(Color(0x24FFFFFF)).clickable(role = Role.Button, onClick = onClick)
      .semantics { contentDescription = desc },
    contentAlignment = Alignment.Center,
  ) { Text(text, color = C.Text, fontSize = 17.sp, fontWeight = FontWeight.Bold) }
}

/** 一次取樣的結果；圖都是新的，畫面不會讀到寫一半的內容 */
private class AssistFrame(val peaks: ImageBitmap, val loupe: ImageBitmap)

/**
 * 手動對焦輔助：清楚的邊緣塗綠色，加上點選位置的放大鏡。
 * 只讀手機預覽再畫在上面一層，不會出現在直播和錄影裡；只在調整時和之後幾秒內動作。
 */
@Composable
fun FocusAssist(c: StreamController, landscape: Boolean) {
  if (!c.manualFocusOn) return
  var active by remember { mutableStateOf(true) }
  LaunchedEffect(c.focusTouch) { active = true; delay(ASSIST_MS); active = false }
  if (!active) return

  var frame by remember { mutableStateOf<AssistFrame?>(null) }
  val sampler = remember { PreviewSampler() }
  DisposableEffect(Unit) { onDispose { sampler.close() } }

  BoxWithConstraints(Modifier.fillMaxSize()) {
    val sw = constraints.maxWidth
    val sh = constraints.maxHeight
    val q = c.quality
    val r = FocusMath.frameRect(sw, sh, q.outWidth, q.outHeight, c.controls.fill)
    // 畫面真的看得到的範圍（去掉黑邊、去掉超出螢幕的部分）
    val vis = Rect(
      r.x.roundToInt().coerceAtLeast(0), r.y.roundToInt().coerceAtLeast(0),
      (r.x + r.w).roundToInt().coerceAtMost(sw), (r.y + r.h).roundToInt().coerceAtMost(sh),
    )
    if (vis.width() < 32 || vis.height() < 32) return@BoxWithConstraints
    LaunchedEffect(vis, q.outWidth) {
      while (true) {
        val view = c.previewView
        if (view != null) sampler.sample(view, vis, q.outWidth / r.w, c.focusPoint)?.let { frame = it }
        delay(120)
      }
    }

    val p = c.focusPoint
    Canvas(Modifier.fillMaxSize()) {
      frame?.let {
        drawImage(
          it.peaks, dstOffset = IntOffset(vis.left, vis.top), dstSize = IntSize(vis.width(), vis.height()),
          filterQuality = FilterQuality.None,
        )
      }
      val s = 44.dp.toPx()
      drawRect(
        Color.White, Offset(p.first * sw - s / 2, p.second * sh - s / 2), Size(s, s), style = Stroke(1.5.dp.toPx()),
      )
    }
    frame?.let { fr ->
      // 放大鏡放在點選位置的另一側，不擋到要看的東西
      val left = p.first >= 0.5f
      val y = maxHeight * (if (landscape) 0.36f else 0.32f) - 40.dp
      Box(
        Modifier.align(if (left) Alignment.TopStart else Alignment.TopEnd)
          .offset(y = y).padding(start = if (landscape) 76.dp else 16.dp, end = if (landscape) 108.dp else 64.dp)
          .size(132.dp).clip(RoundedCornerShape(16.dp)).border(2.dp, Color.White, RoundedCornerShape(16.dp)),
      ) {
        Canvas(Modifier.fillMaxSize()) {
          drawImage(fr.loupe, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()), filterQuality = FilterQuality.None)
        }
      }
    }
  }
}

/** 從預覽抓畫面來分析。用直播的解析度抓，縮小了就看不出有沒有對到焦 */
private class PreviewSampler {
  private val thread = HandlerThread("focus-assist").apply { start() }
  private val handler = Handler(thread.looper)
  private var shot: Bitmap? = null
  private var px = IntArray(0)
  private var mask = IntArray(0)

  suspend fun sample(view: SurfaceView, src: Rect, outPerScreen: Float, point: Pair<Float, Float>): AssistFrame? {
    // 不放大（沒有意義），短邊最多 1080（省電）
    val k = min(min(1f, outPerScreen), 1080f / min(src.width(), src.height()))
    val w = (src.width() * k).toInt()
    val h = (src.height() * k).toInt()
    val bmp = shot?.takeIf { it.width == w && it.height == h } ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { shot = it }
    val done = CompletableDeferred<Boolean>()
    runCatching { PixelCopy.request(view, src, bmp, { done.complete(it == PixelCopy.SUCCESS) }, handler) }
      .onFailure { return null } // 預覽正在重建
    val ok = withTimeoutOrNull(1000) { done.await() }
    if (ok == null) shot = null // 還沒寫完，這張不能再重複用
    if (ok != true) return null
    val vw = view.width
    val vh = view.height
    return withContext(Dispatchers.Default) {
      if (px.size != w * h) { px = IntArray(w * h); mask = IntArray((w / 2) * (h / 2)) }
      bmp.getPixels(px, 0, w, 0, 0, w, h)
      FocusPeaking.mark(px, w, h, mask)
      val peaks = Bitmap.createBitmap(mask, w / 2, h / 2, Bitmap.Config.ARGB_8888)
      val side = min(LOUPE_PX, min(w, h))
      val cx = ((point.first * vw - src.left) * k).toInt()
      val cy = ((point.second * vh - src.top) * k).toInt()
      val lx = (cx - side / 2).coerceIn(0, w - side)
      val ly = (cy - side / 2).coerceIn(0, h - side)
      AssistFrame(peaks.asImageBitmap(), Bitmap.createBitmap(px, ly * w + lx, w, side, side, Bitmap.Config.ARGB_8888).asImageBitmap())
    }
  }

  fun close() { thread.quitSafely() }

  private companion object { const val LOUPE_PX = 120 }
}

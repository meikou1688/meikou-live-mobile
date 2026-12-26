package com.meikou.live

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import com.meikou.live.ui.AfBoxView
import com.meikou.live.ui.CameraLiveOverlay
import com.meikou.live.ui.CameraLinkSheet
import com.meikou.live.ui.ControlsSheet
import com.meikou.live.ui.DestinationsScreen
import com.meikou.live.ui.EffectsSheet
import com.meikou.live.ui.EffectsTab
import com.meikou.live.ui.LayerEditOverlay
import com.meikou.live.ui.LayerStrip
import com.meikou.live.ui.LiveOverlay
import com.meikou.live.ui.MicSheet
import com.meikou.live.ui.Mode
import com.meikou.live.ui.StudioOverlay

/** 每一個畫面的假資料版本，直式、橫式都用同一份：不用真的開相機、連平台就能檢查版面 */
class Screen(val name: String, val set: StreamController.() -> Unit = {}, val ui: @Composable (StreamController, Boolean) -> Unit)

/** 畫面狀態平常只有 StreamController 自己能改；測試要直接擺成「正在錄影」「正在直播」 */
@Suppress("UNCHECKED_CAST")
fun StreamController.put(name: String, value: Any?) {
  val f = StreamController::class.java.getDeclaredField("$name\$delegate").apply { isAccessible = true }
  (f.get(this) as MutableState<Any?>).value = value
}

fun StreamController.resetScreen() {
  put("link", LinkState.IDLE); put("target", Target.NONE); put("isRecording", false)
  put("recSeconds", 3723L); put("liveSeconds", 3723L); put("battery", 100); put("fps", 30); put("bitrateKbps", 12000L)
  put("slots", emptyMap<String, SlotStatus>()); put("linkHealth", null); put("micMuted", false)
  put("cameraLink", CameraLink(url = "srt://192.168.1.10:9001", name = "手機攝影機 CAM 2", ctlHost = "192.168.1.10", ctlPort = 9000, camId = "2",
    studioName = "Meikou 棚內導播機", passphrase = "x"))
  put("zoomStops", listOf(ZoomStop(0.6f, true, "超廣角", "2"), ZoomStop(1f, true, "主鏡頭"), ZoomStop(2f, false, "數位"), ZoomStop(3.5f, true, "長焦", "3")))
  camInfo = camInfo.copy(minFocus = 10f)
  updateControls(controls.copy(showStats = true, manualFocus = false, focus = 0.4f))
  updateChat(chatConfig.copy(show = true))
  chat.messages.clear()
  stripOpen = true; toolsOpen = true; zoomOpen = true; focusOpen = true; panelOpen = true; infoOpen = true; chatOpen = true
  focusLoupe = null; put("afBox", null)
  message = null
}

private fun StreamController.live() {
  put("link", LinkState.LIVE); put("target", Target.PLATFORM)
  put("slots", linkedMapOf("YOUTUBE" to SlotStatus("YouTube", SlotState.LIVE), "FACEBOOK" to SlotStatus("Facebook", SlotState.RETRYING)))
}
private fun StreamController.cam() {
  put("link", LinkState.LIVE); put("target", Target.CAMERA)
  put("linkHealth", LinkHealth(48, 2.4f, 8000, 8000, "直連"))
}
private fun StreamController.talk() = repeat(8) {
  chat.messages.add(ChatMessage("t$it", if (it % 2 == 0) ChatSource.YOUTUBE else ChatSource.FACEBOOK, "觀眾$it", if (it % 3 == 0) "很長的留言".repeat(9) else "你好"))
}
private fun StreamController.focus() {
  updateControls(controls.copy(manualFocus = true))
  focusLoupe = ImageBitmap(64, 64) // 調整中：放大鏡會出現，佔的位置最大
}

private val strip = { c: StreamController ->
  @Composable { m: Modifier -> LayerStrip(c, onEditLayer = {}, onOpenLayers = { _, _ -> }, modifier = m) }
}

@Composable private fun Studio(c: StreamController, land: Boolean, mode: Mode) =
  StudioOverlay(c, mode, land, {}, {}, {}, {}, {}, strip = strip(c))

@Composable private fun Safe(content: @Composable () -> Unit) =
  Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) { content() }

@Composable private fun Live(c: StreamController, land: Boolean) = Safe { LiveOverlay(c, land, {}, {}, strip = strip(c)) }

@Composable private fun Cam(c: StreamController, land: Boolean) = Safe { CameraLiveOverlay(c, land, {}, {}) }

private fun StreamController.closeAll() { stripOpen = false; toolsOpen = false; zoomOpen = false; focusOpen = false; panelOpen = false; infoOpen = false; chatOpen = false }

val SCREENS = listOf(
  Screen("待機-直播") { c, l -> Studio(c, l, Mode.LIVE) },
  Screen("待機-錄影") { c, l -> Studio(c, l, Mode.REC) },
  Screen("待機-導播機") { c, l -> Studio(c, l, Mode.CAM) },
  Screen("待機-手動對焦", { focus() }) { c, l -> Studio(c, l, Mode.LIVE) },
  Screen("待機-全部收起", { focus(); closeAll() }) { c, l -> Studio(c, l, Mode.LIVE) },
  Screen("錄影中", { put("isRecording", true) }) { c, l -> Studio(c, l, Mode.REC) },
  Screen("錄影中-全部收起", { put("isRecording", true); focus(); closeAll() }) { c, l -> Studio(c, l, Mode.REC) },
  Screen("錄影中-圖層收起", { put("isRecording", true); stripOpen = false }) { c, l -> Studio(c, l, Mode.REC) },
  Screen("錄影中-沒有狀態列", { put("isRecording", true); updateControls(controls.copy(showStats = false)) }) { c, l -> Studio(c, l, Mode.REC) },
  Screen("錄影中-手動對焦", { put("isRecording", true); focus() }) { c, l -> Studio(c, l, Mode.REC) },
  Screen("直播中", { live() }) { c, l -> Live(c, l) },
  Screen("直播中-留言", { live(); talk() }) { c, l -> Live(c, l) },
  Screen("直播中-手動對焦", { live(); talk(); focus() }) { c, l -> Live(c, l) },
  Screen("直播中-對焦條沒在調", { live(); talk(); focus(); focusLoupe = null }) { c, l -> Live(c, l) },
  Screen("直播中-沒有狀態列", { live(); talk(); updateControls(controls.copy(showStats = false)) }) { c, l -> Live(c, l) },
  Screen("直播中-全部收起", { live(); talk(); focus(); closeAll() }) { c, l -> Live(c, l) },
  Screen("直播中-對到焦", { live(); put("afBox", AfBox(0.6f, 0.45f, AfResult.FOCUSED)) }) { c, l -> AfBoxView(c); Live(c, l) },
  Screen("直播中-沒對到焦", { live(); put("afBox", AfBox(0.6f, 0.45f, AfResult.MISSED)) }) { c, l -> AfBoxView(c); Live(c, l) },
  Screen("導播機連線中", { cam() }) { c, l -> Cam(c, l) },
  Screen("導播機連線中-全部收起", { cam(); focus(); closeAll() }) { c, l -> Cam(c, l) },
  Screen("導播機連線中-手動對焦", { cam(); focus() }) { c, l -> Cam(c, l) },
  Screen("調整圖層") { c, _ -> LayerEditOverlay(c, c.layers.last().id) {} },
  Screen("面板-控制") { c, l -> ControlsSheet(c, l, {}, {}, {}) },
  Screen("面板-麥克風") { c, l -> MicSheet(c, l) {} },
  Screen("面板-平台") { c, l -> DestinationsScreen(c, l, {}) },
  Screen("面板-導播機") { c, l -> CameraLinkSheet(c, l, {}, {}) },
) + EffectsTab.entries.map { t -> Screen("面板-${t.label}") { c, l -> EffectsSheet(c, l, t, {}, {}, {}) } }

/** 疊在一起、超出畫面、被擠到太小的東西；沒有問題就是空的 */
fun layoutProblems(root: SemanticsNode, safe: Rect, density: Float): List<String> {
  class Item(val name: String, val r: Rect, val path: Set<Int>, val id: Int, val click: Boolean)
  val items = mutableListOf<Item>()
  val out = mutableListOf<String>()
  fun walk(n: SemanticsNode, path: Set<Int>, scroll: Boolean) {
    if (!n.layoutInfo.isPlaced) return // 放不下而沒有畫出來的留言
    val text = n.config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }
      ?: n.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString()
    val click = n.config.contains(SemanticsActions.OnClick)
    val r = n.boundsInRoot
    // 整個畫面大小的可按區（面板外按一下關閉）不算
    val whole = r.width >= safe.width * 0.98f && r.height >= safe.height * 0.9f
    if ((text != null || click) && !whole) {
      val name = text ?: "按鈕(${n.children.size})"
      if (!scroll && (n.size.width - r.width > 1.5f || n.size.height - r.height > 1.5f)) out += "「$name」被切掉：看得到 ${r.width.toInt()}x${r.height.toInt()}，原本 ${n.size.width}x${n.size.height}"
      // 文字被框壓扁或切掉（用「…」縮短的不算）
      val lines = mutableListOf<TextLayoutResult>()
      n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(lines)
      lines.firstOrNull()?.takeIf { text != null && !it.isLineEllipsized(it.lineCount - 1) }?.let {
        val p = it.multiParagraph
        // 量到的大小會四捨五入，行距多 1–2 dp 不會切到字，都不算
        if (p.height > n.size.height + 2 * density || (it.lineCount == 1 && p.maxIntrinsicWidth > n.size.width + 2))
          out += "「$name」的字被切掉：需要 ${p.maxIntrinsicWidth.toInt()}x${p.height.toInt()}，只有 ${n.size.width}x${n.size.height}"
      }
      if (r.width > 0f && r.height > 0f) {
        items += Item(name, r, path, n.id, click)
        if (r.left < safe.left - 1 || r.top < safe.top - 1 || r.right > safe.right + 1 || r.bottom > safe.bottom + 1) out += "「$name」$r 超出安全範圍 $safe"
        if (click && !scroll && minOf(r.width, r.height) < 25.5f * density) out += "「$name」太小不好按：$r"
      }
    }
    val sc = scroll || n.config.contains(SemanticsActions.ScrollBy)
    n.children.forEach { walk(it, path + n.id, sc) }
  }
  walk(root, emptySet(), false)
  for (i in items.indices) for (j in i + 1 until items.size) {
    val a = items[i]; val b = items[j]
    if (a.id in b.path || b.id in a.path) continue
    val x = a.r.intersect(b.r)
    // 滑桿兩端本來就留了拇指的空間，和旁邊按鈕差幾 dp 不影響操作
    val slack = if ("手動對焦，左邊遠" in a.name + b.name) 5 * density else 1.5f
    if (x.width > slack && x.height > slack) out += "「${a.name}」和「${b.name}」疊在一起 ${x.width.toInt()}x${x.height.toInt()}"
  }
  return out
}

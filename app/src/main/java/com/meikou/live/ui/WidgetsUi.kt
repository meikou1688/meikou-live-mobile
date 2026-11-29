package com.meikou.live.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.meikou.live.LT_COLORS
import com.meikou.live.R
import com.meikou.live.StreamController
import com.meikou.live.WidgetCat
import com.meikou.live.WidgetCtx
import com.meikou.live.WidgetSpec
import com.meikou.live.WidgetType
import com.meikou.live.Widgets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 小工具分類與縮圖格子（照 PRISM 的「小工具」） */
@Composable
fun WidgetPicker(c: StreamController, onBack: () -> Unit, onPick: (WidgetType) -> Unit) {
  var cat by remember { mutableStateOf(WidgetCat.TITLE) }
  Row(verticalAlignment = Alignment.CenterVertically) {
    Icon(painterResource(R.drawable.ic_back), "返回", tint = C.Text,
      modifier = Modifier.clip(CircleShape).clickable(onClick = onBack).padding(8.dp).size(20.dp))
    Text("小工具", color = C.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 6.dp))
  }
  ChipRow(WidgetCat.entries.map { it to it.label }, cat) { cat = it }
  val types = WidgetType.entries.filter { it.cat == cat }
  Box(Modifier.fillMaxWidth().height(380.dp)) {
    LazyVerticalGrid(GridCells.Fixed(2), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      items(types, key = { it.name }) { t ->
        val portrait = c.quality.portrait
        val bmp by produceState<Bitmap?>(null, t, portrait) {
          value = withContext(Dispatchers.IO) {
            runCatching {
              val sc = if (t.cat == WidgetCat.SCREEN) 0.12f else 0.3f
              Widgets.render(WidgetSpec(t), WidgetCtx(scale = sc, portrait = portrait, elapsedMs = 1500,
                chat = SAMPLE_CHAT, nowRt = 100_000, chatSeen = SAMPLE_CHAT.associate { it.id to 0L }))
            }.getOrNull()
          }
        }
        Column(
          Modifier.clip(RoundedCornerShape(14.dp)).background(C.Surface).clickable(role = Role.Button) { onPick(t) }.padding(10.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
        ) {
          Box(Modifier.fillMaxWidth().height(96.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF3A4250)),
            contentAlignment = Alignment.Center) {
            bmp?.let { Image(it.asImageBitmap(), t.label, Modifier.fillMaxSize().padding(6.dp), contentScale = ContentScale.Fit) }
          }
          Text(t.label, color = C.Text, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
        }
      }
    }
  }
  Text("點一下設定內容後加入畫面；之後可以在圖層快捷列點一下顯示／隱藏、長按調整位置。",
    color = C.Muted, fontSize = 12.sp, lineHeight = 18.sp)
}

/** 設定小工具的內容；editingId 不是 null 時是修改已經加入的那一個 */
@Composable
fun WidgetEditor(c: StreamController, start: WidgetSpec, editingId: String?, onDone: () -> Unit, onBack: () -> Unit) {
  val t = start.type
  var text by remember(start) { mutableStateOf(start.text) }
  var sub by remember(start) { mutableStateOf(start.sub) }
  var color by remember(start) { mutableStateOf(start.color) }
  var seconds by remember(start) { mutableIntStateOf(start.seconds) }
  var hideDone by remember(start) { mutableStateOf(start.hideWhenDone) }
  var autoHide by remember(editingId) { mutableIntStateOf(editingId?.let { c.layer(it)?.autoHide } ?: 0) }
  var anim by remember(editingId) {
    mutableStateOf(editingId?.let { c.layer(it)?.anim } ?: com.meikou.live.defaultAnim(com.meikou.live.LayerKind.WIDGET, t))
  }
  var theme by remember(start) { mutableStateOf(start.chatTheme) }
  var showSource by remember(start) { mutableStateOf(start.showSource) }
  var showName by remember(start) { mutableStateOf(start.showName) }
  var right by remember(start) { mutableStateOf(start.alignRight) }
  var fadeSec by remember(start) { mutableIntStateOf(start.fadeSec) }
  var opacity by remember(start) { mutableStateOf(start.opacity) }
  val spec = start.copy(text = text, sub = sub, color = color, seconds = seconds, hideWhenDone = hideDone,
    chatTheme = theme, showSource = showSource, showName = showName, alignRight = right, fadeSec = fadeSec, opacity = opacity)

  Row(verticalAlignment = Alignment.CenterVertically) {
    Icon(painterResource(R.drawable.ic_back), "返回", tint = C.Text,
      modifier = Modifier.clip(CircleShape).clickable(onClick = onBack).padding(8.dp).size(20.dp))
    Text(t.label, color = C.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 6.dp))
  }
  // 預覽
  val portrait = c.quality.portrait
  val preview by produceState<Bitmap?>(null, spec, portrait) {
    value = withContext(Dispatchers.IO) {
      runCatching {
        val msgs = c.chat.messages.takeLast(8).ifEmpty { SAMPLE_CHAT }
        Widgets.render(spec, WidgetCtx(scale = if (t.cat == WidgetCat.SCREEN) 0.16f else 0.4f, portrait = portrait, elapsedMs = 1500,
          chat = msgs, nowRt = 100_000, chatSeen = msgs.associate { it.id to 0L }))
      }.getOrNull()
    }
  }
  Box(
    Modifier.fillMaxWidth().height(130.dp).clip(RoundedCornerShape(14.dp))
      .background(Brush.linearGradient(listOf(Color(0xFF3B4A5C), Color(0xFF6E5A4A)))),
    contentAlignment = Alignment.Center,
  ) { preview?.let { Image(it.asImageBitmap(), "預覽", Modifier.fillMaxSize().padding(10.dp), contentScale = ContentScale.Fit) } }

  t.textLabel?.let { Field(text, { text = it.take(200) }, it, Modifier.fillMaxWidth(), singleLine = !t.multiline) }
  t.subLabel?.let { Field(sub, { sub = it.take(80) }, it, Modifier.fillMaxWidth()) }
  if (t.hasColor) {
    Text("顏色", color = C.Muted, fontSize = 13.sp)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp),
      verticalAlignment = Alignment.CenterVertically) {
      Text("預設", color = C.Text, fontSize = 12.sp,
        modifier = Modifier.clip(RoundedCornerShape(15.dp))
          .border(if (color == null) 2.dp else 1.dp, if (color == null) C.Text else C.Border, RoundedCornerShape(15.dp))
          .clickable { color = null }.padding(horizontal = 12.dp, vertical = 6.dp))
      LT_COLORS.forEach { col ->
        Box(Modifier.size(30.dp).clip(CircleShape).background(Color(col))
          .border(if (color == col) 3.dp else 1.dp, if (color == col) C.Red else Color(0x40FFFFFF), CircleShape)
          .clickable { color = col })
      }
    }
  }
  if (t.hasSeconds) {
    Text(if (t.cat == WidgetCat.SCREEN) "倒數（0＝不顯示倒數）" else "倒數時間", color = C.Muted, fontSize = 13.sp)
    val opts = (if (t.cat == WidgetCat.SCREEN) listOf(0 to "不倒數") else emptyList()) +
      listOf(30 to "30 秒", 60 to "1 分", 180 to "3 分", 300 to "5 分", 600 to "10 分", 900 to "15 分", 1800 to "30 分")
    ChipRow(opts, seconds) { seconds = it }
    Row(verticalAlignment = Alignment.CenterVertically) {
      Column(Modifier.weight(1f)) {
        Text("倒數結束後隱藏", color = C.Text, fontSize = 14.sp)
        Text("動作完成後自動從畫面消失", color = C.Muted, fontSize = 12.sp)
      }
      MSwitch(hideDone, { hideDone = it })
    }
  }
  if (t == WidgetType.CHAT) {
    Text("主題", color = C.Muted, fontSize = 13.sp)
    ChipRow(com.meikou.live.ChatTheme.entries.map { it to it.label }, theme) { theme = it }
    EditorToggle("平台標誌", showSource) { showSource = it }
    EditorToggle("顯示名字", showName) { showName = it }
    EditorToggle("靠右對齊", right) { right = it }
    Text("留言自動消失", color = C.Muted, fontSize = 13.sp)
    ChipRow(listOf(0 to "不消失", 10 to "10 秒", 30 to "30 秒", 60 to "1 分"), fadeSec) { fadeSec = it }
    if (theme != com.meikou.live.ChatTheme.TEXT) {
      Text("底色透明度", color = C.Muted, fontSize = 13.sp)
      ChipRow(listOf(1f to "不透明", 0.75f to "75%", 0.5f to "50%", 0.25f to "25%"), opacity) { opacity = it }
    }
  }
  Text("出現動畫", color = C.Muted, fontSize = 13.sp)
  ChipRow(com.meikou.live.LayerAnim.entries.filter { it != com.meikou.live.LayerAnim.TYPE || Widgets.typeable(t) }.map { it to it.label }, anim) { anim = it }
  Text("顯示後自動隱藏", color = C.Muted, fontSize = 13.sp)
  ChipRow(listOf(0 to "不自動", 5 to "5 秒", 10 to "10 秒", 30 to "30 秒", 60 to "1 分"), autoHide) { autoHide = it }

  if (editingId == null) {
    PrimaryButton("加入畫面", {
      val id = c.addWidget(spec, anim)
      if (autoHide > 0) c.setAutoHide(id, autoHide)
      c.message = "已加入「${t.label}」"
      onDone()
    }, Modifier.fillMaxWidth())
  } else {
    PrimaryButton("更新", {
      c.layer(editingId)?.let { c.updateLayer(it.copy(widget = spec)) }
      c.setAutoHide(editingId, autoHide)
      c.setLayerAnim(editingId, anim)
      onDone()
    }, Modifier.fillMaxWidth())
  }
}

/** 沒有真的留言時，預覽用的假留言 */
private val SAMPLE_CHAT = listOf(
  com.meikou.live.ChatMessage("s1", com.meikou.live.ChatSource.YOUTUBE, "小明", "哈囉大家好！"),
  com.meikou.live.ChatMessage("s2", com.meikou.live.ChatSource.FACEBOOK, "Amy", "終於等到開播了"),
  com.meikou.live.ChatMessage("s3", com.meikou.live.ChatSource.YOUTUBE, "阿洪", "今天主題是什麼？"),
  com.meikou.live.ChatMessage("s4", com.meikou.live.ChatSource.FACEBOOK, "Jay", "讚讚讚👍"),
)

@Composable
private fun EditorToggle(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
  Row(verticalAlignment = Alignment.CenterVertically) {
    Text(title, color = C.Text, fontSize = 14.sp, modifier = Modifier.weight(1f)); MSwitch(checked, onChange)
  }
}

/** 一排可以點選的小膠囊 */
@Composable
fun <T> ChipRow(options: List<Pair<T, String>>, selected: T, enabled: Boolean = true, onPick: (T) -> Unit) {
  Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    options.forEach { (v, label) ->
      val on = v == selected
      Text(
        label, color = if (on) C.Bg else if (enabled) C.Text else C.Muted, fontSize = 13.sp, fontWeight = FontWeight.Medium,
        maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.clip(RoundedCornerShape(16.dp)).background(if (on) C.Text else C.Surface2)
          .clickable(enabled = enabled) { onPick(v) }.padding(horizontal = 14.dp, vertical = 7.dp),
      )
    }
  }
}

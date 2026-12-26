package com.meikou.live.ui

import androidx.compose.ui.text.style.TextAlign
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.meikou.live.FilterPreset
import com.meikou.live.LT_COLORS
import com.meikou.live.Layer
import com.meikou.live.LayerKind
import com.meikou.live.LowerThird
import com.meikou.live.LtStyle
import com.meikou.live.OverlayBitmaps
import com.meikou.live.R
import com.meikou.live.StickerCatalog
import com.meikou.live.StickerCategory
import com.meikou.live.StreamController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
fun EffectsSheet(
  c: StreamController,
  landscape: Boolean,
  tab: EffectsTab,
  onTab: (EffectsTab) -> Unit,
  onClose: () -> Unit,
  onEditLayer: (String) -> Unit,
  startStickers: Boolean = false,
  startWidgets: Boolean = false,
) {
  // 美顏按鈕只看到「美顏、濾鏡」；圖層、文字按鈕只看到「圖層、文字」
  val group = if (tab == EffectsTab.BEAUTY || tab == EffectsTab.FILTER) listOf(EffectsTab.BEAUTY, EffectsTab.FILTER)
              else listOf(EffectsTab.LAYERS, EffectsTab.TEXT)
  SheetFrame(landscape, onClose) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
      Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        group.forEach { t ->
          val on = t == tab
          Column(
            Modifier.height(44.dp).clickable(role = Role.Tab) { onTab(t) },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
          ) {
            Text(t.label, color = if (on) C.Text else C.Dim, fontSize = 15.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium)
            Box(Modifier.padding(top = 5.dp).width(24.dp).height(2.dp).background(if (on) C.Red else Color.Transparent))
          }
        }
      }
      Text("完成", color = C.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.clickable(role = Role.Button, onClick = onClose).padding(10.dp))
    }

    when (tab) {
      EffectsTab.BEAUTY -> BeautyTab(c)
      EffectsTab.FILTER -> FilterTab(c)
      EffectsTab.TEXT -> TextTab(c, c.editTextId, onEditing = { c.editTextId = it }, onEditLayer)
      EffectsTab.LAYERS -> LayersTab(c, onEditLayer, onEditText = { c.editTextId = it; onTab(EffectsTab.TEXT) }, startStickers, startWidgets)
    }
  }
}

// ---------------- 美顏 ----------------

@Composable
private fun BeautyTab(c: StreamController) {
  val e = c.effects
  ToggleRow("磨皮", "讓膚質看起來更平滑", e.smooth) { c.updateEffects(e.copy(smooth = it)) }
  var whiten by remember { mutableFloatStateOf(e.whiten) }
  Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
    Text("美白", color = C.Text, fontSize = 14.sp, modifier = Modifier.width(40.dp))
    Slider(
      value = whiten, onValueChange = { whiten = it },
      onValueChangeFinished = { c.updateEffects(c.effects.copy(whiten = whiten)) },
      modifier = Modifier.weight(1f),
      colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = C.Red, inactiveTrackColor = C.Border),
    )
    Text("${(whiten * 100).roundToInt()}", color = C.Muted, fontSize = 13.sp, modifier = Modifier.width(28.dp))
  }
  Text("效果會同時出現在預覽和直播畫面。", color = C.Muted, fontSize = 12.sp)
}

// ---------------- 濾鏡 ----------------

@Composable
private fun FilterTab(c: StreamController) {
  val e = c.effects
  FilterPreset.entries.chunked(4).forEach { row ->
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
      row.forEach { p ->
        val on = p == e.preset
        Column(
          Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
            .clickable(role = Role.RadioButton) { c.updateEffects(e.copy(preset = p)) }
            .padding(vertical = 4.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
        ) {
          Box(contentAlignment = Alignment.TopEnd) {
            Image(
              painterResource(R.drawable.filter_sample), null,
              colorFilter = if (p == FilterPreset.NONE) null else ColorFilter.colorMatrix(ColorMatrix(p.preview)),
              contentScale = ContentScale.Crop,
              modifier = Modifier.size(64.dp).clip(RoundedCornerShape(14.dp))
                .border(if (on) 3.dp else 1.dp, if (on) C.Red else C.Border, RoundedCornerShape(14.dp)),
            )
            if (on) {
              Box(Modifier.padding(4.dp).size(18.dp).clip(CircleShape).background(C.Red), contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ic_check), null, tint = Color.White, modifier = Modifier.size(12.dp))
              }
            }
          }
          // 文字和縮圖分開：白色粗體＝選中
          Text(
            p.label, color = if (on) C.Text else C.Muted, fontSize = 13.sp,
            fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
            modifier = Modifier.padding(top = 7.dp),
          )
        }
      }
      repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
    }
  }
  Text("縮圖是示意，實際效果以預覽畫面為準。濾鏡使用開源直播函式庫 RootEncoder 內建的 OpenGL 濾鏡。",
    color = C.Muted, fontSize = 12.sp, lineHeight = 18.sp)
}

// ---------------- 文字（姓名標） ----------------

@Composable
private fun TextTab(c: StreamController, editingId: String?, onEditing: (String?) -> Unit, onEditLayer: (String) -> Unit) {
  val editing = editingId?.let { c.layer(it) }
  val start = editing?.text ?: LowerThird("", "")
  var title by remember(editingId) { mutableStateOf(start.title) }
  var subtitle by remember(editingId) { mutableStateOf(start.subtitle) }
  var style by remember(editingId) { mutableStateOf(start.style) }
  var mainColor by remember(editingId) { mutableStateOf(start.mainColor) }
  var subColor by remember(editingId) { mutableStateOf(start.subColor) }
  val lt = LowerThird(title, subtitle, style, mainColor, subColor)

  if (editing != null) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Text("編輯：${editing.name}", color = C.Text, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
      Text("改成新增", color = C.Blue, fontSize = 13.sp, modifier = Modifier.clickable { onEditing(null) }.padding(6.dp))
    }
  }
  Field(title, { title = it.take(30) }, "主標題", Modifier.fillMaxWidth(), placeholder = "節目名稱或來賓名字")
  Field(subtitle, { subtitle = it.take(40) }, "副標題", Modifier.fillMaxWidth(), placeholder = "職稱、單位或副標題")

  // 預覽
  val sample = if (title.isBlank() && subtitle.isBlank()) lt.copy(title = "Meikou Live", subtitle = "節目副標題") else lt
  val preview = remember(sample) { OverlayBitmaps.lowerThird(sample, 0.6f) }
  Box(
    Modifier.fillMaxWidth().height(92.dp).clip(RoundedCornerShape(14.dp))
      .background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0xFF3B4A5C), Color(0xFF6E5A4A)))),
    contentAlignment = Alignment.CenterStart,
  ) {
    preview?.let { Image(it.asImageBitmap(), "預覽", Modifier.padding(12.dp).heightIn(max = 70.dp), contentScale = ContentScale.Fit) }
  }

  SectionLabel("樣式")
  Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    LtStyle.entries.forEach { s ->
      val on = s == style
      val mini = remember(s) { OverlayBitmaps.lowerThird(LowerThird("主標題", "副標", s), 0.32f) }
      Column(
        Modifier.clip(RoundedCornerShape(12.dp)).background(if (on) C.Surface2 else Color.Transparent)
          .border(if (on) 2.dp else 1.dp, if (on) C.Red else C.Border, RoundedCornerShape(12.dp))
          .clickable { style = s; mainColor = null; subColor = null }.padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        Box(Modifier.size(84.dp, 40.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xFF4A5563)), contentAlignment = Alignment.Center) {
          mini?.let { Image(it.asImageBitmap(), null, Modifier.padding(3.dp), contentScale = ContentScale.Fit) }
        }
        Text(s.label, color = if (on) C.Text else C.Muted, fontSize = 12.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
          modifier = Modifier.padding(top = 4.dp))
      }
    }
  }
  val (dMain, dSub) = OverlayBitmaps.defaults(style)
  ColorRow(if (style == LtStyle.PLAIN) "主標文字" else "主標顏色", mainColor, dMain) { mainColor = it }
  ColorRow(if (style == LtStyle.PLAIN || style == LtStyle.GOLD) "副標／強調色" else "副標顏色", subColor, dSub) { subColor = it }

  var anim by remember(editingId) { mutableStateOf(editing?.anim ?: com.meikou.live.defaultAnim(LayerKind.TEXT)) }
  SectionLabel("出現動畫")
  ChipRow(com.meikou.live.LayerAnim.entries.filter { it != com.meikou.live.LayerAnim.TYPE }.map { it to it.label }, anim) {
    anim = it; editing?.let { e -> c.setLayerAnim(e.id, it) }
  }
  val ok = title.isNotBlank() || subtitle.isNotBlank()
  if (editing == null) {
    PrimaryButton("加入畫面", {
      val id = c.addText(lt, anim)
      onEditing(id)
      c.message = "已加入姓名標，可以在圖層清單調整位置、隱藏或再加一個"
    }, Modifier.fillMaxWidth(), enabled = ok)
  } else {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
      PrimaryButton("更新", { c.updateLayer(editing.copy(text = lt, name = lt.title.ifBlank { lt.subtitle }.take(20))) },
        Modifier.weight(1f), enabled = ok)
      GhostButton("調整位置", { onEditLayer(editing.id) }, Modifier.weight(1f).height(48.dp))
    }
    GhostButton("另存成新的姓名標", { onEditing(c.addText(lt, anim)) }, Modifier.fillMaxWidth().height(46.dp))
  }

  val texts = c.layers.filter { it.kind == LayerKind.TEXT }.reversed()
  if (texts.isNotEmpty()) {
    SectionLabel("已建立的姓名標（點一下編輯）")
    texts.forEach { l ->
      Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
          .background(if (l.id == editingId) C.Surface2 else Color.Transparent)
          .clickable { onEditing(l.id) }.padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(l.name, color = C.Text, fontSize = 14.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        EyeButton(l.visible) { c.setLayerVisible(l.id, !l.visible) }
      }
    }
  }
}

@Composable
private fun ColorRow(label: String, selected: Int?, default: Int, onPick: (Int?) -> Unit) {
  Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Text(label, color = C.Muted, fontSize = 13.sp)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp),
      verticalAlignment = Alignment.CenterVertically) {
      // 預設
      val defOn = selected == null
      Box(
        Modifier.height(30.dp).clip(RoundedCornerShape(15.dp))
          .border(if (defOn) 2.dp else 1.dp, if (defOn) C.Text else C.Border, RoundedCornerShape(15.dp))
          .clickable { onPick(null) }.padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
      ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          Box(Modifier.size(14.dp).clip(CircleShape).background(Color(default)))
          Text("預設", color = C.Text, fontSize = 12.sp)
        }
      }
      LT_COLORS.forEach { col ->
        val on = selected == col
        Box(
          Modifier.size(30.dp).clip(CircleShape).background(Color(col))
            .border(if (on) 3.dp else 1.dp, if (on) C.Red else Color(0x40FFFFFF), CircleShape)
            .clickable { onPick(col) }.semantics { contentDescription = "顏色" },
        )
      }
    }
  }
}

// ---------------- 圖層 ----------------

@Composable
private fun LayersTab(
  c: StreamController, onEditLayer: (String) -> Unit, onEditText: (String?) -> Unit, startStickers: Boolean, startWidgets: Boolean,
) {
  var picking by remember(startStickers) { mutableStateOf(startStickers) }
  var widgetPick by remember(startWidgets) { mutableStateOf(startWidgets) }
  // 小工具編輯：要編的內容＋（修改時）圖層 ID
  var widgetEdit by remember { mutableStateOf<Pair<com.meikou.live.WidgetSpec, String?>?>(c.editWidgetId?.let { id -> c.layer(id)?.widget?.let { it to id } }) }
  androidx.compose.runtime.LaunchedEffect(Unit) { c.editWidgetId = null }
  var undo by remember { mutableStateOf<Pair<Layer, Int>?>(null) }
  var expanded by remember { mutableStateOf<String?>(null) }
  LaunchedEffect(undo) { if (undo != null) { delay(5000); undo = null } }

  val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
    if (uri != null) c.addImageFromUri(uri)
  }
  val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
    if (uri != null) c.addMedia(uri, video = true)
  }
  val musicPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
    if (uri != null) c.addMedia(uri, video = false)
  }

  if (picking) {
    StickerPicker(c, onBack = { picking = false })
    return
  }
  widgetEdit?.let { (spec, id) ->
    WidgetEditor(c, spec, id, onDone = { widgetEdit = null; widgetPick = false }, onBack = { widgetEdit = null })
    return
  }
  if (widgetPick) {
    WidgetPicker(c, onBack = { widgetPick = false }, onPick = { widgetEdit = com.meikou.live.WidgetSpec(it) to null })
    return
  }

  // 新增
  Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    AddTile(R.drawable.ic_image, "相簿圖片", Modifier.weight(1f)) {
      imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }
    AddTile(R.drawable.ic_sticker, "內建貼圖", Modifier.weight(1f)) { picking = true }
    AddTile(R.drawable.ic_text, "姓名標", Modifier.weight(1f)) { onEditText(null) }
  }
  Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    AddTile(R.drawable.ic_video, "影片", Modifier.weight(1f)) { videoPicker.launch(arrayOf("video/*")) }
    AddTile(R.drawable.ic_music, "音樂", Modifier.weight(1f)) { musicPicker.launch(arrayOf("audio/*")) }
    AddTile(R.drawable.ic_layers, "Logo", Modifier.weight(1f)) { c.addLogo() }
  }
  Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    AddTile(R.drawable.ic_widget, "小工具（時鐘、倒數、記分板、QR 碼…）", Modifier.weight(1f)) { widgetPick = true }
  }

  val list = c.layers.reversed() // 最上面的圖層排第一
  if (list.isEmpty()) {
    Text("還沒有圖層。可以放片頭封面、Logo、標語橫幅、姓名標、貼圖、片頭影片和背景音樂；直播中隨時顯示或隱藏。",
      color = C.Muted, fontSize = 13.sp, lineHeight = 20.sp)
  } else {
    Row(verticalAlignment = Alignment.CenterVertically) {
      SectionLabel("圖層（上面的會蓋住下面的）", Modifier.weight(1f))
      if (list.any { it.visible }) {
        Row(
          Modifier.clip(RoundedCornerShape(14.dp)).clickable { c.hideAllLayers() }.padding(horizontal = 8.dp, vertical = 5.dp),
          verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          Icon(painterResource(R.drawable.ic_hide_all), null, tint = C.Muted, modifier = Modifier.size(16.dp))
          Text("全部隱藏", color = C.Muted, fontSize = 12.sp)
        }
      }
    }
    list.forEachIndexed { i, l ->
      SwipeRow(
        onSwipeRight = { c.setLayerVisible(l.id, !l.visible) },
        onSwipeLeft = { val idx = c.removeLayer(l.id); if (idx >= 0) undo = l to idx },
        rightLabel = if (l.visible) "隱藏" else "顯示",
      ) {
        LayerRow(
          c, l, expanded = expanded == l.id,
          onClick = { expanded = if (expanded == l.id) null else l.id },
          canUp = i > 0, canDown = i < list.size - 1,
          onEditLayer = onEditLayer, onEditText = onEditText,
          onDelete = { val idx = c.removeLayer(l.id); if (idx >= 0) undo = l to idx },
          onEditWidget = { id -> c.layer(id)?.widget?.let { widgetEdit = it to id } },
        )
      }
    }
    Text("往右滑＝顯示／隱藏，往左滑＝刪除。點一下圖層可以調整位置、順序、音量。",
      color = C.Muted, fontSize = 12.sp, lineHeight = 18.sp)
  }

  undo?.let { (l, idx) ->
    Row(
      Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(C.Surface2).padding(horizontal = 14.dp, vertical = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text("已刪除「${l.name}」", color = C.Text, fontSize = 13.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
      Text("復原", color = C.Blue, fontSize = 14.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.clickable { c.restoreLayer(l, idx); undo = null }.padding(6.dp))
    }
  }
}

@Composable
private fun AddTile(icon: Int, label: String, modifier: Modifier, onClick: () -> Unit) {
  Column(
    modifier.heightIn(min = 64.dp).clip(RoundedCornerShape(14.dp)).background(C.Surface2)
      .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 6.dp, vertical = 8.dp),
    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
  ) {
    Icon(painterResource(icon), null, tint = C.Text, modifier = Modifier.size(20.dp))
    Text(label, color = C.Text, fontSize = 12.sp, lineHeight = 16.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 5.dp))
  }
}

/** 左右滑動的列：右滑顯示／隱藏、左滑刪除 */
@Composable
private fun SwipeRow(onSwipeRight: () -> Unit, onSwipeLeft: () -> Unit, rightLabel: String, content: @Composable () -> Unit) {
  var offset by remember { mutableFloatStateOf(0f) }
  val anim by animateFloatAsState(offset, label = "swipe")
  val threshold = with(LocalDensity.current) { 90.dp.toPx() }
  Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))) {
    Row(Modifier.matchParentSize().background(if (anim >= 0) Color(0xFF1F6B4F) else Color(0xFF8A1F2B)).padding(horizontal = 18.dp),
      verticalAlignment = Alignment.CenterVertically) {
      if (anim > 0) Text(rightLabel, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
      Spacer(Modifier.weight(1f))
      if (anim < 0) Text("刪除", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
    Box(
      Modifier.offset { IntOffset(anim.roundToInt(), 0) }.background(C.Bg)
        .draggable(
          rememberDraggableState { offset = (offset + it).coerceIn(-threshold * 1.6f, threshold * 1.6f) },
          Orientation.Horizontal,
          onDragStopped = {
            if (offset > threshold) onSwipeRight() else if (offset < -threshold) onSwipeLeft()
            offset = 0f
          },
        ),
    ) { content() }
  }
}

@Composable
private fun LayerThumb(c: StreamController, l: Layer, modifier: Modifier) {
  val bmp by produceState<Bitmap?>(null, l.id, l.source, l.text, l.widget) { value = withContext(Dispatchers.IO) { c.thumbnail(l) } }
  Box(modifier.clip(RoundedCornerShape(8.dp)).background(Color(0xFF2A2E35)), contentAlignment = Alignment.Center) {
    val b = bmp
    if (b != null) Image(b.asImageBitmap(), null, Modifier.fillMaxSize().padding(2.dp), contentScale = ContentScale.Fit)
    else Icon(painterResource(if (l.kind == LayerKind.MUSIC) R.drawable.ic_music else R.drawable.ic_image), null,
      tint = C.Muted, modifier = Modifier.size(20.dp))
  }
}

@Composable
private fun LayerRow(
  c: StreamController, l: Layer, expanded: Boolean, onClick: () -> Unit,
  canUp: Boolean, canDown: Boolean,
  onEditLayer: (String) -> Unit, onEditText: (String?) -> Unit, onDelete: () -> Unit,
  onEditWidget: (String) -> Unit = {},
) {
  Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (expanded) C.Surface else Color.Transparent)) {
    Row(
      Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 6.dp, vertical = 6.dp),
      verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      LayerThumb(c, l, Modifier.size(52.dp, 40.dp))
      Column(Modifier.weight(1f)) {
        Text(l.name, color = if (l.visible) C.Text else C.Muted, fontSize = 14.sp, fontWeight = FontWeight.Medium,
          maxLines = 1, overflow = TextOverflow.Ellipsis)
        val status = buildString {
          append(l.kind.label)
          if (l.gif) append(" · 動畫")
          if (l.kind.media) append(if (l.loop) " · 循環" else " · 播一次")
          if (!l.visible) append(" · 已隱藏")
        }
        Text(status, color = C.Muted, fontSize = 12.sp)
      }
      EyeButton(l.visible) { c.setLayerVisible(l.id, !l.visible) }
    }
    if (expanded) {
      Column(Modifier.padding(start = 10.dp, end = 10.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          if (l.kind.visual) {
            SmallAction(R.drawable.ic_move, "調整位置") { onEditLayer(l.id) }
          }
          if (l.kind == LayerKind.TEXT) SmallAction(R.drawable.ic_text, "編輯文字") { onEditText(l.id) }
          if (l.kind == LayerKind.WIDGET) SmallAction(R.drawable.ic_text, "編輯內容") { onEditWidget(l.id) }
          SmallAction(R.drawable.ic_arrow_up, "上移", enabled = canUp) { c.moveLayer(l.id, up = true) }
          SmallAction(R.drawable.ic_arrow_down, "下移", enabled = canDown) { c.moveLayer(l.id, up = false) }
          SmallAction(R.drawable.ic_trash, "刪除", tint = C.Red, onClick = onDelete)
        }
        if (l.widget != null && com.meikou.live.Widgets.isCounter(l.widget.type)) {
          val w = l.widget
          Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            ScoreBtn("−1") { c.score(l.id, -1, 0) }
            Text("${w.scoreA} / ${com.meikou.live.Widgets.goalOf(w)}", color = C.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            ScoreBtn("+1") { c.score(l.id, 1, 0) }; ScoreBtn("+10") { c.score(l.id, 10, 0) }
          }
          Text("歸零", color = C.Blue, fontSize = 13.sp, modifier = Modifier.clickable { c.score(l.id, 0, 0, reset = true) }.padding(4.dp))
        }
        if (l.widget != null && com.meikou.live.Widgets.isScore(l.widget.type)) {
          val w = l.widget
          Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(w.text, color = C.Muted, fontSize = 12.sp)
            ScoreBtn("−") { c.score(l.id, -1, 0) }; ScoreBtn("+1") { c.score(l.id, 1, 0) }
            Text("${w.scoreA} : ${w.scoreB}", color = C.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            ScoreBtn("+1") { c.score(l.id, 0, 1) }; ScoreBtn("−") { c.score(l.id, 0, -1) }
            Text(w.sub, color = C.Muted, fontSize = 12.sp)
          }
          Text("歸零", color = C.Blue, fontSize = 13.sp, modifier = Modifier.clickable { c.score(l.id, 0, 0, reset = true) }.padding(4.dp))
        }
        if (l.kind.visual) {
          Text("出現動畫", color = C.Muted, fontSize = 12.sp)
          val canType = l.widget?.let { com.meikou.live.Widgets.typeable(it.type) } == true
          ChipRow(com.meikou.live.LayerAnim.entries.filter { it != com.meikou.live.LayerAnim.TYPE || canType }.map { it to it.label }, l.anim) {
            c.setLayerAnim(l.id, it)
          }
        }
        if (!l.kind.media) {
          Text("顯示後自動隱藏", color = C.Muted, fontSize = 12.sp)
          ChipRow(listOf(0 to "不自動", 5 to "5 秒", 10 to "10 秒", 30 to "30 秒", 60 to "1 分"), l.autoHide) { c.setAutoHide(l.id, it) }
        }
        if (l.kind.media) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
              Text("循環播放", color = C.Text, fontSize = 14.sp)
              Text(if (l.loop) "一直重播，直到你隱藏它" else "播完自動隱藏（適合片頭、片尾）", color = C.Muted, fontSize = 12.sp)
            }
            MSwitch(l.loop, { c.updateLayer(l.copy(loop = it)) })
          }
          var vol by remember(l.id) { mutableFloatStateOf(l.volume) }
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("音量", color = C.Text, fontSize = 14.sp)
            Slider(vol, { vol = it }, onValueChangeFinished = { c.updateLayer(l.copy(volume = vol)) }, modifier = Modifier.weight(1f),
              colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = C.Red, inactiveTrackColor = C.Border))
            Text("${(vol * 100).roundToInt()}", color = C.Muted, fontSize = 13.sp, modifier = Modifier.width(28.dp))
          }
          Text("聲音只會混進直播／錄影，手機本身不會播出來（避免回音）。", color = C.Muted, fontSize = 12.sp)
          if (l.kind == LayerKind.VIDEO) {
            Row(verticalAlignment = Alignment.CenterVertically) {
              Column(Modifier.weight(1f)) {
                Text("上下翻轉", color = C.Text, fontSize = 14.sp)
                Text("影片畫面顛倒時打開", color = C.Muted, fontSize = 12.sp)
              }
              MSwitch(l.flipV, { c.updateLayer(l.copy(flipV = it)) })
            }
          }
        }
      }
    }
  }
}

@Composable
private fun ScoreBtn(label: String, onClick: () -> Unit) {
  Text(label, color = C.Text, fontSize = 14.sp, fontWeight = FontWeight.Bold,
    modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(C.Surface2).clickable(onClick = onClick)
      .padding(horizontal = 10.dp, vertical = 6.dp))
}

@Composable
private fun SmallAction(icon: Int, label: String, enabled: Boolean = true, tint: Color = C.Text, onClick: () -> Unit) {
  Column(
    Modifier.clip(RoundedCornerShape(10.dp)).background(C.Surface2)
      .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
      .padding(horizontal = 10.dp, vertical = 7.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    val col = if (enabled) tint else C.Border
    Icon(painterResource(icon), null, tint = col, modifier = Modifier.size(18.dp))
    Text(label, color = col, fontSize = 11.sp, modifier = Modifier.padding(top = 3.dp))
  }
}

@Composable
private fun EyeButton(visible: Boolean, onClick: () -> Unit) {
  Box(
    Modifier.size(40.dp).clip(CircleShape).background(if (visible) C.Surface2 else Color.Transparent)
      .clickable(role = Role.Switch, onClick = onClick)
      .semantics { contentDescription = if (visible) "顯示中，點一下隱藏" else "已隱藏，點一下顯示" },
    contentAlignment = Alignment.Center,
  ) {
    Icon(painterResource(if (visible) R.drawable.ic_eye else R.drawable.ic_eye_off), null,
      tint = if (visible) C.Green else C.Muted, modifier = Modifier.size(20.dp))
  }
}

// ---------------- 內建貼圖 ----------------

@Composable
private fun StickerPicker(c: StreamController, onBack: () -> Unit) {
  val ctx = LocalContext.current
  val cats by produceState<List<StickerCategory>>(emptyList()) { value = withContext(Dispatchers.IO) { StickerCatalog.load(ctx) } }
  var catId by remember { mutableStateOf("anim") }
  var query by remember { mutableStateOf("") }
  Row(verticalAlignment = Alignment.CenterVertically) {
    Icon(painterResource(R.drawable.ic_back), "返回", tint = C.Text,
      modifier = Modifier.clip(CircleShape).clickable(onClick = onBack).padding(8.dp).size(20.dp))
    Text("內建貼圖", color = C.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 6.dp))
  }
  Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    cats.forEach { cat ->
      val on = cat.id == catId
      Text(
        cat.name, color = if (on) C.Bg else C.Text, fontSize = 13.sp, fontWeight = FontWeight.Medium,
        modifier = Modifier.clip(RoundedCornerShape(16.dp)).background(if (on) C.Text else C.Surface2)
          .clickable { catId = cat.id }.padding(horizontal = 14.dp, vertical = 7.dp),
      )
    }
  }
  val cat = cats.firstOrNull { it.id == catId } ?: return
  if (cat.id == "flags") {
    Field(query, { query = it }, "搜尋國家", Modifier.fillMaxWidth(), placeholder = "例如：日本、Japan、JP")
  }
  val q = query.trim()
  val items = if (cat.id == "flags" && q.isNotEmpty()) cat.items.filter { it.name.contains(q, true) || it.code.equals(q, true) } else cat.items
  val cols = if (cat.id == "flags") 4 else 5
  Box(Modifier.fillMaxWidth().height(360.dp)) {
    LazyVerticalGrid(GridCells.Fixed(cols), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      items(items, key = { it.id }) { item ->
        val bmp by produceState<Bitmap?>(null, item.thumb) {
          value = withContext(Dispatchers.IO) { OverlayBitmaps.fromAsset(ctx, item.thumb) }
        }
        Column(
          Modifier.clip(RoundedCornerShape(12.dp)).background(C.Surface)
            .clickable { c.addSticker(item) }.padding(6.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
        ) {
          Box(Modifier.fillMaxWidth().aspectRatio(if (cat.id == "flags") 1.5f else 1f), contentAlignment = Alignment.Center) {
            bmp?.let { Image(it.asImageBitmap(), item.name, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
          }
          Text(item.name, color = C.Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
        }
      }
    }
  }
  Text("點一下就加到畫面中間，再到圖層清單「調整位置」拖曳、縮放。貼圖來自 Google Noto Emoji（Apache 2.0），國旗為公有領域圖檔。",
    color = C.Muted, fontSize = 12.sp, lineHeight = 18.sp)
}

@Composable
private fun ToggleRow(title: String, desc: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
  Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) {
      Text(title, color = if (enabled) C.Text else C.Muted, fontSize = 15.sp)
      Text(desc, color = C.Muted, fontSize = 12.sp)
    }
    MSwitch(checked, onChange, enabled = enabled)
  }
}

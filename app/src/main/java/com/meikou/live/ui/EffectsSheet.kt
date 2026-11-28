package com.meikou.live.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.meikou.live.Corner
import com.meikou.live.FilterPreset
import com.meikou.live.StreamController
import kotlin.math.roundToInt

@Composable
fun EffectsSheet(
  c: StreamController,
  landscape: Boolean,
  tab: EffectsTab,
  onTab: (EffectsTab) -> Unit,
  onClose: () -> Unit,
) {
  SheetFrame(landscape, onClose) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
      Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        EffectsTab.entries.forEach { t ->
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
      EffectsTab.TEXT -> TextTab(c)
      EffectsTab.IMAGE -> ImageTab(c)
    }
  }
}

@Composable
private fun BeautyTab(c: StreamController) {
  val e = c.effects
  ToggleRow("磨皮", "讓膚質看起來更平滑", e.smooth) { c.updateEffects(e.copy(smooth = it)) }
  var whiten by remember { mutableStateOf(e.whiten) }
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

@Composable
private fun FilterTab(c: StreamController) {
  val e = c.effects
  Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
    FilterPreset.entries.forEach { p ->
      val on = p == e.preset
      Column(
        Modifier.clickable(role = Role.RadioButton) { c.updateEffects(e.copy(preset = p)) },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        Box(
          Modifier.size(58.dp)
            .then(if (on) Modifier.border(2.dp, C.Text, RoundedCornerShape(16.dp)).padding(4.dp) else Modifier)
            .clip(RoundedCornerShape(12.dp)).background(Color(p.swatch)),
        )
        Text(p.label, color = if (on) C.Text else C.Muted, fontSize = 12.sp)
      }
    }
  }
}

@Composable
private fun TextTab(c: StreamController) {
  val e = c.effects
  var title by remember { mutableStateOf(e.title) }
  var subtitle by remember { mutableStateOf(e.subtitle) }
  ToggleRow("顯示下標", "白底主標題 + 紅底副標題，放在畫面左下", e.lowerThirdOn) {
    c.updateEffects(c.effects.copy(lowerThirdOn = it, title = title, subtitle = subtitle))
  }
  Field(title, { title = it.take(30) }, "主標題", Modifier.fillMaxWidth(), placeholder = "節目名稱")
  Field(subtitle, { subtitle = it.take(40) }, "副標題", Modifier.fillMaxWidth(), placeholder = "副標題或來賓名字")
  PrimaryButton(
    "套用到畫面",
    onClick = { c.updateEffects(c.effects.copy(lowerThirdOn = true, title = title, subtitle = subtitle)) },
    modifier = Modifier.fillMaxWidth(),
    enabled = title.isNotBlank() || subtitle.isNotBlank(),
  )
}

@Composable
private fun ImageTab(c: StreamController) {
  val e = c.effects
  val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
    if (uri != null) c.updateEffects(c.effects.copy(imageUri = uri, imageOn = true))
  }
  ToggleRow("Logo 浮水印", "把 Meikou Live Studio 圓形 Logo 放在畫面角落", e.logoOn) { c.updateEffects(e.copy(logoOn = it)) }
  if (e.logoOn) CornerPicker(e.logoCorner) { c.updateEffects(e.copy(logoCorner = it)) }
  Divider()
  ToggleRow(
    "自訂圖片", if (e.imageUri == null) "從相簿選一張圖片（PNG 透明背景效果最好）" else "已選擇圖片",
    e.imageOn, enabled = e.imageUri != null,
  ) { c.updateEffects(e.copy(imageOn = it)) }
  if (e.imageOn) CornerPicker(e.imageCorner) { c.updateEffects(e.copy(imageCorner = it)) }
  GhostButton(if (e.imageUri == null) "選擇圖片" else "換一張圖片", {
    picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
  }, Modifier.fillMaxWidth().height(46.dp))
}

@Composable
private fun CornerPicker(selected: Corner, onSelect: (Corner) -> Unit) {
  Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    Text("位置", color = C.Muted, fontSize = 13.sp)
    Segmented(Corner.entries.map { it to it.label }, selected, true, onSelect)
  }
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

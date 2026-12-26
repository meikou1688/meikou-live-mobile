package com.meikou.live.ui

import com.meikou.live.R
import androidx.compose.ui.draw.rotate
import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 設計稿的配色 */
object C {
  val Bg = Color(0xFF0E0F12)
  val Surface = Color(0xFF16181D)
  val Surface2 = Color(0xFF1F2227)
  val Line = Color(0xFF23262C)
  val Border = Color(0xFF3A3E46)
  val Text = Color(0xFFF5F6F8)
  val Muted = Color(0xFFA3A9B3)
  val Dim = Color(0xFF9BA1AC)
  val Red = Color(0xFFE0263A)
  val Green = Color(0xFF34C27A)
  val Blue = Color(0xFF2F6FEB)
  val Glass = Color(0x9E0E0F12)
  /** 下方／右側控制面板：半透明，看得到後面的畫面 */
  val Panel = Color(0x8C0E0F12)
  /** 面板上的方形按鈕底色（半透明白） */
  val PanelButton = Color(0x24FFFFFF)
}

@Composable
fun MeikouTheme(content: @Composable () -> Unit) {
  MaterialTheme(
    colorScheme = darkColorScheme(
      primary = C.Red, onPrimary = Color.White, background = C.Bg, surface = C.Surface,
      onSurface = C.Text, onBackground = C.Text, secondary = C.Blue,
    ),
    content = content,
  )
}

/** 半透明圓形按鈕（疊在相機畫面上） */
@Composable
fun GlassIcon(
  @DrawableRes icon: Int,
  description: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  size: Dp = 44.dp,
  bg: Color = C.Glass,
  tint: Color = C.Text,
) {
  Box(
    modifier
      .size(size)
      .clip(CircleShape)
      .background(bg)
      .clickable(role = Role.Button, onClick = onClick)
      .semantics { contentDescription = description },
    contentAlignment = Alignment.Center,
  ) {
    Icon(painterResource(icon), contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
  }
}

/** 圖示 + 下方小字 */
@Composable
fun LabeledIcon(
  @DrawableRes icon: Int,
  label: String,
  onClick: () -> Unit,
  bg: Color = C.Glass,
  tint: Color = C.Text,
  size: Dp = 44.dp,
  showLabel: Boolean = true,
  onLongClick: (() -> Unit)? = null,
) {
  Column(
    Modifier.combinedClickable(role = Role.Button, onClick = onClick, onLongClick = onLongClick).semantics { contentDescription = label },
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(3.dp),
  ) {
    Box(Modifier.size(size).clip(CircleShape).background(bg), contentAlignment = Alignment.Center) {
      Icon(painterResource(icon), contentDescription = null, tint = tint, modifier = Modifier.size(21.dp))
    }
    if (showLabel) Text(label, color = C.Text, fontSize = 11.sp, maxLines = 1)
  }
}

/**
 * 一欄 n 個「圖示＋文字」按鈕需要的高度。系統字體放大時文字會變高，
 * 放不下就只顯示圖示（手機橫拿時通常只有 340–410dp 高）。
 */
@Composable
fun labeledColumnHeight(n: Int, gap: Dp, extra: Dp = 0.dp): Dp {
  val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale
  val item = 44.dp + 3.dp + (16f * fontScale).dp
  return item * n + gap * (n - 1) + extra
}

@Composable
fun Pill(
  text: String,
  modifier: Modifier = Modifier,
  bg: Color = C.Glass,
  color: Color = C.Text,
  dot: Color? = null,
  @DrawableRes icon: Int? = null,
  onClick: (() -> Unit)? = null,
) {
  Row(
    modifier
      .height(34.dp)
      .clip(RoundedCornerShape(17.dp))
      .background(bg)
      .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
      .padding(horizontal = 12.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    if (dot != null) Box(Modifier.size(7.dp).clip(CircleShape).background(dot))
    if (icon != null) Icon(painterResource(icon), null, tint = color, modifier = Modifier.size(15.dp))
    Text(text, color = color, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1)
  }
}

@Composable
fun LiveBadge(seconds: Long, retrying: Boolean, connecting: Boolean, modifier: Modifier = Modifier, open: Boolean = false, onClick: () -> Unit) {
  Row(
    modifier.height(34.dp).clip(RoundedCornerShape(17.dp)).background(C.Glass)
      .clickable(role = Role.Button, onClick = onClick)
      .semantics { contentDescription = if (open) "收起音量與平台" else "打開音量與平台" }
      .padding(start = 4.dp, end = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    Box(
      Modifier.height(26.dp).clip(RoundedCornerShape(13.dp))
        .background(if (connecting || retrying) C.Border else C.Red).padding(horizontal = 10.dp),
      contentAlignment = Alignment.Center,
    ) {
      Text(
        when { connecting -> "連線中"; retrying -> "重連中"; else -> "LIVE" },
        color = Color.White, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1,
      )
    }
    Text(formatTime(seconds), color = C.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    Icon(painterResource(R.drawable.ic_chevron_down), null, tint = C.Text, modifier = Modifier.size(14.dp).rotate(if (open) 180f else 0f))
  }
}

fun formatTime(s: Long): String = "%02d:%02d:%02d".format(s / 3600, (s / 60) % 60, s % 60)

/** 分段選擇（720p / 1080p 這類） */
@Composable
fun <T> Segmented(options: List<Pair<T, String>>, selected: T, enabled: Boolean = true, onSelect: (T) -> Unit) {
  Row(Modifier.clip(RoundedCornerShape(10.dp)).background(C.Line).padding(3.dp)) {
    options.forEach { (value, label) ->
      val on = value == selected
      Box(
        Modifier
          .height(34.dp)
          .clip(RoundedCornerShape(8.dp))
          .background(if (on) C.Border else Color.Transparent)
          .clickable(enabled = enabled, role = Role.RadioButton) { onSelect(value) }
          .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
      ) {
        Text(
          label, fontSize = 13.sp,
          color = if (!enabled) C.Border else if (on) C.Text else C.Muted,
          fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
        )
      }
    }
  }
}

@Composable
fun MSwitch(checked: Boolean, onChange: (Boolean) -> Unit, accent: Color = C.Red, enabled: Boolean = true) {
  Switch(
    checked = checked, onCheckedChange = onChange, enabled = enabled,
    colors = SwitchDefaults.colors(
      checkedTrackColor = accent, checkedThumbColor = Color.White, checkedBorderColor = accent,
      uncheckedTrackColor = C.Border, uncheckedThumbColor = Color(0xFFC9CDD3), uncheckedBorderColor = C.Border,
    ),
  )
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
  Text(text, color = C.Muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = modifier.padding(bottom = 8.dp))
}

@Composable
fun Card(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
  Column(modifier.clip(RoundedCornerShape(16.dp)).background(C.Surface).padding(horizontal = 14.dp)) { content() }
}

@Composable
fun Divider() = Box(Modifier.fillMaxWidth().height(1.dp).background(C.Line))

@Composable
fun Field(
  value: String,
  onChange: (String) -> Unit,
  label: String,
  modifier: Modifier = Modifier,
  placeholder: String = "",
  secret: Boolean = false,
  singleLine: Boolean = true,
) {
  OutlinedTextField(
    value = value, onValueChange = onChange, modifier = modifier,
    label = { Text(label) },
    placeholder = { if (placeholder.isNotEmpty()) Text(placeholder, color = C.Border) },
    singleLine = singleLine,
    visualTransformation = if (secret) androidx.compose.ui.text.input.PasswordVisualTransformation() else VisualTransformation.None,
    colors = OutlinedTextFieldDefaults.colors(
      focusedBorderColor = C.Text, unfocusedBorderColor = C.Border,
      focusedLabelColor = C.Text, unfocusedLabelColor = C.Muted,
      focusedTextColor = C.Text, unfocusedTextColor = C.Text, cursorColor = C.Text,
    ),
  )
}

@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, bg: Color = C.Text, fg: Color = C.Bg, enabled: Boolean = true) {
  Box(
    modifier.height(52.dp).clip(RoundedCornerShape(14.dp)).background(if (enabled) bg else C.Border)
      .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
    contentAlignment = Alignment.Center,
  ) { Text(text, color = fg, fontSize = 16.sp, fontWeight = FontWeight.Bold) }
}

@Composable
fun GhostButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
  OutlinedButton(
    onClick = onClick, modifier = modifier,
    border = BorderStroke(1.dp, C.Border),
    colors = ButtonDefaults.outlinedButtonColors(contentColor = C.Text),
    contentPadding = PaddingValues(horizontal = 14.dp),
  ) { Text(text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
}

@Composable
fun HSpace(w: Dp) = Spacer(Modifier.width(w))

@Composable
fun VSpace(h: Dp) = Spacer(Modifier.height(h))

fun Modifier.outline(color: Color, width: Dp, radius: Dp) = this.border(width, color, RoundedCornerShape(radius))

package io.zenithgnss.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.zenithgnss.core.quality.Grade
import io.zenithgnss.core.ubx.Carrier
import io.zenithgnss.core.ubx.Gnss
import io.zenithgnss.core.ubx.NavPvt
import io.zenithgnss.ui.theme.K
import io.zenithgnss.ui.theme.Palette

val Sharp = RoundedCornerShape(3.dp)

/** When true, the next Panel stretches to the height of its slot (see [PairRow] and [Fill]). */
val LocalPanelFill = staticCompositionLocalOf { false }

/** A slot whose Panel fills it. */
@Composable
fun Fill(modifier: Modifier, content: @Composable () -> Unit) {
    Box(modifier) { CompositionLocalProvider(LocalPanelFill provides true) { content() } }
}

/** Two cards side by side with one shared height, so tablet layouts line up row by row. */
@Composable
fun PairRow(left: @Composable () -> Unit, right: @Composable () -> Unit, leftWeight: Float = 1f, rightWeight: Float = 1f) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Fill(Modifier.weight(leftWeight).fillMaxHeight(), left)
        Fill(Modifier.weight(rightWeight).fillMaxHeight(), right)
    }
}

@Composable
fun Panel(
    modifier: Modifier = Modifier,
    title: String? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    pad: Dp = 14.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val p = K.p
    val fill = LocalPanelFill.current
    Column(
        modifier
            .then(if (fill) Modifier.fillMaxHeight() else Modifier)
            .fillMaxWidth()
            .clip(Sharp)
            .background(p.panel)
            .border(1.dp, p.line, Sharp)
            .padding(pad),
    ) {
        if (title != null || trailing != null) {
            Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (title != null) Caps(title, Modifier.weight(1f))
                trailing?.invoke(this)
            }
        }
        // Panels nested inside this one keep their own height.
        CompositionLocalProvider(LocalPanelFill provides false) { content() }
    }
}

/** Small, letter-spaced uppercase label (instrument panel lettering). */
@Composable
fun Caps(text: String, modifier: Modifier = Modifier, color: Color = K.p.dim) {
    Text(text.uppercase(java.util.Locale.ROOT), modifier, style = K.label, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
fun Metric(label: String, value: String, modifier: Modifier = Modifier, unit: String = "", color: Color = K.p.text, style: TextStyle = K.value) {
    Column(modifier) {
        Caps(label)
        Spacer(Modifier.height(3.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, style = style, color = color, maxLines = 1)
            if (unit.isNotEmpty()) Text(" $unit", style = K.small, color = K.p.dim, modifier = Modifier.padding(bottom = 1.dp))
        }
    }
}

@Composable
fun Dot(color: Color, size: Dp = 8.dp) {
    Box(Modifier.size(size).clip(RoundedCornerShape(50)).background(color))
}

@Composable
fun Tag(text: String, color: Color, filled: Boolean = false, modifier: Modifier = Modifier) {
    val p = K.p
    Box(
        modifier
            .clip(Sharp)
            .then(if (filled) Modifier.background(color) else Modifier.border(1.dp, color, Sharp))
            .padding(horizontal = 7.dp, vertical = 3.dp),
    ) {
        Text(text.uppercase(java.util.Locale.ROOT), style = K.label.copy(fontWeight = FontWeight.SemiBold), color = if (filled) (if (p.dark) p.bg else Color.White) else color, maxLines = 1)
    }
}

enum class BtnKind { PRIMARY, OUTLINE, GHOST, DANGER }

@Composable
fun KButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, kind: BtnKind = BtnKind.OUTLINE, enabled: Boolean = true) {
    val p = K.p
    val fg = when (kind) { BtnKind.PRIMARY -> p.onAccent; BtnKind.DANGER -> p.nofix; else -> p.text }
    val bg = if (kind == BtnKind.PRIMARY) p.accent else Color.Transparent
    val border = when (kind) { BtnKind.OUTLINE -> BorderStroke(1.dp, p.line); BtnKind.DANGER -> BorderStroke(1.dp, p.nofix.copy(alpha = .6f)); else -> null }
    Box(
        modifier
            .heightIn(min = 40.dp)
            .clip(Sharp)
            .background(bg)
            .then(if (border != null) Modifier.border(border, Sharp) else Modifier)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = K.small.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.3.sp), color = if (enabled) fg else p.faint, maxLines = 1)
    }
}

/** Segmented selector: single choice, like a rotary switch on an instrument. */
@Composable
fun <T> Segmented(items: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    val p = K.p
    Row(modifier.clip(Sharp).border(1.dp, p.line, Sharp)) {
        items.forEachIndexed { i, it ->
            val on = it == selected
            if (i > 0) Box(Modifier.width(1.dp).height(36.dp).background(p.line))
            Box(
                Modifier
                    .weight(1f)
                    .height(36.dp)
                    .background(if (on) p.panelHi else Color.Transparent)
                    .clickable { onSelect(it) },
                contentAlignment = Alignment.Center,
            ) {
                Text(label(it), style = K.small.copy(fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal), color = if (on) p.text else p.dim, maxLines = 1)
                if (on) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(2.dp).background(p.accent))
            }
        }
    }
}

/** Switch: rectangular slider, orange when on. */
@Composable
fun KSwitch(on: Boolean, onChange: (Boolean) -> Unit, changed: Boolean = false) {
    val p = K.p
    Box(
        Modifier
            .size(width = 42.dp, height = 22.dp)
            .clip(Sharp)
            .background(if (on) p.accent else p.panelHi)
            .border(1.dp, if (changed) p.accent else p.line, Sharp)
            .clickable { onChange(!on) },
    ) {
        Box(
            Modifier
                .padding(3.dp)
                .offset(x = if (on) 20.dp else 0.dp)
                .size(16.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(if (on) p.onAccent else p.dim),
        )
    }
}

@Composable
fun KField(
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String = "",
    number: Boolean = false,
    password: Boolean = false,
    mono: Boolean = false,
    suffix: String = "",
) {
    val p = K.p
    Column(modifier) {
        if (label != null) { Caps(label); Spacer(Modifier.height(4.dp)) }
        BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            textStyle = (if (mono) K.value else K.body).copy(color = p.text),
            cursorBrush = SolidColor(p.accent),
            keyboardOptions = KeyboardOptions(keyboardType = when { number -> KeyboardType.Decimal; password -> KeyboardType.Password; else -> KeyboardType.Text }),
            visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
            modifier = Modifier.fillMaxWidth(),
            decorationBox = { inner ->
                Box(
                    Modifier.fillMaxWidth().heightIn(min = 40.dp).clip(Sharp).background(p.bg).border(1.dp, p.line, Sharp).padding(horizontal = 10.dp, vertical = 8.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (value.isEmpty()) Text(placeholder, style = K.body, color = p.faint)
                    if (suffix.isEmpty()) inner()
                    else Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { inner() }
                        Text(suffix, style = K.small, color = p.dim, maxLines = 1)
                    }
                }
            },
        )
    }
}

@Composable
fun Hairline(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(K.p.line))
}

@Composable
fun Row2(modifier: Modifier = Modifier, gap: Dp = 12.dp, content: @Composable RowScope.() -> Unit) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap), content = content)
}

val ScreenPad = PaddingValues(horizontal = 14.dp, vertical = 12.dp)

fun Palette.gnss(g: Gnss): Color = when (g) {
    Gnss.GPS -> gps; Gnss.GLONASS -> glo; Gnss.GALILEO -> gal; Gnss.BEIDOU -> bds; Gnss.QZSS -> qzss; else -> sbas
}

fun Palette.grade(g: Grade): Color = when (g) { Grade.GOOD -> fixed; Grade.FAIR -> float; Grade.POOR -> nofix; Grade.NONE -> faint }

fun Palette.fixColor(p: NavPvt?): Color = when {
    p == null || p.fixType == 0 || !p.gnssFixOk -> nofix
    p.carrier == Carrier.FIXED -> fixed
    p.carrier == Carrier.FLOAT -> float
    p.diffSoln -> dgnss
    else -> fix3d
}

fun fixLabel(p: NavPvt?): String = when {
    p == null -> "NO DATA"
    p.fixType == 0 || !p.gnssFixOk -> "NO FIX"
    p.carrier == Carrier.FIXED -> "RTK FIXED"
    p.carrier == Carrier.FLOAT -> "RTK FLOAT"
    p.diffSoln -> "DGNSS"
    p.fixType == 1 -> "DR"
    p.fixType == 2 -> "2D"
    p.fixType == 4 -> "GNSS+DR"
    p.fixType == 5 -> "TIME"
    else -> "3D"
}

/** Formats an accuracy value as mm / cm / m depending on scale. */
fun acc(m: Double?): Pair<String, String> = when {
    m == null -> "–" to ""
    m < 0.1 -> "%.1f".format(m * 100) to "cm"
    m < 10 -> "%.2f".format(m) to "m"
    else -> "%.0f".format(m) to "m"
}

fun bytesText(b: Long): String = when {
    b < 1024 -> "$b B"
    b < 1024 * 1024 -> "%.1f kB".format(b / 1024.0)
    else -> "%.2f MB".format(b / 1048576.0)
}

fun dms(deg: Double, lat: Boolean): String {
    val h = if (lat) (if (deg >= 0) "N" else "S") else (if (deg >= 0) "E" else "W")
    val a = Math.abs(deg)
    val d = a.toInt(); val mFull = (a - d) * 60; val m = mFull.toInt(); val s = (mFull - m) * 60
    return "%d°%02d′%08.5f″ %s".format(d, m, s, h)
}

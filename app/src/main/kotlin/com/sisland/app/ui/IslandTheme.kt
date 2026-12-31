package com.sisland.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

internal val Blue @Composable get() = MaterialTheme.colorScheme.primary
internal val Ink @Composable get() = MaterialTheme.colorScheme.onSurface
internal val Muted @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
internal val Fill @Composable get() = MaterialTheme.colorScheme.surfaceVariant
internal val Positive @Composable get() = MaterialTheme.colorScheme.tertiary
internal val Panel = RoundedCornerShape(24.dp)
internal val Inner = RoundedCornerShape(14.dp)

@Composable
internal fun IslandTheme(content: @Composable () -> Unit) {
    val scheme = if (isSystemInDarkTheme()) darkColorScheme(
        background=Color(0xFF0C0C0E), surface=Color(0xFF18181B), surfaceVariant=Color(0xFF252529),
        outlineVariant=Color(0xFF35353B), onSurface=Color(0xFFFAFAFA), onBackground=Color(0xFFFAFAFA),
        onSurfaceVariant=Color(0xFFA1A1AA), secondary=Color(0xFFD4D4D8), primary=Color(0xFFF4F4F5),
        primaryContainer=Color(0xFF2C2C32), tertiary=Color(0xFF34D399), tertiaryContainer=Color(0x2634D399),
        error=Color(0xFFFF6B77), errorContainer=Color(0x26FF6B77), onPrimary=Color(0xFF111113)
    ) else lightColorScheme(
        background=Color(0xFFF3F3F5), surface=Color.White, surfaceVariant=Color(0xFFEEEEF1),
        outlineVariant=Color(0xFFE0E0E5), onSurface=Color(0xFF111113), onBackground=Color(0xFF111113),
        onSurfaceVariant=Color(0xFF5C5D64), secondary=Color(0xFF3F4046), primary=Color(0xFF141416),
        primaryContainer=Color(0xFFEBECEF), tertiary=Color(0xFF147A53), tertiaryContainer=Color(0xFFE6F4EE),
        error=Color(0xFFAF2940), errorContainer=Color(0xFFFFEBEE), onPrimary=Color.White
    )
    MaterialTheme(colorScheme=scheme, content=content)
}

internal enum class Glyph(val path: String) {
    HOME("M3 10 L12 3 L21 10 V20 Q21 21 20 21 H15 V14 H9 V21 H4 Q3 21 3 20 Z"),
    SETTINGS("M3 6 H7 M11 6 H21 M3 12 H14 M18 12 H21 M3 18 H6 M10 18 H21 M7 6 A2 2 0 1 1 11 6 A2 2 0 1 1 7 6 M14 12 A2 2 0 1 1 18 12 A2 2 0 1 1 14 12 M6 18 A2 2 0 1 1 10 18 A2 2 0 1 1 6 18"),
    TARGET("M3 12 A9 9 0 1 1 21 12 A9 9 0 1 1 3 12 M7 12 A5 5 0 1 1 17 12 A5 5 0 1 1 7 12 M12 11.6 V12.4"),
    CHECK("M2.5 12 A9.5 9.5 0 1 1 21.5 12 A9.5 9.5 0 1 1 2.5 12 M8 12 L11 15 L16.5 9"),
    SUN("M7.5 12 A4.5 4.5 0 1 1 16.5 12 A4.5 4.5 0 1 1 7.5 12 M12 2 V4 M12 20 V22 M2 12 H4 M20 12 H22 M5 5 L6.5 6.5 M17.5 17.5 L19 19 M5 19 L6.5 17.5 M17.5 6.5 L19 5"),
    GRID("M3 3 H10 V10 H3 Z M14 3 H21 V10 H14 Z M3 14 H10 V21 H3 Z M14 14 H21 V21 H14 Z"),
    CLOCK("M2.5 12 A9.5 9.5 0 1 1 21.5 12 A9.5 9.5 0 1 1 2.5 12 M12 6 V12 L16 14"),
    BELL("M4 17 Q6 15 6 10 A6 6 0 1 1 18 10 Q18 15 20 17 Z M10 20 Q12 22 14 20 M12 2 V4"),
    LOCK("M7 10 V8 A5 5 0 1 1 17 8 V10 M6 10 H18 Q20 10 20 12 V19 Q20 21 18 21 H6 Q4 21 4 19 V12 Q4 10 6 10 M12 14 V17"),
    NEXT("M9 5 L16 12 L9 19"), DOWN("M5 9 L12 16 L19 9")
}

@Composable
internal fun IconLine(icon: Glyph, color: Color = Ink, size: Dp = 20.dp, modifier: Modifier = Modifier) {
    val path = remember(icon) { PathParser().parsePathString(icon.path).toPath() }
    Canvas(modifier.size(size)) {
        scale(this.size.minDimension/24f,pivot=Offset.Zero) {
            drawPath(path,color,style=Stroke(1.85f,cap=StrokeCap.Round,join=StrokeJoin.Round))
        }
    }
}

internal fun Modifier.semanticsLabel(label: String) = semantics { contentDescription = label }

@Composable
internal fun Sheet(gap: Dp = 10.dp, padding: Dp = 20.dp, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(Panel).background(MaterialTheme.colorScheme.surface).padding(padding),
        verticalArrangement=Arrangement.spacedBy(gap),content=content)
}

@Composable
internal fun Heading(title: String) = Text(title,fontSize=24.sp,lineHeight=31.sp,
    fontWeight=FontWeight.ExtraBold,letterSpacing=(-.72).sp)

@Composable
internal fun Title(title: String, modifier: Modifier = Modifier) = Text(title,modifier,
    fontSize=17.sp,lineHeight=22.sp,fontWeight=FontWeight.Bold,letterSpacing=(-.34).sp)

@Composable
internal fun Detail(text: String, modifier: Modifier = Modifier) =
    Text(text,modifier,color=Muted,fontSize=13.sp,lineHeight=18.sp)

@Composable
internal fun Tag(text: String, color: Color = Blue, background: Color = MaterialTheme.colorScheme.primaryContainer) {
    Text(text,Modifier.clip(CircleShape).background(background).padding(horizontal=10.dp,vertical=5.dp),
        fontSize=12.sp,lineHeight=15.sp,fontWeight=FontWeight.Bold,color=color)
}

@Composable
internal fun Action(label: String, modifier: Modifier = Modifier, enabled: Boolean = true,
                    danger: Boolean = false, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    TextButton(onClick=onClick, enabled=enabled, modifier=modifier.heightIn(min=42.dp), shape=Inner,
        colors=ButtonDefaults.textButtonColors(containerColor=if (danger) scheme.errorContainer else scheme.primaryContainer,
            contentColor=if (danger) scheme.error else scheme.primary),
        contentPadding=PaddingValues(horizontal=12.dp,vertical=7.dp)) {
        Text(label,fontSize=14.sp,fontWeight=FontWeight.Bold)
    }
}

@Composable
internal fun ToggleTrack(on: Boolean) {
    val offset by animateFloatAsState(if (on) 22f else 0f,spring(.82f,480f),label="스위치")
    val track by animateColorAsState(if (on) Blue else MaterialTheme.colorScheme.outlineVariant,label="배경")
    val thumb = if (on) MaterialTheme.colorScheme.onPrimary else Color.White
    Box(Modifier.size(52.dp,30.dp).background(track,CircleShape).padding(3.dp)) {
        Box(Modifier.offset(x=offset.dp).size(24.dp).background(thumb,CircleShape))
    }
}

@Composable
internal fun OptionSwitch(label: String, checked: Boolean, hint: String? = null, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min=52.dp).toggleable(checked,role=Role.Switch,onValueChange=change)
        .padding(vertical=6.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(label,fontSize=15.sp,lineHeight=21.sp,fontWeight=FontWeight.SemiBold)
            if (hint!=null) Detail(hint)
        }
        ToggleTrack(checked)
    }
}

@Composable
internal fun Accordion(title: String, open: Boolean, change: () -> Unit) {
    val rotation by animateFloatAsState(if (open) 180f else 0f,spring(.8f,420f),label="펼치기")
    Row(Modifier.fillMaxWidth().heightIn(min=48.dp).clickable(role=Role.Button,
        onClickLabel=if (open) "접기" else "펼치기",onClick=change),verticalAlignment=Alignment.CenterVertically) {
        Text(title,Modifier.weight(1f),fontWeight=FontWeight.Bold,fontSize=15.sp)
        IconLine(Glyph.DOWN,Muted,modifier=Modifier.graphicsLayer { rotationZ=rotation })
    }
}

@Composable
internal fun Choices(labels: List<String>, selected: Int, segments: Boolean = false, set: (Int) -> Unit) {
    val row = if (segments) Modifier.fillMaxWidth().clip(Inner).background(MaterialTheme.colorScheme.outlineVariant)
        .padding(4.dp) else Modifier.horizontalScroll(rememberScrollState())
    Row(row.selectableGroup(),horizontalArrangement=Arrangement.spacedBy(if (segments) 2.dp else 8.dp)) {
        labels.forEachIndexed { index, label ->
            val on = index == selected
            val bg = when {
                segments -> if (on) MaterialTheme.colorScheme.surface else Color.Transparent
                on -> Blue
                else -> Fill
            }
            val foreground = if (segments) { if (on) Ink else Muted } else if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.secondary
            Box((if (segments) Modifier.weight(1f) else Modifier).heightIn(min=40.dp)
                .clip(if (segments) RoundedCornerShape(11.dp) else CircleShape).background(bg)
                .selectable(on,role=Role.Tab) { set(index) }.padding(horizontal=if (segments) 2.dp else 14.dp),
                contentAlignment=Alignment.Center) {
                Text(label,color=foreground,fontWeight=FontWeight.Bold,fontSize=13.sp)
            }
        }
    }
}

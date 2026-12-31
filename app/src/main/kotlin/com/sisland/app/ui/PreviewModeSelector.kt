package com.sisland.app.ui

import android.view.HapticFeedbackConstants
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sisland.app.state.Preview
import com.sisland.app.state.PreviewDrag

private val Preview.label: String get() = when (this) {
    Preview.IDLE -> "기본"
    Preview.ACTIVE -> "활동"
    Preview.EXPANDED -> "확장"
}

@Composable
internal fun PreviewModeSelector(selectedMode: Preview, select: (Preview) -> Unit) {
    val view=LocalView.current
    val activeMode by rememberUpdatedState(selectedMode)
    val onSelect by rememberUpdatedState(select)
    var pointerPosition by remember { mutableStateOf<Float?>(null) }
    var titleMode by remember { mutableStateOf(selectedMode) }
    val holding=pointerPosition!=null
    val indicator by animateFloatAsState(pointerPosition ?: selectedMode.ordinal.toFloat(),
        spring(dampingRatio=.82f,stiffness=470f),label="미리보기 선택")
    val surface=Inner

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val slotWidth=maxWidth/Preview.entries.size
        Box(Modifier.fillMaxWidth()) {
            Box(Modifier.fillMaxWidth().offset(y=(-30).dp).height(30.dp)) {
                androidx.compose.animation.AnimatedVisibility(holding,Modifier.graphicsLayer { translationX=indicator*slotWidth.toPx() }
                    .width(slotWidth).fillMaxHeight().clearAndSetSemantics {},
                    enter=fadeIn(tween(120))+scaleIn(tween(150),initialScale=.88f)+slideInVertically(tween(150)) { it/4 },
                    exit=fadeOut(tween(140))+scaleOut(tween(140),targetScale=.92f)) {
                    Box(Modifier.fillMaxSize(),contentAlignment=Alignment.TopCenter) {
                        AnimatedContent(titleMode,transitionSpec={
                            fadeIn(tween(105)) togetherWith fadeOut(tween(95))
                        },label="미리보기 제목") { mode ->
                            Text(mode.label,Modifier.clip(RoundedCornerShape(10.dp)).background(Blue)
                                .padding(horizontal=12.dp,vertical=4.dp),color=MaterialTheme.colorScheme.onPrimary,
                                fontSize=12.sp,fontWeight=FontWeight.SemiBold)
                        }
                    }
                }
            }
            Box(Modifier.fillMaxWidth().height(48.dp).clip(surface).background(MaterialTheme.colorScheme.outlineVariant)
                .pointerInput(view) {
                    awaitEachGesture {
                        val down=awaitFirstDown()
                        val held=withTimeoutOrNull(PreviewDrag.HOLD_MS) {
                            var waiting=true
                            while (waiting) {
                                val event=awaitPointerEvent()
                                val change=event.changes.firstOrNull { it.id==down.id }
                                if (change==null || change.isConsumed || event.changes.size!=1 ||
                                    (change.position-down.position).getDistance()>viewConfiguration.touchSlop) {
                                    waiting=false
                                } else if (!change.pressed) {
                                    change.consume()
                                    onSelect(PreviewDrag.mode(PreviewDrag.position(change.position.x,size.width.toFloat(),activeMode)))
                                    waiting=false
                                }
                            }
                            false
                        } == null
                        if (!held) return@awaitEachGesture
                        fun update(x: Float) {
                            val position=PreviewDrag.position(x,size.width.toFloat(),activeMode)
                            val mode=PreviewDrag.mode(position)
                            if (pointerPosition==null || titleMode!=mode) {
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            }
                            titleMode=mode
                            pointerPosition=position
                        }
                        update(down.position.x)
                        try {
                            val cancelPadding=28.dp.toPx()
                            while (true) {
                                val event=awaitPointerEvent()
                                val change=event.changes.firstOrNull { it.id==down.id } ?: break
                                if (change.isConsumed || event.changes.size!=1 ||
                                    change.position.y !in -cancelPadding..(size.height+cancelPadding)) break
                                change.consume()
                                update(change.position.x)
                                if (!change.pressed) {
                                    onSelect(titleMode)
                                    break
                                }
                            }
                        } finally {
                            pointerPosition=null
                        }
                    }
                }) {
                Box(Modifier.width(slotWidth).fillMaxHeight()
                    .graphicsLayer { translationX=indicator*slotWidth.toPx() }
                    .padding(4.dp).clip(RoundedCornerShape(11.dp)).background(MaterialTheme.colorScheme.surface))
                Row(Modifier.fillMaxSize().selectableGroup()) {
                    Preview.entries.forEach { mode ->
                        val highlighted=mode==(if (holding) titleMode else selectedMode)
                        Box(Modifier.weight(1f).fillMaxHeight()
                            .semantics(mergeDescendants=true) {
                                role=Role.Tab
                                selected=mode==selectedMode
                                onClick { onSelect(mode); true }
                            }
                            .onKeyEvent {
                                if (it.type==KeyEventType.KeyUp &&
                                    (it.key==Key.Enter || it.key==Key.Spacebar || it.key==Key.DirectionCenter)) {
                                    onSelect(mode)
                                    true
                                } else false
                            }
                            .focusable(),contentAlignment=Alignment.Center) {
                            Text(mode.label,color=if (highlighted) Ink else Muted,
                                fontWeight=if (highlighted) FontWeight.Bold else FontWeight.Medium,fontSize=14.sp)
                        }
                    }
                }
            }
        }
    }
}

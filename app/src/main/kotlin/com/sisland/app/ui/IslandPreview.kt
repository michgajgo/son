package com.sisland.app.ui

import android.os.Build
import android.os.SystemClock
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.sisland.app.activity.*
import com.sisland.app.geometry.Box as Bounds
import com.sisland.app.geometry.Frame
import com.sisland.app.geometry.Measurement
import com.sisland.app.geometry.PillBoundsCalculator
import com.sisland.app.geometry.Screen
import com.sisland.app.overlay.*
import com.sisland.app.state.*
import kotlin.math.roundToInt

private enum class Sample(val label: String) { IDLE("대기"), TIMER("타이머"), MUSIC("음악"), CALL("통화"), TORCH("손전등"), EXPANDED("확장") }

// Only the in-app illustration can fall back to a sample screen. Never publish it to the service.
private val sampleDisplay = Measurement(Screen(1179,2556,480,0,-1),Bounds(560,55,619,114),140)

@Composable
internal fun PreviewCard(s: IslandState) {
    val measurement = s.measurement?.takeIf { it.screen.portrait && it.hole != null } ?: sampleDisplay
    var mode by rememberSaveable { mutableStateOf(Sample.IDLE) }
    var detail by rememberSaveable { mutableStateOf(false) }
    var strength by rememberSaveable { mutableIntStateOf(3) }
    var muted by rememberSaveable { mutableStateOf(false) }
    var index by rememberSaveable { mutableIntStateOf(0) }
    var track by remember {
        mutableStateOf(Track("Midnight Drive",true,null,222000,84000,SystemClock.elapsedRealtime()))
    }
    val call = remember { ClockReading(SystemClock.elapsedRealtime()-84000L,false) }
    var timer by remember(mode) { mutableStateOf(ClockReading(SystemClock.elapsedRealtime()+414000L,true)) }
    val torch = TorchState(true,true,strength,5)
    val item = when (mode) {
        Sample.IDLE -> null
        Sample.TIMER -> LiveItem("demo-timer",Kind.TIMER,0,face=Face.TIMER,clock=timer,durationSec=414L,
            controls=setOf(if (timer.paused) Control.RESUME else Control.PAUSE,Control.CANCEL,Control.OPEN))
        Sample.CALL -> LiveItem("demo-call",Kind.CALL,0,face=Face.CALL,clock=call,
            controls=setOf(Control.END,Control.SPEAKER))
        Sample.TORCH -> LiveItem(TorchState.KEY,Kind.PROGRESS,0,face=Face.TORCH,torch=torch)
        else -> previewMusic.copy(track=track,controls=setOf(Control.PREVIOUS,Control.NEXT,Control.SEEK,
            if (track.playing) Control.PAUSE else Control.PLAY))
    }
    val expanded = mode==Sample.EXPANDED || detail
    fun select(next: Sample) { mode=next; detail=false }
    fun expand(open: Boolean) {
        when (mode) {
            Sample.CALL, Sample.TORCH, Sample.TIMER -> detail=open
            else -> select(if (open) Sample.EXPANDED else Sample.MUSIC)
        }
    }
    // These callbacks have no access to real apps, camera, calls or transport controls.
    val actions = Interactions({ _, command, value ->
        val now = SystemClock.elapsedRealtime()
        when (command) {
            Control.OPEN -> expand(!expanded)
            Control.CANCEL, Control.END -> select(Sample.IDLE)
            Control.SPEAKER -> muted=!muted
            Control.SEEK -> if (mode==Sample.TORCH) strength=torch.level(value.toInt())
                else track=Track(track.title,track.playing,null,track.duration,value,now)
            Control.PLAY,Control.PAUSE,Control.RESUME -> if (mode==Sample.TIMER) {
                timer=LiveClock.preserve(timer,true,command==Control.PAUSE,now) ?: timer
            } else track=Track(track.title,command==Control.PLAY,null,track.duration,track.positionAt(now),now)
            Control.NEXT,Control.PREVIOUS -> {
                val names=listOf("Midnight Drive","Blue Hour","Sunlit")
                index=Math.floorMod(index+if (command==Control.NEXT) 1 else -1,names.size)
                track=Track(names[index],true,null,222000,0,now)
            }
            else -> Unit
        }
        true
    },{ expand(it!=null) },{ select(Sample.IDLE) })
    val state = IslandState(measurement=measurement,calibration=s.calibration,userEnabled=true,
        options=s.options.copy(spectrum=false,torchShortcut=false),torch=torch,
        queue=ActivityQueue(listOfNotNull(item),expanded=item?.key?.takeIf { expanded }))
    val scene = buildScene(requireNotNull(PillBoundsCalculator.calculate(measurement,s.calibration,s.options.preset.scale,s.options.preset.widthScale)),
        measurement,state)
    val dark = when (s.options.ink) {
        StatusInk.AUTO -> isSystemInDarkTheme()
        StatusInk.WHITE -> true
        StatusInk.BLACK -> false
    }
    val text = if (dark) Color.White else Color(0xFF111113)
    val bg = if (dark) Color(0xFF0B0B0D) else Color(0xFFE9E9EC)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(bg)
        .padding(vertical=14.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Stage(scene,measurement,actions,Modifier.then(if (item==null) Modifier.clickable(
            role=Role.Button,onClickLabel="음악 미리보기 열기") { select(Sample.MUSIC) } else Modifier))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup().padding(horizontal=14.dp),
            horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            Sample.entries.forEach { option ->
                val on = mode==option
                val highlight=if (on) Color.White else Color.White.copy(alpha=if (dark) .16f else .8f)
                val shade=if (on) Color(0xFFE4E4E7) else text.copy(alpha=if (dark) .06f else .05f)
                Box(Modifier.clip(CircleShape).background(Brush.verticalGradient(listOf(highlight,shade)))
                    .selectable(on,role=Role.Tab) { select(option) }.heightIn(min=48.dp).padding(horizontal=12.dp),
                    contentAlignment=Alignment.Center) {
                    Text(option.label,color=if (on) Color(0xFF111214) else text.copy(.78f),
                        fontSize=12.sp,lineHeight=16.sp,fontWeight=FontWeight.SemiBold)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal=16.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            val hint = when {
                expanded && mode==Sample.CALL -> if (muted) "스피커 꺼짐 · 미리보기" else "스피커 켜짐 · 미리보기"
                expanded -> "빈 곳을 탭하면 접혀요."
                mode==Sample.IDLE && s.options.transparent -> "활동이 없으면 알약을 숨겨요."
                mode==Sample.IDLE -> "알약을 탭하면 음악이 보여요."
                else -> "알약을 탭하면 펼쳐져요."
            }
            Text(hint,Modifier.weight(1f),color=text.copy(.67f),fontSize=11.sp,lineHeight=16.sp)
            Text(s.options.preset.title,color=text.copy(.67f),fontSize=11.sp,lineHeight=16.sp)
        }
    }
}

@Composable
internal fun MotionPreview(s: IslandState) {
    val measurement=s.measurement?.takeIf { it.screen.portrait && it.hole!=null } ?: sampleDisplay
    val base=PillBoundsCalculator.calculate(measurement,s.calibration,s.options.preset.scale,s.options.preset.widthScale) ?: return
    var open by remember { mutableStateOf(false) }
    val scene=buildScene(base,measurement,s.copy(preview=null,keyguard=false,pulse=null,
        options=s.options.copy(transparent=true,cleanStatus=false,torchShortcut=false,spectrum=false),
        queue=ActivityQueue(if (open) listOf(previewMusic) else emptyList())))
    Stage(scene,measurement,Interactions({ _,_,_ -> false },{},{}),
        Modifier.height(66.dp).clip(Panel).background(Color(0xFF252528)),guides=true,retractGuide=true)
    Action(if (open) "수축 보기" else "펼치기 보기") { open=!open }
}

@Composable
internal fun CalibrationStage(scene: Scene, measurement: Measurement, height: Dp) {
    val shape = scene.morph.target.main.box
    Column(Modifier.fillMaxWidth().clip(Panel).background(Brush.verticalGradient(
        listOf(Color(0xFF1C1C1F),Color(0xFF0E0E10)))).padding(vertical=8.dp),
        horizontalAlignment=Alignment.CenterHorizontally) {
        Stage(scene,measurement,Interactions({ _,_,_ -> false },{},{}),Modifier.height(height),guides=true)
        Text("${shape.width} × ${shape.height}px  ·  상단 ${shape.top}px",color=Color.White.copy(.75f),
            fontSize=12.sp,lineHeight=16.sp,fontWeight=FontWeight.SemiBold)
    }
}

/** Measure children in actual display pixels and scale the whole scene, including pointer coordinates. */
@Composable
private fun Stage(scene: Scene, measurement: Measurement, actions: Interactions, modifier: Modifier,
                  guides: Boolean = false, retractGuide: Boolean = false) {
    val screen=measurement.screen
    val hole=requireNotNull(measurement.hole)
    val window=scene.surfaceBounds
    val context=LocalContext.current
    var frame by remember(measurement) { mutableStateOf(scene.morph.target) }
    val outline=remember { android.graphics.Path() }
    val density=remember(screen.density) { Density(screen.density/160f) }
    Layout(modifier=modifier.fillMaxWidth().clipToBounds(),content={
        CompositionLocalProvider(LocalDensity provides density) {
            Box(Modifier.fillMaxSize()) {
                if (guides) Canvas(Modifier.fillMaxSize()) {
                    val step=20.dp.toPx()
                    val grid=Color.White.copy(.055f)
                    val guide=Color.White.copy(.34f)
                    var x=0f
                    while (x<size.width) { drawLine(grid,Offset(x,0f),Offset(x,size.height),1.dp.toPx()); x+=step }
                    var y=0f
                    while (y<size.height) { drawLine(grid,Offset(0f,y),Offset(size.width,y),1.dp.toPx()); y+=step }
                    drawLine(guide,Offset(hole.centerX,0f),Offset(hole.centerX,size.height),1.dp.toPx())
                    drawLine(guide,Offset(0f,hole.centerY),Offset(size.width,hole.centerY),1.dp.toPx())
                }
                if (!guides && Build.VERSION.SDK_INT>=31) {
                    StatusBarOverlay(context,screen,measurement.statusHeight,measurement.statusInset,hole,
                        scene.options,emptyList()) {
                        frame
                    }
                }
                IslandRenderer(scene,window,actions) { drawn,_ -> frame=drawn }
                Canvas(Modifier.fillMaxSize()) {
                    if (guides && !retractGuide) {
                        outline.outline(frame,window)
                        drawPath(outline.asComposePath(),Color.White.copy(.82f),style=Stroke(1.5.dp.toPx()))
                    }
                    val center=Offset(hole.centerX,hole.centerY)
                    val radius=minOf(hole.width,hole.height)/2f
                    drawCircle(Color.Black,radius,center)
                    drawCircle(Brush.radialGradient(listOf(Color(0xFF3F3F46),Color(0xFF18181B),Color(0xFF030305)),
                        center-Offset(radius*.19f,radius*.22f),radius*.78f),radius*.7f,center)
                    if (retractGuide) {
                        val end=scene.morph.endLens
                        drawCircle(Color.White.copy(.78f),radius+2.dp.toPx(),Offset(end.centerX,end.centerY),style=Stroke(1.dp.toPx()))
                    }
                }
            }
        }
    }) { children,constraints ->
        val child=children.single().measure(Constraints.fixed(window.width,window.height))
        val width=constraints.maxWidth
        val box=frame.main.box
        val fit=width.toFloat()/window.width
        val height=constraints.constrainHeight((box.bottom*fit+8.dp.toPx()).roundToInt()
            .coerceIn(48.dp.roundToPx(),260.dp.roundToPx()))
        val scale=minOf(fit,(height-10f).coerceAtLeast(1f)/box.height)
        val shift=if (guides) {
            val center=if (box.height>screen.px(80)) box.centerY else hole.centerY
            (height/2f-center*scale).coerceAtLeast(4f-box.top*scale).coerceAtMost(height-4f-box.bottom*scale)
        } else minOf(0f,height-box.bottom*scale)
        layout(width,height) {
            child.placeWithLayer(0,0) {
                transformOrigin=TransformOrigin(0f,0f)
                scaleX=scale
                scaleY=scale
                translationX=(width-window.width*scale)/2f
                translationY=shift
            }
        }
    }
}

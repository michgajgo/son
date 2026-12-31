package com.sisland.app.ui

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.sisland.app.state.dockLane
import com.sisland.app.state.nudgeDirection

/** Records our own Compose draw commands, not the device screen or any other app. */
internal class DockBackdrop(val layer: GraphicsLayer) {
    var origin by mutableStateOf(Offset.Zero)
    fun modifier() = Modifier.onGloballyPositioned { origin=it.positionInRoot() }.drawWithContent {
        val content = this
        layer.record { content.drawContent() }
        drawLayer(layer)
    }
}

@RequiresApi(31)
private object DockBlur {
    fun effect() = android.graphics.RenderEffect.createBlurEffect(8f,8f,android.graphics.Shader.TileMode.CLAMP).asComposeRenderEffect()
}

@RequiresApi(33)
private object DockRefraction {
    private const val AGSL = """
        uniform shader source;
        uniform float2 bounds;
        uniform float focus;
        uniform float pull;
        half4 main(float2 p) {
            float2 halfSize = bounds * .5;
            float radius = halfSize.y;
            float2 q = p - halfSize;
            float2 radial = float2(q.x - clamp(q.x, radius - halfSize.x, halfSize.x - radius), q.y);
            float distanceToCenter = length(radial);
            float2 normal = radial / max(distanceToCenter, 1.0);
            float edge = smoothstep(radius * .60, radius, distanceToCenter);
            float2 lensCenter = float2(focus * bounds.x, halfSize.y);
            float2 local = p - lensCenter;
            float bulge = pull * (1.0 - smoothstep(0.0, bounds.y, length(local)));
            float2 sampleAt = p - normal * edge * min(11.0, radius * .24) - local * bulge * .13;
            half4 base = source.eval(sampleAt);
            half red = source.eval(sampleAt + normal * edge * .95).r;
            half blue = source.eval(sampleAt - normal * edge * .95).b;
            return half4(red, base.g, blue, base.a);
        }
    """
    fun create(): (Float,Float,Float,Float) -> RenderEffect {
        val shader=android.graphics.RuntimeShader(AGSL)
        val blur=android.graphics.RenderEffect.createBlurEffect(3f,3f,android.graphics.Shader.TileMode.CLAMP)
        var previous: List<Float>? = null
        var effect: RenderEffect? = null
        return { w,h,focus,pull ->
            val uniforms = listOf(w,h,focus,pull)
            if (uniforms != previous || effect == null) {
                shader.setFloatUniform("bounds",w,h); shader.setFloatUniform("focus",focus); shader.setFloatUniform("pull",pull)
                effect=android.graphics.RenderEffect.createChainEffect(
                    android.graphics.RenderEffect.createRuntimeShaderEffect(shader,"source"),blur).asComposeRenderEffect()
                previous=uniforms
            }
            checkNotNull(effect)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun GlassDock(page: Page, backdrop: DockBackdrop, go: (Page) -> Unit, modifier: Modifier = Modifier) {
    val entries=remember { Page.entries.filter { it!=Page.APPS } }
    val selected=entries.indexOf(if (page==Page.APPS) Page.OPTIONS else page).coerceAtLeast(0)
    val navigate by rememberUpdatedState(go)
    var pointer by remember { mutableStateOf<Float?>(null) }
    var position by remember { mutableStateOf(Offset.Zero) }
    val focus by animateFloatAsState(pointer ?: (selected+.5f)/entries.size,spring(.77f,480f),label="유리 독 위치")
    val stretch by animateFloatAsState(if (pointer!=null) 1f else 0f,spring(.64f,430f),label="독 물방울")
    val pressedIndex=pointer?.let { dockLane(it,entries.size) }
    val base=MaterialTheme.colorScheme.surface
    val blue=Blue
    val ink=Ink
    val dark=base.luminance()<.25f
    val refract=remember { if (Build.VERSION.SDK_INT>=33) runCatching { DockRefraction.create() }.getOrNull() else null }
    val blur=remember { if (Build.VERSION.SDK_INT>=31) runCatching { DockBlur.effect() }.getOrNull() else null }
    Box(modifier.widthIn(max=440.dp).fillMaxWidth().heightIn(min=66.dp)
        .shadow(9.dp,CircleShape).clip(CircleShape).onGloballyPositioned { position=it.positionInRoot() }
        .pointerInput(Unit) {
            fun track(x: Float) { pointer=(x/size.width.coerceAtLeast(1)).coerceIn(0f,1f) }
            detectDragGesturesAfterLongPress(onDragStart={track(it.x)},onDragEnd={
                val choice=pointer;pointer=null
                if (choice!=null) navigate(entries[dockLane(choice,entries.size)])
            },onDragCancel={pointer=null}) { change,_ -> change.consume();track(change.position.x) }
        }) {
        if (blur!=null || refract!=null) Canvas(Modifier.matchParentSize().graphicsLayer {
            renderEffect = if (size.width>0f && size.height>0f)
                runCatching { refract?.invoke(size.width,size.height,focus,stretch) }.getOrNull() ?: blur else null
        }) {
            val source=backdrop.origin-position
            translate(source.x,source.y) { drawLayer(backdrop.layer) }
        }
        Canvas(Modifier.matchParentSize()) {
            val radius=size.height/2f
            val round=CornerRadius(radius)
            val light=if (dark) Color(0xFFB4D8FF) else Color.White
            val tint=if (blur!=null || refract!=null) (if(dark) .68f else .48f) else .91f
            drawRoundRect(base.copy(alpha=tint),cornerRadius=round)
            drawRoundRect(Brush.radialGradient(listOf(light.copy(alpha=if(dark) .18f else .76f),Color.Transparent),
                Offset(size.width*focus,0f),size.width*.57f),cornerRadius=round)
            drawRoundRect(Brush.verticalGradient(listOf(light.copy(alpha=.83f),Color.Transparent,blue.copy(alpha=.23f))),
                cornerRadius=round,style=Stroke(1.dp.toPx()))
            val margin=5.dp.toPx()
            val step=(size.width-2*margin)/entries.size
            val w=step*(1f+.16f*stretch)
            val left=(margin+(size.width-2*margin)*focus-w*.5f).coerceIn(2f,(size.width-w-2f).coerceAtLeast(2f))
            val top=margin*(1f-.38f*stretch)
            val bubble=androidx.compose.ui.geometry.Size(w,size.height-2*top)
            val surface=Offset(left,top)
            val rounding=CornerRadius(bubble.height/2)
            drawRoundRect(Brush.verticalGradient(listOf(light.copy(alpha=if(dark) .40f else .83f),blue.copy(alpha=.15f))),
                topLeft=surface,size=bubble,cornerRadius=rounding)
            drawRoundRect(light.copy(alpha=.44f),topLeft=surface,size=bubble,cornerRadius=rounding,style=Stroke(1.dp.toPx()))
        }
        Row(Modifier.fillMaxWidth().padding(5.dp).selectableGroup()) {
            entries.forEachIndexed { index,item ->
                val color=if (index==(pressedIndex ?: selected)) blue else ink
                val scale by animateFloatAsState(if (pressedIndex==index) 1.13f else 1f,spring(.65f,420f),label="탭 탄성")
                Column(Modifier.weight(1f).heightIn(min=56.dp).clip(CircleShape)
                    .selectable(index==selected,role=Role.Tab) { go(item) }.padding(vertical=3.dp),
                    verticalArrangement=Arrangement.spacedBy(2.dp,Alignment.CenterVertically),horizontalAlignment=Alignment.CenterHorizontally) {
                    IconLine(item.icon,color,modifier=Modifier.graphicsLayer { scaleX=scale;scaleY=scale })
                    Text(item.label,color=color,fontSize=12.sp,fontWeight=FontWeight.Bold,lineHeight=15.sp)
                }
            }
        }
    }
}

@Composable
internal fun GlassToggle(checked: Boolean, onChange: (Boolean)->Unit) {
    val active by rememberUpdatedState(checked)
    val callback by rememberUpdatedState(onChange)
    var drag by remember { mutableStateOf<Float?>(null) }
    val offset by animateFloatAsState(drag ?: if (checked) 1f else 0f,spring(.65f,375f),label="스위치 물방울")
    val stretch by animateFloatAsState(if (drag!=null) 1.21f else 1f,spring(.62f,420f),label="스위치 탄성")
    val track=if (checked) Color(0xFF216DDC) else MaterialTheme.colorScheme.outlineVariant
    Box(Modifier.size(60.dp,48.dp).clip(CircleShape).semanticsLabel("S 아일랜드 사용")
        .toggleable(checked,role=Role.Switch,onValueChange=onChange)
        .pointerInput(Unit) {
            var distance=0f
            detectHorizontalDragGestures(onDragStart={distance=0f;drag=if(active) 1f else 0f},
                onDragEnd={if (kotlin.math.abs(distance)>8.dp.toPx()) callback(distance>0);drag=null},
                onDragCancel={drag=null}) { change,dx ->
                change.consume();distance+=dx;drag=((if(active) 1f else 0f)+distance/28.dp.toPx()).coerceIn(0f,1f)
            }
        },contentAlignment=Alignment.Center) {
        Canvas(Modifier.size(56.dp,32.dp)) {
            drawRoundRect(track,cornerRadius=CornerRadius(size.height/2))
            drawRoundRect(Brush.verticalGradient(listOf(Color.White.copy(alpha=.4f),Color.Transparent)),
                cornerRadius=CornerRadius(size.height/2),style=Stroke(1.dp.toPx()))
            val w=26.dp.toPx()*stretch; val h=26.dp.toPx(); val gap=3.dp.toPx()
            val center=gap+h/2f+(size.width-2*gap-h)*offset.coerceIn(0f,1f)
            val left=(center-w/2).coerceIn(1f,size.width-w-1f)
            val rect=androidx.compose.ui.geometry.Size(w,h)
            drawRoundRect(Color.Black.copy(alpha=.18f),Offset(left,gap+1.dp.toPx()),rect,CornerRadius(h/2))
            drawRoundRect(Brush.verticalGradient(listOf(Color.White,Color(0xFFD8E8FF))),Offset(left,gap),rect,CornerRadius(h/2))
        }
    }
}

@Composable
internal fun GlassDirectionPad(nudge: (Int,Int)->Unit) {
    val move by rememberUpdatedState(nudge)
    val tint=MaterialTheme.colorScheme.primaryContainer
    val ink=Blue
    val rim=MaterialTheme.colorScheme.surface
    var tapped by remember { mutableStateOf<Pair<Int,Int>?>(null) }
    LaunchedEffect(tapped) { if (tapped!=null) { kotlinx.coroutines.delay(180);tapped=null } }
    Column(Modifier.clip(Panel).background(Brush.linearGradient(listOf(rim,tint)))
        .pointerInput(Unit) {
            var total=Offset.Zero
            detectDragGestures(onDragStart={total=Offset.Zero},onDragEnd={
                val direction=nudgeDirection(total.x,total.y,12.dp.toPx())
                if(direction!=null) { tapped=direction;move(direction.first,direction.second) }
            }) { change,delta -> change.consume();total+=delta }
        }.padding(4.dp),horizontalAlignment=Alignment.CenterHorizontally) {
        @Composable fun key(label: String,arrow: String,dx: Int,dy: Int) {
            val input=remember { MutableInteractionSource() }
            val pressed by input.collectIsPressedAsState()
            val hit=pressed || tapped==(dx to dy)
            val depth by animateFloatAsState(if(hit) 1f else 0f,spring(.66f,460f),label="방향키 눌림")
            IconButton(onClick={tapped=dx to dy;move(dx,dy)},interactionSource=input,
                modifier=Modifier.size(48.dp).semanticsLabel(label).graphicsLayer {
                    scaleX=1f-.12f*depth;scaleY=scaleX
                    rotationX=8f*dy*depth;rotationY=8f*dx*depth
                }) { Text(arrow,color=ink,fontSize=23.sp,fontWeight=FontWeight.Bold) }
        }
        key("위로 1px","↑",0,-1)
        Row { key("왼쪽으로 1px","←",-1,0);Box(Modifier.size(48.dp),contentAlignment=Alignment.Center) {
            Box(Modifier.size(5.dp).background(ink.copy(alpha=.34f),CircleShape))
        };key("오른쪽으로 1px","→",1,0) }
        key("아래로 1px","↓",0,1)
    }
}

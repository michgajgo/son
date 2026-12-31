package com.sisland.app.ui

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.sisland.app.state.dockLane
import com.sisland.app.state.dockTransparencyRange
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
    fun effect(radius: Float) = android.graphics.RenderEffect.createBlurEffect(radius,radius,
        android.graphics.Shader.TileMode.CLAMP).asComposeRenderEffect()
}

private object GlassSpec {
    val bevel = Color(0xFFE4E4E7)
    val blueRim = Color(0xFFA1A1AA)
    val darkRim = Color(0xFF3F3F46)
    val diffuse = 5.dp
    val fallbackBlur = 9.dp
    fun tint(dark: Boolean, transmission: Float) = 1f-transmission * if (dark) .25f else .40f
}

@RequiresApi(33)
private object DockRefraction {
    private const val AGSL = """
        uniform shader source;
        uniform float2 bounds;
        uniform float focus;
        uniform float pull;
        uniform float transmission;
        half4 main(float2 p) {
            float2 halfSize = bounds * .5;
            float radius = halfSize.y;
            float2 q = p - halfSize;
            float2 radial = float2(q.x - clamp(q.x, radius - halfSize.x, halfSize.x - radius), q.y);
            float distanceToCenter = length(radial);
            float2 normal = radial / max(distanceToCenter, 1.0);
            float edge = smoothstep(radius * .57, radius * .99, distanceToCenter);
            float2 lensCenter = float2(focus * bounds.x, halfSize.y);
            float2 local = p - lensCenter;
            float bulge = (.07 + pull * .13) * (1.0 - smoothstep(0.0, bounds.y * 1.2, length(local)));
            float bevel = edge * min(20.0, radius * .30) * transmission;
            float2 sampleAt = p - normal * bevel - local * bulge * transmission;
            half4 base = source.eval(sampleAt);
            float2 fringe = normal * bevel * .17;
            half red = source.eval(sampleAt + fringe).r;
            half blue = source.eval(sampleAt - fringe).b;
            return half4(min(red, base.a), base.g, min(blue, base.a), base.a);
        }
    """
    fun create(blurPx: Float): (Float,Float,Float,Float,Float) -> RenderEffect {
        val shader=android.graphics.RuntimeShader(AGSL)
        val blur=android.graphics.RenderEffect.createBlurEffect(blurPx,blurPx,android.graphics.Shader.TileMode.CLAMP)
        var lastW=0f; var lastH=0f; var lastFocus=-1f; var lastPull=-1f; var lastTransmission=-1f
        var effect: RenderEffect? = null
        return { w,h,focus,pull,transmission ->
            if (w!=lastW || h!=lastH || focus!=lastFocus || pull!=lastPull || transmission!=lastTransmission || effect==null) {
                shader.setFloatUniform("bounds",w,h); shader.setFloatUniform("focus",focus); shader.setFloatUniform("pull",pull)
                shader.setFloatUniform("transmission",transmission)
                effect=android.graphics.RenderEffect.createChainEffect(
                    android.graphics.RenderEffect.createRuntimeShaderEffect(shader,"source"),blur).asComposeRenderEffect()
                lastW=w; lastH=h; lastFocus=focus; lastPull=pull; lastTransmission=transmission
            }
            checkNotNull(effect)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun GlassDock(page: Page, backdrop: DockBackdrop, transparency: Int, opaque: Boolean,
                       go: (Page) -> Unit, modifier: Modifier = Modifier) {
    val entries=remember { Page.entries.filter { it!=Page.APPS } }
    val selected=entries.indexOf(if (page==Page.APPS) Page.OPTIONS else page).coerceAtLeast(0)
    val navigate by rememberUpdatedState(go)
    var pointer by remember { mutableStateOf<Float?>(null) }
    var releasedAt by remember { mutableStateOf<Float?>(null) }
    var position by remember { mutableStateOf(Offset.Zero) }
    val reduce=LocalReduceMotion.current
    val target=(selected+.5f)/entries.size
    val track=remember { Animatable(target) }
    val held=pointer!=null
    LaunchedEffect(target,held,reduce) {
        if (!held) {
            releasedAt?.let { track.snapTo(it); releasedAt=null }
            if (reduce) track.snapTo(target) else track.animateTo(target,spring(.83f,590f))
        }
    }
    fun focus() = (pointer ?: releasedAt ?: track.value).coerceIn(0f,1f)
    val stretch by animateFloatAsState(if (held && !reduce) 1f else 0f,
        if (reduce) snap() else spring(.82f,560f),label="독 물방울")
    val pressedIndex=pointer?.let { dockLane(it,entries.size) }
    val base=MaterialTheme.colorScheme.surface
    val blue=Blue
    val ink=Ink
    val selectedFill=MaterialTheme.colorScheme.primaryContainer
    val dark=base.luminance()<.25f
    val density=LocalDensity.current
    val refract=remember(density,opaque) {
        if (!opaque && Build.VERSION.SDK_INT>=33) runCatching { DockRefraction.create(with(density) { GlassSpec.diffuse.toPx() }) }.getOrNull() else null
    }
    val blur=remember(density,opaque) {
        if (!opaque && Build.VERSION.SDK_INT>=31) runCatching { DockBlur.effect(with(density) { GlassSpec.fallbackBlur.toPx() }) }.getOrNull() else null
    }
    val transmission=transparency.dockTransparencyRange()/100f
    val glass=transmission>0f && (blur!=null || refract!=null)
    Box(modifier.widthIn(max=440.dp).fillMaxWidth().heightIn(min=66.dp)
        .shadow(9.dp,CircleShape).clip(CircleShape).onGloballyPositioned { position=it.positionInRoot() }
        .pointerInput(Unit) {
            fun track(x: Float) { pointer=(x/size.width.coerceAtLeast(1)).coerceIn(0f,1f) }
            detectDragGesturesAfterLongPress(onDragStart={track(it.x)},onDragEnd={
                val choice=pointer; releasedAt=choice; pointer=null
                if (choice!=null) navigate(entries[dockLane(choice,entries.size)])
            },onDragCancel={releasedAt=pointer;pointer=null}) { change,_ -> change.consume();track(change.position.x) }
        }) {
        if (glass) Canvas(Modifier.matchParentSize().graphicsLayer {
            renderEffect = if (size.width>0f && size.height>0f)
                runCatching { refract?.invoke(size.width,size.height,focus(),stretch,transmission) }.getOrNull() ?: blur else null
        }) {
            val source=backdrop.origin-position
            translate(source.x,source.y) { drawLayer(backdrop.layer) }
        }
        Canvas(Modifier.matchParentSize()) {
            val radius=size.height/2f
            val round=CornerRadius(radius)
            val x=size.width*focus()
            val light=if (dark) GlassSpec.bevel else Color.White
            val rim=if (dark) GlassSpec.darkRim else GlassSpec.blueRim
            drawRoundRect(base.copy(alpha=if (glass) GlassSpec.tint(dark,transmission) else 1f),cornerRadius=round)
            if (glass) {
                drawRoundRect(Brush.radialGradient(listOf(light.copy(alpha=(if (dark) .23f else .83f)*transmission),Color.Transparent),
                    Offset(x,-radius*.45f),radius*3.7f),cornerRadius=round)
                drawRoundRect(Brush.verticalGradient(0f to light.copy(alpha=if (dark) .46f else .96f),
                    .40f to rim.copy(alpha=.13f), .76f to Color.Transparent, 1f to rim.copy(alpha=.62f)),
                    cornerRadius=round,style=Stroke(1.5.dp.toPx()))
                val inset=2.dp.toPx()
                if (size.width>2*inset && size.height>2*inset) drawRoundRect(
                    Brush.verticalGradient(listOf(light.copy(alpha=.25f),Color.Transparent,rim.copy(alpha=.28f))),
                    topLeft=Offset(inset,inset),size=Size(size.width-2*inset,size.height-2*inset),
                    cornerRadius=CornerRadius(radius-inset),style=Stroke(.7.dp.toPx()))
            } else drawRoundRect(rim.copy(alpha=.56f),cornerRadius=round,style=Stroke(1.4.dp.toPx()))
            val margin=5.dp.toPx()
            val step=(size.width-2*margin)/entries.size
            val w=step*(1f+.16f*stretch)
            val left=(margin+(size.width-2*margin)*focus()-w*.5f).coerceIn(2f,(size.width-w-2f).coerceAtLeast(2f))
            val top=margin*(1f-.38f*stretch)
            val bubble=Size(w,size.height-2*top)
            val surface=Offset(left,top)
            val rounding=CornerRadius(bubble.height/2)
            drawRoundRect(selectedFill,topLeft=surface,size=bubble,cornerRadius=rounding)
            if (glass) drawRoundRect(Brush.verticalGradient(0f to light.copy(alpha=if (dark) .24f else .84f),
                .38f to Color.Transparent,1f to rim.copy(alpha=.25f),startY=top,endY=top+bubble.height),
                topLeft=surface,size=bubble,cornerRadius=rounding)
            drawRoundRect(if (glass) light.copy(alpha=.50f) else blue.copy(alpha=.53f),
                topLeft=surface,size=bubble,cornerRadius=rounding,style=Stroke(1.dp.toPx()))
        }
        Row(Modifier.fillMaxWidth().padding(5.dp).selectableGroup()) {
            entries.forEachIndexed { index,item ->
                val color=if (index==(pressedIndex ?: selected)) (if (dark) Color.White else blue) else ink
                val scale by animateFloatAsState(if (!reduce && pressedIndex==index) 1.07f else 1f,
                    if (reduce) snap() else spring(.82f,520f),label="탭 탄성")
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
    val track=if (checked) Blue else MaterialTheme.colorScheme.outlineVariant
    val thumbColor=if (checked) MaterialTheme.colorScheme.onPrimary else Color.White
    val thumbTint=if (checked) thumbColor else Color(0xFFE4E4E7)
    Box(Modifier.size(60.dp,48.dp).clip(CircleShape).semanticsLabel("샘손 아일랜드 사용")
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
            drawRoundRect(Brush.verticalGradient(listOf(thumbColor,thumbTint)),Offset(left,gap),rect,CornerRadius(h/2))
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

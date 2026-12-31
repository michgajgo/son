package com.sisland.app.ui

import android.widget.Toast
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.sisland.app.geometry.Calibration
import com.sisland.app.geometry.PillBoundsCalculator
import com.sisland.app.overlay.buildScene
import com.sisland.app.runtime.IslandController
import com.sisland.app.state.*
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun IslandSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>,
                          modifier: Modifier = Modifier, steps: Int = 0, move: (Float)->Unit, finish: ()->Unit) {
    Slider(value=value,onValueChange=move,onValueChangeFinished=finish,valueRange=range,steps=steps,
        modifier=modifier.semanticsLabel(label),
        thumb={ Box(Modifier.size(24.dp).background(Color.White,CircleShape).border(2.dp,Blue,CircleShape)) },
        track={
            val fraction=((value-range.start)/(range.endInclusive-range.start)).coerceIn(0f,1f)
            Box(Modifier.fillMaxWidth().height(6.dp).background(MaterialTheme.colorScheme.outlineVariant,CircleShape)) {
                Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(Blue,CircleShape))
            }
        })
}

@Composable
private fun FineControl(title: String, value: Int, range: IntRange, unit: String, controller: IslandController,
                        update: (Int)->Calibration) {
    val label="$value$unit"
    Row(verticalAlignment=Alignment.CenterVertically) {
        Text(title,Modifier.weight(1f),fontWeight=FontWeight.SemiBold,fontSize=14.sp)
        Tag(label)
    }
    @Composable fun step(delta: Int) {
        val smaller=delta<0
        val shape=RoundedCornerShape(12.dp)
        Box(Modifier.size(40.dp).background(Fill,shape)
            .semanticsLabel(if (smaller) "$title 1 줄이기" else "$title 1 늘리기")
            .clickable(enabled=value+delta in range,role=Role.Button) {
                controller.adjust(update(value+delta))
                controller.save()
            },contentAlignment=Alignment.Center) {
            Text(if (smaller) "−" else "+",fontSize=20.sp,color=if (value+delta in range) Ink else Muted)
        }
    }
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        step(-1)
        IslandSlider(title,value.toFloat(),range.first.toFloat()..range.last.toFloat(),
            Modifier.weight(1f).semantics { stateDescription=label },
            move={ controller.adjust(update(it.roundToInt())) },finish=controller::save)
        step(1)
    }
}

@Composable
internal fun CalibrationScreen(s: IslandState, controller: IslandController, retry: () -> Unit, back: () -> Unit,
                               current: Boolean) {
    val context=LocalContext.current
    val density=LocalDensity.current
    var mode by rememberSaveable { mutableStateOf(Preview.IDLE) }
    var advanced by rememberSaveable { mutableStateOf(false) }
    var useOverlay by rememberSaveable { mutableStateOf(true) }
    var reset by rememberSaveable { mutableStateOf(false) }
    val ready=s.accessibilityReady && s.permissions.accessibility && !s.keyguard && !s.authenticating && (!s.active || s.reason==null)
    val real=ready && useOverlay && current
    LifecycleResumeEffect(controller,real) {
        if (real) controller.previewMode(mode)
        onPauseOrDispose { if (real) controller.previewMode(null) }
    }
    val m=s.measurement
    val c=s.calibration
    val base=m?.let { PillBoundsCalculator.calculate(it,c,s.options.preset.scale,s.options.preset.widthScale) }
    val hole=m?.hole
    if (m==null || base==null || hole==null) {
        ScrollPage {
            Header("크기·위치") { TextButton(onClick=back) { Text("완료") } }
            Sheet {
                Detail("세로 화면에서 카메라 위치를 다시 측정해 주세요.")
                Action("다시 측정",onClick=retry)
            }
        }
        return
    }
    val scene=buildScene(base,m,s.copy(preview=mode,keyguard=false))
    val shape=scene.morph.target.main
    val y=shape.box.top
    val bottom=(m.screen.height-shape.box.height).coerceAtLeast(0)
    val fineLimit=m.screen.px(100).coerceAtMost(bottom)
    var whole by rememberSaveable(mode,m.screen.profile) { mutableStateOf(y>fineLimit) }
    var fineStart by rememberSaveable(mode,m.screen.profile) { mutableIntStateOf(0) }
    var draft by rememberSaveable(mode,m.screen.profile) { mutableStateOf<String?>(null) }
    val start=fineStart.coerceIn(0,bottom-fineLimit)
    val fine=start..start+fineLimit
    val fullRange=whole || y !in fine
    val active=mode==Preview.ACTIVE
    val card=mode==Preview.EXPANDED
    fun moving(top: Int) = when (mode) {
        Preview.IDLE -> c.copy(idleTopPx=top,y=0)
        Preview.ACTIVE -> c.copy(activeTopPx=top,activeY=0)
        Preview.EXPANDED -> c.copy(expandedTopPx=top,top=0)
    }
    @Composable fun control(title: String,value: Int,range: IntRange,unit: String,update: (Int)->Calibration) {
        FineControl(title,value,range,unit,controller,update)
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val height=maxHeight
        val reserve=with(density) { (shape.box.bottom - m.statusInset).coerceAtLeast(0).toDp() }
        val space=if (real && y<m.statusInset+m.screen.px(60)) minOf(reserve,height*.48f) else 0.dp
        val stageHeight=(height*.20f).coerceIn(58.dp,128.dp)
        Column(Modifier.fillMaxSize().padding(top=space)) {
            if (height-space>300.dp) Header("크기·위치") { TextButton(onClick=back) { Text("완료") } }
            PreviewModeSelector(mode) {
                mode=it
                if (real) controller.previewMode(it)
            }
            if (!real && height>230.dp) {
                Spacer(Modifier.height(10.dp))
                CalibrationStage(scene,m,stageHeight)
            }
            ScrollPage {
                Sheet(gap=6.dp) {
                    Title("다이나믹 아일랜드 크기")
                    val styles=listOf(Preset.NORMAL,Preset.PRO17,Preset.PRO18)
                    Choices(styles.map { it.title },styles.indexOf(s.options.preset),segments=true) {
                        controller.options(s.options.copy(preset=styles[it]))
                    }
                    Detail("17 프로는 넓게, 18 프로는 더 좁게 보여요. 참고 영상의 느낌을 적용하며 아래 미세 보정은 유지해요.")
                }
                Sheet(gap=5.dp) {
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Title("자주 쓰는 조정",Modifier.weight(1f))
                        Action("추천값 복원") { reset=true }
                    }
                    if (card) {
                        control("너비 · 좌우 여백",c.margin,0..40,"dp") { c.copy(margin=it) }
                        control("높이",c.cardHeight,120..280,"dp") { c.copy(cardHeight=it) }
                    } else if (active) {
                        control("너비",c.activeWidth,40..260,"%") { c.copy(activeWidth=it) }
                        control("높이 · 기본 36dp",c.activeHeight,40..260,"%") { c.copy(activeHeight=it) }
                    } else {
                        control("너비",c.width,40..260,"%") { c.copy(width=it) }
                        control("높이 · 기본 36dp",c.height,40..260,"%") { c.copy(height=it) }
                    }
                    control("가로 위치 X",c.x,-80..80,"px") { c.copy(x=it) }
                    if (bottom>0) control("세로 위치 Y",y,if (fullRange) 0..bottom else fine,"px",::moving)
                    Row(Modifier.fillMaxWidth().padding(vertical=8.dp),verticalAlignment=Alignment.CenterVertically,
                        horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                        Column(Modifier.weight(1f)) { Title("1px씩 이동"); Detail("방향키를 누르거나 밀어 보세요.") }
                        GlassDirectionPad { dx,dy ->
                            val adjusted=if (dy!=0) moving((y+dy).coerceIn(0,bottom)) else c
                            controller.adjust(adjusted.copy(x=(c.x+dx).coerceIn(-80,80)))
                            controller.save()
                        }
                    }
                    if (card) control("둥글기",c.corner,20..52,"dp") { c.copy(corner=it) }
                    else control("둥글기",c.round,0..100,"%") { c.copy(round=it) }
                }
                Sheet(gap=6.dp) {
                    Title("펀치홀 수축 위치")
                    Detail("검은 알약이 사라지는 지점만 바꿔요. 실제 카메라와 펼쳐진 알약 위치는 그대로예요.")
                    MotionPreview(s)
                    val offset=-Calibration.LENS_ADJUST..Calibration.LENS_ADJUST
                    control("수축 위치 X",c.lensX,offset,"px") { c.copy(lensX=it) }
                    control("수축 위치 Y",c.lensY,offset,"px") { c.copy(lensY=it) }
                    Action("실제 카메라 중심으로 복원",enabled=c.lensX!=0 || c.lensY!=0) {
                        controller.adjust(c.copy(lensX=0,lensY=0)); controller.save()
                    }
                }
                Sheet(gap=6.dp,padding=16.dp) {
                    Accordion(if (advanced) "세부 보정 접기" else "세부 보정 더보기",advanced) { advanced=!advanced }
                    if (advanced) {
                        if (ready) OptionSwitch("실제 위치에서 미리보기",useOverlay) { useOverlay=it }
                        val lensDelta=(shape.box.centerY-hole.centerY).roundToInt()
                        Detail("${shape.box.width} × ${shape.box.height}px · 반경 ${shape.radius.roundToInt()}px · 중심 차이 ${lensDelta}px")
                        Detail(if (shape.manualY) "지정한 높이에 고정돼요." else "카메라에 자동 정렬돼요.")
                        Row(Modifier.horizontalScroll(rememberScrollState())) {
                            TextButton(onClick={
                                if (fullRange) fineStart=(y-fineLimit/2).coerceIn(0,bottom-fineLimit)
                                whole=!fullRange
                            }) { Text(if (fullRange) "정밀 조정" else "전체 화면 범위") }
                            TextButton(onClick={ draft=if (draft==null) y.toString() else null }) {
                                Text(if (draft==null) "숫자 입력" else "취소")
                            }
                            TextButton(onClick={
                                controller.adjust(moving(-1)); controller.save()
                                whole=false; fineStart=0; draft=null
                            }) { Text("자동 정렬") }
                        }
                        draft?.let { text ->
                            val value=text.toIntOrNull()?.takeIf { it in 0..bottom }
                            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                                OutlinedTextField(text,{ input -> if (input.length<=5 && input.all { it in '0'..'9' }) draft=input },
                                    Modifier.weight(1f),label={Text("화면 위에서 0~${bottom}px")},singleLine=true,
                                    keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number),isError=text.isNotEmpty() && value==null)
                                Action("적용",enabled=value!=null) {
                                    if (value!=null) {
                                        controller.adjust(moving(value)); controller.save(); draft=null; whole=false
                                        fineStart=(value-fineLimit/2).coerceIn(0,bottom-fineLimit)
                                    }
                                }
                            }
                        }
                        if (card) {
                            if (c.expandedTopPx<0) control("카드 상단 여백",c.top,0..24,"dp") { c.copy(top=it) }
                        } else {
                            if (!shape.manualY) {
                                control("자동 정렬 최소 여백",c.floatingTopGap,0..20,"dp") { c.copy(floatingTopGap=it) }
                                if (active) control("세로 위치 보정",c.activeY,-80..80,"px") { c.copy(activeY=it) }
                                else control("세로 위치 보정",c.y,-80..80,"px") { c.copy(y=it) }
                            }
                            if (active) control("활동 좌우 여백",c.wings,40..200,"%") { c.copy(wings=it) }
                        }
                        Action("카메라 위치 다시 측정",onClick=retry)
                        Detail("해상도별로 크기와 위치를 저장해요.")
                    }
                }
            }
        }
    }
    if (reset) AlertDialog(onDismissRequest={reset=false},title={Text("추천값으로 복원할까요?")},
         text={Text("현재 해상도의 세 가지 모양과 수축 위치를 되돌리고 추천 크기를 적용해요.")},
        dismissButton={TextButton(onClick={reset=false}) { Text("취소") }},
        confirmButton={TextButton(onClick={
            controller.adjust(Calibration())
            controller.options(s.options.copy(preset=Preset.NORMAL))
            draft=null; whole=false; fineStart=0; reset=false
            Toast.makeText(context,"추천값을 적용했어요.",Toast.LENGTH_SHORT).show()
        }) { Text("복원") }})
}

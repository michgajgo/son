package com.sisland.app.overlay

import android.graphics.Path
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.min

/**
 * Rounded shoulders continue gently out of the straight edges. At the full
 * radius the two curves converge to a circular cap.
 */
internal fun Path.addIslandContour(left: Float, top: Float, right: Float, bottom: Float,
                                  requestedRadius: Float) {
    val shortSide=min(right-left,bottom-top)
    if (shortSide<=0f) return
    val radius=requestedRadius.coerceIn(0f,shortSide/2f)
    if (radius==0f) {
        addRect(left,top,right,bottom,Path.Direction.CW)
        return
    }
    val blend=((1f-2f*radius/shortSide)/.32f).coerceIn(0f,1f)
    val smooth=blend*blend*(3f-2f*blend)
    fun mix(circle: Float, soft: Float) = circle+(soft-circle)*smooth
    val first=mix(.276142f,.29f)
    val secondX=mix(.526142f,.52f)
    val secondY=mix(.111929f,0f)
    val centerX=mix(.707107f,.76f)
    val centerY=1f-centerX
    fun corner(x: Float,y: Float,dx: Float,dy: Float) {
        fun px(u: Float,v: Float) = x+radius*(dx*u-dy*v)
        fun py(u: Float,v: Float) = y+radius*(dy*u+dx*v)
        cubicTo(px(first,0f),py(first,0f),px(secondX,secondY),py(secondX,secondY),
            px(centerX,centerY),py(centerX,centerY))
        cubicTo(px(1f-secondY,1f-secondX),py(1f-secondY,1f-secondX),
            px(1f,1f-first),py(1f,1f-first),px(1f,1f),py(1f,1f))
    }
    moveTo(left+radius,top)
    lineTo(right-radius,top)
    corner(right-radius,top,1f,0f)
    lineTo(right,bottom-radius)
    corner(right,bottom-radius,0f,1f)
    lineTo(left+radius,bottom)
    corner(left+radius,bottom,-1f,0f)
    lineTo(left,top+radius)
    corner(left,top+radius,0f,-1f)
    close()
}

internal fun DrawScope.paintIsland(path: Path,top: Float,height: Float) {
    if (height<=0f) return
    val shape=path.asComposePath()
    drawPath(shape,islandSurface)
    drawPath(shape,Brush.verticalGradient(
        0f to islandEdge.copy(.23f), .45f to islandEdge.copy(.06f), 1f to islandEdge.copy(.13f),
        startY=top,endY=top+height),style=Stroke(1f))
}

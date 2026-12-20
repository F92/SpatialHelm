package space.picoagent.desk

import androidx.compose.foundation.interaction.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.*

// 无动画极速模式：开合、切换、增删与点按均直接到位，避免多窗口持续帧渲染。
class Stage{
    var busy=false
    suspend fun enter(){busy=false}
    suspend fun leave(){}
    fun of(i:Int):Float=1f
    fun seen(i:Int):Float=1f
}
val LocalStage=staticCompositionLocalOf{Stage()}
fun Modifier.piece(s:Stage,i:Int,x:Int=0,y:Int=0,z:Int=0)=this
fun Modifier.arrive(wait:Int=0,out:Boolean=false,y:Int=22)=this
fun Modifier.glide()=this
@Composable fun touch()=remember{MutableInteractionSource()}
fun Modifier.push(s:MutableInteractionSource,deep:Float=.94f)=this
fun Modifier.still(on:Boolean)=if(!on)this else pointerInput(Unit){awaitPointerEventScope{while(true)awaitPointerEvent(PointerEventPass.Initial).changes.forEach{it.consume()}}}

class Held<T>(val id:String,var item:T,var out:Boolean=false)
@Composable fun <T> linger(now:List<T>,id:(T)->String):List<Held<T>> = remember(now){now.map{Held(id(it),it)}}

@Composable fun <T:Any> Come(now:T?,content:@Composable (T,()->Float)->Unit){
    if(now!=null)content(now){1f}
}
@Composable fun Count(n:Int,size:Int,color:Color,heavy:Boolean=true)=Label("$n",size,color,heavy)

class Pill{
    val spots=mutableStateMapOf<Any,Rect>()
    var key by mutableStateOf<Any>(Unit)
}
@Composable fun pill(at:Any):Pill=remember{Pill()}.also{it.key=at}
fun Modifier.slides(p:Pill,color:Color)=drawBehind{
    val r=p.spots[p.key]?:return@drawBehind
    drawRoundRect(color,Offset(r.left,r.top),Size(r.width.coerceAtLeast(0f),r.height),CornerRadius(r.height/2))
}
fun Modifier.spot(p:Pill,key:Any)=onPlaced{val r=it.boundsInParent();if(p.spots[key]!=r)p.spots[key]=r}

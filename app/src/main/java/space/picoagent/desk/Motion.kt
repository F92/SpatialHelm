package space.picoagent.desk

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.*
import androidx.compose.ui.unit.*
import com.pico.spatial.ui.foundation.layout.zOffset
import kotlinx.coroutines.*

// 整套动作只有三条规矩：
// 来的时候带一点弹，走的时候快而安静；
// 位置、大小、颜色变了，就从现在的样子接着动，不跳；
// 大块按次序来，从错开到合上，和标志的两个半圆一样。
object Move{
    fun <T> quick()=spring<T>(.86f,900f)
    fun <T> soft()=spring<T>(.84f,380f)
    fun <T> pop()=spring<T>(.64f,420f)
    fun <T> away()=tween<T>(140,easing=FastOutLinearInEasing)
}

// 一个窗口登场和退场的进度，里面每一块按自己的次序接着来
class Stage{
    val at=Animatable(0f)
    var busy=true
    private var off=false
    suspend fun enter(){off=false;at.animateTo(1f,tween((700*(1-at.value)).toInt().coerceAtLeast(1),easing=LinearEasing));busy=false}
    suspend fun leave(){off=true;at.animateTo(0f,tween((230*at.value).toInt().coerceAtLeast(1),easing=LinearEasing))}
    // 退场时第一块立刻动，后面的紧跟着，越走越快
    private fun step(i:Int)=if(off)((at.value-(5-i).coerceAtLeast(0)*.03f)/(1-.15f)).coerceIn(0f,1f) else ((at.value-i*.075f)/.55f).coerceIn(0f,1f)
    fun of(i:Int):Float{val u=step(i)-1;return if(off)1-u*u else 1+2.2f*u*u*u+1.2f*u*u}
    fun seen(i:Int)=(step(i)*2.2f).coerceIn(0f,1f)
}
val LocalStage=staticCompositionLocalOf{Stage()}
fun Modifier.piece(s:Stage,i:Int,x:Int=0,y:Int=0,z:Int=0)=(if(z==0)this else zOffset{(1-s.of(i))*z.dp.toPx()}).graphicsLayer{
    val v=1-s.of(i)
    translationX=v*x.dp.toPx();translationY=v*y.dp.toPx();alpha=s.seen(i)
    // 影子画在外面，整层变淡会把它切掉
    compositingStrategy=CompositingStrategy.ModulateAlpha
}
// 新来的浮上来，走掉的缩回去
fun Modifier.arrive(wait:Int=0,out:Boolean=false,y:Int=22)=composed{
    val p=remember{Animatable(0f)}
    LaunchedEffect(out){if(out)p.animateTo(0f,Move.away()) else{delay(wait.toLong());p.animateTo(1f,Move.soft())}}
    graphicsLayer{
        val v=p.value
        alpha=v.coerceIn(0f,1f);translationY=(1-v)*y.dp.toPx();scaleX=.92f+.08f*v;scaleY=scaleX
        compositingStrategy=CompositingStrategy.ModulateAlpha
    }
}
// 位置变了就滑过去，不跳
fun Modifier.glide()=composed{
    val scope=rememberCoroutineScope()
    var target by remember{mutableStateOf(IntOffset.Zero)}
    var now by remember{mutableStateOf<Animatable<IntOffset,AnimationVector2D>?>(null)}
    onPlaced{target=it.positionInParent().round()}.offset{
        val a=now?:Animatable(target,IntOffset.VectorConverter).also{now=it}
        if(a.targetValue!=target)scope.launch{a.animateTo(target,Move.soft())}
        a.value-target
    }
}
// 捏下去缩一点，松手弹回来
@Composable fun touch()=remember{MutableInteractionSource()}
fun Modifier.push(s:MutableInteractionSource,deep:Float=.94f)=composed{
    val on by s.collectIsPressedAsState()
    val k by animateFloatAsState(if(on)deep else 1f,if(on)Move.quick() else Move.pop(),label="push")
    graphicsLayer{scaleX=k;scaleY=k}
}
// 正在退场的东西不再接受点击，免得点到已经过去的那个“允许”
fun Modifier.still(on:Boolean)=if(!on)this else pointerInput(Unit){awaitPointerEventScope{while(true)awaitPointerEvent(PointerEventPass.Initial).changes.forEach{it.consume()}}}

// 列表里走掉的，多留一会儿好退场
class Held<T>(val id:String,var item:T,var out:Boolean=false)
private class Keep<T>{var list=listOf<Held<T>>()}
@Composable fun <T> linger(now:List<T>,id:(T)->String):List<Held<T>>{
    val keep=remember{Keep<T>()}
    var tick by remember{mutableIntStateOf(0)}
    tick
    val ids=now.mapTo(HashSet()){id(it)}
    val old=keep.list.associateBy{it.id}
    val next=now.mapTo(ArrayList()){x->old[id(x)]?.takeIf{!it.out}?.also{it.item=x}?:Held(id(x),x)}
    keep.list.forEachIndexed{i,h->if(h.id !in ids)next.add(minOf(i,next.size),if(h.out)h else Held(h.id,h.item,true))}
    keep.list=next
    val gone=next.filter{it.out}.joinToString{it.id}
    LaunchedEffect(gone){if(gone!=""){delay(140);keep.list=keep.list.filter{!it.out};tick++}}
    return next
}
// 单个的东西（菜单、弹窗、提示）：来时弹出来，走时收回去再消失
@Composable fun <T:Any> Come(now:T?,content:@Composable (T,()->Float)->Unit){
    var last by remember{mutableStateOf(now)}
    val p=remember{Animatable(0f)}
    LaunchedEffect(now){if(now!=null){last=now;p.animateTo(1f,Move.soft())} else{p.animateTo(0f,Move.away());last=null}}
    (now?:last)?.let{x->content(x){p.value}}
}
// 数字变大往上翻，变小往下翻
@Composable fun Count(n:Int,size:Int,color:Color,heavy:Boolean=true)=AnimatedContent(n,transitionSpec={
    val up=if(targetState>initialState)1 else -1
    (slideInVertically(Move.soft()){it*up/2}+fadeIn(tween(170))) togetherWith (slideOutVertically(Move.soft()){-it*up/2}+fadeOut(tween(110))) using SizeTransform(false)
},label="count"){Label("$it",size,color,heavy)}
// 换内容：新的从下面顶上来，旧的让开
fun <S> AnimatedContentTransitionScope<S>.roll(up:Int=1,far:Int=3)=
    (slideInVertically(Move.soft()){it*up/far}+fadeIn(tween(220,60))) togetherWith (slideOutVertically(Move.soft()){-it*up/far}+fadeOut(tween(120))) using SizeTransform(false){_,_->Move.soft()}
fun <S> AnimatedContentTransitionScope<S>.turn(to:Int)=
    (slideInHorizontally(Move.soft()){it*to/9}+fadeIn(tween(220,50))) togetherWith (slideOutHorizontally(Move.soft()){-it*to/9}+fadeOut(tween(120))) using SizeTransform(false){_,_->Move.soft()}

// 选中的底色在几个选项之间滑，前沿先走、后沿跟上，中途会拉长一点
class Pill{
    val spots=mutableStateMapOf<Any,Rect>()
    val left=Animatable(0f);val right=Animatable(0f)
    var set by mutableStateOf(false);var row by mutableStateOf(0f to 0f)
}
@Composable fun pill(at:Any):Pill{
    val p=remember{Pill()}
    val to=p.spots[at]
    LaunchedEffect(to){
        if(to==null)return@LaunchedEffect
        p.row=to.top to to.height
        if(!p.set){p.left.snapTo(to.left);p.right.snapTo(to.right);p.set=true}
        else{
            val fast=Move.quick<Float>();val slow=spring<Float>(.9f,300f);val back=to.left<p.left.value
            launch{p.left.animateTo(to.left,if(back)fast else slow)};launch{p.right.animateTo(to.right,if(back)slow else fast)}
        }
    }
    return p
}
fun Modifier.slides(p:Pill,color:Color)=drawBehind{if(p.set)drawRoundRect(color,Offset(p.left.value,p.row.first),Size((p.right.value-p.left.value).coerceAtLeast(0f),p.row.second),CornerRadius(p.row.second/2))}
fun Modifier.spot(p:Pill,key:Any)=onPlaced{val r=it.boundsInParent();if(p.spots[key]!=r)p.spots[key]=r}
// 错半格再弹回来：状态变了、有新通知时，用标志的动作打个招呼
@Composable fun slip(on:Any?,first:Boolean=false):Animatable<Float,AnimationVector1D>{
    val p=remember{Animatable(0f)}
    val was=remember{arrayOf(if(first)Unit else on)}
    LaunchedEffect(on){if(was[0]!=on){was[0]=on;p.animateTo(0f,Move.pop(),30f)}}
    return p
}

package space.picoagent.desk

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import com.pico.spatial.ui.design.TextArea
import com.pico.spatial.ui.design.TextFieldDefaults
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import com.pico.spatial.ui.foundation.material.backgroundMaterial
import com.pico.spatial.ui.platform.Material

// 一套配色：安静的底色、一个主色、一种只表示“在等你”的暖色。都是平色，不用渐变
class Tone(val wash:Color,val line:Color,val ink:Color)
class Skin(val id:String,val name:String,val ink:Color,val muted:Color,val main:Color,val deep:Color,val soft:Color,val wash:Color,val paper:Color,
    val warm:Color,val wait:Color,val onWait:Color,val amber:Color,val review:Color,val dock:Color,val onDock:Color,val dockSub:Color,val disc:Color,val tones:List<Tone>)
val skins=listOf(
    Skin("sky","晴空",Color(0xff1f2b3a),Color(0xff66717f),Color(0xff4478b8),Color(0xff30609c),Color(0xffb6cee9),Color(0xffebf1f8),Color(0xfffdfdfc),
        Color(0xfffffaf6),Color(0xfffae2d4),Color(0xffb95a2a),Color(0xffa8501f),Color(0xffdbe8f6),Color(0xfffdfdfc),Color(0xff1f2b3a),Color(0xff66717f),Color(0xffebf1f8),
        listOf(Tone(Color(0xffe9f1fa),Color(0xffb4cfec),Color(0xff30609c)),Tone(Color(0xffe6f3f1),Color(0xffaed6d0),Color(0xff2c6f68)),Tone(Color(0xfff0edf8),Color(0xffcbc2e6),Color(0xff65539b)))),
    Skin("ink","墨蓝",Color(0xff1d2433),Color(0xff6c6f79),Color(0xff2e426e),Color(0xff24365c),Color(0xffb4c5e0),Color(0xffe9ecf1),Color(0xfffaf8f4),
        Color(0xfffcf3ec),Color(0xffe6a687),Color(0xff4d2211),Color(0xff9c4a27),Color(0xffc9d6e9),Color(0xff2e426e),Color(0xfff8f5ee),Color(0xffc3cfe3),Color(0xfffaf8f4),
        listOf(Tone(Color(0xffe6ebf4),Color(0xffa9bbd9),Color(0xff2e426e)),Tone(Color(0xffe8efe6),Color(0xffb3caae),Color(0xff41633b)),Tone(Color(0xfff3eae3),Color(0xffd9bfad),Color(0xff83492c)))),
    Skin("ice","冰川",Color(0xff17303a),Color(0xff5e737b),Color(0xff2a7a92),Color(0xff1c5f74),Color(0xffabd5e0),Color(0xffe6f2f5),Color(0xfffbfdfd),
        Color(0xfffefaf0),Color(0xfff6dfb4),Color(0xff85560e),Color(0xff8a5a10),Color(0xffcfe7ee),Color(0xffd7ebf1),Color(0xff17303a),Color(0xff4d666f),Color(0xfffbfdfd),
        listOf(Tone(Color(0xffe1f1f5),Color(0xffa3d0dc),Color(0xff1c5f74)),Tone(Color(0xffe8ecf8),Color(0xffb7c3e6),Color(0xff3f559c)),Tone(Color(0xfff6f0df),Color(0xffdfcd9c),Color(0xff7d5f17))))
)
var skin by mutableStateOf(skins[0])
val Ink get()=skin.ink
val Muted get()=skin.muted
val Blue get()=skin.main
val Deep get()=skin.deep
val Sky get()=skin.soft
val Wash get()=skin.wash
val Coral get()=skin.onWait
val Amber get()=skin.amber
val Mint get()=skin.tones[1].ink
val White=Color.White
val Edge get()=skin.ink.copy(alpha=.09f)
val Clear=Color(0x00ffffff)
val Paper get()=skin.paper
val Warm get()=skin.warm

@Composable fun Label(text:String, size:Int=17, color:Color=Ink, heavy:Boolean=false, mod:Modifier=Modifier, lines:Int=1, mono:Boolean=false, center:Boolean=false, cut:((Boolean)->Unit)?=null){
    BasicText(text,mod,style=TextStyle(color=color,fontSize=size.sp,lineHeight=(size*1.42).sp,
        fontWeight=if(heavy)FontWeight.Bold else FontWeight.Medium,
        textAlign=if(center)TextAlign.Center else TextAlign.Start,
        fontFamily=if(mono)FontFamily.Monospace else FontFamily.Default),
        onTextLayout={cut?.invoke(it.hasVisualOverflow)},maxLines=lines,overflow=TextOverflow.Ellipsis)
}

// 影子只算一次就存着，大小一样的共用。按四分之一的清晰度画，反正是糊的
private val shades=android.util.LruCache<List<Int>,ImageBitmap>(72)
private fun shade(w:Float,h:Float,r:RoundRect,blur:Float):ImageBitmap{
    val k=.25f
    val pad=blur*2
    val key=listOf(w.toInt(),h.toInt(),blur.toInt(),r.topLeftCornerRadius.x.toInt(),r.topRightCornerRadius.x.toInt(),r.bottomRightCornerRadius.x.toInt(),r.bottomLeftCornerRadius.x.toInt())
    return shades.get(key)?:android.graphics.Bitmap.createBitmap(((w+pad*2)*k).toInt()+1,((h+pad*2)*k).toInt()+1,android.graphics.Bitmap.Config.ARGB_8888).also{bmp->
        val c=android.graphics.Canvas(bmp);c.scale(k,k);c.translate(pad,pad)
        val paint=android.graphics.Paint(1).apply{color=0x1c1d2b3a;maskFilter=android.graphics.BlurMaskFilter(blur,android.graphics.BlurMaskFilter.Blur.NORMAL)}
        c.drawPath(Path().apply{addRoundRect(r)}.asAndroidPath(),paint)
    }.asImageBitmap().also{shades.put(key,it)}
}
// 每一块都是独立的平色片，只靠很淡的影子和背后分开
fun Modifier.plate(shape:Shape,fill:Color=Paper,shadow:Int=10)=drawWithCache{
    val o=shape.createOutline(size,layoutDirection,this@drawWithCache)
    val round=when(o){is Outline.Rounded->o.roundRect;is Outline.Rectangle->RoundRect(o.rect);is Outline.Generic->RoundRect(o.path.getBounds())}
    val same=o !is Outline.Generic&&round.isSimple
    val path=if(same)null else Path().apply{if(o is Outline.Generic)addPath(o.path) else addRoundRect(round)}
    val blur=shadow.dp.toPx()
    val soft=if(shadow>0&&size.width>=1&&size.height>=1)shade(size.width,size.height,round,blur) else null
    val from=IntOffset(-(blur*2).toInt(),(-blur*2+blur*.35f).toInt())
    onDrawBehind{
        if(soft!=null)drawImage(soft,dstOffset=from,dstSize=IntSize(soft.width*4,soft.height*4),filterQuality=FilterQuality.Low)
        if(path==null)drawRoundRect(fill,cornerRadius=round.topLeftCornerRadius) else drawPath(path,fill)
    }
}
fun Modifier.plate(r:Int,fill:Color=Paper,shadow:Int=10)=plate(RoundedCornerShape(r.dp),fill,shadow)
// 标志里的两个半圆，也是整套界面的造型：左帽和右帽
val CapLeft=RoundedCornerShape(topStart=44.dp,bottomStart=44.dp,topEnd=10.dp,bottomEnd=10.dp)
val CapRight=RoundedCornerShape(topStart=10.dp,bottomStart=10.dp,topEnd=46.dp,bottomEnd=46.dp)
// cut 从 0 到 1：先是一个整圆，再切开错位
@Composable fun Mark(size:Int,one:Color=Blue,two:Color=Sky,cut:()->Float={1f})=Canvas(Modifier.size(size.dp)){
    val u=this.size.minDimension/100
    fun half(x:Float,y:Float,from:Float,c:Color)=drawArc(c,from,180f,true,Offset(x-36*u,y-36*u),Size(72*u,72*u))
    val k=cut()
    half((50-3*k)*u,(50-9*k)*u,90f,one);half((50+3*k)*u,(50+9*k)*u,270f,two)
}
// 放内容的浅底，不描边也不凹陷
fun Modifier.sheet(r:Int=26,color:Color=Wash)=background(color,RoundedCornerShape(r.dp))
// 滚动内容在边缘慢慢淡出，不被硬切一刀
fun Modifier.fade(edge:Int=22,across:Boolean=false,head:Boolean=true,tail:Boolean=true)=if(!head&&!tail)this else graphicsLayer{compositingStrategy=CompositingStrategy.Offscreen}.drawWithContent{
    drawContent()
    val e=edge.dp.toPx()
    val inn=listOf(Clear,White);val out=listOf(White,Clear)
    if(across){
        if(head)drawRect(Brush.horizontalGradient(inn,0f,e),size=Size(e,size.height),blendMode=BlendMode.DstIn)
        if(tail)drawRect(Brush.horizontalGradient(out,size.width-e,size.width),Offset(size.width-e,0f),Size(e,size.height),blendMode=BlendMode.DstIn)
    }else{
        if(head)drawRect(Brush.verticalGradient(inn,0f,e),size=Size(size.width,e),blendMode=BlendMode.DstIn)
        if(tail)drawRect(Brush.verticalGradient(out,size.height-e,size.height),Offset(0f,size.height-e),Size(size.width,e),blendMode=BlendMode.DstIn)
    }
}
fun Modifier.tap(shape:Shape,action:()->Unit)=clip(shape).spatialHoverEffect().clickable(onClick=action)
// 和 push 用同一个 hand，整块跟着手指缩放
fun Modifier.tap(shape:Shape,hand:androidx.compose.foundation.interaction.MutableInteractionSource,action:()->Unit)=clip(shape).spatialHoverEffect().clickable(hand,null,onClick=action)
fun Modifier.tap(r:Int,hand:androidx.compose.foundation.interaction.MutableInteractionSource,action:()->Unit)=tap(RoundedCornerShape(r.dp),hand,action)
fun Modifier.tap(r:Int=22,action:()->Unit)=tap(RoundedCornerShape(r.dp),action)

@Composable fun Glyph(path:String,size:Int=20,color:Color=Ink,width:Float=2f,mod:Modifier=Modifier){
    val shape=remember(path){androidx.core.graphics.PathParser.createPathFromPathData(path)!!.asComposePath()}
    Canvas(mod.size(size.dp)){
        withTransform({scale(this@Canvas.size.width/20,this@Canvas.size.height/20,Offset.Zero)}){
            drawPath(shape,color,style=Stroke(width=width,cap=StrokeCap.Round,join=StrokeJoin.Round))
        }
    }
}
object Icon{
    const val back="M12 4l-6 6 6 6"
    const val close="M5 5l10 10M15 5L5 15"
    const val plus="M10 4v12M4 10h12"
    const val down="M5 7.5l5 5 5-5"
    const val right="M7.500 5l5 5-5 5"
    const val send="M10 16V4M5 9l5-5 5 5"
    const val ok="M4.500 10.500l3.700 3.700 7.300-8"
    const val bell="M10 3.500a4.500 4.500 0 0 0-4.500 4.500c0 4-1.800 5.300-1.800 5.300h12.600s-1.800-1.300-1.800-5.300A4.500 4.500 0 0 0 10 3.500zM8.500 16.300a1.700 1.700 0 0 0 3 0"
    const val settings="M3 6h7M14 6h3M3 14h3M10 14h7M12 4v4M8 12v4"
}
// 手势点得准的最小尺寸：圆钮 56，按钮高 54
@Composable fun Round(icon:String,size:Int=56,fill:Color=Wash,tint:Color=Blue,turn:Float=0f,action:()->Unit){
    val hand=touch()
    val back by animateColorAsState(fill,tween(200),label="fill");val ink by animateColorAsState(tint,tween(200),label="tint")
    val angle by animateFloatAsState(turn,Move.soft(),label="turn")
    Box(Modifier.push(hand,.88f).size(size.dp).drawBehind{drawCircle(back)}.tap(size/2,hand,action),contentAlignment=Alignment.Center){Glyph(icon,(size*.4).toInt(),ink,2f,Modifier.rotate(angle))}
}
// 主按钮是钴蓝实底，次按钮是浅蓝底
@Composable fun Btn(text:String,main:Boolean=false,mod:Modifier=Modifier,enabled:Boolean=true,height:Int=54,action:()->Unit){
    val hand=touch()
    val clear by animateFloatAsState(if(enabled)1f else .45f,tween(200),label="clear")
    Box(mod.push(hand).height(height.dp).graphicsLayer{alpha=clear}
        .plate(CircleShape,if(main)Blue else Wash,0)
        .then(if(enabled)Modifier.tap(height/2,hand,action) else Modifier).padding(horizontal=22.dp),contentAlignment=Alignment.Center){
        Label(text,17,if(main)White else Blue,true)
    }
}
@Composable fun Mini(text:String,color:Color=Blue,enabled:Boolean=true,action:()->Unit){
    val hand=touch()
    Box(Modifier.push(hand).heightIn(min=48.dp).alpha(if(enabled)1f else .45f).then(if(enabled)Modifier.tap(20,hand,action) else Modifier).padding(horizontal=14.dp),contentAlignment=Alignment.Center){Label(text,16,color,true)}
}
@Composable fun Tab(name:String,count:String,on:Boolean,mod:Modifier=Modifier,action:()->Unit){
    Row(mod.height(52.dp).tap(26,action).padding(horizontal=20.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)){
        Label(name,16,if(on)Blue else Muted,true)
        if(count!="")Label(count,14,Muted)
    }
}
@Composable fun Toggle(on:Boolean,flip:()->Unit){
    val track by animateColorAsState(if(on)Blue else Muted.copy(alpha=.4f),tween(200),label="track")
    val x by animateDpAsState(if(on)30.dp else 0.dp,Move.pop(),label="thumb")
    Box(Modifier.size(68.dp,38.dp).background(track,CircleShape).tap(19,flip).padding(4.dp)){
        Box(Modifier.offset(x=x).size(30.dp).background(White,CircleShape))
    }
}
@Composable fun Ring(fraction:Float?,tint:Color=Blue,size:Int=24,track:Color=Blue.copy(alpha=.18f)){
    val start=if(fraction==null){
        val clock=rememberInfiniteTransition(label="running")
        clock.animateFloat(0f,360f,infiniteRepeatable(tween(2400,easing=LinearEasing)),label="arc").value
    } else -90f
    val sweep by animateFloatAsState(360*(fraction?:.28f).coerceIn(0f,1f),spring(.9f,160f),label="progress")
    Canvas(Modifier.size(size.dp).padding((size/8f).dp)){
        val stroke=Stroke(width=size.dp.toPx()/8.5f,cap=StrokeCap.Round)
        drawCircle(track,style=stroke)
        if(sweep>0)drawArc(tint,start,sweep,false,style=stroke)
    }
}
@Composable fun Bang(size:Int=24,tint:Color=Coral)=Canvas(Modifier.size(size.dp)){
    val u=this.size.width/24
    drawLine(tint,Offset(12*u,4*u),Offset(12*u,13.5f*u),3.2f*u,StrokeCap.Round)
    drawCircle(tint,2.1f*u,Offset(12*u,19.6f*u))
}
fun tint(t:Task)=when{t.waiting->skin.wait;t.state=="run"->Blue;t.state=="review"->skin.review;else->Wash}
fun on(t:Task)=when{t.waiting->skin.onWait;t.state=="run"->White;t.state=="review"->Deep;else->Muted}
// 会话的状态写在它的半圆帽里：主色在跑，暖色在等你，浅蓝待验收
@Composable fun State(t:Task,size:Int=30)=when{
    t.waiting->Bang(size,on(t))
    t.state=="run"->if(t.steps.isEmpty())Ring(null,White,size+4,Color(0x40ffffff)) else Column(horizontalAlignment=Alignment.CenterHorizontally){
        Ring(t.done.toFloat()/t.steps.size,White,size+2,Color(0x40ffffff));Label("${t.done}/${t.steps.size}",14,White,true)
    }
    else->Glyph(Icon.ok,size,on(t),2.2f)
}
@Composable fun Field(value:String,hint:String,mod:Modifier,size:Int=17,change:(String)->Unit){
    TextArea(value=value,onValueChange={change(it.take(5000))},modifier=mod.fillMaxWidth(),
        placeholder={Label(hint,size,Muted,lines=3)},textStyle=TextStyle(fontSize=size.sp,lineHeight=(size*1.5).sp,color=Ink),
        colors=TextFieldDefaults.textFieldColors(textColor=Ink,backgroundColor=Clear,focusedColor=Blue.copy(alpha=.06f),placeholderColor=Muted))
}

// 下拉选择：点开后，选项贴着按钮出现在同一块玻璃上
class Menu(val options:List<Pair<String,String>>,val picked:String,val anchor:Rect,val pick:(String)->Unit)
@Composable fun Select(d:Desk,value:String,options:List<Pair<String,String>>,picked:String,mod:Modifier=Modifier,label:String="",wide:Boolean=false,pick:(String)->Unit){
    var box by remember{mutableStateOf(Rect.Zero)}
    val hand=touch()
    Row(mod.onGloballyPositioned{box=it.boundsInRoot()}.push(hand,.97f).height(52.dp).background(Wash,CircleShape)
        .tap(26,hand){d.menu=Menu(options,picked,box,pick)}.padding(start=18.dp,end=14.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
        if(label!="")Label(label,14,Muted)
        Label(value,16,Ink,true,Modifier.weight(1f,wide))
        Glyph(Icon.down,16,Muted)
    }
}
@Composable fun MenuView(d:Desk,m:Menu,p:()->Float={1f})=BoxWithConstraints(Modifier.fillMaxSize().still(d.menu!==m).clickable(remember{androidx.compose.foundation.interaction.MutableInteractionSource()},null){d.menu=null}){
    val density=androidx.compose.ui.platform.LocalDensity.current
    val spot=with(density){DpRect(m.anchor.left.toDp(),m.anchor.top.toDp(),m.anchor.right.toDp(),m.anchor.bottom.toDp())}
    val w=maxOf(spot.right-spot.left,290.dp)
    val h=minOf((m.options.size*58+16).dp,480.dp)
    val x=(spot.right-w).coerceIn(12.dp,maxOf(12.dp,maxWidth-w-12.dp))
    val below=spot.bottom+8.dp+h<maxHeight-12.dp
    val y=(if(below)spot.bottom+8.dp else spot.top-8.dp-h).coerceIn(12.dp,maxOf(12.dp,maxHeight-h-12.dp))
    // 从按钮那一边长出来
    Column(Modifier.offset(x,y).size(w,h).lift(44).graphicsLayer{val v=p();alpha=v.coerceIn(0f,1f);scaleX=.94f+.06f*v;scaleY=.8f+.2f*v;transformOrigin=TransformOrigin(.5f,if(below)0f else 1f);compositingStrategy=CompositingStrategy.ModulateAlpha}.plate(34,shadow=22).verticalScroll(rememberScrollState()).padding(8.dp)){
        m.options.forEachIndexed{i,(id,name)->
            Row(Modifier.arrive(minOf(i,7)*22,y=10).fillMaxWidth().height(58.dp).then(if(id==m.picked)Modifier.background(Wash,RoundedCornerShape(26.dp)) else Modifier)
                .tap(26){d.menu=null;m.pick(id)}.padding(horizontal=18.dp),verticalAlignment=Alignment.CenterVertically){Label(name,17,if(id==m.picked)Blue else Ink,id==m.picked)}
        }
    }
}

data class Category(val name:String,val keys:List<String>,val path:String)
val cats=listOf(
    Category("修 Bug",listOf("fix", "bug", "修复"),"M10 6.200a3.600 3.600 0 0 1 3.600 3.600v2.600a3.600 3.600 0 0 1-7.200 0V9.800A3.600 3.600 0 0 1 10 6.200zM3.200 7.500l3.200 1.800M16.800 7.500l-3.200 1.800M3 13.500h3.600M17 13.500h-3.600M8 6.300L6.600 4M12 6.300L13.400 4"),
    Category("新功能",listOf("feat", "add", "新增"),"M10 4v12M4 10h12"),
    Category("重构",listOf("refactor", "重构"),"M4 8.500A6.300 6.300 0 0 1 15.600 6.500M16 3v3.800h-3.800M16 11.500A6.300 6.300 0 0 1 4.400 13.500M4 17v-3.800h3.800"),
    Category("测试",listOf("test", "测试"),"M7.500 3h5M8.600 3v5l-4 7a1.400 1.400 0 0 0 1.200 2h8.400a1.400 1.400 0 0 0 1.200-2l-4-7V3M6.600 12.500h6.800"),
    Category("调研",listOf("research", "调研"),"M9 4a5 5 0 1 0 0 10 5 5 0 0 0 0-10zM12.700 12.700L17 17"),
    Category("其他",listOf(),"M6 4.500h8a2.500 2.500 0 0 1 2.500 2.500v4a2.500 2.500 0 0 1-2.500 2.500h-3.500L7 16.500v-3H6A2.500 2.500 0 0 1 3.500 11V7A2.500 2.500 0 0 1 6 4.500z")
)
fun category(name:String)=cats.firstOrNull{it.keys.any{key->name.contains(key,true)}}?:cats.last()
@Composable fun Emblem(cat:Category,size:Int)=Box(Modifier.size(size.dp).background(Wash,CircleShape),contentAlignment=Alignment.Center){Glyph(cat.path,(size*.56).toInt(),Blue,1.8f)}

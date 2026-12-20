package space.picoagent.desk

import android.os.Bundle
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.*
import com.pico.spatial.ui.foundation.layout.zOffset
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

// 系统的窗口最矮 180，所以小条画在一块透明的窗口里，展开和收起都在里面做，窗口本身不动
val BarWide=600.dp
val BarTall=180.dp
// 正在弹的一条；一下来了很多条时只弹最急的，并说一共几件
class Pop(val note:Note,val all:Int)

// 平时只有这一小条：几个等你、几个在跑、几个待验收、几点了。点一下开合主界面
@Composable fun BarView(d:Desk,mod:Modifier){
    val core=d.core
    val stage=remember{Stage()}
    var pop by remember{mutableStateOf<Pop?>(null)}
    val left=remember{Animatable(1f)}
    fun open(){core.folding=false;if(!core.desk)d.nav?.openWindowContainer("desk","desk",Bundle())}
    LaunchedEffect(Unit){stage.enter()}
    LaunchedEffect(core.wanted){if(core.wanted!="")open()}
    LaunchedEffect(Unit){
        while(true){
            snapshotFlow{core.pops.size}.first{it>0}
            delay(350)
            fun due(n:Note)=!n.seen&&(n.label=="待验收"||core.live(n)!=null)&&core.panes.none{it.key=="detail/"+n.host+"/"+n.task}
            val list=core.pops.filter(::due).sortedBy{if(it.label=="待验收")1 else 0}
            core.pops.clear()
            // 主界面开着时，它自己的通知栏会说
            if(list.isEmpty()||core.desk)continue
            for(p in if(list.size>2)listOf(Pop(list[0],list.size)) else list.map{Pop(it,1)}){
                if(core.desk||!due(p.note))continue
                left.snapTo(1f);pop=p
                coroutineScope{
                    val run=launch{left.animateTo(0f,tween(if(list.size==2)5000 else 7000,easing=LinearEasing))}
                    // 在别处看过了，或者打开了主界面，就提前收
                    val end=launch{snapshotFlow{core.desk||!due(p.note)}.first{it};run.cancel()}
                    run.join();end.cancel()
                }
            }
            pop=null
        }
    }
    val wait=d.tasks.count{it.waiting}
    val run=d.tasks.count{it.state=="run"}
    val check=d.tasks.count{it.state=="review"}
    val on=pop!=null
    val hot=pop?.let{it.note.label!="待验收"}?:(wait>0)
    val tall by animateDpAsState(if(on)114.dp else 66.dp,Move.pop(),label="tall")
    val side by animateDpAsState(if(on)96.dp else 68.dp,Move.pop(),label="side")
    val near by animateFloatAsState(if(on)1f else 0f,Move.soft(),label="near")
    val cap by animateColorAsState(if(hot)skin.wait else Blue,tween(260),label="cap")
    val body by animateColorAsState(if(on&&hot)Warm else Paper,tween(260),label="body")
    val ink=if(hot)skin.onWait else White
    val hand=touch()
    val cut=slip(pop?.note?.event?:"")
    val go={
        val p=pop
        when{
            p==null->if(core.desk)core.folding=!core.folding else open()
            p.all==1->core.wanted=p.note.task
            else->open()
        }
    }
    Box(mod.padding(10.dp),contentAlignment=Alignment.BottomCenter){
        // 有事时整条朝你靠近一点
        Row(Modifier.zOffset{near*48.dp.toPx()}.push(hand,.97f).height(tall),horizontalArrangement=Arrangement.spacedBy(5.dp)){
            Box(Modifier.width(side).fillMaxHeight().piece(stage,0,y=26).graphicsLayer{translationY=-cut.value*9.dp.toPx()}.plate(CapLeft,cap,14).tap(CapLeft,hand,go),contentAlignment=Alignment.Center){
                AnimatedContent(when{on->"pop";wait>0->"wait";else->"mark"},transitionSpec={(scaleIn(Move.pop(),.5f)+fadeIn(tween(160,60))) togetherWith (scaleOut(Move.away(),.6f)+fadeOut(tween(110))) using SizeTransform(false)},contentAlignment=Alignment.Center,label="cap"){
                    when(it){
                        "pop"->Box(Modifier.size(62.dp),contentAlignment=Alignment.Center){
                            // 圈走完就收起来
                            Canvas(Modifier.fillMaxSize().padding(3.dp)){
                                val line=Stroke(4.dp.toPx(),cap=StrokeCap.Round)
                                drawCircle(ink.copy(alpha=.2f),style=line);drawArc(ink,-90f,360*left.value,false,style=line)
                            }
                            if(hot)Bang(30,ink) else Glyph(Icon.ok,30,ink,2.4f)
                        }
                        "wait"->Count(wait,30,ink)
                        else->Mark(46,White,Sky){stage.of(3)}
                    }
                }
            }
            Box(Modifier.fillMaxHeight().piece(stage,1,x=-70).graphicsLayer{translationY=cut.value*9.dp.toPx()}.plate(CapRight,body,14).tap(CapRight,hand,go),contentAlignment=Alignment.CenterStart){
                AnimatedContent(pop,contentKey={it?.note?.event},transitionSpec={
                    (slideInVertically(Move.soft()){it/3}+fadeIn(tween(200,90))) togetherWith (slideOutVertically(Move.soft()){-it/3}+fadeOut(tween(100))) using SizeTransform(false){_,_->Move.pop()}
                },contentAlignment=Alignment.CenterStart,label="body"){p->if(p==null)Quiet(d,wait,run,check,core.desk&&!core.folding) else Told(d,p)}
            }
        }
    }
}
@Composable private fun Quiet(d:Desk,wait:Int,run:Int,check:Int,open:Boolean)=Row(Modifier.fillMaxHeight().padding(start=16.dp,end=20.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(20.dp)){
    if(d.hosts.none{it.online})Label("还没连上电脑",17,Ink,true)
    else{
        if(wait>0)Label("等你",17,Amber,true)
        if(run>0)Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)){Ring(null,Blue,22);Count(run,17,Ink);Label("在跑",17,Muted)}
        if(check>0)Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){Glyph(Icon.ok,20,Blue,2.2f);Count(check,17,Ink);Label("待验收",17,Muted)}
        if(wait+run+check==0)Label("现在没有会话在跑",17,Muted)
    }
    Label(java.text.SimpleDateFormat("HH:mm",java.util.Locale.CHINA).format(java.util.Date(d.clock)),18,Blue,true)
    val turn by animateFloatAsState(if(open)0f else 180f,Move.soft(),label="turn")
    Glyph(Icon.down,20,Muted,2.2f,Modifier.rotate(turn))
}
@Composable private fun Told(d:Desk,p:Pop)=Row(Modifier.width(452.dp).fillMaxHeight().padding(start=18.dp,end=22.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)){
    val n=p.note
    Column(Modifier.weight(1f)){
        Row(horizontalArrangement=Arrangement.spacedBy(9.dp)){
            Label(if(p.all>1)"有 ${p.all} 件事" else n.label,18,if(n.label=="待验收")Blue else Amber,true)
            Label(n.title,18,Ink,true,Modifier.weight(1f,false))
        }
        val text=d.core.live(n)?.let{gist(it)}?:n.text
        Label(text.ifEmpty{if(d.hosts.size>1)n.host else "点一下打开"},16,Muted,mod=Modifier.padding(top=2.dp),lines=2)
    }
    Glyph(Icon.right,24,if(n.label=="待验收")Blue else Amber,2.2f)
}

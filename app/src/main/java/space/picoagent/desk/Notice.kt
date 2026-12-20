package space.picoagent.desk

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.unit.*

// 通知栏：一直在最上面。平时报时间，有事时把最要紧的一件放上来，能当场处理的就当场处理
@Composable fun NoticeBar(d:Desk,mod:Modifier){
    val list=d.core.fresh
    val n=list.firstOrNull()
    val wait=list.count{it.label!="待验收"}
    val cap by animateColorAsState(if(wait>0)skin.wait else Blue,tween(300),label="cap")
    val mark=if(wait>0)skin.onWait else White
    val body by animateColorAsState(if(wait>0)Warm else Paper,tween(300),label="body")
    val stage=LocalStage.current
    val hand=touch()
    val cut=slip(n?.event?:"")
    // 两半从两边过来合上；换了一件事，就错开半格再合上
    Row(mod,horizontalArrangement=Arrangement.spacedBy(5.dp)){
        Box(Modifier.width(80.dp).fillMaxHeight().piece(stage,1,x=-30).graphicsLayer{translationY=-cut.value*10.dp.toPx()}.push(hand).plate(CapLeft,cap,14).tap(CapLeft,hand){d.shade=!d.shade},contentAlignment=Alignment.Center){
            AnimatedContent(list.isEmpty(),transitionSpec={(scaleIn(Move.pop(),.5f)+fadeIn(tween(160,60))) togetherWith (scaleOut(Move.away(),.6f)+fadeOut(tween(110))) using SizeTransform(false)},contentAlignment=Alignment.Center,label="count"){none->
                if(none)Glyph(Icon.bell,32,mark,1.7f) else Count(if(wait>0)wait else list.size,34,mark)
            }
        }
        Row(Modifier.weight(1f).fillMaxHeight().piece(stage,1,x=70).graphicsLayer{translationY=cut.value*10.dp.toPx()}.plate(CapRight,body,14).clip(CapRight).padding(start=10.dp,end=16.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
            AnimatedContent(n,Modifier.weight(1f).fillMaxHeight(),contentKey={it?.event},transitionSpec={roll(1,2)},contentAlignment=Alignment.Center,label="line"){n->Row(Modifier.fillMaxSize().still(n?.event!=list.firstOrNull()?.event),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
            if(n==null){
                val run=d.tasks.count{it.state=="run"}
                Column(Modifier.weight(1f).padding(start=12.dp)){
                    Label("没有新通知",18,Ink,true)
                    Label(if(d.hosts.none{it.online})"还没连上电脑" else if(run>0)"$run 个会话在跑" else "现在没有会话在跑",15,Muted)
                }
                Label(java.text.SimpleDateFormat("HH:mm",java.util.Locale.CHINA).format(java.util.Date(d.clock)),32,Blue,true)
            }else NoticeLine(d,n,d.core.live(n),Modifier.weight(1f),true)
            }}
            Round(Icon.down,tint=if(d.shade)White else Blue,fill=if(d.shade)Blue else Wash,turn=if(d.shade)180f else 0f){d.shade=!d.shade}
        }
    }
}
// 一条通知。命令没显示全就不给“允许”，先让你看全
@Composable fun NoticeLine(d:Desk,n:Note,t:Task?,mod:Modifier,bar:Boolean){
    var cut by remember(n.event){mutableStateOf(false)}
    val task=t?:d.tasks.find{it.id==n.task&&it.link.name==n.host}
    val show={if(task!=null)d.open(task) else{d.core.read(n.event);d.notice="这个会话已经不在列表里了"}}
    val cmd=t?.prompt!=null&&t.need=="cmd"
    Column(mod.tap(22,show).padding(horizontal=12.dp,vertical=6.dp)){
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)){
            Label(n.label,17,if(t!=null)Amber else Blue,true)
            Label(n.title,17,Ink,true,Modifier.weight(1f,false))
            Label((if(d.hosts.size>1)n.host+" · " else "")+d.ago(n),14,Muted)
        }
        val text=t?.let{gist(it)}?:n.text
        if(text!="")Label(text,15,if(cmd)Ink else Muted,mono=cmd,cut={cut=it})
    }
    Safe(n.event){ready->
        val free=ready&&!d.busy&&t?.link?.online==true
        if(cmd&&!cut&&'\n' !in t.prompt.text("text").trim()){Btn("拒绝",false,enabled=free){d.act("decline",t)};Btn("允许一次",true,enabled=free){d.act("accept",t)}}
        else{
            if(bar)Btn(if(t!=null)"稍后" else "知道了",false,enabled=ready){d.core.read(n.event)}
            if(task!=null)Btn(when{t==null||t.need=="fail"->"查看";t.need=="ask"->"去回答";t.need=="plan"->"看计划";else->"看命令"},t!=null,enabled=ready){show()}
        }
    }
}
// 拉下来是全部通知，盖在项目前面一点
@Composable fun Shade(d:Desk,p:()->Float){
    Box(Modifier.fillMaxSize().clickable(remember{androidx.compose.foundation.interaction.MutableInteractionSource()},null){d.shade=false}){
        val (live,past)=d.core.notes.map{it to d.core.live(it)}.filter{!it.first.gone||it.second!=null}.partition{it.second!=null}
        LazyColumn(Modifier.fillMaxWidth().heightIn(max=512.dp).lift(44).graphicsLayer{val v=p();alpha=(v*1.6f).coerceIn(0f,1f);translationY=(v-1)*34.dp.toPx();scaleY=.86f+.14f*v;transformOrigin=TransformOrigin(.5f,0f);compositingStrategy=CompositingStrategy.ModulateAlpha}.plate(40,shadow=26)
            .clickable(remember{androidx.compose.foundation.interaction.MutableInteractionSource()},null){},contentPadding=PaddingValues(18.dp,14.dp)){
            if(live.isNotEmpty())item{Label("在等你",15,Amber,true,Modifier.padding(start=12.dp,top=6.dp,bottom=4.dp))}
            itemsIndexed(live,key={_,x->x.first.event}){i,(n,t)->NoticeRow(d,n,t,Modifier.animateItem(null,Move.soft(),tween(140)).arrive(remember{40+minOf(i,7)*32}))}
            item{Row(Modifier.fillMaxWidth().height(52.dp),verticalAlignment=Alignment.CenterVertically){
                Label(if(past.isEmpty())"还没有更早的通知" else "之前的",15,Muted,true,Modifier.padding(start=12.dp).weight(1f))
                if(past.isNotEmpty())Mini("清空"){past.forEach{it.first.seen=true;it.first.gone=true};d.core.save()}
            }}
            itemsIndexed(past,key={_,x->x.first.event}){i,(n,_)->NoticeRow(d,n,null,Modifier.animateItem(null,Move.soft(),tween(140)).arrive(remember{40+minOf(live.size+i,7)*32}))}
        }
    }
}
@Composable private fun NoticeRow(d:Desk,n:Note,t:Task?,mod:Modifier)=Row(mod.padding(vertical=4.dp).fillMaxWidth().height(80.dp).background(if(t!=null)skin.wait.copy(alpha=.38f) else Wash,RoundedCornerShape(30.dp)).padding(start=6.dp,end=14.dp),
    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
    NoticeLine(d,n,t,Modifier.weight(1f).alpha(if(t==null&&n.seen).75f else 1f),false)
}

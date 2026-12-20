package space.picoagent.desk

import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.unit.*
import com.pico.spatial.ui.foundation.layout.Box3D
import java.text.SimpleDateFormat
import java.util.Date
import kotlinx.coroutines.delay
import org.json.*

// 新卡片刚出现的 0.7 秒不响应，免得误点到刚换上来的那张
@Composable fun Safe(event:String,content:@Composable (Boolean)->Unit){
    var enabled by remember(event){mutableStateOf(false)}
    LaunchedEffect(event){delay(700);enabled=true}
    content(enabled)
}
fun plain(text:String)=text.lines().map{it.trim().trimStart('#','>','-','*',' ').replace("**","").replace("`","")}.firstOrNull{it.isNotBlank()&&!it.startsWith("|")}.orEmpty()

// 会话、新会话、设置各是一个独立窗口；窗口里也是几块分开的
@Composable fun PaneView(d:Desk,tag:String,mod:Modifier){
    val page=d.page?:return
    val key=d.pages.first().key
    DisposableEffect(key){d.core.opened(key,tag);onDispose{d.core.closed(tag)}}
    SystemBack(d.nested){d.back()}
    // 已经开着时又点了一次：闪一下，好让你找到它
    val glow=remember{androidx.compose.animation.core.Animatable(0f)}
    val ping=d.core.ping
    LaunchedEffect(ping){if(ping.first==key&&ping.second>0)repeat(2){glow.animateTo(1f,androidx.compose.animation.core.tween(160));glow.animateTo(0f,androidx.compose.animation.core.tween(420))}}
    val keep=rememberSaveableStateHolder()
    val stage=remember{Stage()}
    LaunchedEffect(d.leaving){if(d.leaving){stage.leave();d.nav?.closeWindowContainer()} else stage.enter()}
    // 进下一页往左推，退回来往右推
    val deep=d.pages.size
    val was=remember{intArrayOf(deep)}
    val way=if(deep>=was[0])1 else -1
    SideEffect{was[0]=deep}
    CompositionLocalProvider(LocalStage provides stage){Box3D(mod){
        Box(Modifier.fillMaxSize().drawBehind{if(glow.value>0f)drawRoundRect(Blue.copy(alpha=glow.value),cornerRadius=androidx.compose.ui.geometry.CornerRadius(54.dp.toPx()),style=androidx.compose.ui.graphics.drawscope.Stroke(6.dp.toPx()))}.padding(10.dp)){
            AnimatedContent(page,Modifier.fillMaxSize(),contentKey={it.key},transitionSpec={turn(way)},label="page"){p->Box(Modifier.fillMaxSize().still(p.key!=d.page?.key)){keep.SaveableStateProvider(p.key){
                when(p.kind){
                    "detail"->p.host?.tasks?.find{it.id==p.id}.let{t->if(t!=null)Detail(d,t) else Lost(d)}
                    "image"->Viewer(d,p.host!!,p.id,p.project)
                    "new"->Editor(d,p)
                    else->Settings(d)
                }
            }}}
        }
        Come(d.menu){x,p->MenuView(d,x,p)}
        Toast(d,Modifier.align(Alignment.TopCenter).padding(top=178.dp))
    }}
}
// 标题条：左边的半圆是状态，右边是关闭
@Composable fun Head(d:Desk,title:String,sub:String,cap:Color=Blue,mark:Color=White,icon:(@Composable ()->Unit)?=null,tail:@Composable RowScope.()->Unit={}){
    val stage=LocalStage.current
    val fill by animateColorAsState(cap,tween(260),label="cap")
    Row(Modifier.fillMaxWidth().height(88.dp).lift(20),horizontalArrangement=Arrangement.spacedBy(5.dp)){
        Box(Modifier.width(78.dp).fillMaxHeight().piece(stage,0,x=-30).plate(CapLeft,fill,12).then(if(d.pages.size>1)Modifier.tap(CapLeft){d.back()} else Modifier),contentAlignment=Alignment.Center){
            if(d.pages.size>1)Glyph(Icon.back,30,mark,2.2f) else icon?.invoke()?:Mark(54,White,Sky){stage.of(2)}
        }
        Row(Modifier.weight(1f).fillMaxHeight().piece(stage,0,x=64).plate(CapRight,shadow=12).padding(start=22.dp,end=16.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
            Column(Modifier.weight(1f)){Label(title,20,Ink,true);if(sub!="")Label(sub,15,Muted)}
            tail()
            Round(Icon.close){d.leaving=true}
        }
    }
}
@Composable fun Lost(d:Desk)=Column(Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(12.dp)){
    Head(d,"会话","")
    Box(Modifier.fillMaxSize().plate(40),contentAlignment=Alignment.Center){Label("正在同步这个会话…",18,Muted)}
}

@Composable fun Detail(d:Desk,t:Task){
    val h=t.link
    var tab by rememberSaveable{mutableStateOf("对话")}
    LaunchedEffect(t.eventId){d.core.read(t.eventId)}
    val stage=LocalStage.current
    val foot by animateColorAsState(if(t.waiting)Warm else Paper,tween(260),label="foot")
    Column(Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(12.dp)){
        Head(d,t.name,listOf(h.name,t.engine,t.project).filter{it!=LOOSE}.joinToString(" · "),tint(t),on(t),{Face(t)}){
            Select(d,t.access,policies.toList(),t.policy,Modifier.widthIn(max=220.dp)){d.policy(t,it)}
        }
        Column(Modifier.weight(1f).fillMaxWidth().piece(stage,1,y=34).plate(40).padding(start=16.dp,end=16.dp,top=8.dp)){
            val tabs=listOfNotNull("对话" to "",("步骤" to "${t.done}/${t.steps.size}").takeIf{t.steps.isNotEmpty()},
                ("改动" to "${t.files.size}").takeIf{t.files.isNotEmpty()},("子任务" to "${t.subs.size}").takeIf{t.subs.isNotEmpty()})
            val now=tab.takeIf{x->tabs.any{it.first==x}}?:"对话"
            val pill=pill(now)
            if(tabs.size>1)Row(Modifier.padding(bottom=4.dp).slides(pill,Wash),horizontalArrangement=Arrangement.spacedBy(4.dp)){tabs.forEach{(n,c)->Tab(n,c,n==now,Modifier.spot(pill,n)){tab=n}}}
            val full=Modifier.fillMaxSize()
            fun at(n:String)=tabs.indexOfFirst{it.first==n}
            AnimatedContent(now,full,transitionSpec={turn(if(at(targetState)>at(initialState))1 else -1)},label="tab"){now->when(now){
                "步骤"->LazyColumn(full,contentPadding=PaddingValues(12.dp,8.dp)){itemsIndexed(t.steps){i,x->Step(x,when{i<t.done->1;i==t.done&&t.state=="run"->0;else->-1},i)}}
                "改动"->LazyColumn(full,contentPadding=PaddingValues(6.dp,10.dp)){itemsIndexed(t.files){i,f->DiffFile(f,i==0)}}
                "子任务"->LazyColumn(full,contentPadding=PaddingValues(12.dp,8.dp)){itemsIndexed(t.subs){i,x->Step(x,if(t.state=="run")0 else 1,i)}}
                else->Chat(d,t)
            }}
        }
        // 要你做的事和回复放在同一块，离手最近
        Column(Modifier.fillMaxWidth().lift(26).piece(stage,2,y=50).plate(40,foot,16).clip(RoundedCornerShape(40.dp)).padding(14.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
            AnimatedContent(t,contentKey={it.phase},transitionSpec={roll(1,4)},label="status"){x->Column(Modifier.still(x.phase!=t.phase),verticalArrangement=Arrangement.spacedBy(12.dp)){Status(d,x)}}
            Reply(d,t)
        }
    }
}
@Composable fun Step(text:String,done:Int,i:Int){
    if(i>0)Box(Modifier.fillMaxWidth().height(1.dp).background(Edge))
    Row(Modifier.padding(vertical=12.dp),horizontalArrangement=Arrangement.spacedBy(14.dp)){
        when(done){1->Glyph(Icon.ok,24,Blue,2.2f);0->Ring(null);else->Canvas(Modifier.size(24.dp)){drawCircle(Blue.copy(alpha=.35f),9.dp.toPx(),style=androidx.compose.ui.graphics.drawscope.Stroke(1.5f.dp.toPx()))}}
        Label(text,17,if(done==1)Muted else Ink,done==0,Modifier.weight(1f),8)
    }
}
// 一轮＝你说的话，加上助手接着说的，直到你下次开口
class Turn(val key:String){val asks=mutableListOf<JSONObject>();val says=mutableListOf<JSONObject>()}
fun turns(talk:List<JSONObject>):List<Turn>{
    val list=mutableListOf<Turn>();val used=mutableMapOf<String,Int>()
    for(m in talk){
        val me=m.text("role")=="me"
        if(list.isEmpty()||me&&list.last().says.isNotEmpty()){
            val k=if(me)m.text("text").hashCode().toString() else "head"
            val n=used.merge(k,1,Int::plus)
            list.add(Turn("$k-$n"))
        }
        list.last().let{if(me)it.asks.add(m) else it.says.add(m)}
    }
    return list
}
// 相邻两轮一定不同色；同一轮的颜色不会因为有新对话而变
val tones get()=skin.tones
fun clock(at:Long)=if(at<=0)"" else Date(at).let{d->SimpleDateFormat(if(System.currentTimeMillis()-at<57600000)"HH:mm" else "M月d日 HH:mm",java.util.Locale.CHINA).format(d)}

@Composable fun Chat(d:Desk,t:Task){
    val h=t.link
    val talk=t.messages
    val turns=remember(talk){turns(talk)}
    val images=t.raw.optJSONArray("images").objects()
    val queued=t.raw.optJSONArray("queue").objects()
    val inbox=t.raw.optJSONArray("inbox").objects()
    val partial=t.raw.text("partial")
    val plan=t.prompt?.takeIf{t.need=="plan"}?.text("text").orEmpty()
    turns.forEachIndexed{i,r->d.tones.getOrPut(t.id+r.key){(turns.getOrNull(i-1)?.let{d.tones[t.id+it.key]}?:-1)+1}}
    val scroll=rememberLazyListState()
    val end=turns.size+images.size+queued.size+inbox.size+(if(plan!="")1 else 0)
    var landed by rememberSaveable{mutableStateOf("")}
    var follow by rememberSaveable{mutableStateOf(true)}
    // 自己滚到底的那一下不算，只有人滚过才改主意
    val ours=remember{longArrayOf(0)}
    LaunchedEffect(scroll){snapshotFlow{scroll.isScrollInProgress}.collect{if(!it&&landed!=""&&System.currentTimeMillis()-ours[0]>300)follow=!scroll.canScrollForward}}
    // 刚打开时停在最新一轮的开头；之后人在底部才跟着往下走，从图片页返回时停在原处
    val mark="${talk.size} $end "+talk.lastOrNull()?.text("text").hashCode()+plan.length+(partial.length/60)
    LaunchedEffect(mark){if(landed!=mark){
        val fresh=landed=="";landed=mark
        if(fresh&&t.state!="run"&&plan==""&&queued.isEmpty())scroll.scrollToItem((turns.size-1).coerceAtLeast(0)) else if(fresh)scroll.scrollToItem(end)
        else if(follow){ours[0]=System.currentTimeMillis();try{scroll.animateScrollToItem(end)}finally{ours[0]=System.currentTimeMillis()}}
    }}
    LazyColumn(Modifier.fillMaxSize().fade(14),state=scroll,contentPadding=PaddingValues(top=14.dp,bottom=18.dp),verticalArrangement=Arrangement.spacedBy(18.dp)){
        if(end==0)item{Label(if(partial=="")"还没有对话内容" else "",16,Muted,mod=Modifier.padding(20.dp))}
        itemsIndexed(turns,key={_,r->r.key}){i,r->Box(Modifier.animateItem(tween(240),Move.soft(),tween(140))){TurnCard(t,r,turns.size-1-i,tones[(d.tones[t.id+r.key]?:0)%tones.size],if(i==turns.size-1)partial else "")}}
        if(turns.isEmpty()&&partial!="")item{RichText(partial)}
        items(images){img->Preview(img){d.go(Page("image",h,img.text("id"),img.text("name")))}}
        if(plan!="")item{
            Column(Modifier.fillMaxWidth().plate(28,Warm,0).border(2.dp,skin.wait,RoundedCornerShape(28.dp)).padding(24.dp,18.dp)){
                Label("计划，等你同意",14,Amber,true,Modifier.padding(bottom=10.dp));RichText(plan,accent=Amber)
            }
        }
        items(queued){q->
            val step=q.text("mode")=="step"
            Waiting(q.text("text"),"已排队，"+if(step)"这一步跑完就送到" else "整轮做完再送"){
                Mini("撤回"){d.act("undo",t,h,{d.drafts[t.id]=it.text("text")},"key" to q.text("key"))}
                Mini(if(step)"整轮做完再送" else "这一步后就送"){d.act("swap",t,h,{},"key" to q.text("key"))}
            }
        }
        items(inbox){Waiting(it.text("text"),"已在电脑上排队")}
        item{Spacer(Modifier.height(1.dp))}
    }
}
// 彩色的一条是你说的话，下面白底是回答；越早的轮次越淡
@Composable fun TurnCard(t:Task,r:Turn,age:Int,tone:Tone,partial:String){
    val shape=RoundedCornerShape(24.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(White).border(if(age==0)2.dp else 1.5f.dp,tone.line.copy(alpha=if(age==0)1f else .7f),shape)){
        if(r.asks.isNotEmpty())Column(Modifier.fillMaxWidth().background(tone.wash).padding(start=24.dp,end=20.dp,top=13.dp,bottom=15.dp)){
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                Label("你",14,tone.ink,true)
                val time=clock(r.asks[0].optLong("at"));if(time!="")Label(time,14,Muted)
                Spacer(Modifier.weight(1f))
                Label(when(age){0->"最新一轮";1->"上一轮";else->"往前第 $age 轮"},14,tone.ink,age==0)
            }
            r.asks.forEach{Said(it.text("text"),tone)}
        }
        val last=if(partial!="")partial else r.says.lastOrNull()?.text("text").orEmpty()
        Column(Modifier.fillMaxWidth().padding(start=24.dp,end=24.dp,top=14.dp,bottom=20.dp)){
            Label(t.engine,14,Muted,true,Modifier.padding(bottom=8.dp))
            // 干活途中的短句收成一行，正式回答才用正文排出来
            val before=if(partial!="")r.says else r.says.dropLast(1)
            var k=0
            while(k<before.size){
                val from=k
                while(k<before.size&&before[k].text("text").let{it.length<=200&&'\n' !in it})k++
                if(k>from)Notes(before.subList(from,k).map{it.text("text")})
                if(k<before.size){Box(Modifier.padding(bottom=16.dp)){RichText(before[k].text("text"),accent=tone.ink)};k++}
            }
            if(last!="")RichText(last,accent=tone.ink)
            else if(t.state=="run")Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){Ring(null,tone.ink,20);Label("正在处理",16,Muted)}
            else Label("这一轮没有文字回复",16,Muted)
        }
    }
}
// 很长的提示词先收起，免得把回答挤没了
@Composable fun Said(text:String,tone:Tone){
    val long=text.length>220||text.lines().size>6
    var open by rememberSaveable(text){mutableStateOf(false)}
    Column(Modifier.animateContentSize(Move.soft())){
    if(long&&!open)Label(text.lines().map{it.trim().trimStart('#',' ').replace("**","")}.filter{it!=""}.joinToString("\n"),16,Ink,mod=Modifier.padding(top=6.dp),lines=4)
    else if(long)Box(Modifier.padding(top=5.dp)){RichText(text,accent=tone.ink)}
    else Paragraph(text.replace('\n',' '),17,Ink,true,Modifier.padding(top=5.dp))
    if(long)Label(if(open)"收起" else "展开全文",14,tone.ink,true,Modifier.padding(top=4.dp).tap(10){open=!open}.padding(vertical=6.dp))
    }
}
@Composable fun Notes(list:List<String>){
    var open by rememberSaveable(list[0]){mutableStateOf(false)}
    Column(Modifier.padding(bottom=14.dp)){
        if(list.size>1)Row(Modifier.tap(12){open=!open}.padding(end=10.dp,top=6.dp,bottom=6.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
            Glyph(Icon.right,14,Muted,mod=Modifier.rotate(animateFloatAsState(if(open)90f else 0f,Move.soft(),label="open").value));Label("过程中说了 ${list.size} 句",15,Muted)
        }
        AnimatedVisibility(open||list.size==1,enter=expandVertically(Move.soft())+fadeIn(tween(200)),exit=shrinkVertically(Move.soft())+fadeOut(tween(120))){Column{list.forEach{Paragraph(it,15,Muted,mod=Modifier.padding(start=if(list.size>1)20.dp else 0.dp,top=4.dp))}}}
    }
}
@Composable fun Waiting(text:String,note:String,acts:(@Composable RowScope.()->Unit)?=null)=Column(Modifier.fillMaxWidth().background(White,RoundedCornerShape(24.dp))
    .drawBehind{drawRoundRect(Sky,cornerRadius=androidx.compose.ui.geometry.CornerRadius(24.dp.toPx()),style=androidx.compose.ui.graphics.drawscope.Stroke(1.4f.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(7.dp.toPx(),5.dp.toPx()))))}.padding(24.dp,13.dp)){
    Label(note,14,Muted,true)
    Paragraph(text,17,Ink,true,Modifier.padding(top=5.dp))
    if(acts!=null)Row(Modifier.offset(x=(-10).dp),content=acts)
}

@Composable fun Facts(title:String,text:String="",hot:Boolean=false,lines:Int=1,acts:@Composable RowScope.()->Unit={})=Row(Modifier.fillMaxWidth().padding(start=10.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
    Column(Modifier.weight(1f)){Label(title,18,if(hot)Amber else Ink,true,lines=lines);if(text!="")Label(text,15,Muted,lines=3)}
    acts()
}
@Composable fun Status(d:Desk,t:Task){
    val h=t.link
    val p=t.prompt
    val waited=d.spent(t).let{if(it=="刚刚")"刚刚停下" else "已经等了 $it"}
    val ended=d.ago(t).let{if(it=="刚刚")"刚刚结束" else it+"结束"}
    when{
        p!=null&&t.need=="ask"->Ask(d,t)
        p!=null->Safe(t.eventId){ready->
            val free=ready&&!d.busy&&h.online
            if(t.need=="plan")Facts(t.label,"上面是它打算做的几步。你同意之前，它不会动手。",true){Btn("照这个做",true,enabled=free){d.act("accept",t)}}
            else{
                Facts(t.label,p.text("why").ifEmpty{waited},true)
                Box(Modifier.fillMaxWidth().heightIn(max=190.dp).background(White,RoundedCornerShape(24.dp)).verticalScroll(rememberScrollState()).padding(20.dp,13.dp)){Label(p.text("text"),16,Ink,true,lines=200,mono=true)}
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)){
                    Btn("拒绝",false,Modifier.weight(1f),free,60){d.act("decline",t)}
                    if(!p.optBoolean("restricted"))Btn("以后都不问",false,Modifier.weight(1.1f),free,60){d.act("accept_auto",t)}
                    Btn("允许一次",true,Modifier.weight(1.4f),free,60){d.act("accept",t)}
                }
            }
        }
        t.state=="run"->Facts(d.spent(t).let{if(it=="刚刚")"刚刚开始" else "已经跑了 $it"},if(!t.live)"这个会话只能看，还没接入控制。" else t.raw.text("now").let{if(it=="")"" else "现在在：$it"}){
            if(t.live)Btn(if(t.stopping)"跑完这一步就停" else "停下",enabled=!t.stopping&&!d.busy){d.act("stop",t)}
        }
        t.state=="halt"->Facts(t.label,"改动都留着。可以让它接着做，也可以说怎么改。",true){Btn("接着做",true,enabled=!d.busy){d.act("send",t,h,{},"text" to "请接着做")}}
        t.need=="fail"->Facts(t.label,listOf(t.raw.text("error"),t.raw.text("reset")).filter{it!=""}.joinToString("\n"),true){Btn("再试一次",true,enabled=!d.busy){d.act("send",t,h,{},"text" to "请重试上一次任务")}}
        t.waiting->Facts(t.label,listOf(waited,t.raw.text("detail"),"请在电脑上处理。").filter{it!=""}.joinToString("，"),true)
        t.state=="done"->Facts("已经通过",ended)
        else->Facts("等你验收",if(t.summary!="")t.summary+"（豆包摘要）" else ended){Btn("通过",true,enabled=!d.busy){d.act("pass",t)}}
    }
}
fun answers(d:Desk,t:Task)=d.drafts[t.eventId].orEmpty().let{runCatching{JSONArray(it).strings()}.getOrDefault(emptyList())}
fun answer(d:Desk,t:Task,i:Int,v:String,next:Boolean){
    val n=t.prompt?.optJSONArray("questions").objects().size
    val all=List(n){k->if(k==i)v else answers(d,t).getOrElse(k){""}}
    d.drafts[t.eventId]=JSONArray(all).toString()
    if(!next)return
    if(i<n-1)d.drafts[t.eventId+"#"]=(i+1).toString()
    else if(all.all{it.isNotBlank()})d.act("answer",t,t.link,{},"answers" to JSONArray(all))
    else d.drafts[t.eventId+"#"]=all.indexOfFirst{it.isBlank()}.toString()
}
fun asking(d:Desk,t:Task)=d.drafts[t.eventId+"#"]?.toIntOrNull()?:0
// 一次只看一题，点了就往下走；只有一题时点了直接送出
@Composable fun Ask(d:Desk,t:Task){
    val n=t.prompt?.optJSONArray("questions").objects().size
    val now=asking(d,t).coerceIn(0,(n-1).coerceAtLeast(0))
    AnimatedContent(now,transitionSpec={turn(if(targetState>initialState)1 else -1)},label="question"){i->Column(Modifier.still(i!=now),verticalArrangement=Arrangement.spacedBy(12.dp)){Question(d,t,i)}}
}
@Composable private fun Question(d:Desk,t:Task,i:Int){
    val qs=t.prompt?.optJSONArray("questions").objects()
    val q=qs.getOrNull(i)?:return Facts(t.label,t.prompt?.text("text").orEmpty(),true)
    val multi=q.optBoolean("multi")
    val picked=answers(d,t).getOrElse(i){""}.split("、").filter{it.isNotBlank()}
    Safe(t.eventId+i){ready->
        val free=ready&&!d.busy&&t.link.online
        Facts(q.text("question"),if(qs.size>1)"第 ${i+1} 题，共 ${qs.size} 题" else "点一个就送出".takeIf{!multi}?:"可以选几个",true,5){if(i>0)Btn("上一题",enabled=ready){d.drafts[t.eventId+"#"]=(i-1).toString()}}
        Column(Modifier.fillMaxWidth().heightIn(max=270.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            q.optJSONArray("options").objects().forEach{o->
                val label=o.text("label")
                val on=label in picked
                val hand=touch()
                val fill by animateColorAsState(if(on)Blue else White,tween(180),label="pick")
                val ink by animateColorAsState(if(on)White else Ink,tween(180),label="ink")
                Column(Modifier.push(hand,.97f).fillMaxWidth().heightIn(min=60.dp).background(fill,RoundedCornerShape(26.dp))
                    .then(if(free)Modifier.tap(26,hand){
                        if(multi)answer(d,t,i,(if(on)picked-label else picked+label).joinToString("、"),false) else answer(d,t,i,label,true)
                    } else Modifier).padding(22.dp,9.dp),verticalArrangement=Arrangement.Center){
                    Label(label,18,ink,true,lines=4)
                    if(o.text("description")!="")Label(o.text("description"),15,if(on)Sky else Muted,lines=6)
                }
            }
        }
        if(multi)Btn(if(i<qs.size-1)"下一题" else "提交",true,Modifier.fillMaxWidth(),free&&picked.isNotEmpty(),60){answer(d,t,i,picked.joinToString("、"),true)}
    }
}
@Composable fun Reply(d:Desk,t:Task){
    val draft=d.drafts[t.id].orEmpty()
    val locked=t.state=="run"&&!t.live||t.waiting&&t.prompt==null&&t.need!="fail"&&t.state!="halt"
    val hint=when{
        locked->"这个会话只能在电脑上回复"
        t.state=="run"->"说出或输入，这一步跑完就送到"
        t.need=="ask"->"都不合适就直接说"
        t.need=="plan"->"要改哪一步，直接说"
        t.need=="fail"||t.state=="halt"->"说下一步做什么"
        t.waiting->"也可以说别的做法"
        else->"要改什么，直接说"
    }
    Row(Modifier.fillMaxWidth().background(Wash,RoundedCornerShape(34.dp)).padding(start=12.dp,end=7.dp,top=6.dp,bottom=6.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
        Field(draft,hint,Modifier.weight(1f).height(if(draft.length>34)92.dp else 56.dp)){d.drafts[t.id]=it}
        val on=draft.isNotBlank()&&!d.busy&&!t.stopping&&!locked
        val hand=touch()
        val fill by animateColorAsState(if(on)Blue else Blue.copy(alpha=.25f),tween(180),label="send")
        Box(Modifier.push(hand,.86f).size(58.dp).background(fill,CircleShape).then(if(on)Modifier.tap(29,hand){
            if(t.prompt!=null&&t.need=="ask"){answer(d,t,asking(d,t),draft.trim(),true);d.drafts[t.id]=""}
            else d.act(if(t.prompt!=null)"decline" else "send",t,t.link,{d.drafts[t.id]=""},"text" to draft.trim(),"mode" to "step")
        } else Modifier),contentAlignment=Alignment.Center){Glyph(Icon.send,24,White,2.2f)}
    }
}

@Composable fun Rename(d:Desk,p:String,at:()->Float={1f})=Box(Modifier.fillMaxSize().still(d.naming!=p).clickable(remember{androidx.compose.foundation.interaction.MutableInteractionSource()},null){d.naming=null},contentAlignment=Alignment.Center){
    Column(Modifier.width(480.dp).lift(48).graphicsLayer{val v=at();alpha=v.coerceIn(0f,1f);scaleX=.9f+.1f*v;scaleY=scaleX;translationY=(1-v)*26.dp.toPx();compositingStrategy=CompositingStrategy.ModulateAlpha}.plate(40,shadow=26).clickable(remember{androidx.compose.foundation.interaction.MutableInteractionSource()},null){}.padding(22.dp),verticalArrangement=Arrangement.spacedBy(14.dp)){
        Label("改项目名",20,Ink,true)
        Field(d.drafts["name"].orEmpty(),"项目名",Modifier.height(64.dp).sheet(26),19){d.drafts["name"]=it.replace("\n","")}
        Row(horizontalArrangement=Arrangement.spacedBy(10.dp)){
            Btn("取消",false,Modifier.weight(1f)){d.naming=null}
            val name=d.drafts["name"].orEmpty().trim()
            Btn("保存",true,Modifier.weight(1f),name!=""&&name!=p&&!d.busy){d.hosts.filter{p in it.projects}.forEach{h->d.act("rename",null,h,{d.naming=null},"project" to p,"text" to name)}}
        }
    }
}

@Composable fun Choice(title:String,content:@Composable ()->Unit)=Column(verticalArrangement=Arrangement.spacedBy(5.dp)){Label(title,14,Muted);content()}
@Composable fun Editor(d:Desk,page:Page){
    var name by rememberSaveable{mutableStateOf(page.host?.name.orEmpty())}
    val h=d.hosts.find{it.name==name}?:return Lost(d)
    val paths=h.snapshot.optJSONArray("workspaces").strings()
    val bindings=h.snapshot.optJSONObject("bindings")
    // 同名文件夹带上一级目录，免得分不清
    fun short(p:String)=p.substringAfterLast('/').let{n->if(paths.count{it.substringAfterLast('/')==n}>1)p.split('/').takeLast(2).joinToString("/") else n}
    fun dir(p:String)=paths.firstOrNull{bindings?.text(it)==p}?:paths.firstOrNull().orEmpty()
    var project by rememberSaveable{mutableStateOf(page.project)}
    var cwd by rememberSaveable{mutableStateOf(dir(page.project))}
    var typing by rememberSaveable{mutableStateOf(false)}
    var tool by rememberSaveable{mutableStateOf(d.prefs.getString("tool",null)?.takeIf{h.engine(it).optBoolean("cli")}?:engines.keys.firstOrNull{h.engine(it).optBoolean("cli")}?:"claude")}
    var policy by rememberSaveable(tool,name){mutableStateOf(h.policy(tool))}
    val text=d.drafts["new"].orEmpty()
    Column(Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(12.dp)){
        Head(d,"新会话","在 "+h.name+" 上开始",icon={Glyph(Icon.plus,34,White,2.2f)})
        Column(Modifier.weight(1f).fillMaxWidth().piece(LocalStage.current,1,y=34).plate(40).padding(18.dp)){
            Label("要它做什么？",18,Ink,true,Modifier.padding(start=12.dp,top=4.dp,bottom=4.dp))
            Field(text,"说出来，或者输入",Modifier.weight(1f),21){d.drafts["new"]=it}
        }
        Column(Modifier.fillMaxWidth().lift(26).piece(LocalStage.current,2,y=50).plate(40,shadow=16).animateContentSize(Move.soft()).padding(18.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
            val full=Modifier.fillMaxWidth()
            @Composable fun Pair(a:@Composable ()->Unit,b:@Composable ()->Unit)=Row(horizontalArrangement=Arrangement.spacedBy(14.dp)){Box(Modifier.weight(1f)){a()};Box(Modifier.weight(1f)){b()}}
            Pair({Choice("设备"){Select(d,h.name,d.hosts.map{it.name to it.name},name,full,wide=true){name=it;project="";cwd=""}}},
                {Choice("项目"){Select(d,project.ifEmpty{"按文件夹归类"},listOf("" to "按文件夹归类")+h.projects.map{it to it},project,full,wide=true){project=it;dir(it).let{x->if(it!=""&&x!="")cwd=x}}}})
            Choice("在哪个文件夹里做"){
                Select(d,if(typing)"输入别的路径" else short(cwd).ifEmpty{"选一个文件夹"},paths.map{it to short(it)}+("+" to "输入别的路径"),if(typing)"+" else cwd,full,wide=true){typing=it=="+";if(!typing)cwd=it}
                if(typing)Field(cwd,"输入文件夹的完整路径",Modifier.padding(top=6.dp).height(58.dp).sheet(26)){cwd=it.trim()}
            }
            Pair({Choice("工具"){Select(d,engines[tool].orEmpty(),engines.toList(),tool,full,wide=true){tool=it}}},
                {Choice("权限"){Select(d,policies[policy].orEmpty(),policies.toList(),policy,full,wide=true){policy=it}}})
            if(h.engine(tool).optBoolean("loginNeeded"))Label("上次调用提示要登录，请先在电脑上完成。",15,Amber,lines=3)
            if(h.online&&!h.engine(tool).optBoolean("cli"))Label("这台电脑上没有找到 ${engines[tool]} 的命令行工具。",15,Amber,lines=3)
            Btn("开始",true,Modifier.fillMaxWidth().padding(top=4.dp),h.online&&cwd.startsWith("/")&&text.isNotBlank()&&!d.busy&&h.engine(tool).optBoolean("cli"),64){
                d.prefs.edit().putString("tool",tool).apply()
                // 开始之后，这个窗口就变成那个会话
                d.act("new",null,h,{
                    d.drafts["new"]=""
                    if(d.page==page)d.pages[d.pages.lastIndex]=Page("detail",h,it.text("id"))
                },"tool" to tool,"text" to text,"cwd" to cwd,"policy" to policy,"project" to project)
            }
        }
    }
}

@Composable private fun Group(text:String,first:Boolean=false)=Label(text,16,Blue,true,Modifier.padding(top=if(first)4.dp else 26.dp,bottom=8.dp))
@Composable private fun Line(name:String,tail:@Composable ()->Unit){
    Box(Modifier.fillMaxWidth().height(1.dp).background(Edge))
    Row(Modifier.fillMaxWidth().heightIn(min=66.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){Label(name,17,mod=Modifier.weight(1f));tail()}
}
@Composable fun Settings(d:Desk){
    var name by rememberSaveable{mutableStateOf(d.hosts.firstOrNull()?.name.orEmpty())}
    val h=d.hosts.find{it.name==name}?:return Lost(d)
    val global=h.snapshot.text("global").ifEmpty{"follow"}
    fun save(k:String,v:Boolean)=d.prefs.edit().putBoolean(k,v).apply()
    Column(Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(12.dp)){
        Head(d,"设置",h.name+"，"+if(h.online)"已连接" else h.status,icon={Glyph(Icon.settings,32,White,1.8f)}){if(d.hosts.size>1)Select(d,name,d.hosts.map{it.name to it.name},name){name=it}}
        Column(Modifier.weight(1f).fillMaxWidth().piece(LocalStage.current,1,y=34).plate(40).padding(8.dp).fade(18).verticalScroll(rememberScrollState()).padding(26.dp,14.dp)){
            val usage=@Composable{
                Group("配色",true)
                Row(Modifier.padding(bottom=6.dp),horizontalArrangement=Arrangement.spacedBy(10.dp)){skins.forEach{k->
                    val on=skin.id==k.id
                    Row(Modifier.weight(1f).height(72.dp).background(if(on)Wash else Clear,RoundedCornerShape(28.dp)).border(if(on)2.dp else 1.dp,if(on)Blue else Edge,RoundedCornerShape(28.dp)).tap(28){skin=k;d.prefs.edit().putString("skin",k.id).apply()}.padding(horizontal=16.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                        Mark(40,k.main,k.soft);Label(k.name,17,Ink,on)
                    }
                }}
                Group("工具与额度")
                engines.forEach{(k,n)->
                    val e=h.engine(k)
                    Line(n){Label(when{
                        !h.online->"离线"
                        e.optBoolean("loginNeeded")->"要先在电脑上登录"
                        e.optBoolean("connected")||e.optBoolean("hookLive")->"已连接"
                        e.optBoolean("installed")->"已接入，还没有活动"
                        e.optBoolean("cli")->"可以新建会话"
                        else->"没有接入"
                    },15,Muted)}
                    if(e.text("usage")=="login")Label(e.optJSONObject("noted").let{o->when{
                        o==null->"看不到用量：电脑上的 $n 命令行还没登录，登录一次就有了。"
                        e.optJSONObject("quota")!=null->"${clock(o.optLong("at"))} 桌面端记下的数，看不到什么时候恢复。"
                        else->"桌面端 ${clock(o.optLong("at"))} 记的是 5 小时 ${o.optInt("pct")}%、本周 ${o.optInt("weekly")}%，现在可能变了。点开电脑菜单栏的 Claude 图标，它就会继续更新。"
                    }},14,Muted,mod=Modifier.padding(bottom=12.dp),lines=4)
                    e.optJSONObject("quota")?.let{q->
                        Column(Modifier.padding(bottom=12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                            listOf(Triple("5 小时","pct","reset"),Triple("本周","weekly","weekReset")).filter{!q.isNull(it.second)}.forEach{(span,key,back)->
                                val pct=q.optInt(key)
                                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                                    Label(span,14,mod=Modifier.width(52.dp))
                                    Box(Modifier.weight(1f).height(12.dp).clip(CircleShape).background(Wash)){Box(Modifier.fillMaxWidth(grow(pct/100f)).fillMaxHeight().background(left(pct),CircleShape))}
                                    Label("$pct%",14,Ink,true,Modifier.width(42.dp))
                                    Label(if(q.optLong(back)>0)SimpleDateFormat("M月d日 HH:mm",java.util.Locale.CHINA).format(Date(q.optLong(back)*1000))+" 恢复" else "",14,Muted,mod=Modifier.width(138.dp))
                                }
                            }
                        }
                    }
                }
            }
            val rules=@Composable{
                Group("通知")
                Line("任务结束时通知我"){Toggle(d.reviews){d.reviews=!d.reviews;save("reviews",d.reviews)}}
                Line("等我处理时通知我"){Toggle(d.alerts){d.alerts=!d.alerts;save("alerts",d.alerts)}}
                Line("通知时响一声"){Toggle(d.audio){d.audio=!d.audio;save("audio",d.audio)}}
                Group("状态栏")
                Line("主界面开在状态栏的"){Select(d,if(d.core.below)"下面" else "上面",listOf("up" to "上面","down" to "下面"),if(d.core.below)"down" else "up",Modifier.width(200.dp),wide=true){d.core.below=it=="down";save("below",d.core.below)}}
                Group("什么时候要你批准")
                Line("默认"){Select(d,policies[global].orEmpty(),policies.toList(),global,Modifier.width(200.dp),wide=true){d.act("set_policy",null,h,{},"policy" to it)}}
                engines.forEach{(k,n)->Line(n){
                    val own=h.snapshot.optJSONObject("defaults")?.text(k).orEmpty()
                    Select(d,if(own=="")"同默认" else policies[own].orEmpty(),listOf("inherit" to "同默认")+policies.toList(),own.ifEmpty{"inherit"},Modifier.width(200.dp),wide=true){d.act("set_policy",null,h,{},"tool" to k,"policy" to it)}
                }}
                Label("跟随电脑：电脑上是 Auto 就不来问你，只有它自己要问时才通知你。Antigravity 不告诉外部它处于哪种模式，所以跟随时仍会逐条问。",14,Muted,lines=5)
                Row(Modifier.padding(top=8.dp),horizontalArrangement=Arrangement.spacedBy(10.dp)){
                    Btn("全部跟随电脑",false,Modifier.weight(1f)){d.hosts.forEach{d.act("reset_all_follow",h=it)}}
                    Btn("全部需我批准",false,Modifier.weight(1f)){d.hosts.forEach{d.act("reset_all_ask",h=it)}}
                }
                Group("豆包（可选）")
                val summary=h.snapshot.optBoolean("summarize")
                Line("让豆包写摘要"){Toggle(summary){d.act("summary",null,h,{},"enabled" to !summary)}}
                Label("开启后，任务的最后一段回复会发到火山引擎云端。关闭时，任务数据只在局域网里传输。",14,Muted,lines=4)
                Group("归到哪个项目")
                Label("新会话先按它所在的文件夹归类。你拖过的，以你拖的为准。",16,lines=3)
                Group("图标按会话名来定")
                cats.dropLast(1).chunked(3).forEach{row->Row(Modifier.padding(bottom=8.dp)){
                    row.forEach{c->Row(Modifier.weight(1f),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){Emblem(c,28);Label(c.name,15)}}
                    repeat(3-row.size){Spacer(Modifier.weight(1f))}
                }}
            }
            usage();rules()
        }
    }
}
// 用量条从零长到位
@Composable private fun grow(to:Float):Float{
    val p=remember{androidx.compose.animation.core.Animatable(0f)}
    LaunchedEffect(to){p.animateTo(to.coerceIn(0f,1f),androidx.compose.animation.core.spring(.9f,120f))}
    return p.value.coerceIn(0f,1f)
}
fun left(pct:Int)=if(pct>85)Coral else if(pct>70)skin.tones[2].ink else Blue

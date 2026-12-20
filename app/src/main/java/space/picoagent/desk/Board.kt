package space.picoagent.desk

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.LifecycleStartEffect
import com.pico.spatial.ui.foundation.layout.Box3D
import kotlinx.coroutines.launch
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.delay

class Filter(val name:String,val icon:String,val has:(Task)->Boolean)
val filters=listOf(
    Filter("全部","M4 4h4.500v4.500H4zM11.500 4H16v4.500h-4.500zM4 11.500h4.500V16H4zM11.500 11.500H16V16h-4.500z"){true},
    Filter("等你","M10 4v7.500M10 15.500v.010"){it.waiting},
    Filter("进行中","M10 4a6 6 0 1 1-6 6"){it.state=="run"},
    Filter("待验收",Icon.ok){it.state=="review"},
    Filter("已通过","M4 6h12v10H4zM7 3.500h6M8 10h4"){it.state=="done"}
)

// 主界面由几块分开的东西组成，中间是空的：左边一条台座管设备，上面通知，中间项目，下面筛选和新会话
@Composable fun DeskView(d:Desk,mod:Modifier){
    SystemBack(d.nested){d.back()}
    val core=d.core
    val stage=remember{Stage()}
    LifecycleStartEffect(Unit){core.desk=true;onStopOrDispose{core.desk=false}}
    // 在状态栏上再点一次：各块先散开，再关窗
    LaunchedEffect(core.folding){if(core.folding){stage.leave();d.nav?.closeWindowContainer()} else stage.enter()}
    CompositionLocalProvider(LocalStage provides stage){Box3D(mod){
        val back by animateFloatAsState(if(d.naming!=null).3f else 1f,tween(240),label="back")
        Row(Modifier.fillMaxSize().graphicsLayer{alpha=back}.padding(10.dp),horizontalArrangement=Arrangement.spacedBy(18.dp)){
            Dock(d,Modifier.width(104.dp).fillMaxHeight().lift(22).piece(stage,0,x=-46,z=-70))
            Column(Modifier.weight(1f).fillMaxHeight(),verticalArrangement=Arrangement.spacedBy(14.dp)){
                NoticeBar(d,Modifier.fillMaxWidth().height(88.dp).lift(30))
                val dim by animateFloatAsState(if(d.shade).16f else 1f,tween(240),label="dim")
                Board(d,Modifier.weight(1f).fillMaxWidth().piece(stage,1).graphicsLayer{alpha=dim})
                Row(Modifier.fillMaxWidth().height(72.dp).lift(22),horizontalArrangement=Arrangement.spacedBy(14.dp)){
                    // 拿起一张卡时，下面这条换成“新建项目”
                    AnimatedContent(d.drag!="",Modifier.fillMaxSize(),transitionSpec={roll(if(targetState)1 else -1,2)},label="foot"){held->
                        if(held)NewLane(d,Modifier.fillMaxSize()) else Row(Modifier.fillMaxSize(),horizontalArrangement=Arrangement.spacedBy(14.dp)){
                            Sift(d,Modifier.weight(1f).fillMaxHeight().piece(stage,3,y=44))
                            val hand=touch()
                            Row(Modifier.fillMaxHeight().piece(stage,4,x=46,z=-50).push(hand).plate(36,Blue,14).tap(36,hand){d.compose(d.hosts.find{it.name==d.only}?:d.hosts.firstOrNull{it.online}?:d.hosts.firstOrNull(),"")}.padding(start=24.dp,end=30.dp),
                                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){Glyph(Icon.plus,24,White,2.2f);Label("新会话",18,White,true)}
                        }
                    }
                }
            }
        }
        Come(if(d.shade)Unit else null){_,p->Box(Modifier.fillMaxSize().padding(start=132.dp,top=112.dp,end=10.dp,bottom=96.dp).still(!d.shade)){Shade(d,p)}}
        // 拖着的卡跟着手走，浮在所有东西前面
        Ghost(d)
        Come(d.naming){x,p->Rename(d,x,p)}
        Come(d.menu){x,p->MenuView(d,x,p)}
        Toast(d,Modifier.align(Alignment.BottomCenter).padding(bottom=100.dp))
    }}
    val want=d.tasks.find{it.id==d.core.wanted}
    // 主界面刚开出来时，等它拼好，对话窗口再从旁边出来
    LaunchedEffect(want?.id){if(want!=null){if(stage.busy)delay(480);d.core.wanted="";d.open(want)}}
    // 从系统通知进来，会话却已经没了：说一声，别一直等着以后突然弹出来
    LaunchedEffect(d.core.wanted){val id=d.core.wanted;if(id!=""){delay(4000);if(d.core.wanted==id){d.core.wanted="";d.notice="这个会话已经不在列表里了"}}}
    LaunchedEffect(Unit){android.util.Log.i("PicoDesk","desk composed")}
}
@Composable fun Toast(d:Desk,mod:Modifier){
    Come(d.notice.takeIf{it!=""&&!d.leaving}){text,p->Row(mod.lift(56).graphicsLayer{val v=p();alpha=v.coerceIn(0f,1f);translationY=(1-v)*22.dp.toPx();scaleX=.94f+.06f*v;scaleY=scaleX;compositingStrategy=CompositingStrategy.ModulateAlpha}.plate(32,Warm,22).padding(start=20.dp,end=26.dp,top=16.dp,bottom=16.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){Bang(24);Label(text,17,Ink,true,lines=3)}}
}

// 台座：标志、每台电脑、各家用量、设置
@Composable fun Dock(d:Desk,mod:Modifier)=Column(mod.plate(52,skin.dock,16).padding(vertical=14.dp,horizontal=8.dp),horizontalAlignment=Alignment.CenterHorizontally){
    val stage=LocalStage.current
    val hand=touch()
    Box(Modifier.push(hand,.88f).size(84.dp).tap(42,hand){d.filter=0;d.only=""},contentAlignment=Alignment.Center){Mark(66,if(skin.dock==Blue)skin.onDock else Blue,Sky){stage.of(4)}}
    val many=d.hosts.size>2
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top=4.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(if(many)2.dp else 6.dp)){
        d.hosts.forEach{h->
            val on=d.only==h.name
            val pick by animateFloatAsState(if(on)1f else 0f,tween(200),label="pick")
            val press=touch()
            Column(Modifier.push(press).width(88.dp).background(skin.disc.copy(alpha=pick*if(skin.dock==Blue).18f else 1f),RoundedCornerShape(30.dp)).tap(30,press){d.only=if(on||d.hosts.size==1)"" else h.name}.padding(vertical=if(many)7.dp else 10.dp),horizontalAlignment=Alignment.CenterHorizontally){
                Box(Modifier.size(if(many)50.dp else 56.dp)){
                    Box(Modifier.fillMaxSize().background(skin.disc.copy(alpha=if(h.online)1f else .5f),CircleShape),contentAlignment=Alignment.Center){
                        Image(painterResource(when(h.os){"linux"->R.drawable.tux;"win32"->R.drawable.win;else->R.drawable.apple}),null,Modifier.size(30.dp))
                    }
                    if(!h.online)Box(Modifier.align(Alignment.BottomEnd).size(18.dp).background(Coral,CircleShape).border(3.dp,skin.dock,CircleShape))
                }
                Label(h.name,if(many)13 else 14,skin.onDock,true,Modifier.padding(top=5.dp),lines=if(many)1 else 2,center=true)
                if(!h.online)Label(h.status,13,skin.dockSub)
            }
        }
    }
    val use=d.hosts.flatMap{h->engines.mapNotNull{(k,name)->h.engine(k).optJSONObject("quota")?.let{name.substringBefore(' ') to it.optInt("pct")}}}.distinctBy{it.first}.take(if(many)2 else 3)
    if(use.isNotEmpty())Column(Modifier.tap(30){d.window(Page("settings"))}.padding(vertical=8.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(8.dp)){
        use.forEach{(name,pct)->Column(Modifier.width(88.dp),horizontalAlignment=Alignment.CenterHorizontally){
            Box(contentAlignment=Alignment.Center){Ring(pct/100f,if(pct>85)skin.wait.let{if(skin.dock==Blue)it else Coral} else if(skin.dock==Blue)skin.onDock else Blue,50,skin.onDock.copy(alpha=.14f));Label("$pct",15,skin.onDock,true)}
            Label(name,13,skin.dockSub)
        }}
    }
    Box(Modifier.padding(top=6.dp).size(68.dp).tap(34){d.window(Page("settings"))},contentAlignment=Alignment.Center){Glyph(Icon.settings,28,skin.onDock,1.8f)}
}
@Composable fun Sift(d:Desk,mod:Modifier){
    val pill=pill(d.filter)
    Row(mod.plate(36,shadow=14).padding(7.dp).slides(pill,Wash),horizontalArrangement=Arrangement.spacedBy(2.dp)){
    val all=d.tasks.filter{d.only==""||it.link.name==d.only}
    filters.forEachIndexed{i,f->
        val on=d.filter==i
        val n=all.count(f.has)
        Row(Modifier.weight(1f).fillMaxHeight().spot(pill,i).tap(29){d.filter=i},
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp,Alignment.CenterHorizontally)){
            Glyph(f.icon,19,if(i==1&&n>0)Coral else if(on)Blue else Muted,2f);Label(f.name,16,if(on)Blue else Ink,on);Count(n,16,if(i==1&&n>0)Coral else Muted)
        }
    }
    }
}

// 一列是一个项目，左右滑着看
@Composable fun Board(d:Desk,mod:Modifier){
    val scroll=rememberScrollState()
    // 系统长按要 0.75 秒，拿起卡片太慢，手一晃就变成滚动
    val base=LocalViewConfiguration.current
    val quick=remember(base){object:ViewConfiguration by base{override val longPressTimeoutMillis get()=400L}}
    var view by remember{mutableStateOf(Rect.Zero)}
    // 拖到左右边缘时，项目自己往那边滚
    LaunchedEffect(d.drag){
        while(d.drag!=""){
            awaitFrame()
            val x=d.finger.x
            val step=when{x<view.left+80->-12f;x>view.right-80->12f;else->0f}
            if(step!=0f&&scroll.scrollBy(step)!=0f)d.aim()
        }
    }
    Box(mod.onGloballyPositioned{view=it.boundsInRoot()}){
        val test=filters[d.filter].has
        val all=d.tasks.filter{d.only==""||it.link.name==d.only}
        val spare=d.hosts.flatMap{it.automatic}.toSet()+LOOSE
        val lanes=d.projects.map{p->p to all.filter{d.home(it)==p}}
            .filter{(p,list)->if(d.filter!=0)list.any(test) else list.isNotEmpty()||d.drag!=""||p !in spare&&d.only==""}
            .sortedBy{(_,list)->if(list.isEmpty())1 else 0}
        if(lanes.isEmpty())Label(when{
            d.hosts.isEmpty()->"还没有配对电脑。请在电脑上双击“启动主控台”，用 USB 连接头显配对。"
            d.hosts.none{it.online}->"正在连接电脑。请确认电脑上的主控台服务开着。"
            d.filter!=0->"没有“${filters[d.filter].name}”的会话"
            else->"还没有会话。点右下角的“新会话”开始一个。"
        },18,Ink,true,Modifier.align(Alignment.Center).plate(34).padding(34.dp,22.dp),3)
        else CompositionLocalProvider(LocalViewConfiguration provides quick){
            val row=linger(lanes){it.first}
            Row(Modifier.fillMaxSize().fade(34,true,scroll.canScrollBackward,scroll.canScrollForward).horizontalScroll(scroll)){
                row.forEachIndexed{i,x->key(x.id){Lane(d,x.id,x.item.second,i,x.out)}}
            }
        }
    }
}
@Composable fun Lane(d:Desk,p:String,list:List<Task>,at:Int=0,out:Boolean=false){
    val stage=LocalStage.current
    // 刚开窗时一列一列、一张一张接着来；之后新来的马上出现
    fun wait(i:Int)=if(stage.busy)150+minOf(at*70+i*48,420) else 0
    val done=list.count{it.state=="done"}
    val open=d.shown[p]==true
    val mine=list.filter{if(d.filter!=0)filters[d.filter].has(it) else it.state!="done"||open}
    val held=d.tasks.find{it.id==d.drag}
    val on=held!=null&&d.over==p
    val head by animateColorAsState(if(on)Blue else Paper,tween(180),label="head")
    DisposableEffect(p){onDispose{d.lanes.remove(p)}}
    Column(Modifier.glide().still(out).width(320.dp).fillMaxHeight().onGloballyPositioned{d.lanes[p]=it.boundsInRoot()}){
        Row(Modifier.arrive(wait(0),out).padding(horizontal=8.dp).fillMaxWidth().height(60.dp).plate(30,head).padding(start=6.dp,end=6.dp),verticalAlignment=Alignment.CenterVertically){
            Row(Modifier.weight(1f).height(48.dp).then(if(p==LOOSE)Modifier else Modifier.tap(24){d.drafts["name"]=p;d.naming=p}).padding(start=16.dp,end=8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                Label(p,18,if(on)White else Ink,true,Modifier.weight(1f,false))
                if(mine.isNotEmpty())Count(mine.size,16,if(on)Sky else Muted)
            }
            val h=list.firstOrNull()?.link?:d.hosts.firstOrNull{it.online}
            if(held==null)Round(Icon.plus,48){d.compose(h,p)}
        }
        val roll=rememberScrollState()
        Column(Modifier.weight(1f).fillMaxWidth().fade(14,false,roll.canScrollBackward,roll.canScrollForward).verticalScroll(roll).padding(start=8.dp,end=8.dp,top=14.dp,bottom=16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
            linger(mine){it.id}.forEachIndexed{i,x->key(x.id){val gone=x.out||out
                DisposableEffect(Unit){onDispose{if(d.nest[x.id]?.first==p)d.nest.remove(x.id)}}
                Tile(d,x.item,Modifier.glide().onGloballyPositioned{if(!gone)d.nest[x.id]=p to it.positionInRoot()}.arrive(remember{wait(i+1)},x.out||out).still(x.out||out).fillMaxWidth())}}
            AnimatedVisibility(d.filter==0&&done>0,Modifier.glide(),enter=fadeIn(tween(160)),exit=fadeOut(tween(120))){Row(Modifier.arrive(remember{wait(mine.size+1)},out).fillMaxWidth().height(56.dp).plate(28,Wash,6).tap(28){d.shown[p]=!open}.padding(horizontal=20.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                Label("已通过 $done",16,Muted,true,Modifier.weight(1f));Glyph(Icon.down,18,Muted,mod=Modifier.rotate(animateFloatAsState(if(open)180f else 0f,Move.soft(),label="open").value))
            }}
            if(list.isEmpty()&&p!=LOOSE&&held==null)Row(Modifier.glide().arrive(remember{wait(1)},out).fillMaxWidth().height(60.dp).plate(30,Wash,6).padding(start=20.dp,end=8.dp),verticalAlignment=Alignment.CenterVertically){
                Label("还没有会话",16,Muted,mod=Modifier.weight(1f));Mini("移除项目"){d.hosts.filter{p in it.projects}.forEach{d.act("remove",null,it,{},"project" to p)}}
            }
        }
    }
}
@Composable fun NewLane(d:Desk,mod:Modifier){
    val on=d.over=="+"
    val fill by animateColorAsState(if(on)Blue else Paper,tween(180),label="plus")
    DisposableEffect(Unit){onDispose{d.lanes.remove("+")}}
    Row(mod.onGloballyPositioned{d.lanes["+"]=it.boundsInRoot()}.plate(36,fill,14).drawBehind{
        if(!on)drawRoundRect(Blue,Offset(5.dp.toPx(),5.dp.toPx()),Size(size.width-10.dp.toPx(),size.height-10.dp.toPx()),CornerRadius(31.dp.toPx()),style=Stroke(2.dp.toPx(),pathEffect=PathEffect.dashPathEffect(floatArrayOf(9.dp.toPx(),7.dp.toPx()))))
    },verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp,Alignment.CenterHorizontally)){
        Glyph(Icon.plus,20,if(on)White else Blue,2.2f);Label("拖到这里，新建项目",18,if(on)White else Blue,true)
    }
}
// 拿起来的那张：从抓住的地方跟着手走，松手就飞进新位置
@Composable fun Ghost(d:Desk){
    LaunchedEffect(d.landing){if(d.landing!=""){delay(1200);d.landing=""}}
    val id=d.drag.ifEmpty{d.landing}
    val t=d.tasks.find{it.id==id}?:return
    key(id){
        val up=remember{Animatable(-.8f)}
        val home=remember{Animatable(0f)}
        LaunchedEffect(d.drag){
            if(d.drag!="")up.animateTo(1f,Move.pop())
            else{launch{up.animateTo(0f,Move.soft())};home.animateTo(1f,spring(.9f,420f));if(d.landing==id)d.landing=""}
        }
        // 外面要套一层满幅的盒子：直接放在最外层再挪位置，会被切掉一块
        Box(Modifier.fillMaxSize().lift(60)){
            Tile(d,t,Modifier.offset{
                val hand=d.finger-d.grip
                val nest=d.nest[id]?.second?:hand
                (hand+(nest-hand)*home.value).round()
            }.width(304.dp).graphicsLayer{val k=1+.05f*up.value;scaleX=k;scaleY=k},true)
        }
    }
}
// 状态换了，新图标弹出来，旧的缩回去
@Composable fun Face(t:Task,mod:Modifier=Modifier)=AnimatedContent(t,mod,contentKey={if(it.waiting)"wait" else it.state},
    transitionSpec={(scaleIn(Move.pop(),.4f)+fadeIn(tween(150,60))) togetherWith (scaleOut(Move.away(),.5f)+fadeOut(tween(110))) using SizeTransform(false)},contentAlignment=Alignment.Center,label="state"){State(it)}
// 一张卡是切开的两片：左边写它是谁，右边的半圆说它怎么样了
@Composable fun Tile(d:Desk,t:Task,mod:Modifier,lifted:Boolean=false){
    var box by remember{mutableStateOf(Rect.Zero)}
    var far by remember{mutableFloatStateOf(0f)}
    val gone=(d.drag==t.id||d.landing==t.id)&&!lifted
    val open=d.core.panes.any{it.key==Page("detail",t.link,t.id).key}
    fun stop(){d.landing=t.id;d.drag="";d.over="";far=0f}
    val hand=touch()
    val cut=slip(t.phase)
    val cap by animateColorAsState(tint(t),tween(260),label="cap")
    val ring by animateFloatAsState(if(open)1f else 0f,Move.soft(),label="ring")
    Row(mod.push(hand,.96f).height(92.dp).onGloballyPositioned{box=it.boundsInRoot()}
        .then(if(lifted)Modifier else Modifier.pointerInput(t.id){
            detectDragGesturesAfterLongPress(
                onDragStart={d.grip=it;d.finger=box.topLeft+it;d.drag=t.id;d.over=d.home(t)},
                onDragEnd={
                    val to=d.over
                    // 按得久但没挪动，还是想点开它
                    if(far<8.dp.toPx())d.open(t)
                    else if(to!=""&&to!=d.home(t)){
                        if(to!="+"){d.moved[t.id]=to;d.core.scope.launch{delay(2600);if(d.moved[t.id]==to)d.moved.remove(t.id)}}
                        d.act("move",t,t.link,{},"project" to if(to=="+")"" else to,"create" to true)
                    }
                    stop()
                },
                onDragCancel={stop()}
            ){change,delta->change.consume();far+=delta.getDistance();d.finger+=delta;d.aim()}
        }.tap(RoundedCornerShape(topStart=28.dp,bottomStart=28.dp,topEnd=46.dp,bottomEnd=46.dp),hand){d.open(t)}),horizontalArrangement=Arrangement.spacedBy(5.dp)){
        if(gone){Box(Modifier.fillMaxSize().drawBehind{val w=2.dp.toPx();drawRoundRect(Color(0x40ffffff),cornerRadius=CornerRadius(30.dp.toPx()));drawRoundRect(Color(0xccffffff),Offset(w/2,w/2),Size(size.width-w,size.height-w),CornerRadius(30.dp.toPx()),style=Stroke(w,pathEffect=PathEffect.dashPathEffect(floatArrayOf(9.dp.toPx(),7.dp.toPx()))))});return@Row}
        Column(Modifier.weight(1f).fillMaxHeight().plate(RoundedCornerShape(topStart=28.dp,bottomStart=28.dp,topEnd=10.dp,bottomEnd=10.dp),shadow=if(lifted)24 else 9)
            .then(if(ring>.02f)Modifier.border(3.dp*ring,Blue.copy(alpha=ring.coerceIn(0f,1f)),RoundedCornerShape(topStart=28.dp,bottomStart=28.dp,topEnd=10.dp,bottomEnd=10.dp)) else Modifier).padding(start=20.dp,end=12.dp),verticalArrangement=Arrangement.Center){
            Label(t.name,17,Ink,true,lines=2)
            Row(Modifier.padding(top=2.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
                if(d.hosts.size>1)Image(painterResource(when(t.link.os){"linux"->R.drawable.tux;"win32"->R.drawable.win;else->R.drawable.apple}),null,Modifier.size(16.dp))
                else Glyph(category(t.name).path,17,Blue,1.9f)
                Label(d.sub(t),14,if(t.waiting)Amber else Muted)
            }
        }
        // 状态一变，右半边错开半格再合上
        Box(Modifier.width(62.dp).fillMaxHeight().graphicsLayer{translationY=cut.value*10.dp.toPx()}.plate(CapRight,cap,if(lifted)24 else 9),contentAlignment=Alignment.Center){
            Face(t,Modifier.padding(end=4.dp))
        }
    }
}

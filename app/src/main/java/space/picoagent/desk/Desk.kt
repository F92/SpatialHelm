package space.picoagent.desk

import android.app.*
import android.content.Context
import android.media.*
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*

import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.dsl.*
import com.pico.spatial.ui.foundation.dsl.launch as spatialLaunch
import com.pico.spatial.ui.foundation.layout.offset as depth
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.pico.spatial.ui.platform.containers.LocalWindowContainerParamsUpdater
import com.pico.spatial.ui.platform.containers.SpatialNavigator
import com.pico.spatial.ui.platform.resize.CaptionBarType
import com.pico.spatial.ui.platform.resize.ContainerResizeType
import com.pico.spatial.ui.platform.stub.SpatialLaunchActivity
import kotlinx.coroutines.*
import org.json.*

class LaunchActivity:SpatialLaunchActivity(){
    // 点系统通知进来时，直接打开那个会话
    private fun want(i:android.content.Intent?){i?.getStringExtra("task")?.let{(application as? DeskApp)?.core?.wanted=it;i.removeExtra("task")}}
    override fun onNewIntent(intent:android.content.Intent){super.onNewIntent(intent);want(intent)}
    override fun onResume(){
        super.onResume()
        want(intent)
        val prefs=getSharedPreferences("desk",0)
        if(!prefs.getBoolean("requested",false)&&checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=0){
            prefs.edit().putBoolean("requested",true).apply()
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),24)
        }
    }
}
val Wide=1160.dp
val Tall=720.dp
class DeskApp:Application(){
    lateinit var core:Core
    override fun onCreate(){
        super.onCreate()
        ru.noties.jlatexmath.JLatexMathAndroid.init(this)
        core=Core(this,Link.load(this))
        spatialLaunch {
            // 平时只有状态栏这一小条
            DefaultWindowContainer{
                val frame=LocalWindowContainerParamsUpdater.current
                LaunchedEffect(Unit){frame.setCaptionBarType(CaptionBarType.AutomaticHide)}
                Shell(core,null){BarView(it,Modifier.windowConstraints(width=BarWide,height=BarTall))}
            }
            // 主界面从状态栏旁边开出来
            WindowContainer("desk",form=Form.Planar,defaultSize=WindowContainerSize(Wide,Tall),resizeType=ContainerResizeType.ContentSize,
                enableMaterialBackground=false,worldScale=WorldScale.Dynamic,placement={
                    val bar=containers.firstOrNull{it.id!="pane"&&it.id!="desk"}
                    when{bar==null->Placement.none();core.below->Placement.bottom(bar);else->Placement.top(bar)}
                }){
                Shell(core,null){DeskView(it,Modifier.windowConstraints(width=Wide,height=Tall))}
            }
            // 会话、新会话和设置各开各的窗口，可以单独挪、单独关
            WindowContainer("pane",form=Form.Planar,defaultSize=WindowContainerSize(760.dp,800.dp),resizeType=ContainerResizeType.ContentSize,
                enableMaterialBackground=false,worldScale=WorldScale.Dynamic,placement={
                    val main=containers.firstOrNull{it.id=="desk"}
                    val mate=containers.firstOrNull{it.id=="pane"&&it.tag==core.beside}
                    when{
                        mate!=null->Placement.right(mate)
                        main==null->Placement.none()
                        core.left->Placement.left(main)
                        else->Placement.right(main)
                    }
                }){
                val root=bundle?.let{b->Page(b.getString("kind").orEmpty(),core.hosts.find{it.name==b.getString("host")},b.getString("id").orEmpty(),b.getString("project").orEmpty())}
                Shell(core,root){PaneView(it,bundle?.getString("tag").orEmpty(),Modifier.windowConstraints(minWidth=660.dp,minHeight=620.dp,maxWidth=1080.dp,maxHeight=1000.dp))}
            }
        }
    }
}
// 每个窗口有自己的页面和菜单，会话数据和通知是共用的
@Composable private fun Shell(core:Core,root:Page?,content:@Composable (Desk)->Unit)=PicoTheme{
    val nav=LocalSpatialNavigator.current
    val d=remember{Desk(core,nav).also{if(root!=null)it.pages.add(root)}}
    DisposableEffect(core){core.hold();onDispose{core.free()}}
    LaunchedEffect(d.notice){if(d.notice!=""){delay(4800);d.notice=""}}
    content(d)
}
const val LOOSE="未归类"
fun Modifier.lift(z:Int)=depth(z.dp)

private suspend fun chime(){
    val rate=24000
    val samples=ShortArray(5400){i->
        val time=i.toDouble()/rate
        val envelope=kotlin.math.sin(Math.PI*i/5400)*kotlin.math.exp(-time*10)
        (envelope*4900*(kotlin.math.sin(time*2*Math.PI*740)+.32*kotlin.math.sin(time*2*Math.PI*1110))).toInt().toShort()
    }
    val track=AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .setSpatializationBehavior(AudioAttributes.SPATIALIZATION_BEHAVIOR_AUTO).build())
        .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
        .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(samples.size*2).build()
    try{track.write(samples,0,samples.size);track.play();delay(280)}finally{track.release()}
}

data class Page(val kind:String,val host:Link?=null,val id:String="",val project:String=""){val key get()=kind+"/"+host?.name+"/"+id}
// 开着的窗口：里面是什么、系统里的标签、停在哪一侧
class Pane(val key:String,val tag:String,val side:Int)
class Note(val event:String,val task:String,val host:String,val title:String,val label:String,val text:String,val at:Long,seen:Boolean,gone:Boolean=false){
    var seen by mutableStateOf(seen)
    var gone by mutableStateOf(gone)
    fun json()=JSONObject().put("event",event).put("task",task).put("host",host).put("title",title).put("label",label).put("text",text).put("at",at).put("seen",seen).put("gone",gone)
}
// 一句话说清它要什么，或者做成了什么
fun gist(t:Task):String{
    val one=t.prompt?.optJSONArray("questions").objects()
    return when(t.need.takeIf{t.waiting}){
        "cmd"->t.prompt?.text("text")?.replace('\n',' ')?:t.raw.text("detail").ifEmpty{"请在电脑上处理"}
        "ask"->if(one.size>1)"有 ${one.size} 个问题要你选" else one.firstOrNull()?.text("question")?:t.prompt?.text("text")?:t.raw.text("detail")
        "plan"->"列好了计划，看过再动手"
        "fail"->t.raw.text("error")
        else->t.summary.ifEmpty{plain(t.last)}
    }
}

class Core(val ctx:Context,val hosts:List<Link>){
    val prefs=ctx.getSharedPreferences("desk",0)
    val scope=MainScope()
    val shown=mutableStateMapOf<String,Boolean>()
    val drafts=mutableStateMapOf<String,String>()
    // 每一轮对话用第几种颜色
    val tones=mutableMapOf<String,Int>()
    val notes=mutableStateListOf<Note>()
    val panes=mutableStateListOf<Pane>()
    // 会话窗口已经开着时，再点一次就让它闪一下
    var ping by mutableStateOf("" to 0)
    var wanted by mutableStateOf("")
    // 等着在状态栏上弹的；主界面开没开，是不是正在收
    val pops=mutableStateListOf<Note>()
    var desk by mutableStateOf(false)
    var folding by mutableStateOf(false)
    var below by mutableStateOf(prefs.getBoolean("below",false))
    var beside="";var left=false
    private var serial=0
    var clock by mutableLongStateOf(System.currentTimeMillis())
    var alerts by mutableStateOf(prefs.getBoolean("alerts",true))
    var reviews by mutableStateOf(prefs.getBoolean("reviews",true))
    var audio by mutableStateOf(prefs.getBoolean("audio",true))
    val tasks get()=hosts.flatMap{it.tasks}
    init{
        skins.find{it.id==prefs.getString("skin",null)}?.let{skin=it}
        runCatching{JSONArray(prefs.getString("notes","[]"))}.getOrNull().objects().forEach{notes.add(Note(it.text("event"),it.text("task"),it.text("host"),it.text("title"),it.text("label"),it.text("text"),it.optLong("at"),it.optBoolean("seen"),it.optBoolean("gone")))}
    }
    // 只要还有一个窗口开着，就继续跟电脑同步
    private var holders=0
    private var work:Job?=null
    fun hold(){
        if(holders++>0)return
        work=scope.launch{
            hosts.forEach{h->launch{h.watch()};launch{snapshotFlow{h.snapshot}.collect{news(h)}}}
            launch{while(true){clock=System.currentTimeMillis();delay(15000)}}
        }
    }
    fun free(){if(--holders==0){work?.cancel();work=null}}

    fun minutes(t:Task)=((clock-t.link.skew-t.since)/60000).coerceAtLeast(0)
    fun live(n:Note)=tasks.find{it.eventId==n.event&&it.waiting}
    fun news(h:Link){
        var added=false
        h.tasks.sortedBy{it.since}.forEach{t->
            val wait=t.waiting&&t.state!="halt"
            if(notes.any{it.event==t.eventId}||!(wait&&alerts||t.state=="review"&&reviews))return@forEach
            val age=(System.currentTimeMillis()-h.skew-t.since)/60000
            notes.add(0,Note(t.eventId,t.id,h.name,t.name,t.label,gist(t).take(300),t.since+h.skew,if(wait)t.prompt==null&&age>=30 else age>=10))
            added=true
            if(t.prompt!=null||age<(if(wait)30 else 2)){tell(t);pops.add(notes[0]);if(pops.size>12)pops.removeAt(0)}
        }
        if(!added)return
        val now=tasks.map{it.eventId}.toSet()
        while(notes.size>60){val i=notes.indexOfLast{it.event !in now};if(i<0)break;notes.removeAt(i)}
        save()
    }
    fun save()=prefs.edit().putString("notes",JSONArray(notes.map{it.json()}).toString()).apply()
    fun read(event:String){notes.filter{it.event==event&&!it.seen}.ifEmpty{return}.forEach{it.seen=true;runCatching{ctx.getSystemService(NotificationManager::class.java).cancel(it.task.hashCode())}};save()}
    // 栏上先放在等你的，再放刚做完的
    val fresh get()=notes.filter{!it.seen&&!it.gone&&(it.label=="待验收"||live(it)!=null)}.let{l->l.filter{it.label!="待验收"}.sortedWith(compareBy({live(it)?.prompt==null},{it.at}))+l.filter{it.label=="待验收"}.sortedByDescending{it.at}}
    private fun tell(t:Task){
        if(audio)scope.launch{withContext(Dispatchers.Default){runCatching{chime()}}}
        runCatching{
            val nm=ctx.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel("desk","会话动态",NotificationManager.IMPORTANCE_LOW))
            val pi=PendingIntent.getActivity(ctx,t.id.hashCode(),android.content.Intent(ctx,LaunchActivity::class.java).putExtra("task",t.id).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            nm.notify(t.id.hashCode(),Notification.Builder(ctx,"desk").setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(t.label).setContentText(t.link.name+" · "+t.engine).setContentIntent(pi).setAutoCancel(true).build())
        }
    }
    // 先放右边，再放左边，第三个接在右边那个的外侧；最多同时开三个
    fun show(nav:SpatialNavigator,p:Page){
        val old=panes.find{it.key==p.key}
        if(old!=null)ping=p.key to ping.second+1
        else if(panes.size>=3)nav.closeWindowContainer("pane",panes.first().tag)
        val tag=old?.tag?:(p.key+"#"+(++serial)+System.currentTimeMillis())
        val rest=if(panes.size>=3)panes.drop(1) else panes
        val side=(0..2).first{s->rest.none{it.side==s}}
        left=side==1;beside=if(side==2)rest.firstOrNull{it.side==0}?.tag.orEmpty() else ""
        next=side
        nav.openWindowContainer("pane",tag,Bundle().apply{putString("kind",p.kind);putString("host",p.host?.name);putString("id",p.id);putString("project",p.project);putString("tag",tag)})
        Log.i("PicoDesk","open ${p.kind} side $side panes ${panes.size} again ${old!=null}")
    }
    private var next=0
    fun opened(key:String,tag:String){val side=panes.find{it.tag==tag}?.side?:next;panes.removeAll{it.tag==tag};panes.add(Pane(key,tag,side))}
    fun closed(tag:String){panes.removeAll{it.tag==tag}}
}

class Desk(val core:Core,val nav:SpatialNavigator?){
    val hosts get()=core.hosts
    val prefs get()=core.prefs
    val shown get()=core.shown
    val drafts get()=core.drafts
    val tones get()=core.tones
    val clock get()=core.clock
    val tasks get()=core.tasks
    val projects get()=hosts.flatMap{it.projects}.distinct().sortedBy{if(it==LOOSE)1 else 0}
    var alerts by core::alerts
    var reviews by core::reviews
    var audio by core::audio

    val pages=mutableStateListOf<Page>()
    val page get()=pages.lastOrNull()
    var menu by mutableStateOf<Menu?>(null)
    var naming by mutableStateOf<String?>(null)
    var shade by mutableStateOf(false)
    var filter by mutableIntStateOf(0)
    var only by mutableStateOf("")
    var notice by mutableStateOf("")
    var busy by mutableStateOf(false)
    // 拖动：哪张卡、手在哪、停在哪个项目上
    var drag by mutableStateOf("")
    var over by mutableStateOf("")
    var finger by mutableStateOf(Offset.Zero)
    var grip=Offset.Zero
    // 松手后正飞回格子里的那张，和每张卡现在的位置
    var landing by mutableStateOf("")
    val nest=mutableStateMapOf<String,Pair<String,Offset>>()
    val lanes=mutableMapOf<String,Rect>()
    // 刚拖过去的先摆在新地方，不等电脑回话
    val moved=mutableStateMapOf<String,String>()
    fun home(t:Task)=moved[t.id]?:t.project
    // 正在退场，退完就关窗
    var leaving by mutableStateOf(false)
    fun aim(){
        val hit=lanes["+"]?.takeIf{it.contains(finger)}?.let{"+"}?:lanes.entries.firstOrNull{it.key!="+"&&finger.x in it.value.left..it.value.right}?.key
        if(hit!=null)over=hit
    }

    val nested get()=menu!=null||naming!=null||shade||pages.size>1
    fun go(p:Page){menu=null;if(p!=page)pages.add(p)}
    fun back(){
        when{
            menu!=null->menu=null
            naming!=null->naming=null
            shade->shade=false
            pages.size>1->pages.removeAt(pages.lastIndex)
        }
    }
    fun window(p:Page){menu=null;if(nav==null)pages.add(p) else core.show(nav,p)}
    fun open(t:Task){core.read(t.eventId);window(Page("detail",t.link,t.id))}
    fun compose(h:Link?,p:String){drafts["new"]="";if(h==null)notice="请检查电脑连接" else window(Page("new",h,project=p))}
    fun act(type:String,t:Task?=null,h:Link?=t?.link,after:(JSONObject)->Unit={},vararg fields:Pair<String,Any>){
        if(h==null||!h.online){notice="请检查电脑连接";return}
        val obj=JSONObject().put("type",type).put("id",t?.id).put("eventId",t?.eventId).put("key",t?.prompt?.text("key"))
        fields.forEach{obj.put(it.first,it.second)}
        core.scope.launch{
            busy=true
            try{after(h.action(obj))}
            catch(e:Exception){notice=e.message?.takeIf{it.any{c->c.code in 0x4e00..0x9fff}}?:"请求未完成，请检查连接"}
            finally{busy=false}
        }
    }
    fun policy(t:Task,p:String)=act("set_policy",t,t.link,{},"policy" to if(p==t.link.policy(t.tool))"inherit" else p)
    fun minutes(t:Task)=core.minutes(t)
    fun span(m:Long)=when{m<1->"刚刚";m<60->"$m 分钟";m<1440->"${m/60} 小时";else->"${m/1440} 天"}
    fun spent(t:Task)=span(minutes(t))
    fun ago(t:Task)=spent(t).let{if(it=="刚刚")it else it+"前"}
    fun ago(n:Note)=span(((clock-n.at)/60000).coerceAtLeast(0)).let{if(it=="刚刚")it else it+"前"}
    fun sub(t:Task)=when{
        t.waiting->t.label+" · "+if(t.need=="fail"&&t.raw.text("reset")!="")t.raw.text("reset") else spent(t)
        t.state=="run"->t.engine.substringBefore(' ')+" · "+spent(t)+(if(t.subs.isNotEmpty())" · 子任务 ${t.subs.size}" else "")
        else->t.engine.substringBefore(' ')+" · "+ago(t)
    }
}
// 手柄或系统的返回键：先关菜单、收通知、退回上一页，都没有时交还给系统
@Composable fun SystemBack(on:Boolean,back:()->Unit){
    val window=generateSequence(LocalContext.current){(it as? android.content.ContextWrapper)?.baseContext}.filterIsInstance<ComponentActivity>().firstOrNull()?:return
    val key=remember{object:OnBackPressedCallback(false){override fun handleOnBackPressed()=back()}}
    SideEffect{key.isEnabled=on}
    DisposableEffect(window){window.onBackPressedDispatcher.addCallback(key);onDispose{key.remove()}}
}

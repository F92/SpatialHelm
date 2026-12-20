package space.picoagent.desk

import android.content.Context
import android.util.Log
import androidx.compose.runtime.*
import java.io.File
import java.net.URL
import java.security.KeyStore
import java.security.cert.CertificateFactory
import java.util.UUID
import javax.net.ssl.*
import kotlinx.coroutines.*
import org.json.*

internal fun JSONArray?.strings() = List(this?.length() ?: 0) { this!!.getString(it) }
internal fun JSONArray?.objects() = List(this?.length() ?: 0) { this!!.getJSONObject(it) }
internal fun JSONObject.text(key:String) = if (isNull(key)) "" else optString(key)

class Link(config:JSONObject) {
    val name = config.getString("name")
    val os = config.getString("os")
    private val url = config.getString("url")
    private val token = config.getString("token")
    private val socket = run {
        val cert = CertificateFactory.getInstance("X.509")
            .generateCertificate(config.getString("cert").byteInputStream())
        val store = KeyStore.getInstance(KeyStore.getDefaultType())
        store.load(null, null)
        store.setCertificateEntry("desk",cert)
        val trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        trust.init(store)
        SSLContext.getInstance("TLS").apply { init(null,trust.trustManagers,null) }.socketFactory
    }
    var online by mutableStateOf(false)
    var status by mutableStateOf("连接中")
    var snapshot by mutableStateOf(JSONObject())
    var tasks by mutableStateOf<List<Task>>(emptyList())
    private var cachedTasks=mapOf<String,Pair<String,Task>>()
    // 头显和电脑的时钟可能差几分钟，算“几分钟前”时要扣掉
    var skew=0L
    val quota get() = engine("codex").optJSONObject("quota")
    fun engine(tool:String)=snapshot.optJSONObject("engines")?.optJSONObject(tool)?:JSONObject()
    val projects get()=snapshot.optJSONArray("projects").strings()
    // 按文件夹自动建的项目，没有会话时不占地方
    val automatic get()=snapshot.optJSONObject("bindings")?.let{b->b.keys().asSequence().map{b.text(it)}.toSet()}.orEmpty()
    val system get()=when(os){"linux"->"Linux";"win32"->"Windows";else->"macOS"}
    fun policy(tool:String)=snapshot.optJSONObject("defaults")?.text(tool).orEmpty().ifEmpty{snapshot.text("global").ifEmpty{"follow"}}

    private suspend fun request(path:String, data:JSONObject? = null, timeoutMs:Int? = null):JSONObject? = withContext(Dispatchers.IO) {
        val c = URL(url+path).openConnection(java.net.Proxy.NO_PROXY) as HttpsURLConnection
        try {
            c.sslSocketFactory = socket
            c.instanceFollowRedirects = false
            c.connectTimeout = timeoutMs ?: 3500
            c.readTimeout = timeoutMs ?: if(data==null) 5500 else 52000
            c.setRequestProperty("Authorization","Bearer $token")
            if(data!=null) {
                c.requestMethod="POST"
                c.setRequestProperty("Content-Type","application/json")
                c.doOutput=true
                c.outputStream.use { it.write(data.toString().toByteArray()) }
            }
            when(c.responseCode){
                204 -> null
                200 -> JSONObject(c.inputStream.bufferedReader().use { it.readText() })
                409 -> error(JSONObject(c.errorStream.bufferedReader().use { it.readText() }).text("error"))
                403 -> error("请检查配对和头显地址")
                else -> error("服务返回 ${c.responseCode}")
            }
        } finally { c.disconnect() }
    }
    suspend fun watch() {
        while(currentCoroutineContext().isActive) {
            try {
                val next=request("/state?version="+snapshot.text("version"))
                if(next!=null){
                    val prev=cachedTasks
                    val nextMap=LinkedHashMap<String,Pair<String,Task>>()
                    val nextList=withContext(Dispatchers.Default){
                        next.optJSONArray("tasks").objects().map{obj->
                            val id=obj.text("id")
                            val sig=obj.toString()
                            val hit=prev[id]?.takeIf{it.first==sig}?.second?:Task(this@Link,obj)
                            nextMap[id]=sig to hit
                            hit
                        }
                    }
                    cachedTasks=nextMap
                    skew=System.currentTimeMillis()-next.optLong("now",System.currentTimeMillis())
                    tasks=nextList
                    snapshot=next
                    Log.i("PicoDesk","sync tasks=${tasks.size}")
                }
                online=snapshot.optBoolean("online")
                status=if(online) "在线" else "未连接"
            } catch(e:Exception){
                if(online||status=="连接中")Log.w("PicoDesk","sync: ${e.javaClass.simpleName}: ${e.message?.take(130)}")
                online=false
                status=if(e is SSLException)"证书不匹配" else "离线"
            }
            delay(if(!online) 3000L else if(tasks.any { it.state=="run" }) 750L else 1500L)
        }
    }
    suspend fun image(key:String)=withContext(Dispatchers.IO){
        val c=URL(url+"/image?id="+key).openConnection(java.net.Proxy.NO_PROXY) as HttpsURLConnection
        try{
            c.sslSocketFactory=socket
            c.instanceFollowRedirects=false
            c.connectTimeout=4500;c.readTimeout=16000
            c.setRequestProperty("Authorization","Bearer $token")
            check(c.responseCode==200)
            val bytes=c.inputStream.use{it.readBytes()}
            val opts=android.graphics.BitmapFactory.Options().apply{inJustDecodeBounds=true}
            android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.size,opts)
            opts.inJustDecodeBounds=false
            while(maxOf(opts.outWidth,opts.outHeight)/opts.inSampleSize.coerceAtLeast(1)>3200)
                opts.inSampleSize=opts.inSampleSize.coerceAtLeast(1)*2
            checkNotNull(android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.size,opts))
        }finally{c.disconnect()}
    }
    suspend fun action(data:JSONObject)=request("/action",data.put("nonce",UUID.randomUUID().toString()))?:JSONObject()
    suspend fun leave(){runCatching{request("/action",JSONObject().put("type","leave").put("nonce",UUID.randomUUID().toString()),1500)}}
    companion object {
        fun load(context:Context):List<Link> = runCatching {
            JSONArray(File(context.filesDir,"hosts.json").readText()).objects().map { Link(it) }
        }.onFailure { Log.w("PicoDesk","pairing: ${it.javaClass.simpleName}") }.getOrDefault(emptyList())
    }
}

// 电脑上的服务还没更新时，它发来的“用户消息”里可能夹着客户端自己加的整段文字
private val injected=Regex("""<(system-reminder|task-notification|turn_aborted|local-command-[a-z]+|command-[a-z]+|environment_context|user_instructions)>[\s\S]*?(?:</\1>|$)""")
class Task(val link:Link,val raw:JSONObject) {
    val id=raw.text("id")
    val name=raw.text("name")
    val state=raw.text("state")
    val steps=raw.optJSONArray("steps").strings()
    val done=raw.optInt("done")
    val prompt=raw.optJSONObject("prompt")
    // 只留你和助手说的话
    val messages by lazy{raw.optJSONArray("messages").objects().mapNotNull{m->when(m.text("role")){
        "agent"->m
        "me"->m.text("text").let{v->injected.replace(v,"").trim().let{x->if(x=="")null else if(x==v)m else JSONObject().put("role","me").put("text",x).put("at",m.optLong("at"))}}
        else->null
    }}}
    val last get()=messages.lastOrNull()?.text("text").orEmpty()
    val waiting=state in listOf("error","wait","halt")
    val need=raw.text("need")
    // 眼下处在哪一步；变了才换一整块内容
    val phase get()=if(prompt!=null)eventId+need else state+need
    val eventId=raw.text("eventId")
    val project=raw.text("project")
    val policy=raw.text("policy").ifEmpty{"follow"}
    val access get()=policies[policy].orEmpty()+if(policy=="follow")modes[raw.text("mode")]?.let{" · $it"}.orEmpty() else ""
    val live=raw.optBoolean("live")
    val stopping=raw.optBoolean("stopping")
    val since=raw.optLong("since",raw.optLong("at"))
    val lastAt=raw.optLong("lastAt",messages.maxOfOrNull{it.optLong("at")}?.takeIf{it>0}?:raw.optLong("at"))
    val tool=raw.text("tool")
    val engine=engines[tool]?:tool
    val subs=raw.optJSONArray("subs").strings()
    val files=raw.optJSONArray("files").objects()
    val summary=raw.text("summary")
    val label get()=when(state){
        "run" -> if(stopping)"跑完这一步就停" else "进行中"
        "review" -> "待验收"
        "done" -> "已通过"
        "halt" -> "已经停下"
        else -> when(need){"ask"->"有个问题";"cmd"->"等你批准";"plan"->"计划好了";else->if(raw.text("reset").isEmpty())"出错了" else "额度用完"}
    }
}
val engines=linkedMapOf("claude" to "Claude Code","codex" to "Codex","antigravity" to "Antigravity","dsh" to "DeepSeek Harness")
val policies=linkedMapOf("follow" to "跟随电脑","ask" to "需我批准","auto" to "Auto","read-only" to "只读")
// Claude Code 在电脑上的权限模式
val modes=mapOf("default" to "手动","acceptEdits" to "自动改文件","auto" to "Auto","plan" to "计划","dontAsk" to "不询问","bypassPermissions" to "全部放行")

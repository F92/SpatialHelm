import {open,lstat,readFile,readdir,realpath} from 'node:fs/promises'
import {join,basename} from 'node:path'
import {homedir} from 'node:os'
import {zstdDecompressSync} from 'node:zlib'
import {append,steps,values,title,clip} from './store.mjs'
const KB=1024, names=async p=>(await readdir(p,{withFileTypes:true}).catch(()=>[])).filter(e=>!e.isSymbolicLink())
const stat=p=>lstat(p).catch(()=>null)
const json=s=>{try{return JSON.parse(s)}catch{return null}}
const content=a=>typeof a==='string'?a:values(a).filter(x=>['text','output_text','input_text'].includes(x?.type)).map(x=>x.text).join('\n')
export class Tail{
  files=new Map();bytes=0
  async peek(h,start,end){
    const b=Buffer.alloc(end-start),{bytesRead}=await h.read(b,0,b.length,start)
    this.bytes+=bytesRead
    return b.toString('utf8',0,bytesRead).split('\n').slice(1).filter(x=>x.length<256*KB).map(json).filter(Boolean)
  }
  async read(path,st,fn,enough){
    let old=this.files.get(path)
    if(old&&old.ino===st.ino&&old.offset===st.size&&old.time===st.mtimeMs)return
    if(old&&(old.ino!==st.ino||st.size<=old.offset))old=null
    const h=await open(path,'r')
    try{
      const next={ino:st.ino,time:st.mtimeMs,offset:st.size,rest:Buffer.alloc(0)}
      const part=async(start,end,cut,head=false)=>{
        if(end<=start)return
        const b=Buffer.alloc(end-start)
        const {bytesRead}=await h.read(b,0,b.length,start)
        this.bytes+=bytesRead
        const bytes=Buffer.concat([old?.rest||Buffer.alloc(0),b.subarray(0,bytesRead)])
        let i=cut?bytes.indexOf(10)+1:0
        if(cut&&!i)return
        for(let j;(j=bytes.indexOf(10,i))>=0;i=j+1){
          if(j-i>256*KB)continue
          const v=json(bytes.toString('utf8',i,j));if(v)fn(v)
        }
        if(!head&&bytes.length-i<=256*KB){
          next.rest=bytes.subarray(i)
          const v=json(next.rest.toString());if(v){fn(v);next.rest=Buffer.alloc(0)}
        }
      }
      if(old){next.offset=Math.min(st.size,old.offset+512*KB);await part(old.offset,next.offset,false)}
      else if(st.size>96*KB){
        await part(0,32*KB,false,true)
        let start=st.size-64*KB
        // 日志大多是工具输出，末尾凑不够几句对话就继续往前找
        for(let n=64*KB;enough&&n<2048*KB&&start>32*KB&&!enough(await this.peek(h,start,st.size));n*=2)start=Math.max(32*KB,st.size-2*n)
        await part(start,st.size,true)
      }
      else await part(0,st.size,false)
      this.files.set(path,next)
    }finally{await h.close()}
  }
}
export function record(t,e){
  let x=e.type,v=e.payload||e,role,text,state,parent
  const at=+new Date(e.timestamp||e.created_at||e.time||0)||0
  if(t.tool==='claude'){
    if(x==='custom-title'||x==='ai-title')t.name=title(e.customTitle||e.aiTitle||e.title)||t.name
    if(e.isApiErrorMessage){
      const login=/not logged|login|unauthorized/i.test(content(e.message?.content))
      t.error=login?'请先在电脑登录 Claude Code 命令行':'Claude 请求失败，请在电脑上查看'
      t.loginNeeded=login
      return 'fail'
    }
    if(x==='user'||x==='assistant'){
      const inner=e.isMeta||e.isSidechain||e.isCompactSummary,aside=inner||e.origin?.kind&&e.origin.kind!=='human'
      const said=content(e.message?.content)
      role=x==='user'?'me':'agent';text=aside?'':said;parent=e.parentUuid
      // 人打断后不会再有回复；本机命令和客户端自己写的记录也不代表它在干活
      if(inner||x==='user'&&/^\s*<(?:local-command-|command-|bash-)/.test(said))state=undefined
      else if(x==='assistant')state=e.message?.stop_reason==='tool_use'?'run':'review'
      else state=/^\s*\[Request interrupted by user/.test(said)?'review':'run'
      if(Array.isArray(e.message?.content))for(const a of e.message.content)if(a.type==='tool_use')trace(t,a.name,a.input)
    }
    if(x==='system'&&e.subtype==='turn_duration')state='review'
  }else if(t.tool==='codex'){
    if(x==='event_msg'){
      if(v.type==='user_message'){role='me';text=v.message;state='run'}
      if(v.type==='agent_message'){role='agent';text=v.message}
      if(v.type==='task_started')state='run'
      if(v.type==='task_complete'){state='review';role='agent';text=v.last_agent_message}
      if(v.type==='turn_aborted')state='halt'
    }
    if(v.type==='message'&&['assistant','user'].includes(v.role)){
      text=content(v.content)
      if(!/^<(environment_context|permissions instructions|app-context|user_instructions)|^# AGENTS\.md/.test(text))role=v.role==='assistant'?'agent':'me'
    }
    if(v.type==='function_call')trace(t,v.name,json(v.arguments)||{})
  }else if(t.tool==='antigravity'){
    if(x==='USER_INPUT'){role='me';text=e.content;state='run'}
    if(x==='PLANNER_RESPONSE'){
      role='agent';text=e.content;state=e.tool_calls?.length?'run':'review'
      for(const call of e.tool_calls||[])trace(t,call.name,call.args)
    }
  }else{
    const a=e.event||e
    if(a.type==='turn/end'){
      if(a.data?.reason?.kind==='error'){
        t.loginNeeded=/credential|api key|unauthorized/i.test(a.data.reason.error?.message||'')
        t.error=t.loginNeeded?'请先在电脑为 DeepSeek 的 headless 配置登录':'DeepSeek 执行失败'
        t.need='fail';t.state='wait'
      }
      return
    }
    if(a.type==='user/message'&&a.data?.source?.kind==='user')append(t,'me',content(a.data.content),undefined,at)
    else if(a.type==='assistant/message')append(t,'agent',content(a.data?.content),undefined,at)
    else if(/^(user|assistant|message|final)$/.test(a.type)){
      role=/user/.test(a.role||a.type)?'me':'agent'
      text=a.text||a.message?.text||content(a.content||a.message?.content)
    }
  }
  if(role&&text)append(t,role,text,parent,at)
  return state
}
// 工具调用只用来更新步骤、子任务和“现在在做什么”
export function trace(t,name,a={}){
  if(['update_steps','TodoWrite','update_plan'].includes(name))steps(t,a.steps||a.todos||a.plan,a.done)
  if(/invoke_subagent|spawn_agent|^Agent$/.test(name))t.subs.push(title(a.description||a.task_name||a.prompt||name))
  const what=clip(a.command||a.CommandLine||a.cmd||a.Path||a.TargetFile||a.file_path||a.path||a.target_file||a.query||name,300)
  if(what)t.now=what
}
export function projection(s,id,obj,at,locked,cwd){
  const {identity={},rows}=obj.record||obj
  if(!rows)return
  const r=k=>rows[k]?.val,b=r('turnBoundary')||{},stats=r('sessionStats')||{}
  if(r('sessionListMetadata')?.blank===true&&!(stats.turns||b.lastTurn)&&b.openTurnStartSeq==null&&!r('titleInput')?.first)return
  const t=s.get('dsh',id,r('workingDirectory')||identity.cwd||cwd,at)
  for(const v of [r('title'),r('titleSnapshot'),r('titleInput')?.first])if(title(v?.title||v?.text||v)){t.name=title(v?.title||v?.text||v);break}
  t.actual={preset:r('permissions')?.preset,sandbox:r('permissions')?.sandbox,approval:r('approvalState')?.policy||r('permissions')?.approval}
  const todo=r('todos');steps(t,todo?.items||todo?.todos||todo)
  t.subs=[...values(r('agentTeam')?.tasks),...values(r('subagent')?.agents)].map(x=>title(x.name||x.title||x.description)).filter(Boolean)
  t.inbox=Object.entries(r('inbox')?.queues||{}).flatMap(([mode,list])=>values(list).map(x=>({mode,text:clip(x?.text||content(x?.content))})))
  t.locked=locked
  if(t.prompt||t.proc||t.stopping)return t
  const active=b.openTurnStartSeq!=null||/running|active/.test(r('runState')?.status||r('runState'))
  const plan=r('plan'),cards=r('actionCards')?.view,questions=values(r('userQuestions')?.questions?.active??r('userQuestions')?.questions).filter(q=>!q.answered&&!q.answer)
  const card=values(cards?.proposals).find(q=>!cards.decisions?.[q.id])
  const need=questions.length?'ask':plan?.wanted||plan?.exit_plan_mode||card?.toolName==='exit_plan_mode'?'plan':card?'cmd':undefined
  t.detail=clip(questions[0]?.question||plan?.text||card?.reason)
  const fresh=Date.now()-at<(locked?1800000:240000)
  s.state(t,fresh&&need?'wait':fresh&&active?'run':'review',fresh?need:undefined,at)
  return t
}
export class Scanner{
  tail=new Tail();inner=new Set();seen=new Map();index=new Map();extra=new Map();dirs=new Map();metrics={}
  constructor(s,home=homedir()){this.s=s;this.home=home}
  async file(path,tool,raw){
    if(this.inner.has(path))return
    const st=await stat(path)
    if(!st?.isFile()||this.seen.get(path)===st.mtimeMs&&this.tail.files.get(path)?.offset===st.size)return
    if(await realpath(path)!==path)return
    const s=this.s,at=st.mtimeMs
    this.metrics[tool]=(this.metrics[tool]||0)+1
    if(tool==='index'){
      await this.tail.read(path,st,e=>{if(e.id&&e.thread_name){
        this.index.set(e.id,title(e.thread_name));const t=s.tasks.get('codex:'+e.id)
        if(t){t.name=this.index.get(e.id);s.touch()}
      }})
    }else{
      let t,state
      const enough=Date.now()-at<172800000&&(list=>{
        if(this.inner.has(path))return true
        const probe={tool,messages:[],steps:[],subs:[]}
        for(const e of list)record(probe,e)
        return probe.messages.length>=12
      })
      await this.tail.read(path,st,e=>{
        const meta=e.type==='session_meta'?e.payload:null
        if(tool==='codex'&&e.payload?.type==='token_count'&&(e.payload.rate_limits?.limit_id??'codex')==='codex')s.quota('codex',e.payload.rate_limits,Date.parse(e.timestamp))
        // Codex 自己开的审查和子任务线程，不是你的会话
        if(meta?.source?.subagent)this.inner.add(path)
        raw=meta?.id||raw
        if(!raw||this.inner.has(path))return
        t=s.get(tool,raw,meta?.cwd||e.cwd||e.relocatedCwd||e.workspacePaths?.[0]||this.dirs.get(raw),at)
        t.created??=meta?.timestamp||e.timestamp||e.created_at
        if(t.proc||t.owned)return
        state=record(t,e)||state
      },enough)
      if(t&&!t.proc&&!t.owned){
        if(state)t.log={state,at}
        if(this.index.has(raw))t.name=this.index.get(raw)
        if(!t.name)t.name=title(t.messages.find(m=>m.role==='me')?.text)||'未命名会话'
        if(!t.prompt&&!t.stopping&&(!t.hookAt||at>t.hookAt+1500)){
          state=state||t.state
          if(state==='fail'){s.state(t,'wait','fail',at);return}
          if(state==='run'&&Date.now()-at>300000)state='review'
          s.state(t,state,state==='wait'?t.need:undefined,at)
        }
        s.touch();s.media?.(t)
      }
    }
    this.seen.set(path,at)
  }
  async dsh(){
    const root=join(this.home,'.dsh'),s=this.s
    const read=async p=>{const st=await stat(p);if(st?.isFile()&&st.size<8000000&&await realpath(p)===p)return json(await readFile(p,'utf8'))}
    const ws=await read(join(root,'storages/workspace.json'))
    const paths={}
    for(const w of values(ws?.tables?.workspaces)){
      if(w.path)s.workspaces.add(w.path)
      for(const id of w.sessionIds||[])paths[id]=w.path
    }
    const dirs={}
    for(const group of await names(join(root,'sessions')))if(group.isDirectory()){
      const base=join(root,'sessions',group.name)
      for(const e of await names(base))if(e.isDirectory())dirs[e.name]=join(base,e.name)
    }
    const dir=join(root,'storages/session_projcache/sessions')
    for(const e of await names(dir)){
      if(!/^session-[\w-]+\.json$/.test(e.name))continue
      const p=join(dir,e.name),id=basename(p,'.json'),st=await stat(p),base=dirs[id]
      const locked=!!(base&&await stat(join(base,'session.lock')))
      const z=base&&join(base,'session.v4.jsonl.zstd'),zs=z&&await stat(z)
      const stamp=[st?.mtimeMs,locked,zs?.mtimeMs].join('-')
      if(!st||this.seen.get(p)===stamp)continue
      const v=await read(p);if(!v)continue
      this.metrics.dsh=(this.metrics.dsh||0)+1
      const t=projection(s,id,v,st.mtimeMs,locked,paths[id])
      if(t&&zs?.isFile()&&!t.prompt&&!t.stopping&&zs.size<12000000&&!t.proc&&await realpath(z)===z)try{
        t.messages=[]
        const lines=zstdDecompressSync(await readFile(z),{maxOutputLength:32000000}).toString().split('\n')
        const records=lines.slice(-300).map(json).filter(Boolean)
        for(const a of records)if(a.type!=='turn/end')record(t,a)
        if(records.at(-1)?.type==='turn/end'&&t.state!=='run')record(t,records.at(-1))
      }catch{t.logPending=true}
      this.seen.set(p,stamp)
    }
  }
  async scan(){
    if(this.busy)return
    this.busy=true
    try{
      const jobs=[],add=(...args)=>jobs.push(()=>this.file(...args))
      const walk=async(dir,depth,tool)=>{
        for(const e of await names(dir)){
          const p=join(dir,e.name)
          if(depth&&e.isDirectory())await walk(p,depth-1,tool)
          else if(!depth&&e.isFile()&&e.name.endsWith('.jsonl')){
            const id=tool==='codex'?e.name.match(/([a-f0-9-]{36})\.jsonl$/i)?.[1]:basename(p,'.jsonl')
            add(p,tool,id)
          }
        }
      }
      const h=this.home
      await this.file(join(h,'.codex/session_index.jsonl'),'index')
      await Promise.all([walk(join(h,'.claude/projects'),1,'claude'),walk(join(h,'.codex/sessions'),3,'codex'),this.dsh()])
      for(const base of ['antigravity','antigravity-cli','antigravity-ide']){
        const dir=join(h,'.gemini',base,'brain')
        for(const e of await names(dir))if(e.isDirectory())add(join(dir,e.name,'.system_generated/logs/transcript.jsonl'),'antigravity',e.name)
      }
      for(const [path,id] of this.extra)add(path,'antigravity',id)
      await Promise.all(Array.from({length:6},async()=>{while(jobs.length)await jobs.shift()().catch(()=>this.errors=(this.errors||0)+1)}))
      for(const t of this.s.tasks.values()){
        if(t.plugin&&Date.now()-t.hookAt>4500){delete t.plugin;t.live=false;this.s.touch()}
        if(t.live&&!t.owned&&!t.proc&&Date.now()-t.hookAt>600000&&!t.prompt)t.live=false
        // Claude 一条命令最长能跑 10 分钟，跑完才有机会停；其他工具等 1 分钟
        if(t.stopping&&!t.proc&&!t.owned&&Date.now()-(t.stoppedAt||t.at)>(t.tool==='claude'?660000:60000)){t.stopping=false;t.live=false;this.s.touch()}
        // 钩子最后说在跑，可日志早已写明这一轮结束：以日志为准
        if(t.state==='run'&&t.log?.state==='review'&&t.log.at>(t.askedAt||0)&&!t.prompt&&!t.proc&&!t.owned&&!t.plugin&&(!t.stopping||t.log.at>t.stoppedAt)&&Date.now()-Math.max(t.log.at,t.ranAt||0)>6000)
          this.s.state(t,t.stopping?'halt':'review',t.stopping?'halt':undefined,t.log.at)
        if(!t.prompt&&!t.proc&&!t.owned&&!t.stopping&&['run','wait'].includes(t.state)&&t.need!=='fail'&&!t.plugin&&Date.now()-t.at>(t.locked?1800000:300000))
          this.s.state(t,'review',undefined,t.at)
      }
    }finally{this.busy=false}
  }
}

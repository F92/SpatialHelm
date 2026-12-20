import {existsSync,readFileSync,writeFileSync,renameSync,mkdirSync,realpathSync,statSync} from 'node:fs'
import {basename,isAbsolute,join} from 'node:path'
import {randomUUID} from 'node:crypto'
import {Policy,tools,valid} from './policy.mjs'

export const clip=(v,n=3900)=>typeof v==='string'?v.slice(0,n).replace(/-----BEGIN [^-]*PRIVATE KEY-----[\s\S]*/g,'[已隐藏]').replace(/\b(?:Bearer\s+|sk-|ghp_|github_pat_)[A-Za-z0-9_.\-]+/gi,'[已隐藏]').replace(/(["']?(?:password|api[_-]?key|access_token|authorization|secret)["']?\s*[:=]\s*)["']?[^\s,]+/gi,'$1[已隐藏]'):''
export const title=v=>clip(typeof v==='string'?v.replace(/^\s*Codex Companion Task:\s*/,'').replace(/^\s*<\/?[a-z_-]+>\s*/i,'').trim():v,60).split('\n')[0]
export const values=v=>Array.isArray(v)?v:Object.values(v||{})
export function steps(t,items,done){
  if(typeof items==='string')try{items=JSON.parse(items)}catch{items=items.split('\n')}
  if(!Array.isArray(items))return
  t.steps=items.slice(0,80).map(x=>clip(x?.step??x?.content??x?.text??x?.title??x?.description??x,260)).filter(Boolean)
  t.done=Math.min(t.steps.length,Math.max(0,Number(done??items.filter(x=>x?.completed||x?.done||/^(completed|done|finished)$/i.test(x?.status)).length)||0))
  t.now=t.steps[t.done]||'正在整理结果'
}
// 客户端会往“用户消息”里塞系统提醒、后台通知、环境说明、附件清单；这些不是人说的话
const spoken=v=>v
  .replace(/<(system-reminder|task-notification|turn_aborted|local-command-[a-z]+|command-(?:message|args|contents)|bash-std(?:out|err)|ADDITIONAL_METADATA|USER_SETTINGS_CHANGE)>[\s\S]*?(?:<\/\1>|$)/g,'')
  .replace(/<command-name>([\s\S]*?)<\/command-name>/g,'$1')
  .replace(/^\s*<\/?(?:USER_REQUEST|task|pasted_content)(?:\s[^>\n]*)?>|<\/(?:USER_REQUEST|task|pasted_content)>\s*$/gm,'')
  // 其余整段包在 <xx_yy> 或 <xx-yy> 里的，都是客户端自己加的
  .replace(/^\s*<([a-z]+(?:[_-][a-z]+)+)(?:\s[^>\n]*)?>[\s\S]*?<\/\1>/gim,'')
  .replace(/^\[(?:Request interrupted by user|Image: )[^\]\n]*\]$/gm,'')
  // Codex 把附件清单写在前面，真正的话在“My request”后面；整段粘贴时只有标题可看
  .replace(/^\s*# [^\n]*:\s*\n[\s\S]*?^## My request[^\n]*:[ \t]*$([\s\S]*)/m,(all,rest)=>rest.trim()||all.match(/^## "([^\n]*)": \//m)?.[1]||'')
  // 从别的会话派生出来的，只留交给它的任务
  .replace(/^\s*Background \(from the session that started this one\):[\s\S]*?\n\nTask:\n/,'').replace(/\n\nShared notes folder for this group of sessions[\s\S]*$/,'')
// 同一句话改过重发时，日志里两条都接在同一句后面；只留新的那条
const after=new WeakMap()
// 对话里只放人和助手说的话；工具调用只更新“现在在做什么”，不进这里
export function append(t,role,text,parent,at=Date.now()){
  text=clip(text,12000)
  const reply=role==='me'&&text.match(/<send_user_message_question_reply>([\s\S]*?)<\/send_user_message_question_reply>/)
  if(reply){
    let list;try{list=JSON.parse(reply[1])}catch{return}
    // 还原成一问一答；同一份回答会记两遍，末尾已经有了就不再加
    const talk=values(list).flatMap(a=>[{role:'agent',text:clip(a?.question)},{role:'me',text:[a?.answer].flat().filter(x=>typeof x==='string').join('、')}])
    const tail=t.messages.slice(-talk.length)
    if(tail.length<talk.length||talk.some((m,i)=>m.text!==tail[i].text))for(const m of talk)append(t,m.role,m.text,undefined,at)
    return
  }
  text=(role==='me'?spoken(text):text).trim()
  if(!text)return
  if(role==='me'&&parent){
    const i=t.messages.findIndex(m=>after.get(m)===parent)
    if(i>=0)t.messages.length=i
  }
  const m=t.messages.at(-1)
  if(m?.text===text&&m.role===role)return
  const row=at?{role,text,at}:{role,text}
  if(role==='me'&&parent)after.set(row,parent)
  t.messages.push(row)
  if(t.messages.length>36)t.messages.shift()
  if(role==='me'&&!t.name)t.name=title(text)
}
export class Store{
  constructor(dir='.private',dry=false){
    this.path=join(dir,'state.json');this.dry=dry
    const saved=!dry&&existsSync(this.path)?JSON.parse(readFileSync(this.path)):{v:2}
    // 旧版一律默认逐条批准，不看电脑的权限模式；升级后默认跟随电脑
    if(!saved.v&&saved.global==='ask')saved.global='follow'
    this.data={global:'follow',defaults:{},sessions:{},projects:['未归类'],bindings:{},manual:{},directories:{},passed:{},summaries:{},summarize:false,...saved,v:2}
    if(!dry)mkdirSync(dir,{recursive:true,mode:0o700})
    this.tasks=new Map();this.policy=new Policy(this);this.version=0;this.waiters=new Map()
    this.engines=Object.fromEntries(tools.map(k=>[k,{}]))
    this.workspaces=new Set()
    this.clientManaged=false;this.clientActive=true;this.clientSeenAt=0;this.clientTimeout=5000
  }
  watchClient(timeout=5000){
    clearInterval(this.clientTimer)
    this.clientManaged=true;this.clientActive=false;this.clientSeenAt=0;this.clientTimeout=timeout
    this.clientTimer=setInterval(()=>this.isClientActive(),Math.min(1000,Math.max(20,Math.floor(timeout/3)))).unref()
  }
  isClientActive(){
    if(!this.clientManaged)return true
    if(this.clientActive&&Date.now()-this.clientSeenAt>this.clientTimeout)this.detach('头显连接超时')
    return this.clientActive
  }
  heartbeat(){
    const was=this.clientActive
    this.clientSeenAt=Date.now();this.clientActive=true
    if(this.clientManaged&&!was)console.log('头显已连接，接管会话控制')
  }
  detach(why='头显已退出'){
    const had=this.clientActive||this.policy.pending.size>0||this.waiters.size>0
    this.clientActive=false;this.clientSeenAt=0
    this.policy.release(undefined,'passthrough')
    for(const finish of this.waiters.values())finish('')
    // 已经点过的“停下”留着，直到真的停住；退出头显不等于反悔
    for(const t of this.tasks.values()){
      if(t.queue.length)t.queue=[]
      if(t.owned&&!t.turn){t.owned=false;t.live=false}
    }
    if(had){
      this.touch()
      if(this.clientManaged)console.log(why+'，已释放所有挂起会话并将控制权交回电脑')
    }
  }
  touch(){this.version++}
  save(){
    this.touch()
    if(this.dry)return
    const tmp=this.path+'.'+randomUUID()
    writeFileSync(tmp,JSON.stringify(this.data),{mode:0o600,flag:'wx'})
    renameSync(tmp,this.path)
  }
  project(cwd){
    if(!isAbsolute(cwd||''))return '未归类'
    this.workspaces.add(cwd)
    const d=this.data
    if(!d.bindings[cwd]){
      const name=basename(cwd)||cwd
      let p=name,i=1
      while(d.projects.includes(p))p=name+' '+(++i)
      d.bindings[cwd]=p;d.projects.push(p);this.save()
    }
    return d.bindings[cwd]
  }
  get(tool,raw,cwd='',at=Date.now()){
    if(!tools.includes(tool)||!/^[\w.-]{1,160}$/.test(raw||''))throw Error('会话标识无效')
    const id=tool+':'+raw
    let t=this.tasks.get(id)
    if(!t){
      t={id,raw,tool,cwd:'',name:'',state:'review',at,eventId:id+'-'+at,messages:[],steps:[],done:0,subs:[],queue:[],files:[],images:[]}
      this.tasks.set(id,t);this.touch()
    }
    if(!cwd)cwd=this.data.directories[id]
    // Claude 在会话里 cd 不算换项目：归类和续接都认它开始时的目录
    if(typeof cwd==='string'&&isAbsolute(cwd)&&t.cwd!==cwd&&!(t.cwd&&tool==='claude')){
      t.cwd=cwd;this.project(cwd)
      if(tool==='antigravity'&&this.data.directories[id]!==cwd){this.data.directories[id]=cwd;this.save()}
      this.touch()
    }
    t.project=this.data.manual[id]||this.data.bindings[t.cwd]||'未归类'
    return t
  }
  state(t,state,need,at=Date.now()){
    if(t.prompt){state='wait';need=t.prompt.kind}
    if(this.data.passed[t.id]>=at&&state==='review')state='done'
    if(t.state!==state||t.need!==need||t.eventPrompt!==t.prompt?.key){
      t.eventId=t.prompt?.key||t.id+'-'+state+'-'+(need||'')+'-'+at;t.eventPrompt=t.prompt?.key
    }
    if(t.state!==state||state!=='run')t.since=at
    t.state=state;t.need=need;t.at=at
    if(state==='run')t.loginNeeded=false
    if(state!=='run')delete t.stopping
    this.touch()
    if(state==='review')this.summarize?.(t)
  }
  // 同一家的用量会从接口和日志两处来，只认更新的那次
  quota(tool,r,at=Date.now()){
    const e=this.engines[tool],[a,b]=[r?.primary,r?.secondary]
    if(!a||!(at>(e.quotaAt||0)))return
    e.quotaAt=at
    e.quota={pct:Math.round(a.usedPercent??a.used_percent),weekly:b?Math.round(b.usedPercent??b.used_percent):undefined,reset:a.resetsAt??a.resets_at,weekReset:b?.resetsAt??b?.resets_at}
    this.touch()
  }
  fail(t,error){
    t.error=clip(error?.message||error,600)||'执行出错，请在电脑上查看'
    t.reset=t.error.match(/(?:reset|retry|恢复|重试|resets)[^\n]{0,80}/i)?.[0]
    if(/not logged|login|credential|api key|unauthorized/i.test(t.error)){
      t.loginNeeded=true;t.error='请先在电脑完成该命令行工具的登录配置'
    }
    this.state(t,'wait','fail')
  }
  take(t,mode){
    const q=t.queue.filter(x=>!mode||x.mode===mode)
    t.queue=t.queue.filter(x=>!q.includes(x))
    if(q.length)this.touch()
    return q.map(x=>x.text).join('\n')
  }
  sleep(t,ms,signal){
    this.wake(t)
    return new Promise(resolve=>{
      const finish=(text='')=>{
        clearTimeout(timer);signal?.removeEventListener('abort',abort);this.waiters.delete(t.id);resolve(text)
      }
      const abort=()=>finish()
      const timer=setTimeout(abort,ms)
      this.waiters.set(t.id,finish)
      signal?.addEventListener('abort',abort,{once:true})
      if(signal?.aborted)abort()
    })
  }
  wake(t,text){this.waiters.get(t.id)?.(text)}
  close(){clearInterval(this.clientTimer);this.policy.release(undefined,'ask');for(const finish of this.waiters.values())finish()}
  async action(a){
    const {type,id,key,tool,policy}=a,d=this.data
    if(type==='leave'){this.detach('头显应用已退出');return {}}
    const text=typeof a.text==='string'?a.text.trim():''
    let project=title(a.project).trim()
    if(['set_policy','reset_all_ask','reset_all_follow'].includes(type)){
      this.policy.set(type==='set_policy'?{id,tool,policy}:type==='reset_all_ask'?{reset_all_ask:true}:{reset_all:true});return {}
    }
    if(type==='summary'){
      if(a.enabled&&!this.summaryReady)throw Error('请先在电脑配置豆包')
      d.summarize=!!a.enabled;this.save();return {}
    }
    if(['rename','remove'].includes(type)){
      if(!d.projects.includes(project)||project==='未归类')throw Error('项目不可修改')
      const name=title(text)
      if(type==='rename'&&(!name||d.projects.includes(name)))throw Error('请输入不同的项目名')
      if(type==='remove'&&[...this.tasks.values()].some(x=>x.project===project))throw Error('仅可移除空项目')
      d.projects=d.projects.flatMap(x=>x===project?(type==='remove'?[]:[name]):[x])
      for(const m of [d.bindings,d.manual])for(const k in m)if(m[k]===project)m[k]=type==='remove'?'未归类':name
      for(const t of this.tasks.values())if(t.project===project)t.project=name
      this.save();return {}
    }
    if(['new','send','queue'].includes(type)&&(!text||text.length>5000))throw Error('请输入 1 到 5000 个字符')
    if(type==='new'){
      if(!tools.includes(tool)||!valid(policy)||!isAbsolute(a.cwd||''))throw Error('请选择引擎、权限和绝对路径')
      const cwd=realpathSync(a.cwd)
      if(!statSync(cwd).isDirectory())throw Error('目录不存在')
      const t=await this.create(tool,cwd,text,policy)
      if(project&&d.projects.includes(project)&&t.project!==project)d.manual[t.id]=t.project=project
      d.sessions[t.id]=policy;this.save()
      return {id:t.id}
    }
    const t=this.tasks.get(id)
    if(!t)throw Error('会话已关闭')
    if(['answer','accept','decline','accept_auto'].includes(type))this.policy.answer(t,a)
    else if(type==='move'){
      if(!project){
        project='新项目';let i=1
        while(d.projects.includes(project))project='新项目 '+(++i)
        d.projects.push(project)
      }
      // 多台电脑共用一行项目时，这台可能还没有同名项目
      if(!d.projects.includes(project)){if(!a.create)throw Error('项目已移除');d.projects.push(project)}
      d.manual[t.id]=t.project=project;this.save()
    }else if(type==='pass'&&t.state==='review'&&a.eventId===t.eventId){
      d.passed[t.id]=Math.max(Date.now(),t.at);this.state(t,'done');this.save()
    }else if(type==='undo'||type==='swap'){
      const q=t.queue.find(x=>x.key===key)
      if(!q)throw Error('消息已经发出')
      if(type==='swap')q.mode=q.mode==='step'?'round':'step'
      else{t.queue=t.queue.filter(x=>x!==q);this.touch();return {text:q.text}}
    }else if(type==='stop'&&(t.state==='run'||t.prompt)&&!t.stopping){
      if(a.eventId!==t.eventId)throw Error('轮次已变化')
      t.stopping=true;t.stoppedAt=Date.now();this.touch()
      try{await this.stop(t);this.policy.release(t);this.wake(t)}catch(e){delete t.stopping;this.touch();throw e}
    }else if((type==='queue'||type==='send')&&t.state==='run'&&!t.stopping){
      if(!t.live)throw Error('当前仅监控，尚未接入控制')
      t.queue.push({key:randomUUID(),text,mode:a.mode==='round'?'round':'step'})
    }else if(type==='send'&&!t.prompt&&t.state!=='run'){
      if(t.need&&t.need!=='fail'&&t.state!=='halt')throw Error('此请求需要在电脑上处理')
      if(this.waiters.has(id))this.wake(t,text)
      else if(t.plugin){t.queue.push({key:randomUUID(),text,mode:'round'});this.state(t,'run')}
      else await this.resume(t,text)
    }else throw Error('操作已过期或等待单独审批')
    this.touch();return {}
  }
  snapshot(){
    const d=this.data
    const engines={}
    for(const [tool,e] of Object.entries(this.engines)){
      const latest=[...this.tasks.values()].filter(t=>t.tool===tool).sort((a,b)=>b.at-a.at)[0]
      engines[tool]={...e,loginNeeded:!!latest?.loginNeeded,hookLive:[...this.tasks.values()].some(t=>t.tool===tool&&t.hookAt>Date.now()-600000)}
    }
    return {online:true,now:Date.now(),projects:d.projects,bindings:d.bindings,workspaces:[...this.workspaces],engines,global:d.global,defaults:d.defaults,summarize:d.summarize,summaryReady:!!this.summaryReady,
      tasks:[...this.tasks.values()].filter(t=>t.prompt||t.state==='run'||t.at>Date.now()-172800000).map(t=>{
        let msgAt=0
        for(const row of t.messages)if(row.at>msgAt)msgAt=row.at
        const lastAt=t.prompt||t.state==='run'?Math.max(msgAt,t.at||0):(msgAt||t.at||0)
        const {raw,proc,changes,log,askedAt,ranAt,...rest}=t
        return {...rest,lastAt,policy:this.policy.get(t),summary:d.summarize&&d.summaries[t.id]?.event===t.eventId?d.summaries[t.id].text:undefined}
      }).sort((a,b)=>b.lastAt-a.lastAt)}
  }
}

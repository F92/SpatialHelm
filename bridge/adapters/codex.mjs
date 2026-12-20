import {connect} from '../rpc.mjs'
import {append,steps,title,clip} from '../store.mjs'
import {questions} from '../hooks/handler.mjs'
import {diff} from '../diff.mjs'
const input=text=>[{type:'text',text,text_elements:[]}]
const progress={name:'pico_progress',type:'function',
  description:'Report the current ordered task checklist to the headset at the beginning and after each completed step. done is the count of completed steps from the start.',
  inputSchema:{type:'object',properties:{steps:{type:'array',items:{type:'string'}},done:{type:'integer'}},required:['steps','done'],additionalProperties:false}}

// 跟随电脑：不覆盖，用 Codex 自己的配置
export const options=p=>p==='follow'?{}:({sandbox:p==='read-only'?'read-only':'workspace-write',approvalPolicy:p==='auto'?'never':'untrusted',approvalsReviewer:'user'})
export function merge(s,list){
  for(const r of list){
    const at=r.updatedAt*1000
    if(at<Date.now()-172800000&&r.status?.type!=='active')continue
    const t=s.get('codex',r.id,r.cwd,at)
    t.name=title(r.name)||t.name||title(r.preview)||'未命名会话'
    if(!t.owned&&r.status?.type==='active'&&at>Date.now()-300000)s.state(t,'run',undefined,at)
    else if(!t.owned&&t.at===at&&t.state==='review')s.state(t,'review',undefined,at)
  }
}
export function codex(s,cwd,factory=connect){
  const engine=s.engines.codex
  const rpc=factory(cwd,event,()=>{
    engine.connected=false
    for(const t of s.tasks.values())if(t.tool==='codex'&&t.owned){
      t.owned=false;t.live=false;s.policy.release(t);if(t.turn)s.fail(t,'Codex 连接已断开')
    }
    s.touch()
  })
  const quota=r=>s.quota('codex',r)
  async function sync(){
    rpc.call('account/rateLimits/read',{}).then(v=>quota(v.rateLimits)).catch(()=>{})
    let cursor
    do{
      const page=await rpc.call('thread/list',{limit:80,cursor,sourceKinds:['cli','vscode','exec','appServer','unknown']})
      merge(s,page.data);cursor=page.nextCursor
      if(page.data.at(-1)?.updatedAt*1000<Date.now()-172800000)break
    }while(cursor)
    s.touch()
  }
  async function event({method,params:p={},id}){
    const t=s.tasks.get('codex:'+p.threadId)
    if(method==='account/rateLimits/updated')quota(p.rateLimits)
    if(!t?.owned){if(id!=null)rpc.reject(id);return}
    if(id!=null){
      if(method==='item/tool/call'&&p.tool==='pico_progress'){
        const ok=Array.isArray(p.arguments?.steps)&&Number.isInteger(p.arguments.done)
        if(ok){steps(t,p.arguments.steps,p.arguments.done);s.touch()}
        return rpc.reply(id,{success:ok,contentItems:[{type:'inputText',text:ok?'recorded':'invalid steps'}]})
      }
      if(method==='item/tool/requestUserInput'){
        const list=questions(p.questions)
        if(p.questions.some(q=>q.isSecret)||!list.length)return rpc.reply(id,{answers:{}})
        const r=await s.policy.gate(t,{kind:'ask',questions:list,text:list[0].question})
        if(r.answers)append(t,'me',r.answers.join('\n'))
        return rpc.reply(id,{answers:r.answers?Object.fromEntries(list.map((q,i)=>[q.id,{answers:[r.answers[i]]}])):{}})
      }
      if(/^item\/(commandExecution|fileChange|permissions)\/requestApproval$/.test(method)){
        const perms=method.includes('/permissions/')
        const restricted=!!(perms||p.networkApprovalContext||p.additionalPermissions||p.grantRoot)
        const r=await s.policy.gate(t,{kind:'cmd',restricted,
          text:clip(p.command||t.changes?.[p.itemId]||p.grantRoot||JSON.stringify(p.permissions)||'申请修改工作区'),
          why:clip(p.reason||'请求操作工作区')+(restricted?' · 需要额外权限，仅可手动确认':'')})
        const allow=r.decision==='allow'
        if(perms)return rpc.reply(id,{permissions:allow?p.permissions:{},scope:'turn',strictAutoReview:true})
        return rpc.reply(id,{decision:allow?'accept':'decline'})
      }
      return rpc.reject(id)
    }
    const m=p.item
    if(method==='turn/started'){t.turn=p.turn.id;s.state(t,'run')}
    else if(method==='turn/plan/updated')steps(t,p.plan)
    else if(method==='turn/diff/updated')t.files=diff(clip(p.diff,128000))
    else if(method==='item/agentMessage/delta')t.partial=clip((t.partial||'')+p.delta,14000)
    else if(method==='item/started'||method==='item/completed'){
      const complete=method==='item/completed'
      if(m.type==='fileChange'){
        t.changes??={};t.changes[m.id]=m.changes.map(c=>c.path).join('\n')
      }
      if(m.type==='commandExecution')t.now=title(m.command)
      if(m.type==='agentMessage'||m.type==='plan'){
        if(complete){t.partial='';append(t,'agent',m.text);s.media?.(t)}
        if(m.type==='plan')t.plan=m.text
      }
      if(m.type==='collabAgentToolCall')t.subs=[...new Set([...t.subs,...(m.receiverThreadIds||[]).map(x=>title(m.tool+' · '+x))])]
      if(complete&&t.turn&&!t.stopping&&t.queue.some(q=>q.mode==='step')){
        const q=t.queue.filter(x=>x.mode==='step'),text=s.take(t,'step')
        try{await rpc.call('turn/steer',{threadId:t.raw,expectedTurnId:t.turn,input:input(text)});append(t,'me',text)}
        catch{t.queue.unshift(...q)}
      }
    }else if(method==='turn/completed'){
      s.policy.release(t);delete t.turn;t.partial=''
      if(!s.isClientActive()){t.queue=[];t.owned=false;t.live=false}
      if(t.stopping||p.turn.status==='interrupted')s.state(t,'halt','halt')
      else if(p.turn.status!=='completed')s.fail(t,p.turn.error?.message)
      else if(t.queue.length&&s.isClientActive())await begin(t,s.take(t)).catch(()=>{})
      else s.state(t,'review')
    }else return
    s.touch()
  }
  async function begin(t,text){
    const policy=s.policy.get(t)
    // 轮次参数会沿用到后面，头显改过权限再切回跟随时，要先退回逐条询问
    const {sandbox,...rest}=options(policy==='follow'&&t.applied&&t.applied!=='follow'?'ask':policy)
    t.owned=true;t.live=true;t.started=Date.now();t.steps=[];t.subs=[];t.done=0;t.files=[];t.now='正在连接 Codex'
    t.applied=policy;s.state(t,'run');append(t,'me',text)
    try{
      const {turn}=await rpc.call('turn/start',{threadId:t.raw,input:input(text),...rest,...(sandbox?{sandboxPolicy:{type:sandbox==='read-only'?'readOnly':'workspaceWrite',networkAccess:false}}:{})})
      if(t.state==='run')t.turn=turn.id
    }catch(e){s.fail(t,e);throw e}
  }
  async function resume(t,text){
    if(!t.owned){
      if(!t.cwd)throw Error('没有工作目录，无法续接')
      const r=await rpc.call('thread/resume',{threadId:t.raw,cwd:t.cwd,...options(s.policy.get(t)),excludeTurns:true})
      if(r.thread.status?.type==='active')throw Error('原会话仍在运行')
    }
    return begin(t,text)
  }
  return {sync,close:rpc.close,resume,
    async init(){
      await rpc.init();engine.connected=true;s.touch()
      await sync()
    },
    async create(cwd,text,p){
      const r=await rpc.call('thread/start',{cwd,...options(p),ephemeral:false,dynamicTools:[progress],
        developerInstructions:'默认用中文。多步任务请先用 pico_progress 报告步骤，每完成一步再报告实际进度。不得绕过沙盒、泄露凭据或为取得权限而改动安全策略。'})
      const t=s.get('codex',r.thread.id,cwd);s.data.sessions[t.id]=p
      await begin(t,text);return t
    },
    stop(t){if(!t.turn)throw Error('轮次还未就绪');return rpc.call('turn/interrupt',{threadId:t.raw,turnId:t.turn})}
  }
}

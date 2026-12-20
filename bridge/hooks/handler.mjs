import {readonly} from '../policy.mjs'
import {append,clip,steps,title} from '../store.mjs'
import {trace} from '../scan.mjs'
import {capture} from '../diff.mjs'
import {isAbsolute,basename} from 'node:path'

const deny='用户在 PICO 头显中拒绝了此操作',ro='PICO 主控台当前设为只读模式',timeout='头显未响应，转交桌面确认'
export function questions(items){
  return items.map((q,i)=>({id:q.id||String(i),question:clip(q.question),header:title(q.header),multi:!!q.multiSelect,
    options:(q.options||[]).map(o=>({label:clip(o.label||o,240),description:clip(o.description,800)}))}))
}
function decision(ag,event,r,updatedInput){
  if(r.decision==='passthrough')return {}
  const reason=r.text||(r.policy==='read-only'?ro:r.decision==='ask'?timeout:deny)
  const d=r.decision==='allow'?'allow':r.decision==='ask'?'ask':'deny'
  if(ag)return d==='allow'?{decision:'allow'}:{decision:d==='ask'?'force_ask':d,reason}
  if(event==='PermissionRequest')return d==='ask'?{}:{hookSpecificOutput:{hookEventName:event,decision:d==='allow'?{behavior:'allow',updatedInput}:{behavior:'deny',message:reason}}}
  return {hookSpecificOutput:{hookEventName:event,permissionDecision:d,...(d==='allow'?(updatedInput?{updatedInput}:{}):{permissionDecisionReason:reason})}}
}
export function handler(s,scanner,ms=42000){
  const seen=new Map()
  return async function handle(tool,e,signal){
    const ag=tool==='antigravity',dsh=tool==='dsh',event=e.hookEventName||e.hook_event_name||e.event
    const id=ag?e.conversationId:dsh?e.id:e.session_id
    const cwd=e.cwd||e.workspacePaths?.[0]
    if(!id)return {}
    if(dsh&&event==='sync'&&!s.tasks.has('dsh:'+id))return {}
    const t=s.get(tool,id,cwd)
    t.live=true;t.hookAt=Date.now()
    if(e.permission_mode&&t.mode!==e.permission_mode){t.mode=title(e.permission_mode);s.touch()}
    if(dsh&&event==='sync'){
      if(!t.plugin){t.plugin=true;s.touch()}
      if(e.ack&&t.queue.some(q=>q.key===e.ack)){
        t.queue=t.queue.filter(q=>q.key!==e.ack);s.touch()
      }
      if(e.status==='idle'&&t.stopping)s.state(t,'halt','halt')
      else if(e.status==='idle'&&!t.queue.length&&t.state==='run'&&t.lastPluginState==='running')s.state(t,'review')
      t.lastPluginState=e.status
      if(e.status==='running'&&!t.stopping&&t.state!=='run'&&!t.prompt)s.state(t,'run')
      if(t.applied!==e.applied){t.applied=e.applied;s.touch()}
      if(!s.isClientActive())return {policy:e.applied&&e.applied!=='ask'?'ask':undefined,stop:!!t.stopping}
      const policy=s.policy.get(t)
      // 跟随电脑时不下发权限；只有头显之前改过，才退回逐条询问
      const want=policy==='follow'?(e.applied&&e.applied!=='ask'?'ask':undefined):t.requestPolicy||((policy!=='ask'||s.data.sessions[t.id])?policy:undefined)
      return {policy:want,stop:!!t.stopping,message:t.stopping?undefined:t.queue[0]}
    }
    if(ag&&isAbsolute(e.transcriptPath||'')&&basename(e.transcriptPath)==='transcript.jsonl')scanner?.extra.set(e.transcriptPath,id)
    if(ag&&cwd)scanner?.dirs.set(id,cwd)
    if(!dsh)t.applied=s.policy.get(t)
    if(ag&&e.artifactDirectoryPath)s.artifacts?.(t,e.artifactDirectoryPath)
    const name=e.tool_name||e.toolCall?.name||e.tool||'',input=e.tool_input||e.toolCall?.args||{}
    const once=[id,event,e.invocationId||e.requestId||e.toolCall?.id||e.tool_use_id].join(':')
    if(!once.endsWith(':')&&seen.has(once))return {}
    const remember=()=>{if(!once.endsWith(':')){seen.set(once,true);if(seen.size>2000)seen.delete(seen.keys().next().value)}}
    if(event==='StopFailure'){
      s.fail(t,e.error_details||e.last_assistant_message||e.error);return {}
    }
    // 在电脑上又说了新的话或重新打开会话：之前的“停下”只管上一轮
    if(t.stopping&&(event==='UserPromptSubmit'||event==='SessionStart'&&e.source!=='compact')){delete t.stopping;s.touch()}
    if(t.stopping){
      if(!ag||['PreInvocation','PostInvocation','Stop'].includes(event)){
        s.state(t,'halt','halt')
        if(ag)return event==='Stop'?{}:{injectSteps:[{errorMessage:{userMessage:'已从 PICO 主控台请求停止'}}],terminationBehavior:'terminate'}
        return {continue:false}
      }
      if(event==='PreToolUse')return {decision:'deny',reason:'已请求停止'}
    }
    if(event==='Stop'){
      if(ag&&(e.terminationReason!=='NO_TOOL_CALL'||e.fullyIdle!==true))return {}
      if(e.last_assistant_message)append(t,'agent',e.last_assistant_message)
      // 这一轮都结束了，还挂着的批准一定已在电脑上处理过
      if(tool==='claude')for(const a of [...s.policy.pending.values()])if(a.t===t&&!a.card.inner)a.finish({decision:'ask'})
      if(t.state!=='halt'){
        s.state(t,'review')
        if(!s.dry&&t.edited)capture(s,t)
        if(!s.isClientActive()||e.continuationActive||e.stop_hook_active)return {}
        const msg=s.take(t)||await s.sleep(t,ag&&t.proc?Math.min(ms,4000):ms,signal)
        if(t.stopping){s.state(t,'halt','halt');return ag?{}:{continue:false}}
        if(msg){append(t,'me',msg);t.askedAt=Date.now();s.state(t,'run');return ag?{decision:'continue',reason:msg}:{rewake:msg}}
      }
      return {}
    }
    if(event==='SessionStart'||event==='UserPromptSubmit'){
      if(e.prompt)append(t,'me',e.prompt)
      if(event==='UserPromptSubmit'){t.askedAt=Date.now();s.state(t,'run')}
      return {}
    }
    // 子任务和清单的事件可能晚于主对话结束才到：只给正在跑的续时间，不把已结束的翻回去
    if(e.agent_id||/^(?:Subagent|Task)/.test(event)){if(t.state==='run')s.state(t,'run')}
    else{t.ranAt=Date.now();s.state(t,'run')}
    if(['PreInvocation','PostInvocation'].includes(event)){
      remember()
      if(event==='PreInvocation'&&e.lastUserInput)append(t,'me',e.lastUserInput)
      if(!s.isClientActive())return {}
      const msg=s.take(t,'step')
      if(msg)append(t,'me',msg)
      return msg?{injectSteps:[{userMessage:msg}],terminationBehavior:''}:{}
    }
    if(event==='TaskCreated'){t.steps.push(title(e.task_subject||e.task_id));t.now=t.steps[t.done]}
    if(event==='TaskCompleted')t.done=Math.min(t.steps.length,t.done+1)
    if(event==='SubagentStart')t.subs.push(title(e.agent_id||e.agent_type))
    if(event==='SubagentStop')t.subs=t.subs.filter(x=>x!==title(e.agent_id||e.agent_type))
    if(event==='PostToolUse'){
      remember();trace(t,name,input)
      if(!s.dry&&!readonly(name)){t.edited=true;capture(s,t)}
      s.media?.(t,input)
      if(!s.isClientActive())return {}
      const msg=!ag&&s.take(t,'step')
      if(msg){append(t,'me',msg);return {hookSpecificOutput:{hookEventName:event,additionalContext:msg}}}
    }
    if(!['PreToolUse','PermissionRequest','approval'].includes(event))return {}
    t.now=title(name)
    if(!s.isClientActive())return dsh?{decision:'ask'}:{}
    const p=s.policy.get(t),talk=name==='AskUserQuestion'||name==='ExitPlanMode'
    // Claude 真要问时会另发 PermissionRequest，所以执行前这一步交给电脑自己的权限模式判断
    if(tool==='claude'&&event==='PreToolUse'&&!talk&&(p==='follow'||p==='auto'))return {}
    if(readonly(name)&&!(p==='follow'&&event!=='PreToolUse'))return dsh?{decision:'allow'}:decision(ag,event,{decision:'allow'})
    let card={kind:'cmd',why:clip(e.reason||input.description||input.toolSummary||name,450),text:clip(input.command||input.CommandLine||input.file_path||input.TargetFile||input.Path||input.path||e.reason||name)}
    if(name==='AskUserQuestion'&&input.questions?.length){
      card={kind:'ask',questions:questions(input.questions),text:clip(input.questions[0].question)}
    }else if(name==='ExitPlanMode'){
      const plan=clip(input.plan||e.plan||t.messages.findLast(m=>m.role==='agent')?.text||'',10000)
      if(!plan)return decision(false,event,{decision:'ask'})
      card={kind:'plan',text:plan}
    }
    if(e.agent_id)card.inner=true
    const r=await s.policy.gate(t,card,signal)
    if(dsh)return r.decision==='passthrough'?{decision:'ask'}:r
    if(card.kind==='plan'&&r.decision==='allow'){
      const lines=card.text.split('\n').filter(x=>/^\s*(?:\d+[.、)]|[-*])\s*/.test(x))
      steps(t,lines.length?lines:[card.text],0)
    }
    if(r.answers){
      const answers=Object.fromEntries(card.questions.map((q,i)=>[q.question,r.answers[i]]))
      append(t,'me',r.answers.join('\n'));return decision(false,event,r,{...input,answers})
    }
    return decision(ag,event,r)
  }
}

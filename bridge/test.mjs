import assert from 'node:assert/strict'
import {utimesSync,mkdtempSync,writeFileSync,mkdirSync,readFileSync,existsSync,rmSync,appendFileSync,realpathSync,chmodSync} from 'node:fs'
import {tmpdir} from 'node:os'
import {join,dirname} from 'node:path'
import {randomUUID} from 'node:crypto'
import {zstdCompressSync} from 'node:zlib'
import {once} from 'node:events'
import {Store} from './store.mjs'
import {Scanner} from './scan.mjs'
import {handler} from './hooks/handler.mjs'
import {exchange} from './hooks/client.mjs'
import {ipc,api} from './transport.mjs'
import {locate,configs} from './paths.mjs'
import {setup} from './setup-agents.mjs'
import {apply} from './dsh-plugin/index.mjs'
import {args} from './adapters/dsh.mjs'
import {run} from './adapters/cli.mjs'
import {codex,options} from './adapters/codex.mjs'
import {merge} from './pair.mjs'
import {diff} from './diff.mjs'
import {Images} from './images.mjs'
import {usage as claudeUsage,args as claudeArgs} from './adapters/claude.mjs'

const base=realpathSync(mkdtempSync(join(tmpdir(),'desk-')))
process.env.HOME=base
const put=(rel,data)=>{
  const file=join(base,rel)
  mkdirSync(dirname(file),{recursive:true})
  writeFileSync(file,data);return file
}
const line=o=>JSON.stringify(o)+'\n'
const s=new Store(join(base,'private')),scanner=new Scanner(s,base),hook=handler(s,scanner,25)
let sock
try{
const backup=join(base,'backup')
const cfg=configs(base)
const old='{"hooks":{"PreToolUse":[{"hooks":[{"command":"keep"}]}]},"env":{"test":"safe"}}'
put('.claude/settings.json',old)
put('.dsh/profiles/desktop/cordis.patch.yml','- id: user\n  disabled: true')
for(const v of ['2.9','2.11'])chmodSync(put('Library/Application Support/Claude/claude-code/'+v+'/b/claude.app/Contents/MacOS/claude',''),0o700)
assert(locate('claude',base,'').includes('2.11'))
for(let i=0;i<2;i++)setup('--install',base,backup)
assert.equal(JSON.parse(readFileSync(cfg.claude)).hooks.PreToolUse.length,2)
assert.equal(JSON.parse(readFileSync(cfg.antigravity))['pico-desk'].PreToolUse[0].hooks[0].timeout,600)
assert.match(readFileSync(cfg.dsh,'utf8'),/insert:/)
setup('--uninstall',base,backup)
assert.equal(readFileSync(cfg.claude,'utf8'),old)
assert(!existsSync(cfg.antigravity))
assert.equal(readFileSync(cfg.dsh,'utf8'),'- id: user\n  disabled: true')
const head=['--print','--verbose','--output-format','stream-json']
assert.deepEqual(claudeArgs('i','follow'),[...head,'--session-id','i'])
assert.deepEqual(claudeArgs('i','read-only',true),[...head,'--resume','i','--permission-mode','plan'])
assert.deepEqual(claudeArgs('i','ask').slice(-2),['--permission-mode','default'])
// Claude 用量：有报告就显示，没登录写明原因，一时取不到保留上次的
const report=limits=>line({type:'system'})+line({type:'assistant',message:{content:[]},usage_report:{rate_limits:limits&&{limits}}})
const meter=async(out,loggedIn=true)=>{await claudeUsage(s,async(_,a)=>a[0]==='auth'?JSON.stringify({loggedIn}):out,'claude',base);return s.engines.claude}
const full={pct:38,reset:946684800,weekly:12}
assert.deepEqual((await meter(report([{kind:'session',percent:37.6,resets_at:'2000-01-01T00:00:00Z'},{kind:'weekly_all',percent:12,resets_at:null},{kind:'weekly_scoped',percent:90}]))).quota,full)
assert.deepEqual((await meter(report(null))).quota,full);assert(!s.engines.claude.usage)
assert.equal((await meter('坏了',false)).usage,'login');assert(!s.engines.claude.quota)
const note=t=>put('Library/Application Support/Claude/plan-usage-history.json',JSON.stringify({version:2,samples:[{t:1,org:'x',u:{fh:1,sd:1}},{t,org:'x',u:{fh:57,sd:62}}]}))
const soon=Date.now()-600000,past=Date.now()-7200000
note(soon);assert.deepEqual((await meter('',false)).quota,{pct:57,weekly:62,at:soon})
note(past);assert(!(await meter('',false)).quota);assert.deepEqual(s.engines.claude.noted,{pct:57,weekly:62,at:past})
assert.equal((await meter(report([{kind:'session',percent:5}]))).quota.pct,5);assert(!s.engines.claude.noted)
console.log('通过 · 配置备份、重复安装、还原、内置命令定位与 Claude 用量')

const huge=put('.claude/projects/a/c.jsonl',line({type:'user',cwd:base,message:{content:'首句'}})+' '.repeat(40000000)+'\n'+line({type:'custom-title',customTitle:'独立标题'})+line({type:'assistant',message:{content:'末句'}}))
const raw=randomUUID()
put('.codex/session_index.jsonl',line({id:raw,thread_name:'索引'}))
put('.codex/sessions/2000/01/02/rollout-'+raw+'.jsonl',line({type:'session_meta',payload:{id:raw,cwd:base}})+line({type:'event_msg',payload:{type:'task_complete',last_agent_message:'完成'}}))
put('.gemini/antigravity/brain/g/.system_generated/logs/transcript.jsonl',line({type:'USER_INPUT',content:'开始',cwd:base})+line({type:'PLANNER_RESPONSE',content:'回复',tool_calls:[{name:'update_steps',args:{steps:JSON.stringify([{title:'第一步',status:'done'},{title:'第二步'}])}},{name:'invoke_subagent',args:{task_name:'子工作'}}]}))
put('.dsh/storages/workspace.json',line({tables:{workspaces:{w:{path:base,sessionIds:['session-1']}}}}))
const cache='.dsh/storages/session_projcache/sessions/session-1.json'
const projection=rows=>put(cache,line({record:{identity:{cwd:base},rows:Object.fromEntries(Object.entries(rows).map(([k,val])=>[k,{val}]))}}))
projection({sessionListMetadata:{blank:true},sessionStats:{turns:0},turnBoundary:{openTurnStartSeq:null}})
await scanner.scan()
assert.equal(s.tasks.size,3)
assert(scanner.tail.bytes<5000000)
const c=s.tasks.get('claude:c'),g=s.tasks.get('antigravity:g')
assert.equal(c.name,'独立标题');assert.equal(c.messages.at(-1).text,'末句')
assert.equal(g.done,1);assert.equal(g.steps.length,2);assert.equal(g.subs.length,1)
const count=scanner.tail.bytes
await scanner.scan();assert.equal(scanner.tail.bytes,count)
const delta=line({type:'assistant',message:{content:'增量'}})
appendFileSync(huge,delta)
projection({sessionListMetadata:{blank:false},userQuestions:{questions:{active:[],settled:[]}},turnBoundary:{openTurnStartSeq:2},todos:[{text:'任务',done:true}],title:'会话',permissions:{preset:'read-only'},agentTeam:{tasks:[{name:'队员'}]},inbox:{queues:{'next-turn':[{text:'稍后'}]}}})
put('.dsh/sessions/a/session-1/session.lock','')
put('.dsh/sessions/a/session-1/session.v4.jsonl.zstd',zstdCompressSync(Buffer.from(line({type:'user/message',data:{source:{kind:'runtime-context'},content:[{type:'text',text:'隐藏'}]}})+line({type:'assistant/message',data:{content:[{type:'text',text:'正文'}]}}))))
await scanner.scan()
assert.equal(scanner.tail.bytes-count,Buffer.byteLength(delta))
assert.equal(c.messages.at(-1).text,'增量')
const t=s.tasks.get('dsh:session-1')
assert.equal(t.messages.length,1);assert(t.locked);assert.equal(t.messages.at(-1).text,'正文');assert.equal(t.state,'run');assert.equal(t.done,1);assert.equal(t.inbox.length,1)
assert.equal(t.actual.preset,'read-only')
// 对话只留人和助手说的话；末尾全是工具输出时，要往前多读
const talk=put('.claude/projects/a/talk.jsonl',line({type:'user',cwd:base,message:{content:'开头'}})+' '.repeat(90000)+'\n'
  +Array.from({length:8},(_,i)=>line({type:'user',message:{content:'问'+i}})+line({type:'assistant',message:{content:[{type:'text',text:'答'+i},{type:'tool_use',name:'Bash',input:{command:'ls '+i}}]}})).join('')
  +line({type:'user',message:{content:[{type:'tool_result',content:'x'.repeat(9000)}]}}).repeat(20)
  +line({type:'user',isMeta:true,message:{content:'元信息'}})+line({type:'user',isCompactSummary:true,message:{content:'摘要'}})
  +line({type:'user',origin:{kind:'task-notification'},message:{content:'通知'}})+line({type:'user',message:{content:'[Request interrupted by user]'}})
  +line({type:'user',cwd:join(base,'sub'),message:{content:'<system-reminder>提醒</system-reminder>接着做'}}))
put('.gemini/antigravity/brain/h/.system_generated/logs/transcript.jsonl',line({type:'USER_INPUT',content:'<USER_REQUEST>\n看看日志\n</USER_REQUEST>\n<ADDITIONAL_METADATA>\n时间\n</ADDITIONAL_METADATA>',cwd:base}))
// 客户端自己加的整段文字、改过重发的旧话、Codex 的内部审查，都不算对话
put('.claude/projects/a/wrap.jsonl',line({type:'user',uuid:'a',cwd:base,message:{content:'<system-reminder>提醒</system-reminder>\n\nBackground (from the session that started this one):\n背景\n\nTask:\n查一下日志\n\nShared notes folder for this group of sessions (x): /tmp/x'}})
  +line({type:'assistant',uuid:'b',message:{content:[{type:'text',text:'查好了'}]}})
  +line({type:'user',uuid:'c',parentUuid:'b',message:{content:'先发一半'}})+line({type:'user',uuid:'d',parentUuid:'b',message:{content:'<ide_opened_file>x.kt</ide_opened_file>\n改成 <b>粗体</b>，再看 <task-list>'}}))
const ask='<send_user_message_question_reply>\n'+JSON.stringify([{question:'用哪种？',answer:'第一种'},{question:'现在做？',answer:'做'}])+'\n</send_user_message_question_reply>'
const said=text=>line({type:'response_item',payload:{type:'message',role:'user',content:[{type:'input_text',text}]}})
put('.codex/sessions/2000/01/01/rollout-11111111-1111-4111-8111-111111111111.jsonl',line({type:'session_meta',payload:{id:'wrap',cwd:base,source:'vscode'}})
  +said('<environment_context>\n<cwd>/x</cwd>\n</environment_context>')+said('<task>\n评审文档\n</task>')+said(ask)+said(ask)
  +said('\n# Files pasted by the user:\n\n## "整段粘贴": /tmp/a.txt\n\n## My request:\n\n')+said('# Files mentioned by the user:\n\n## a.txt: /tmp/a.txt\n\n## My request for Codex:\n看这个文件'))
put('.codex/sessions/2000/01/01/rollout-22222222-2222-4222-8222-222222222222.jsonl',line({type:'session_meta',payload:{id:'guard',cwd:base,source:{subagent:{other:'guardian'}}}})+said('The following is the Codex agent history'))
await scanner.scan()
const k=s.tasks.get('claude:talk')
assert.deepEqual(k.messages.map(m=>m.text),['开头',...Array.from({length:8},(_,i)=>['问'+i,'答'+i]).flat(),'接着做'])
assert(k.messages.every(m=>['me','agent'].includes(m.role)));assert.equal(k.now,'ls 7');assert.equal(k.cwd,base);assert(!s.data.bindings[join(base,'sub')])
assert.equal(s.tasks.get('antigravity:h').name,'看看日志');s.tasks.delete('antigravity:h')
s.tasks.delete('claude:talk')
const texts=id=>s.tasks.get(id).messages.map(m=>m.text)
assert.deepEqual(texts('claude:wrap'),['查一下日志','查好了','改成 <b>粗体</b>，再看 <task-list>'])
assert.deepEqual(texts('codex:wrap'),['评审文档','用哪种？','第一种','现在做？','做','整段粘贴','看这个文件']);assert(!s.tasks.has('codex:guard'))
s.tasks.delete('claude:wrap');s.tasks.delete('codex:wrap')
// 说完、被打断、只敲了本机命令，都不算还在跑
const turn=(...list)=>list.map(([type,content,x])=>line({type,cwd:base,message:{content,...(type==='assistant'?{stop_reason:'end_turn'}:{})},...x})).join('')
const ended=turn(['user','做吧'],['assistant','做完了'])
put('.claude/projects/e/cut.jsonl',turn(['user','做吧'],['user',[{type:'text',text:'[Request interrupted by user]'}]]))
put('.claude/projects/e/local.jsonl',ended+turn(['user','<local-command-caveat>x</local-command-caveat>',{isMeta:true}],['user','<command-name>/model</command-name>'],['user','<local-command-stdout>ok</local-command-stdout>']))
put('.claude/projects/e/going.jsonl',ended+turn(['user','再来']))
await scanner.scan()
assert.deepEqual(['cut','local','going'].map(x=>s.tasks.get('claude:'+x).state),['review','review','run'])
// 结束之后才到的子任务事件不翻回去；主对话留下的“在跑”由日志纠正；没人回的批准一并收掉
const late=(name,x={})=>hook('claude',{session_id:'late',hook_event_name:name,cwd:base,...x})
await late('UserPromptSubmit',{prompt:'做吧'});const l=s.tasks.get('claude:late');assert.equal(l.state,'run')
const stale=late('PermissionRequest',{tool_name:'Write'});assert.equal(l.state,'wait')
put('.claude/projects/e/late.jsonl',ended)
await late('Stop');await stale;assert(!l.prompt);assert.equal(l.state,'review')
for(const name of ['SubagentStart','PostToolUse','SubagentStop'])await late(name,{agent_id:'x',tool_name:'Read'})
await late('TaskCompleted');assert.equal(l.state,'review')
await late('PostToolUse',{tool_name:'Read'});assert.equal(l.state,'run')
const at=new Date(Date.now()+20);utimesSync(join(base,'.claude/projects/e/late.jsonl'),at,at)
await scanner.scan();assert.equal(l.state,'run')
l.askedAt-=20000;l.log.at-=9000;l.ranAt-=9000;await scanner.scan();assert.equal(l.state,'review')
await late('UserPromptSubmit',{prompt:'再来'});l.ranAt=0;await scanner.scan();assert.equal(l.state,'run')
for(const x of ['cut','local','going','late'])s.tasks.delete('claude:'+x)
// Codex 用量跟着日志走；旧日志和别的额度不覆盖新的
const used=(id,pct,ago,x)=>put('.codex/sessions/2000/01/01/rollout-'+id.repeat(8)+'-1111-4111-8111-111111111111.jsonl',line({type:'event_msg',timestamp:new Date(Date.now()-ago).toISOString(),payload:{type:'token_count',rate_limits:{limit_id:'codex',primary:{used_percent:pct,resets_at:9},secondary:{used_percent:7,resets_at:8},...x}}}))
used('3',41.4,1000);await scanner.scan();assert.deepEqual(s.engines.codex.quota,{pct:41,weekly:7,reset:9,weekReset:8})
used('4',5,90000);used('5',99,0,{limit_id:'other'});await scanner.scan();assert.equal(s.engines.codex.quota.pct,41)
for(const x of ['3','4','5'])s.tasks.delete('codex:'+x.repeat(8)+'-1111-4111-8111-111111111111')
console.log('通过 · 四引擎扫描、40 MB 日志增量、压缩正文、空白草稿、步骤和子任务')

const claude=(name,x={})=>hook('claude',{session_id:'c',hook_event_name:name,...x})
const ag=(name,x={})=>hook('antigravity',{conversationId:'g',hookEventName:name,...x})
const gate=name=>ag('PreToolUse',{toolCall:{name,args:{CommandLine:'work'}}})
const decision=(t,type,extra={})=>s.action({id:t.id,key:t.prompt.key,type,...extra})
const policy=(t,p)=>s.action({type:'set_policy',id:t.id,policy:p})
assert.equal(s.policy.get(c),'follow')
// 跟随电脑：写入和命令不拦，真要问时才出卡片，提问照常
assert.deepEqual(await claude('PreToolUse',{tool_name:'Bash',tool_input:{command:'echo'},permission_mode:'auto'}),{})
assert.deepEqual(await claude('PreToolUse',{tool_name:'Read'}),{})
assert(!c.prompt);assert.equal(c.mode,'auto')
let f=claude('PermissionRequest',{tool_name:'Read',tool_input:{file_path:'/outside'}})
assert.equal(c.prompt.kind,'cmd');await decision(c,'accept');assert.equal((await f).hookSpecificOutput.decision.behavior,'allow')
f=claude('PreToolUse',{tool_name:'AskUserQuestion',permission_mode:'auto',tool_input:{questions:[{question:'甲'}]}})
assert.equal(c.prompt.kind,'ask');await decision(c,'answer',{text:'一'});await f
await policy(c,'auto')
assert.deepEqual(await claude('PreToolUse',{tool_name:'Bash',tool_input:{command:'echo'}}),{})
assert.equal((await claude('PermissionRequest',{tool_name:'Bash',tool_input:{command:'echo'}})).hookSpecificOutput.decision.behavior,'allow')
await policy(c,'inherit')
f=s.policy.gate(c,{kind:'cmd',text:'额外目录',restricted:true});await decision(c,'accept');assert.equal((await f).decision,'allow')
await s.action({type:'reset_all_ask'});assert.equal(s.policy.get(c),'ask')
assert.deepEqual(await gate('read_file'),{decision:'allow'})
await claude('SessionStart');await claude('UserPromptSubmit',{prompt:'任务'})
assert.equal((await claude('PreToolUse',{tool_name:'Read'})).hookSpecificOutput.permissionDecision,'allow')
let a=claude('PreToolUse',{tool_name:'Bash',tool_input:{command:'echo'}})
let b=gate('run_command')
assert.equal(c.prompt.kind,'cmd')
await assert.rejects(decision(c,'answer',{text:'yes'}))
await decision(c,'accept_auto')
assert.equal((await a).hookSpecificOutput.permissionDecision,'allow')
assert(!c.prompt);assert(g.prompt)
await decision(g,'decline')
assert.deepEqual(await b,{decision:'deny',reason:'用户在 PICO 头显中拒绝了此操作'})
await s.action({type:'set_policy',policy:'read-only'})
assert.deepEqual(await gate('write_file'),{decision:'deny',reason:'PICO 主控台当前设为只读模式'})
assert.equal(s.policy.get(c),'auto')
await s.action({type:'set_policy',tool:'antigravity',policy:'ask'})
a=gate('edit_file')
await policy(g,'auto');assert.deepEqual(await a,{decision:'allow'})
await s.action({type:'reset_all_ask'})
assert.equal(s.policy.get(g),'ask')
a=claude('PermissionRequest',{tool_name:'Write'});await decision(c,'accept')
assert.equal((await a).hookSpecificOutput.decision.behavior,'allow')
a=gate('run_command');s.policy.release(g,'ask')
assert.deepEqual(await a,{decision:'force_ask',reason:'头显未响应，转交桌面确认'})
a=claude('PreToolUse',{tool_name:'AskUserQuestion',tool_input:{questions:[{question:'甲',options:[{label:'一',description:'说明'}]},{question:'乙'}]}})
assert.equal(c.prompt.questions[0].options[0].description,'说明')
await policy(c,'auto');assert(c.prompt)
await decision(c,'answer',{answers:['一','二']})
assert.deepEqual((await a).hookSpecificOutput.updatedInput.answers,{甲:'一',乙:'二'})
a=claude('PreToolUse',{tool_name:'ExitPlanMode',tool_input:{plan:'1. 检查\n2. 完成'}})
await decision(c,'accept');await a;assert.equal(c.done,0);assert.equal(c.steps.length,2)
await claude('TaskCreated',{task_subject:'新增'});await claude('TaskCompleted');assert.equal(c.done,1)
await claude('SubagentStart',{agent_id:'x'});assert(c.subs.length);await claude('SubagentStop',{agent_id:'x'});assert.equal(c.subs.length,0)
console.log('通过 · 三级权限、挂起审批即时放行、只读、超时、提问与计划')
const queue=(t,mode='step')=>s.action({type:'queue',id:t.id,mode,text:'排队'})
await queue(c);let key=c.queue[0].key
await s.action({type:'swap',id:c.id,key});assert.equal(c.queue[0].mode,'round')
assert.equal((await s.action({type:'undo',id:c.id,key})).text,'排队')
await queue(c);assert.equal((await claude('PostToolUse',{tool_name:'Read'})).hookSpecificOutput.additionalContext,'排队')
await queue(c,'round');assert.deepEqual(await claude('Stop'),{rewake:'排队'})
await claude('StopFailure',{error_details:'rate limit resets 12:00'});assert.equal(c.need,'fail');assert(c.reset)
s.resume=(v)=>s.state(v,'run')
await s.action({type:'send',id:c.id,text:'重试'});assert.equal(c.state,'run')
await queue(g);assert.deepEqual(await ag('PreInvocation',{invocationId:'a'}),{injectSteps:[{userMessage:'排队'}],terminationBehavior:''})
assert.deepEqual(await ag('PreInvocation',{invocationId:'a'}),{})
await queue(g,'round')
assert.deepEqual(await ag('Stop',{terminationReason:'NO_TOOL_CALL',fullyIdle:true}),{decision:'continue',reason:'排队'})
s.stop=()=>{}
await s.action({type:'stop',id:g.id,eventId:g.eventId})
assert.deepEqual(await ag('PostInvocation'),{injectSteps:[{errorMessage:{userMessage:'已从 PICO 主控台请求停止'}}],terminationBehavior:'terminate'})
assert.equal(g.state,'halt')
await s.action({type:'move',id:g.id,project:''})
s.state(c,'review');await s.action({type:'pass',id:c.id,eventId:c.eventId})
put('v1/state.json',JSON.stringify({global:'ask',sessions:{x:'auto'}}))
const v1=new Store(join(base,'v1'));assert.equal(v1.data.global,'follow');assert.equal(v1.data.sessions.x,'auto')
const restored=new Store(join(base,'private'))
assert.equal(restored.data.manual[g.id],g.project);assert(restored.data.passed[c.id]);assert.equal(restored.policy.get(c),'auto')
console.log('通过 · 插话、撤回、切换、唤醒、失败重试、停止、持久化')

let emit,reply
const calls=[]
const client=codex(s,base,(_,callback)=>{
  emit=callback
  return {init:async()=>{},call:async(method,p)=>{
    calls.push({method,p})
    if(method==='thread/list')return {data:[{id:raw,updatedAt:Date.now()/1000,cwd:base}]}
    if(method==='thread/resume')return {thread:{}}
    if(method==='turn/start')return {turn:{id:'turn'}}
    return {}
  },reply:(id,x)=>reply=x}
})
await client.init();assert.equal(s.tasks.size,4)
const cod=s.tasks.get('codex:'+raw);assert.equal(cod.name,'索引')
await client.resume(cod,'继续');assert(calls.some(x=>x.method==='thread/resume'))
assert.equal(options('read-only').sandbox,'read-only')
assert.equal(options('auto').approvalPolicy,'never');assert.deepEqual(options('follow'),{})
const event=(method,params,id)=>emit({method,params:{threadId:raw,...params},id})
for(const kind of ['commandExecution','fileChange','permissions']){
  a=event('item/'+kind+'/requestApproval',{command:'check',permissions:{}},3)
  await decision(cod,'accept');await a
  if(kind==='permissions')assert.deepEqual(reply.permissions,{})
  else assert.equal(reply.decision,'accept')
}
a=event('item/tool/requestUserInput',{questions:[{id:'1',question:'选择',options:[{label:'甲',description:'说明'}]},{id:'2',question:'补充'}]},4)
await decision(cod,'answer',{answers:['甲','乙']});await a
assert.equal(reply.answers['2'].answers[0],'乙')
await event('turn/plan/updated',{plan:[{step:'执行',status:'completed'}]});assert.equal(cod.done,1)
await queue(cod);await event('item/completed',{item:{type:'collabAgentToolCall',tool:'test',receiverThreadIds:['child']}})
assert(calls.some(x=>x.method==='turn/steer'));assert(cod.subs.length)
await client.stop(cod);assert.equal(calls.at(-1).method,'turn/interrupt')
await event('turn/completed',{turn:{status:'interrupted'}});assert.equal(cod.state,'halt')
console.log('通过 · Codex 列表去重、续接、三类审批、多题、计划、插话和中断')

assert.deepEqual(args('session-1','auto'),['--profile','headless','--json','--session-id','session-1','--permission-mode','workspace-write','--approval-policy','never','-'])
const fake=put('dsh','#!/bin/sh\ncat >/dev/null\nprintf \'%s\\n\' \'{"type":"session","sessionId":"session-2"}\' \'{"type":"final","answer":"完成"}\'\n')
chmodSync(fake,0o700)
const trial=await run(s,'dsh',base,'开始','ask',undefined,fake)
if(trial.proc)await once(trial.proc,'close')
assert.equal(trial.state,'review');assert.equal(trial.messages.at(-1).text,'完成')
const agy=put('agy','#!/bin/sh\nprintf \'%s\\n\' \'{"event":"init","conversation_id":"agy-id","init":{}}\' \'{"event":"result","result":{"status":"success","response":"已完成"}}\'\n')
chmodSync(agy,0o700)
s.engines.antigravity.installed=true
const agTask=await run(s,'antigravity',base,'任务','read-only',undefined,agy)
if(agTask.proc)await once(agTask.proc,'close')
assert.equal(agTask.raw,'agy-id');assert.equal(agTask.messages.at(-1).text,'已完成')
const listeners={}
apply({on:(k,v)=>listeners[k]=v,agents:{list:()=>[]}}, {exchange:e=>hook('dsh',e)})
a=listeners['approval/request']({agent:{id:'session-1'},toolName:'bash'},()=>null)
await policy(t,'auto');assert.equal(await a,'allowed-once')
listeners.dispose()
const agent={id:'session-1',session:{},status:'running'}
let sent=0,cancelled=0,preset=''
apply({
  on:(k,f)=>listeners[k]=f,agents:{list:()=>[agent]},
  permissionPresets:{set:(_,v)=>preset=v},approval:{setPolicy:()=>{}},
  sessionController:{
    prompt:async v=>{if(v.sessionId===agent.id&&v.mode==='steer'&&v.content[0].text==='排队')sent++;return {accepted:true}},
    cancel:()=>{agent.status='idle';cancelled++}
  }
},{exchange:e=>hook('dsh',e)})
await queue(t)
const sleep=ms=>new Promise(resolve=>setTimeout(resolve,ms))
await sleep(1750)
assert.equal(sent,1);assert.equal(t.queue.length,0);assert.equal(preset,'workspace-write')
await policy(t,'read-only')
await s.action({type:'stop',id:t.id,eventId:t.eventId})
await sleep(1700)
listeners.dispose()
assert.equal(cancelled,1);assert.equal(t.state,'halt');assert.equal(preset,'read-only')
sock=ipc(hook,join(base,'s'));await once(sock,'listening')
assert.deepEqual(await exchange('antigravity',{conversationId:'g',hookEventName:'PreToolUse',toolCall:{name:'read_file'}},undefined,join(base,'s')),{decision:'allow'})
console.log('通过 · DeepSeek headless 流、Cordis 审批、本机套接字')
const files=diff('diff --git a/a b/a\n--- a/a\n+++ b/a\n@@ -1 +1 @@\n-abc\n+bc\ndiff --git a/b b/b\n--- a/b\n+++ b/b\n+new')
assert.deepEqual(files.map(x=>[x.name,x.added,x.removed]),[['a',1,1],['b',1,0]])
const host=i=>({url:'https://192.0.2.'+i+':8796',name:'pc'+i,token:'test',cert:'sample',os:'linux'})
assert.equal(merge([host(1),host(2)],host(3)).length,3)
assert.throws(()=>merge([host(1),host(2),host(3)],host(4)))
const images=new Images()
const png=Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=','base64')
put('one.png',png)
await images.add(c,'one.png');assert(c.images[0].thumb)
const route=api(s,{token:'dummy',device:'local'},images)
async function request(url,token='dummy',a){
  const req={headers:{authorization:'Bearer '+token},socket:{remoteAddress:'local'},url,method:a?'POST':'GET',setEncoding(){},async *[Symbol.asyncIterator](){yield JSON.stringify(a)}}
  let status,body
  await route(req,{writeHead:n=>status=n,end:b=>body=b});return {status,body}
}
const url='/image?id='+c.images[0].id
assert.equal((await request(url,'bad')).status,403)
assert.deepEqual((await request(url)).body,png)
const state=JSON.parse((await request('/state')).body)
assert(state.tasks.every((x,i)=>i===0||state.tasks[i-1].lastAt>=x.lastAt))
assert.equal((await request('/state?version='+state.version)).status,204)
const payload={type:'move',id:g.id,project:'',nonce:randomUUID()},size=s.data.projects.length
for(let i=0;i<2;i++)assert.equal((await request('/action','dummy',payload)).status,200)
assert.equal(s.data.projects.length,size+1)
// 头显退出或断开：未打开时不拦截电脑，退出或超时时立即释放挂起审批与轮末等待，控制权回到电脑
s.watchClient(60)
await s.action({type:'reset_all_ask'})
assert.deepEqual(await gate('write_file'),{})
assert.deepEqual(await claude('PermissionRequest',{tool_name:'Write'}),{})
assert.deepEqual(await hook('dsh',{event:'approval',id:'session-1',tool:'bash'}),{decision:'ask'})
assert.equal((await request('/state')).status,200)
assert(s.isClientActive())
const pendingAg=gate('write_file'),pendingClaude=claude('PermissionRequest',{tool_name:'Write'}),pendingDsh=hook('dsh',{event:'approval',id:'session-1',tool:'bash'})
const slowHook=handler(s,scanner,5000)
const pendingStop=slowHook('claude',{session_id:'stop-wait',hook_event_name:'Stop'})
assert.equal(s.policy.pending.size,3)
assert.equal(s.waiters.size,1)
assert.equal((await request('/action','dummy',{type:'leave',nonce:randomUUID()})).status,200)
assert(!s.isClientActive())
assert.deepEqual(await pendingAg,{})
assert.deepEqual(await pendingClaude,{})
assert.deepEqual(await pendingDsh,{decision:'ask'})
assert.deepEqual(await pendingStop,{})
assert.equal((await request('/state')).status,200)
const timeoutAg=gate('run_command')
await new Promise(r=>setTimeout(r,110))
assert(!s.isClientActive())
assert.deepEqual(await timeoutAg,{})
// 点过“停下”再退出头显：照样要停住，不能让任务接着跑
s.watchClient(5000)
s.stop=()=>{}
const leave=()=>request('/action','dummy',{type:'leave',nonce:randomUUID()})
async function halting(tool,id,begin){
  assert.equal((await request('/state')).status,200)
  await hook(tool,begin);const x=s.get(tool,id);s.state(x,'run')
  await s.action({type:'stop',id:x.id,eventId:x.eventId});await leave()
  assert(!s.isClientActive());assert(x.stopping);return x
}
const cl=(name,x={})=>hook('claude',{session_id:'halt',hook_event_name:name,...x})
let h=await halting('claude','halt',{session_id:'halt',hook_event_name:'UserPromptSubmit',prompt:'开始'})
assert.deepEqual(await cl('PostToolUse',{tool_name:'Read'}),{continue:false});assert.equal(h.state,'halt');assert(!h.stopping)
assert.deepEqual(await cl('PreToolUse',{tool_name:'Write'}),{})
// 回到电脑上又说了新的话，旧的“停下”作废
h=await halting('claude','halt',{session_id:'halt',hook_event_name:'UserPromptSubmit',prompt:'再来'})
assert.deepEqual(await cl('UserPromptSubmit',{prompt:'新的一轮'}),{});assert.deepEqual(await cl('PostToolUse',{tool_name:'Read'}),{});assert.equal(h.state,'run')
// 命令跑得久也不作废；日志写明这一轮结束了，就算停住
h=await halting('claude','halt',{session_id:'halt',hook_event_name:'UserPromptSubmit',prompt:'长命令'})
h.stoppedAt-=300000;h.at-=400000;await scanner.scan();assert(h.stopping);assert.equal(h.state,'run')
h.log={state:'review',at:Date.now()-9000};h.askedAt=h.ranAt=0;await scanner.scan();assert.equal(h.state,'halt')
h=await halting('antigravity','halt',{conversationId:'halt',hookEventName:'PreInvocation'})
assert.equal((await hook('antigravity',{conversationId:'halt',hookEventName:'PreToolUse',toolCall:{name:'write_file',args:{}}})).decision,'deny')
assert.equal((await hook('antigravity',{conversationId:'halt',hookEventName:'PostInvocation'})).terminationBehavior,'terminate');assert.equal(h.state,'halt')
await halting('dsh','session-1',{event:'approval',id:'session-1',tool:'read_file'})
assert.equal((await hook('dsh',{event:'sync',id:'session-1',status:'running'})).stop,true)
console.log('通过 · 多文件改动、三机配对、缩略图、原图鉴权、版本、重复请求、头显退出释放控制权与停下不丢')
}finally{s.close();sock?.close();rmSync(base,{recursive:true,force:true})}

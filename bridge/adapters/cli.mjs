import {spawn} from 'node:child_process'
import {createInterface} from 'node:readline'
import {randomUUID} from 'node:crypto'
import {locate} from '../paths.mjs'
import {append,clip} from '../store.mjs'
import {record,trace} from '../scan.mjs'
import {args as dsh} from './dsh.mjs'
import {args as claude} from './claude.mjs'
import {args as ag} from './antigravity.mjs'

export function run(s,tool,cwd,text,p,existing,exe=locate(tool)){
  if(!exe)throw Error('未找到命令行工具，请先在桌面端发起会话')
  if(!cwd||existing?.locked&&existing?.state==='run')throw Error('会话被桌面端占用或缺少工作目录')
  if(tool!=='dsh'&&!s.engines[tool].installed)throw Error('请先安装权限钩子')
  const id=existing?.raw||(tool==='claude'?randomUUID():undefined)
  const params=tool==='dsh'?dsh(id,p):tool==='claude'?claude(id,p,!!existing):ag(id,text,p)
  const proc=spawn(exe,params,{cwd,stdio:['pipe','pipe','ignore'],env:Object.fromEntries(Object.entries(process.env).filter(([k])=>!/^ARK_|^ANTIGRAVITY_CSRF_TOKEN$/.test(k)))})
  proc.stdin.on('error',()=>{});proc.stdin.end(tool==='antigravity'?'':text)
  return new Promise((resolve,reject)=>{
    let t,failed=false
    const start=raw=>{
      if(!raw||t)return
      t=s.get(tool,raw,cwd)
      if(!existing)s.data.sessions[t.id]=p
      t.proc=proc;t.live=true;t.applied=p;t.started=Date.now();t.partial=''
      append(t,'me',text);s.state(t,'run');resolve(t)
    }
    start(id)
    createInterface({input:proc.stdout}).on('line',l=>{
      let e
      try{e=JSON.parse(l)}catch{return}
      start(e.sessionId||e.session_id||e.conversationId||e.conversation_id)
      if(!t)return
      if(e.type==='error'||e.is_error||e.result?.status==='error'){failed=true;s.fail(t,e.message||e.result||'引擎返回错误');return}
      if(e.type==='tool_call')trace(t,e.name||e.toolName,e.args||{})
      else if(e.event==='result')append(t,'agent',e.result?.response)
      else if(e.type==='text')append(t,'agent',e.text)
      else if(e.type==='result'||e.type==='final'||e.response)append(t,'agent',e.result||e.answer||e.text||e.response)
      else record(t,e)
      s.touch()
    })
    proc.on('error',()=>reject(Error('无法启动引擎')))
    proc.on('close',code=>{
      if(!t)return reject(Error('没有收到会话标识，请检查桌面登录和命令行配置'))
      delete t.proc;t.live=false;s.policy.release(t)
      if(!s.isClientActive())t.queue=[]
      if(t.stopping||t.state==='halt')s.state(t,'halt','halt')
      else if(code&&!failed)s.fail(t,'命令退出，请在电脑检查账号、权限和会话占用')
      else if(!failed&&t.queue.length&&s.isClientActive())Promise.resolve().then(()=>s.resume(t,s.take(t))).catch(e=>s.fail(t,e))
      else if(!failed)s.state(t,'review')
    })
  })
}

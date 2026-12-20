import {execFile} from 'node:child_process'
import {readFile} from 'node:fs/promises'
import {homedir} from 'node:os'
import {join} from 'node:path'
import {locate} from '../paths.mjs'
export function args(id,p,resume){
  return ['--print','--verbose','--output-format','stream-json',resume?'--resume':'--session-id',id,...(p==='follow'?[]:['--permission-mode',p==='read-only'?'plan':'default'])]
}

const call=(path,args)=>new Promise(resolve=>{
  const child=execFile(path,args,{timeout:30000,maxBuffer:2000000},(err,out)=>resolve(out||''))
  child.stdin?.on('error',()=>{});child.stdin?.end()
})
export function limits(out){
  for(const l of out.split('\n')){
    let e;try{e=JSON.parse(l)}catch{continue}
    const rows=e.usage_report?.rate_limits?.limits
    if(!Array.isArray(rows))continue
    const q={}
    for(const [kind,pct,reset] of [['session','pct','reset'],['weekly_all','weekly','weekReset']]){
      const r=rows.find(x=>x.kind===kind)
      if(!Number.isFinite(r?.percent))continue
      q[pct]=Math.round(r.percent)
      const time=Date.parse(r.resets_at);if(Number.isFinite(time))q[reset]=Math.floor(time/1000)
    }
    if('pct' in q)return q
  }
}
// 命令行没登录时，改读桌面端自己记的用量。它只在启动时、以及一天内点开过菜单栏图标时才更新
export async function desktop(home=homedir()){
  try{
    const {t,u}=JSON.parse(await readFile(join(home,'Library/Application Support/Claude/plan-usage-history.json'),'utf8')).samples.at(-1)
    if(Number.isFinite(t)&&Number.isFinite(u.fh))return {pct:Math.round(u.fh),...(Number.isFinite(u.sd)?{weekly:Math.round(u.sd)}:{}),at:t}
  }catch{}
}
// 官方的 /usage 报告：不经过模型，不耗额度；关掉钩子、不存记录，免得在头显里多出一个会话
export async function usage(s,run=call,path=locate('claude'),home=homedir()){
  if(!path)return
  const e=s.engines.claude
  const q=limits(await run(path,['-p','/usage','--output-format','stream-json','--verbose','--no-session-persistence','--settings','{"disableAllHooks":true}']))
  let signed=true
  if(!q)try{signed=JSON.parse(await run(path,['auth','status'])).loggedIn!==false}catch{}
  if(!signed)return peek(s,home)
  // 一时没取到就保留上次的数字
  if(q)e.quota=q
  delete e.usage;delete e.noted;s.touch()
}
// 桌面端的旧记录不当成现在的用量，只注明是几点的
export async function peek(s,home=homedir()){
  const e=s.engines.claude,noted=await desktop(home)
  if(e.usage==='login'&&noted?.at===e.noted?.at&&!(e.quota&&noted&&Date.now()-noted.at>=2400000))return
  if(noted&&Date.now()-noted.at<2400000)e.quota=noted
  else delete e.quota
  e.usage='login';e.noted=noted;s.touch()
}

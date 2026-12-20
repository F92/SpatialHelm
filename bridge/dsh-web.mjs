import {spawn} from 'node:child_process'
import {writeFileSync,mkdirSync,mkdtempSync} from 'node:fs'
import {join} from 'node:path'
import {locate,root} from './paths.mjs'
import {patch} from './setup-agents.mjs'
import {webStatus} from './adapters/dsh.mjs'
import {setTimeout as sleep} from 'node:timers/promises'
const cli=locate('dsh')
if(!cli)throw Error('未找到 DeepSeek Harness')
const check=process.argv.includes('--check')
if(await webStatus())throw Error('本机 Web 网关已在运行，请先在原窗口关闭它')
const dir=join(root,'.tools','pico-web')
mkdirSync(dir,{recursive:true,mode:0o700})
const file=join(dir,'pico-desk.yml')
writeFileSync(file,patch,{mode:0o600})
const env={...process.env}
if(check){
  env.HOME=mkdtempSync(join(dir,'check-'));env.DSH_HOME=join(env.HOME,'.dsh')
  for(const key of Object.keys(env))if(/TOKEN|API_KEY|CREDENTIAL|PASSWORD|SECRET/.test(key))delete env[key]
}
const proc=spawn(cli,['--profile','web','--patch',file,'--host','127.0.0.1','--port','3080',...(check?['--no-open']:[])],
  {stdio:check?['ignore','pipe','pipe']:'inherit',env,cwd:check?env.HOME:process.cwd()})
if(check){
  let plugin=false,reachable=false,closed=false
  proc.on('close',()=>closed=true)
  for(const stream of [proc.stdout,proc.stderr])stream.on('data',b=>{
    if(b.toString().includes('[pico-desk] Cordis'))plugin=true
  })
  try{
    for(let i=0;i<30&&!closed;i++){
      await sleep(400)
      reachable=await webStatus(code=>console.log('HTTP',code,[401,403].includes(code)?'网关要求认证，未验证授权调用':'已收到网关响应'))
      if(plugin&&reachable)break
    }
    console.log('回环网关',reachable?'可达':'未就绪','Cordis 插件',plugin?'已加载':'未确认')
    if(!plugin||!reachable)process.exitCode=1
  }finally{
    if(!closed)proc.kill('SIGTERM')
    setTimeout(()=>{if(!closed)proc.kill('SIGKILL')},3000).unref()
  }
}else proc.on('close',code=>process.exitCode=code??1)

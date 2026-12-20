import {readFileSync,writeFileSync,existsSync,renameSync,mkdirSync,lstatSync,readdirSync,unlinkSync} from 'node:fs'
import {dirname,join} from 'node:path'
import {randomUUID,createHash} from 'node:crypto'
import {pathToFileURL} from 'node:url'
import {configs,root,locate} from './paths.mjs'
const marker='pico-desk',hash=s=>createHash('sha256').update(s).digest('hex')
const quote=s=>"'"+s.replaceAll("'","'\\''")+"'"
const command=tool=>[process.execPath,join(root,'bridge/hooks/'+tool+'.mjs'),marker].map(quote).join(' ')
const claude=['SessionStart','UserPromptSubmit','PreToolUse','PermissionRequest','PostToolUse','TaskCreated','TaskCompleted','SubagentStart','SubagentStop','StopFailure','Stop']
const ag=['SessionStart','PreInvocation','PreToolUse','PostToolUse','PostInvocation','Stop']
const plugin=join(root,'bridge/dsh-plugin/index.mjs')
export const patch='# pico-desk begin\n- insert:\n    - id: pico-desk\n      name: '+JSON.stringify(plugin)+'\n# pico-desk end\n'
function edit(tool,original,install){
  if(tool==='dsh'){
    if(original.includes('# pico-desk begin')&&!original.includes(patch))throw Error('有不同版本的 DeepSeek 补丁，请先核对')
    const bare=original.replace(patch,'')
    if(!install)return bare
    if(/^\s*-\s*id:\s*['"]?pico-desk/m.test(bare))throw Error('补丁名称冲突')
    if(!/^(?:\s*#.*\n|\s)*(-|\[\]|$)/.test(bare))throw Error('无法安全合并 DeepSeek 补丁')
    return bare.replace(/^\s*\[\]\s*$/m,'').replace(/([^\n])$/,'$1\n')+patch
  }
  const obj=JSON.parse(original||'{}')
  if(!obj||Array.isArray(obj)||typeof obj!=='object')throw Error('配置格式异常')
  if(tool==='antigravity'){
    if(obj[marker]&&!ag.every(k=>JSON.stringify(obj[marker][k]||[]).includes(command(tool))))throw Error('Antigravity 钩子名称冲突')
    delete obj[marker]
    if(install)obj[marker]=Object.fromEntries(ag.map(k=>{
      const cmd={type:'command',command:command(tool),timeout:600}
      return [k,[k.endsWith('ToolUse')?{matcher:'*',hooks:[cmd]}:cmd]]
    }))
  }else{
    if(install)obj.hooks??={}
    for(const k of claude){
      const old=obj.hooks?.[k]||[]
      const keep=old.flatMap(g=>{
        if(!g.hooks?.some(h=>h.command===command(tool)))return [g]
        const hooks=g.hooks.filter(h=>h.command!==command(tool))
        return hooks.length?[{...g,hooks}]:[]
      })
      if(install)keep.push({hooks:[{type:'command',command:command(tool),timeout:600,...(k==='Stop'?{asyncRewake:true}:{})}]})
      if(keep.length)obj.hooks[k]=keep
      else if(obj.hooks&&old.length)delete obj.hooks[k]
    }
    if(!install&&obj.hooks&&!Object.keys(obj.hooks).length)delete obj.hooks
  }
  return JSON.stringify(obj,null,2)+'\n'
}
function atomic(path,s,mode){
  mkdirSync(dirname(path),{recursive:true,mode:0o700})
  const tmp=path+'.'+randomUUID()
  writeFileSync(tmp,s,{flag:'wx',mode});renameSync(tmp,path)
}
export function setup(mode,home,base=join(root,'.private/backups')){
  if(!['--install','--uninstall','--status'].includes(mode))throw Error('请使用 --install、--status 或 --uninstall')
  const result={codex:{cli:!!locate('codex',home)}},changes=[]
  for(const [tool,path] of Object.entries(configs(home))){
    const exists=existsSync(path),st=exists&&lstatSync(path)
    if(st&&!st.isFile())throw Error('拒绝修改链接或非普通文件')
    const src=exists?readFileSync(path,'utf8'):''
    const installed=tool==='dsh'?src.includes(patch):src.includes(JSON.stringify(command(tool)).slice(1,-1))
    result[tool]={cli:!!locate(tool,home),installed}
    if(mode==='--status'||mode==='--uninstall'&&!installed)continue
    let dest=edit(tool,src,mode==='--install')
    if(mode==='--uninstall'&&existsSync(base)){
      for(const dir of readdirSync(base).sort().reverse()){
        const file=join(base,dir,tool)
        if(!existsSync(file+'.meta'))continue
        const m=JSON.parse(readFileSync(file+'.meta'))
        if(m.mode==='--install'&&m.after===hash(src)){
          dest=m.exists?readFileSync(file,'utf8'):null;break
        }
      }
    }
    if(dest!==src)changes.push({path,src,dest,tool,exists,permissions:st?.mode&0o777||0o600})
  }
  if(changes.length){
    const dir=join(base,new Date().toISOString().replaceAll(':','-')+'-'+randomUUID().slice(0,6))
    for(const c of changes){
      const f=join(dir,c.tool)
      atomic(f,c.src,0o600)
      atomic(f+'.meta',JSON.stringify({mode,exists:c.exists,after:hash(c.dest??'')}),0o600)
    }
    for(const c of changes){
      if(c.exists!==existsSync(c.path)||c.exists&&readFileSync(c.path,'utf8')!==c.src)throw Error('配置同时被修改，请重新执行')
      if(c.dest==null)unlinkSync(c.path)
      else atomic(c.path,c.dest,c.permissions)
      result[c.tool].installed=mode==='--install'
    }
  }
  return result
}
if(process.argv[1]&&import.meta.url===pathToFileURL(process.argv[1]).href){
  const m=setup(process.argv[2])
  for(const [k,name] of Object.entries({claude:'Claude Code',codex:'Codex',antigravity:'Antigravity',dsh:'DeepSeek Harness'}))
    console.log(name,m[k].cli?'命令可用':'未找到命令',k==='codex'?'通过 app-server 连接':m[k].installed?'已写入配置，重开桌面端后生效':'尚未安装钩子')
}

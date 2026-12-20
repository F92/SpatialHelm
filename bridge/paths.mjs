import {readdirSync,accessSync,constants} from 'node:fs'
import {join,delimiter} from 'node:path'
import {fileURLToPath} from 'node:url'
import {homedir} from 'node:os'
export const root=fileURLToPath(new URL('../',import.meta.url))
export const socket=join(root,'.private','desk.sock')
export const configs=(home=homedir())=>({
  claude:join(home,'.claude/settings.json'),antigravity:join(home,'.gemini/config/hooks.json'),dsh:join(home,'.dsh/profiles/desktop/cordis.patch.yml')
})
function executable(p){try{accessSync(p,constants.X_OK);return p}catch{}}
function list(p){try{return readdirSync(p).sort((a,b)=>b.localeCompare(a,'en',{numeric:true}))}catch{return []}}
export function locate(tool,home=homedir(),path=process.env.PATH){
  for(const dir of path.split(delimiter).filter(x=>x.startsWith('/'))){
    const p=executable(join(dir,tool==='antigravity'?'agy':tool))
    if(p)return p
  }
  if(tool==='antigravity')return executable(join(root,'.tools/bin/agy'))
  if(tool==='claude'){
    const base=join(home,'Library/Application Support/Claude/claude-code')
    for(const v of list(base))for(const build of list(join(base,v))){
      const p=executable(join(base,v,build,'claude.app/Contents/MacOS/claude'))
      if(p)return p
    }
  }
  if(tool==='dsh')return executable('/Applications/DeepSeek Harness.app/Contents/Resources/runtime/cli/bin/dsh')
}

import {execFile} from 'node:child_process'
export function diff(text){
  let f,files=[],header=''
  for(const l of text.slice(0,128000).split('\n')){
    if(l.startsWith('diff --git ')){f=null;header=l.split(' b/').at(-1);continue}
    if(l.startsWith('--- ')&&!f){if(!header)header=l.slice(4).replace(/^a\//,'');continue}
    if(l.startsWith('+++ ')&&(!f||f.lines.at(-1)?.startsWith('--- '))){
      if(f){f.lines.pop();f.removed--}
      f={name:l==='+++ /dev/null'?header:l.slice(4).replace(/^b\//,''),added:0,removed:0,lines:[]}
      files.push(f);header='';continue
    }
    if(!f||!l)continue
    if(l[0]==='+')f.added++
    if(l[0]==='-')f.removed++
    if(f.lines.length<500)f.lines.push(l.slice(0,800))
  }
  return files
}
export function capture(s,t){
  if(!t.cwd)return
  execFile('git',['-c','core.quotePath=false','diff','--no-ext-diff','--no-textconv','HEAD','--','.',...['.private','**/.private/**','**/.env*','**/*.pem','**/*credentials*','**/auth.json'].map(p=>':(exclude)'+p)],
    {cwd:t.cwd,maxBuffer:256000,timeout:2200},(err,out)=>{if(!err){t.files=diff(out);s.touch()}})
}

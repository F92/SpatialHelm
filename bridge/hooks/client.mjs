import {connect} from 'node:net'
import {socket} from '../paths.mjs'
export function exchange(tool,event,signal,path=socket){
  return new Promise(resolve=>{
    const c=connect(path),abort=()=>c.destroy()
    const finish=result=>{signal?.removeEventListener('abort',abort);resolve(result);abort()}
    let text=''
    signal?.addEventListener('abort',abort,{once:true})
    c.setTimeout(555000,abort).setEncoding('utf8')
    c.on('connect',()=>c.write(JSON.stringify({tool,event})+'\n'))
    c.on('data',x=>{text+=x;if(text.includes('\n'))try{finish(JSON.parse(text))}catch{abort()}})
    c.on('error',abort).on('close',()=>finish(null))
  })
}
export async function run(tool){
  let body=''
  for await(const chunk of process.stdin.setEncoding('utf8')){body+=chunk;if(body.length>2000000)return}
  let event
  try{event=JSON.parse(body)}catch{return}
  const r=await exchange(tool,event)
  if(r?.rewake&&tool==='claude'){process.stderr.write(r.rewake);process.exitCode=2}
  else process.stdout.write(JSON.stringify(r||{}))
}

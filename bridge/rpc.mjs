import {spawn} from 'node:child_process'
import {createInterface} from 'node:readline'

export function connect(cwd, onEvent, onClose) {
  const child=spawn('codex',['app-server','--listen','stdio://','-c','analytics.enabled=false'],{cwd,stdio:['pipe','pipe','ignore']})
  let seq=0
  const pending=new Map()
  const send=value=>child.stdin.write(JSON.stringify(value)+'\n')
  function call(method,params) {
    const id=++seq
    return new Promise((resolve,reject)=>{
      const timeout=setTimeout(()=>{pending.delete(id); reject(Error('Codex 请求超时'))},45000)
      pending.set(id,{resolve,reject,timeout})
      send({id,method,params})
    })
  }
  createInterface({input:child.stdout}).on('line',line=>{
    let event;try{event=JSON.parse(line)}catch{return}
    if(event.method) { Promise.resolve(onEvent(event)).catch(()=>{if(event.id!=null)send({id:event.id,error:{code:-32603,message:"处理失败"}})}); return }
    const req=pending.get(event.id)
    if(!req)return
    pending.delete(event.id); clearTimeout(req.timeout)
    if(event.error)req.reject(Error(event.error.message))
    else req.resolve(event.result)
  })
  child.stdin.on("error",()=>{});child.on("exit",()=>{for(const r of pending.values()){clearTimeout(r.timeout);r.reject(Error("连接已断开"))}pending.clear();onClose()})
  child.on('error',onClose)
  return {call,reply:(id,result)=>send({id,result}),reject:id=>send({id,error:{code:-32601,message:'Unsupported'}}),
    close:()=>child.kill(),
    async init(){
      await call('initialize',{clientInfo:{name:'pico_desk',title:'SpatialHelm',version:'0.5.1'},capabilities:{experimentalApi:true}})
      send({method:'initialized'})
    }}
}

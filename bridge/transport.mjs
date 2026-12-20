import {createServer} from 'node:net'
import {timingSafeEqual,randomUUID} from 'node:crypto'
import {chmodSync,lstatSync,unlinkSync,existsSync} from 'node:fs'
import {socket} from './paths.mjs'
import {clip} from './store.mjs'
export function ipc(handler,path=socket){
  if(existsSync(path)){
    if(!lstatSync(path).isSocket())throw Error('套接字路径已占用')
    unlinkSync(path)
  }
  const server=createServer(c=>{
    let buf='',sent=false
    const abort=new AbortController()
    c.on('error',()=>c.destroy()).on('close',()=>abort.abort())
    c.setEncoding('utf8');c.setTimeout(560000,()=>c.destroy())
    c.on('data',async chunk=>{
      if(sent)return
      buf+=chunk
      if(buf.length>2200000)return c.destroy()
      if(!buf.includes('\n'))return
      sent=true
      try{
        const {tool,event}=JSON.parse(buf)
        if(!['dsh','claude','antigravity'].includes(tool))throw Error()
        const out=await handler(tool,event,abort.signal)
        c.end(JSON.stringify(out)+'\n')
      }catch{c.destroy()}
    })
  })
  server.listen(path,()=>chmodSync(path,0o600))
  return server
}
export function api(s,config,images){
  const auth=Buffer.from('Bearer '+config.token),epoch=randomUUID(),receipts=new Map()
  return async(q,res)=>{
    const end=(code,data)=>{res.writeHead(code,{'Content-Type':'application/json','Cache-Control':'no-store'});res.end(JSON.stringify(data))}
    const token=Buffer.from(q.headers.authorization||'')
    if(q.socket.remoteAddress!==config.device||token.length!==auth.length||!timingSafeEqual(token,auth))return end(403,{})
    try{
      if(q.method==='GET'&&/^\/state(\?|$)/.test(q.url)){
        s.heartbeat?.()
        const version=epoch+'-'+s.version
        if(q.url==='/state?version='+version)return end(204)
        return end(200,{version,...s.snapshot()})
      }
      if(q.method==='GET'&&q.url.startsWith('/image?id=')){
        s.heartbeat?.()
        const {mime,data}=await images.fetch(q.url.slice(10))
        res.writeHead(200,{'Content-Type':mime,'Cache-Control':'no-store','Content-Length':data.length});return res.end(data)
      }
      if(q.method!=='POST'||q.url!=='/action')return end(404,{})
      let body='';q.setEncoding('utf8')
      for await(const part of q){body+=part;if(body.length>30000)return end(413,{})}
      const a=JSON.parse(body)
      if(!/^[a-f0-9-]{36}$/.test(a.nonce))return end(400,{})
      if(a.type!=='leave')s.heartbeat?.()
      if(!receipts.has(a.nonce)){
        if(receipts.size>=1000)receipts.delete(receipts.keys().next().value)
        receipts.set(a.nonce,s.action(a))
      }
      end(200,await receipts.get(a.nonce))
    }catch(e){end(409,{error:/[\u4e00-\u9fff]/.test(e.message)?clip(e.message,280):'请求未完成，请检查目录和引擎状态'})}
  }
}

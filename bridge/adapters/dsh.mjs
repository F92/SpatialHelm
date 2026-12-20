import {request} from 'node:http'
export function args(id,p){
  return ['--profile','headless','--json',...(id?['--session-id',id]:[]),'--permission-mode',p==='read-only'?'read-only':'workspace-write','--approval-policy',p==='auto'?'never':'ask','-']
}
export function webStatus(onResponse){
  const host='127.0.0.1:3080'
  return new Promise(resolve=>{
    const req=request('http://'+host+'/',{method:'GET',headers:{Host:host,Origin:'http://'+host},timeout:1400},r=>{
      r.resume()
      onResponse?.(r.statusCode)
      resolve([200,301,302,303,307,308,401,403].includes(r.statusCode))
    })
    req.on('timeout',()=>req.destroy()).on('error',()=>resolve(false));req.end()
  })
}

import {exchange} from '../hooks/client.mjs'
export const name='pico-desk'
export const inject=['agents','approval','permissionPresets','sessionController']
export function apply(ctx,config={}){
  if(!config.exchange)console.error('[pico-desk] Cordis 桥接已加载')
  const send=config.exchange||((e,signal)=>exchange('dsh',e,signal))
  const applied=new WeakMap(),receipts=new WeakMap()
  ctx.on('approval/request',async(req,next)=>{
    const agent=req.agent
    if(!agent||req.signal?.aborted)return next()
    const r=await send({event:'approval',id:agent.id,tool:req.toolName,reason:req.reason},req.signal)
    if(req.signal?.aborted)return 'cancelled'
    if(!r||r.decision==='ask')return next()
    return r.decision==='allow'?'allowed-once':'rejected'
  })
  let busy=false
  async function poll(){
    if(busy)return
    busy=true
    try{
      for(const agent of ctx.agents.list()){
        const r=await send({event:'sync',id:agent.id,applied:applied.get(agent),status:agent.status,ack:receipts.get(agent)})
        if(!r)break
        if(r.stop&&agent.status==='running')ctx.sessionController.cancel({sessionId:agent.id})
        if(r.policy&&r.policy!==applied.get(agent)){
          ctx.permissionPresets.set(agent.session,r.policy==='read-only'?'read-only':'workspace-write')
          ctx.approval.setPolicy(agent,'ask')
          applied.set(agent,r.policy)
        }
        if(r.message&&!r.stop){
          const q=r.message
          const ack=await ctx.sessionController.prompt({
            sessionId:agent.id,requestId:q.key,mode:q.mode==='step'?'steer':'queue',
            content:[{type:'text',text:q.text}]
          },AbortSignal.timeout(5000))
          if(ack?.accepted)receipts.set(agent,q.key)
        }
      }
    }finally{busy=false}
  }
  const timer=setInterval(()=>poll().catch(()=>{}),800)
  timer.unref();ctx.on('dispose',()=>clearInterval(timer))
  return undefined
}
export default {name,inject,apply}

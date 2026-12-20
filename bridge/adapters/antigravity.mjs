import {execFile} from 'node:child_process'
import {locate} from '../paths.mjs'
export function args(id,text,p){
  return ['--sandbox',...(p==='read-only'?['--mode','plan']:[]),...(id?['--resume',id]:[]),'--output-format','stream-json','-p',text]
}

export function usage(s){
  const path=locate('antigravity')
  if(!path)return
  execFile(path,['usage','--json'],{timeout:16000,maxBuffer:150000},(err,out)=>{
    if(err)return
    try{
      const groups=JSON.parse(out).command.data.groups
      const buckets=groups[0]?.buckets||[]
      const q={}
      for(const b of buckets){
        if(!['5h','weekly'].includes(b.window)||!Number.isFinite(b.remaining_fraction))continue
        q[b.window==='5h'?'pct':'weekly']=Math.round((1-b.remaining_fraction)*100)
        const time=Date.parse(b.reset_time)
        if(Number.isFinite(time))q[b.window==='5h'?'reset':'weekReset']=Math.floor(time/1000)
      }
      if(Object.keys(q).length){s.engines.antigravity.quota=q;s.touch()}
    }catch{}
  })
}

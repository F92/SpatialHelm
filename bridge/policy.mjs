import {randomUUID} from 'node:crypto'
export const tools=['claude','codex','antigravity','dsh']
export const valid=p=>['follow','ask','auto','read-only'].includes(p)
export const readonly=name=>/^(Read|Glob|Grep|LS|TaskList|TaskGet|read_file|read_url_content_local|list_dir|list_directory|view_file|search_web|grep_search|find_by_name|update_steps|update_focus)$/i.test(name)
export class Policy {
  constructor(store){
    this.s=store
    this.pending=new Map()
  }
  get(t){
    const d=this.s.data
    return d.sessions[t.id]??d.defaults[t.tool]??d.global
  }
  set({id,tool,policy,reset_all_ask,reset_all}){
    const s=this.s,d=s.data
    const before=new Map([...s.tasks.values()].map(t=>[t,this.get(t)]))
    if(reset_all_ask||reset_all)Object.assign(d,{global:reset_all_ask?'ask':'follow',defaults:{},sessions:{}})
    else if(!valid(policy)&&policy!=='inherit')throw Error('权限模式无效')
    else if(id||tool){
      if(id?!s.tasks.has(id):!tools.includes(tool))throw Error('请选择会话或引擎')
      const map=id?d.sessions:d.defaults
      if(policy==='inherit')delete map[id||tool]
      else map[id||tool]=policy
    }else if(valid(policy))d.global=policy
    else throw Error('请选择全局模式')
    s.save()
    for(const [t,prev] of before){
      const p=this.get(t)
      if(p!==prev)s.changed?.(t,p,prev)
      if(p==='auto'||p==='read-only')for(const a of [...this.pending.values()])
        if(a.t===t&&a.card.kind==='cmd')a.finish({decision:p==='auto'&&!a.card.restricted?'allow':'deny',policy:p})
    }
  }
  gate(t,card,signal,timeout=540000){
    const p=this.get(t)
    if(signal?.aborted)return Promise.resolve({decision:'cancel'})
    // 跟随电脑和需我批准都要等人点；能走到这里，说明引擎或桥接层确实要问
    if(card.kind==='cmd'&&(p==='auto'||p==='read-only'))return Promise.resolve({decision:p==='auto'&&!card.restricted?'allow':'deny',policy:p})
    const key=randomUUID()
    return new Promise(resolve=>{
      const cancel=()=>finish({decision:'cancel'})
      const finish=result=>{
        if(!this.pending.delete(key))return
        clearTimeout(timer);signal?.removeEventListener('abort',cancel)
        if(t.prompt?.key===key){
          t.prompt=[...this.pending.values()].find(x=>x.t===t)?.card
          this.s.state(t,t.prompt?'wait':'run',t.prompt?.kind)
        }
        resolve(result)
      }
      const timer=setTimeout(()=>finish({decision:'ask'}),timeout)
      signal?.addEventListener('abort',cancel,{once:true})
      card={...card,key}
      this.pending.set(key,{t,card,finish})
      if(!t.prompt){t.prompt=card;this.s.state(t,'wait',card.kind)}
    })
  }
  answer(t,{key,type,text,answers}){
    const a=this.pending.get(key)
    if(!a||a.t!==t||t.prompt?.key!==key)throw Error('请求已变化，请重新查看')
    const {kind,questions,restricted}=a.card
    if(kind==='ask'){
      if(type!=='answer')throw Error('请回答问题')
      answers=answers||[text]
      if(!Array.isArray(answers)||answers.length!==questions.length||answers.some(v=>typeof v!=='string'||!v.trim()))throw Error('请回答所有问题')
      a.finish({decision:'allow',answers})
    }else if(type==='accept_auto'&&kind==='cmd'&&!restricted)this.set({id:t.id,policy:'auto'})
    else if(type==='accept'&&(!restricted||['ask','follow'].includes(this.get(t))))a.finish({decision:'allow'})
    else if(type==='decline')a.finish({decision:'deny',text})
    else throw Error('请点选审批按钮')
  }
  release(t,decision='cancel'){
    for(const a of [...this.pending.values()])if(!t||a.t===t)a.finish({decision})
  }
}

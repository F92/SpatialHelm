import {open,realpath,mkdtemp,rm} from 'node:fs/promises'
import {constants} from 'node:fs'
import {join,resolve,basename,sep} from 'node:path'
import {tmpdir} from 'node:os'
import {randomUUID} from 'node:crypto'
import {execFile} from 'node:child_process'
import {promisify} from 'node:util'
export class Images{
  refs=new Map()
  async add(t,path,dir=t.cwd){
    if(!dir||!path||!/\.(png|jpe?g)$/i.test(path)||t.images.length>=10)return
    const root=await realpath(dir),file=resolve(root,path)
    if(!file.startsWith(root+sep)||file!==await realpath(file)||file.slice(root.length).includes('/.')||(/\/(?:\.private|\.ssh|\.aws|\.codex|\.claude|\.dsh)(\/|$)/.test(root))||root===sep)return
    if([...this.refs.values()].some(a=>a.file===file&&a.t===t))return
    const h=await open(file,constants.O_RDONLY|constants.O_NOFOLLOW)
    const temp=await mkdtemp(join(tmpdir(),'pico-'))
    try{
      const info=await h.stat()
      if(!info.isFile()||info.size>18000000||info.nlink!==1)return
      const data=await h.readFile(),mime=data.readUInt16BE()===0xffd8?'image/jpeg':data.readUInt32BE()===0x89504e47?'image/png':null
      if(!mime)return
      const dest=join(temp,'thumb.jpg')
      const {writeFile,readFile}=await import('node:fs/promises')
      await writeFile(join(temp,'img'),data)
      await promisify(execFile)('/usr/bin/sips',['-Z','220','-s','format','jpeg',join(temp,'img'),'--out',dest],{timeout:4000})
      const id=randomUUID(),thumb=(await readFile(dest)).toString('base64')
      this.refs.set(id,{file,t,mime,mtime:info.mtimeMs,ino:info.ino})
      t.images.push({id,name:basename(file),sizeLabel:Math.ceil(info.size/1024)+' KB',thumb})
    }finally{await h.close();await rm(temp,{recursive:true,force:true})}
  }
  async fetch(id){
    const a=this.refs.get(id)
    if(!a||await realpath(a.file)!==a.file)throw Error('图片不存在')
    const h=await open(a.file,constants.O_RDONLY|constants.O_NOFOLLOW)
    try{
      const st=await h.stat()
      if(st.ino!==a.ino||st.mtimeMs!==a.mtime)throw Error('图片已更改')
      return {data:await h.readFile(),mime:a.mime}
    }finally{await h.close()}
  }
}

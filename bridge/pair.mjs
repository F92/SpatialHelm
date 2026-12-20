import {randomBytes} from 'node:crypto'
import {execFileSync} from 'node:child_process'
import {mkdirSync, writeFileSync, readFileSync, existsSync} from 'node:fs'
import {isIPv4} from 'node:net'
import {resolve} from 'node:path'
import {renameSync} from 'node:fs'
import {pathToFileURL} from 'node:url'
export function merge(existing,incoming){
  const m=new Map()
  for(const h of [...existing,...(Array.isArray(incoming)?incoming:[incoming])]){
    const u=new URL(h.url)
    if(!isIPv4(u.hostname)||u.protocol!=='https:'||u.username||u.password||u.pathname!=='/'||u.search||u.hash||!h.name||!h.cert||!h.token||!['darwin','win32','linux'].includes(h.os))throw Error('配对文件无效')
    if(m.has(u.origin)&&m.get(u.origin).cert!==h.cert)throw Error('同一地址的证书不一致')
    m.set(u.origin,h)
  }
  if(m.size>3)throw Error('最多可配对三台电脑')
  return [...m.values()]
}
if(process.argv[1]&&import.meta.url===pathToFileURL(process.argv[1]).href){
process.umask(0o077)
if(process.argv[2]==='--merge'){
  const file='.private/hosts.json'
  const next=merge(JSON.parse(readFileSync(file)),JSON.parse(readFileSync(process.argv[3])))
  const tmp=file+'.'+randomBytes(10).toString('hex')
  writeFileSync(tmp,JSON.stringify(next),{flag:'wx',mode:0o600})
  renameSync(tmp,file)
  console.log('配对电脑数',next.length)
}else{
const [address, device, name='电脑-'+randomBytes(3).toString('hex')]=process.argv.slice(2)
if(!isIPv4(address)||!isIPv4(device)) throw Error('node bridge/pair.mjs MAC_IP PSP_IP [display-name]')
mkdirSync('.private',{recursive:true})
mkdirSync('work',{recursive:true})
if(existsSync('.private/server.json')) throw Error('Pairing already exists. Move .private to a secure backup before rotating.')
writeFileSync('.private/cert.cnf',`[req]
distinguished_name = dn
prompt = no
x509_extensions = ext
[dn]
CN = PicoDesk
[ext]
subjectAltName=IP:${address}
basicConstraints=critical,CA:false
keyUsage=critical,digitalSignature,keyEncipherment
extendedKeyUsage=serverAuth
`)
execFileSync('openssl',['req','-new','-x509','-nodes','-newkey','rsa:2048','-sha256','-days','365','-config','.private/cert.cnf','-keyout','.private/key.pem','-out','.private/cert.pem'],{stdio:'ignore'})
const token=randomBytes(32).toString('hex')
const info={address,port:8796,name,device,token,root:resolve("work"),os:process.platform}
writeFileSync('.private/server.json',JSON.stringify(info,null,2))
writeFileSync('.private/hosts.json',JSON.stringify([{name,os:info.os,url:'https://'+address+':8796',token,cert:readFileSync('.private/cert.pem','utf8')}]))
console.log('Pairing created. Provision hosts.json over authorized USB only.')

}}

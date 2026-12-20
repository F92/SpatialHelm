// Render launcher layers and their signed distance masks, independently of Android.
import {deflateSync,crc32} from 'node:zlib'
import {writeFileSync,mkdirSync} from 'node:fs'
const dim=1024
const number=n=>{const b=Buffer.alloc(4);b.writeUInt32BE(n);return b}
function chunk(name,data) {
  const b=Buffer.concat([Buffer.from(name),data])
  return Buffer.concat([number(data.length),b,number(crc32(b))])
}
function png(file,pixels){
  const path='app/src/main/res/drawable-nodpi/'
  mkdirSync(path,{recursive:true})
  writeFileSync(path+file+'.png',Buffer.concat([Buffer.from('89504e470d0a1a0a','hex'),
    chunk('IHDR',Buffer.concat([number(dim),number(dim),Buffer.from([8,6,0,0,0])])),
    chunk('IDAT',deflateSync(pixels)),chunk('IEND',Buffer.alloc(0))]))
}
const clamp=t=>Math.max(0,Math.min(1,t))
const mix=(a,b,t)=>a.map((v,i)=>Math.round(v+(b[i]-v)*clamp(t)))
const rgba=Array.from({length:5},()=>Buffer.alloc(dim*(dim*4+1)))
// 一个圆竖着切开，两半上下错开：像对话的两方，也像分开摆放的几块
// 和界面的配色一致，都是平色
const hex=v=>[16,8,0].map(n=>parseInt(v,16)>>n&255)
const [base,front,rear]=(process.argv[2]||'4478b8,ffffff,b6cee9').split(',').map(hex)
function half(x,y,cx,cy,side){
  const r=262,round=14,dx=(x-cx)*side,dy=Math.abs(y-cy)
  // 直边和圆弧都往里收一点再放大，尖角就成了圆角
  const arc=Math.hypot(Math.max(dx,0),dy)-(r-round),cut=round-dx
  const edge=Math.sqrt((r-round)**2-round**2)
  if(dx<round&&dy>edge)return Math.hypot(dx-round,dy-edge)-round
  return Math.max(arc,cut)-round
}
function mask(d){const tone=Math.round(255*clamp(.5-d/76));return [tone,tone,tone,255]}
for(let y=0;y<dim;y++)for(let x=0;x<dim;x++){
  const d=Math.hypot(x-512,y-512)-511
  const one=half(x,y,488,448,-1),two=half(x,y,536,576,1)
  const fg=one<two?front:rear
  const m=Math.min(one,two),a=clamp(.5-m),b=Math.round(255*clamp(.5-d))
  const offset=y*(dim*4+1)+1+x*4
  const layers=[[...base,b],[...fg,Math.round(255*a)],mask(d),mask(m),[...mix(base,fg,a),b]]
  layers.forEach((l,i)=>rgba[i].set(l,offset))
}
;['desk_base','desk_mark','desk_base_sdf','desk_mark_sdf','desk_icon'].forEach((n,i)=>png(n,rgba[i]))

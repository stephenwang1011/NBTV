import { statSync, readFileSync, copyFileSync, renameSync, existsSync } from 'node:fs'
import { createHash } from 'node:crypto'
import { gzipSync } from 'node:zlib'
import { dataPath } from './paths.js'
import { writeJsonFileSync } from './fileUtil.js'
import { acceptsGzip } from './gzipResponse.js'
import { directList } from './directOnly.js'

export const hash = data => createHash('sha256').update(data).digest('hex').slice(0,32)
export const stamp = name => statSync(dataPath(name),{throwIfNoEntry:false})?.mtimeMs || 0
export function loadJson(name, fallback) {
  try { return JSON.parse(readFileSync(dataPath(name),'utf8')) } catch { return fallback }
}
const day = (offset=0) => new Date(Date.now()+28800000-offset*86400000).toISOString().slice(0,10)
const history = loadJson('live-traffic.json',{})
let dirty = false
function today() {
  dirty = true
  return history[day()] ??= {out:0,requests:0,saved:0,hits:0,validated:0,devices:{},routes:{},incoming:{}}
}
export function incoming(key,bytes) {
  const d=today().incoming
  d[key]=(d[key]||0)+bytes
}
export function traffic(days) {
  return Array.from({length:days},(_,i)=>({date:day(i),...history[day(i)]}))
}
function flush() {
  if(!dirty) return
  for(const key in history) if(key<day(29)) delete history[key]
  try { writeJsonFileSync(dataPath('live-traffic.json'),history); dirty=false } catch { console.warn('流量统计暂未落盘') }
}
setInterval(flush,60000).unref()
process.on('exit',flush)

export function measure(req,res) {
  const ua=req.headers['user-agent']||''
  const device=/Android TV|SmartTV|Leanback|YoungLiveTV|TVBox/i.test(ua)?'电视':
    /Android|iPhone|Mobile/i.test(ua)?'手机':/Mozilla/i.test(ua)?'浏览器':'其他'
  let bytes=0
  for(const op of ['write','end']) {
    const orig=res[op]
    res[op]=function(data,...args) {
      if(data && typeof data!=='function' && req.method!=='HEAD' && res.statusCode!==304)
        bytes+=Buffer.byteLength(data,typeof args[0]==='string'?args[0]:undefined)
      return orig.call(this,data,...args)
    }
  }
  res.once('finish',()=>{
    const d=today()
    d.out+=bytes
    d.requests++
    d.saved+=res.savedBytes||0
    if(res.hit) d.hits++
    if(res.statusCode===304) d.validated++
    const path=req.url.split('?')[0]
    const key=res.route||(/\/(healthz|readyz)$/.test(path)?'监控':/\/logo/.test(path)?'台标':
      /\/(assets|player-assets)\//.test(path)?'静态文件':/\/api\//.test(path)?'接口':
      /\/(player|admin|watch)$/.test(path)?'页面':'频道解析及其他')
    for(const [map,k] of [[d.devices,device],[d.routes,key]]) {
      const row=map[k]??={bytes:0,requests:0}
      row.bytes+=bytes
      row.requests++
    }
  })
}
const cache=new Map()
let used=0
export let revision=0
export function invalidate() { cache.clear(); used=0;revision++ }
export function respond(req,res,key,render,ttl=60000) {
  key=hash(JSON.stringify(key))
  let entry=cache.get(key)
  if(entry && entry.until>Date.now()) res.hit=true
  else {
    const {content,contentType}=render()
    if(content==null) { res.writeHead(503); res.end('资源暂未就绪'); return }
    const raw=Buffer.from(content)
    const zip=raw.length>512?gzipSync(raw,{level:4}):null
    const size=raw.length+(zip?.length||0)
    if(entry) {used-=entry.size;cache.delete(key)}
    if(used+size>48*1024*1024||cache.size>=80) invalidate()
    entry={raw,zip,size,contentType,etag:'W/"'+hash(raw)+'"',until:Date.now()+ttl}
    if(size<48*1024*1024) {cache.set(key,entry);used+=size}
  }
  const {raw,zip,contentType,etag}=entry
  res.setHeader('Vary','Accept-Encoding')
  res.setHeader('Cache-Control','private, no-cache')
  res.setHeader('Content-Type',contentType)
  res.setHeader('ETag',etag)
  const match=req.headers['if-none-match']?.split(',').some(t=>t.trim()==='*'||t.trim().replace(/^W\//,'')===etag.slice(2))
  const compressed=zip && acceptsGzip(req.headers)
  if(compressed) res.setHeader('Content-Encoding','gzip')
  res.savedBytes=match?raw.length:compressed?raw.length-zip.length:0
  res.statusCode=match?304:200
  res.end(match?undefined:compressed?zip:raw)
}

const state=loadJson('live-tasks.json',{events:[],warnings:{}})
function event(name,status,count,previous) {
  const item={time:Date.now(),name,status,count,previous}
  state.events=[item,...state.events].slice(0,60)
  if(status==='已保留旧版') state.warnings[name]=item
  else delete state.warnings[name]
  writeJsonFileSync(dataPath('live-tasks.json'),state)
  invalidate()
}
const list='interface.txt', xml='playback.xml'
function count(name,filename=name) {
  if(!stamp(filename)) return 0
  const body=readFileSync(dataPath(filename),'utf8')
  if(name===xml) return /<\/tv>\s*$/.test(body)?(body.match(/<programme\b/g)||[]).length:0
  if(!body.startsWith('#EXTM3U')) return 0
  return (directList(body,false).match(/^(?:https?:\/\/|\$\{replace\}\/)\S+/gm)||[]).length
}
let cached
export function status() {
  const updated=stamp(list)
  if(!cached||cached.updated!==updated) cached={updated,count:count(list)}
  return {...cached,epg:stamp(xml),ready:cached.count>0,uptime:Math.round(process.uptime()),memory:process.memoryUsage().rss}
}
export function tasks() {
  return {...state,backups:[list,xml].filter(n=>stamp(n+'.good'))}
}
export function warnings() {
  const s=status()
  const items=Object.values(state.warnings).map(w=>[w.name,w.name+' 更新异常，保留旧版 '+w.previous+' 条，本次 '+w.count+' 条'])
  if(s.updated && Date.now()-s.updated>36*3600000) items.push(['stale','频道超过 36 小时未更新'])
  if(s.epg && Date.now()-s.epg>36*3600000) items.push(['epg','节目单超过 36 小时未更新'])
  return items.map(([id,title])=>({id:'live-'+id,title,level:'warning',where:'system',text:title,action:'查看',target:{kind:'extractors'}}))
}
export async function sourceWarnings(){
  const result=warnings()
  const {externalSourceManager,builtInSourceManager}=await import('./channelMerger.js')
  for(const manager of [externalSourceManager,builtInSourceManager]){
    const failures=manager?.fetchStatus?.()||{}
    for(const s of manager?.sources?.sources||[]){
      if(s.enabled===false||!(failures[s.id]?.failCount>=2))continue
      const title='订阅更新连续失败 '+failures[s.id].failCount+' 次'
      result.push({id:'live-source-'+hash(String(s.id)),title,text:title+' · '+(s.name||'未命名'),where:'system',level:'warning',action:'查看',target:{kind:'extractors'}})
    }
  }
  return result
}
function snapshot(file) {
  copyFileSync(dataPath(file),dataPath(file+'.next'))
  renameSync(dataPath(file+'.next'),dataPath(file+'.good'))
}
export function guard(name) {
  const n=count(name,name+'.bak'), prev=count(name)
  const protect=!n || (prev>=30 && n<prev*0.7)
  if(protect) { event(name,'已保留旧版',n,prev); return false }
  if(prev) {
    snapshot(name)
    if(name===list && stamp('interfaceTXT.txt')) snapshot('interfaceTXT.txt')
  }
  event(name,'通过检查',n,prev)
  return true
}
export function restore(name,auto=false) {
  if(![list,xml].includes(name)||!count(name,name+'.good')||(auto&&count(name))) return false
  for(const f of name===xml?[xml]:['interfaceTXT.txt',list]) {
    if(!existsSync(dataPath(f+'.good'))) continue
    copyFileSync(dataPath(f+'.good'),dataPath(f+'.restore'))
    renameSync(dataPath(f+'.restore'),dataPath(f))
  }
  event(name,'已恢复',count(name),0)
  return true
}

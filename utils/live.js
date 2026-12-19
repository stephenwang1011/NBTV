import { randomInt,randomBytes } from 'node:crypto'
import { readFileSync } from 'node:fs'
import QRCode from 'qrcode'
import { dataPath } from './paths.js'
import { writeJsonFileSync } from './fileUtil.js'
import { parseXmltvTime } from './epgXmltv.js'
import { parseInterfaceTxt,readConfig,saveConfig,listProfiles,extinfName,applyConfig } from './playlistConfig.js'
import { userManager } from './userManager.js'
import { host,enableUserTokens,adminPath } from '../config.js'
import { createGuardedFetch } from './logoCache.js'
import { hash,stamp,status,traffic,tasks,warnings,restore,respond,loadJson,invalidate,revision } from './liveStats.js'

const pairs=new Map(), probe=createGuardedFetch(), catalogs=new Map()
const quality=loadJson('live-quality.json',{})
const prefs=loadJson('live-stars.json',{})
let checking=false, nextCheck=0, epgStamp, guide=new Map()
const decode=s=>s.replace(/&quot;/g,'"').replace(/&apos;/g,"'").replace(/&lt;/g,'<').replace(/&gt;/g,'>').replace(/&amp;/g,'&')
function schedule() {
  const version=stamp('playback.xml')
  if(version===epgStamp) return guide
  const xml=version?readFileSync(dataPath('playback.xml'),'utf8'):''
  guide=new Map()
  for(const [,attrs,body] of xml.matchAll(/<programme\b([^>]*)>([\s\S]*?)<\/programme>/g)) {
    const attr=k=>decode(attrs.match(new RegExp('\\b'+k+'=["\']([^"\']+)'))?.[1]||'')
    const key=attr('channel'), start=parseXmltvTime(attr('start')), end=parseXmltvTime(attr('stop'))
    const title=decode(body.match(/<title\b[^>]*>([\s\S]*?)<\/title>/)?.[1]||'')
    if(!key||!title||!(end>start)) continue
    if(!guide.has(key)) guide.set(key,[])
    guide.get(key).push({title,start,end})
  }
  for(const items of guide.values()) items.sort((a,b)=>a.start-b.start)
  epgStamp=version
  return guide
}
const files=new Map()
for(const [file,type] of Object.entries({'live.css':'text/css','live.js':'text/javascript','icons.js':'text/javascript','live.webmanifest':'application/manifest+json','sw.js':'text/javascript'})) {
  const data=readFileSync(new URL('../web/'+file,import.meta.url))
  files.set('/'+file,{data,type,id:hash(data)})
}
const version=hash([...files.values()].map(f=>f.id).join(''))
const page=readFileSync(new URL('../web/live.html',import.meta.url),'utf8').replaceAll('VERSION',version)
function channels(text) {
  const list=new Map()
  let meta=''
  for(const line of text.split(/\r?\n/)) {
    if(line.startsWith('#EXTINF:')) meta=line
    if(!meta||!/^https?:\/\//i.test(line)||line.includes('/assets/')) continue
    const attr=k=>meta.match(new RegExp(k+'="([^"]*)"'))?.[1]?.trim()||''
    const group=attr('group-title')||'其他', name=extinfName(meta).trim(), id=group+'\n'+name
    const item=list.get(id)||{id,group,name,logo:attr('tvg-logo'),epg:attr('tvg-id')||attr('tvg-name')||name,lines:[]}
    meta=''
    if(!item.lines.some(x=>x.url===line)) {
      const key=hash(line)
      item.lines.push({url:line,key,score:quality[key]?.score??50})
    }
    list.set(id,item)
  }
  return [...list.values()].map(c=>({...c,lines:c.lines.sort((a,b)=>b.score-a.score)}))
}
function record(key,name,origin,ok,ms,resolution='') {
  const time=Date.now(), item=quality[key]??={name,score:50}
  const old=item[origin]||{}
  item[origin]={time,ok,ms,resolution,lastSuccess:ok?time:old.lastSuccess,failures:ok?0:(old.failures||0)+1}
  item.score=Math.round(item.score*0.65+(ok?Math.max(50,100-ms/100):0)*0.35)
  item.time=time
  if(Object.keys(quality).length>3000) delete quality[Object.keys(quality).sort((a,b)=>quality[a].time-quality[b].time)[0]]
  writeJsonFileSync(dataPath('live-quality.json'),quality)
}
async function check(list,stars) {
  checking=true
  nextCheck=Date.now()+60000
  try {
    const rank=c=>Number(stars.includes(c.id))*2+Number(c.lines.some(l=>quality[l.key]?.device))
    const seen=new Set()
    const lines=list.sort((a,b)=>rank(b)-rank(a)).flatMap(c=>c.lines.map(l=>({...l,name:c.name})))
    for(const {url,key,name} of lines) {
      if(seen.size>=8) break
      const old=quality[key]?.server
      if(seen.has(key)||url.startsWith(host+'/')||old && Date.now()-old.time<600000*2**Math.min(4,old.failures)) continue
      seen.add(key)
      const start=Date.now()
      let ok=false
      try {
        const r=await probe(url,{method:'HEAD',signal:AbortSignal.timeout(3500)})
        ok=r.ok
        if([405,501].includes(r.status)) continue
      } catch {}
      record(key,name,'server',ok,Date.now()-start)
    }
  } finally { checking=false }
}
function edit(profile,b) {
  const cfg=readConfig(profile)
  const groups=parseInterfaceTxt({withStatus:false})
  const hidden=new Set(cfg.hiddenChannels)
  const rows=groups.flatMap(g=>g.channels.map(c=>{
    const key=g.name+'::'+c.id
    return {key,name:cfg.channelRenameMap?.[key]||c.name,group:cfg.channelGroupMap?.[key]||cfg.groupRenameMap?.[g.name]||g.name,
      logo:cfg.channelLogoMap?.[key]||'',hidden:hidden.has(key)}
  }))
  const revision=hash(JSON.stringify([cfg,stamp('interface.txt')]))
  if(!b) {
    const order=new Map()
    for(const g of applyConfig(groups,{...cfg,hiddenChannels:[]})) for(const c of g.channels)
      order.set(c.originalGroup+'::'+c.id,order.size)
    rows.sort((a,b)=>(order.get(a.key)??Infinity)-(order.get(b.key)??Infinity))
    return {rows,revision}
  }
  if(revision!==b.revision||!Array.isArray(b.keys)) return null
  const selected=rows.filter(c=>b.keys.includes(c.key))
  if(!selected.length) return null
  for(const c of selected) {
    if(typeof b.hidden==='boolean') b.hidden?hidden.add(c.key):hidden.delete(c.key)
    for(const [field,map] of [['group','channelGroupMap'],['name','channelRenameMap'],['logo','channelLogoMap']]) {
      if(typeof b[field]!=='string'||b[field]===c[field]) continue
      const value=b[field].trim()
      if(/["\r\n<>]/.test(value)||value.length>1024||field==='logo'&&value&&!/^https:\/\//.test(value)) return null
      cfg[map]??={}
      if(value) cfg[map][c.key]=value
      else delete cfg[map][c.key]
    }
    if(b.first) {
      const group=c.group
      cfg.channelOrder[group]=[c.key,...(cfg.channelOrder[group]||[]).filter(k=>k!==c.key)]
      delete cfg.groupSortMode[group]
    }
  }
  cfg.hiddenChannels=[...hidden]
  if(!saveConfig(profile,cfg).success) return null
  invalidate()
  return {ok:true}
}
export async function live(req,res,ctx) {
  const {path,admin,user,prefix,playlist,managers}=ctx
  const params=new URL(req.url,'http://local').searchParams
  const post=req.method==='POST'
  const send=(data,code=200,type='application/json')=>{
    res.writeHead(code,{'Content-Type':type+';charset=utf-8'})
    res.end(type==='application/json'?JSON.stringify(data):data)
    return true
  }
  const fail=(code=400)=>send({error:code},code)
  const asset=files.get(path)
  if(asset) {
    if(params.get('v')===version && path!=='/sw.js') res.setHeader('Cache-Control','public,max-age=31536000,immutable')
    return send(asset.data,200,asset.type)
  }
  if(path==='/readyz') return status().ready?send('ready',200,'text/plain'):send('waiting',503,'text/plain')
  const manage=path==='/'+adminPath && !params.has('advanced')
  if(path==='/watch'||path==='/player'&&(admin||user)||manage&&admin) {
    return send(page.replace('MODE',manage?'admin':path==='/watch'?'login':'player').replace('ROLE',admin?'admin':'user').replace('ADMIN_PATH',adminPath),200,'text/html')
  }
  if(!/^\/api\/(live|system|pair)\//.test(path)) return false
  if(!post&&req.method!=='GET') return fail(405)
  if(path.startsWith('/api/system/')&&!admin) return fail(403)
  if(path.startsWith('/api/live/')&&!admin&&!user) return fail(403)
  let b={}
  if(post) {
    if(!req.headers['content-type']?.startsWith('application/json')) return fail(415)
    const chunks=[]
    let size=0
    for await(const part of req) {
      if((size+=part.length)>262144) return fail(413)
      chunks.push(part)
    }
    try { b=JSON.parse(Buffer.concat(chunks).toString()) } catch {return fail()}
    if(!b||typeof b!=='object') return fail()
  }
  const profiles=listProfiles()
  const profile=user?.profile||(admin&&params.get('profile'))||'default'
  if(!profiles.some(p=>p.id===profile)) return fail(403)
  const stars=Object.hasOwn(prefs,profile)?prefs[profile]:[]
  if(path.startsWith('/api/pair/')) {
    if(!enableUserTokens||!post) return fail(403)
    for(const [code,item] of pairs) if(item.expires<Date.now()) pairs.delete(code)
    if(path==='/api/pair/start') {
      if(pairs.size>=64) return fail(429)
      let code
      do {code=String(randomInt(10000000,100000000))} while(pairs.has(code))
      const secret=randomBytes(24).toString('hex'), expires=Date.now()+180000
      pairs.set(code,{secret,expires})
      const qr=await QRCode.toDataURL(host+'/watch#'+code,{width:280})
      return send({code,secret,expires,qr})
    }
    const item=pairs.get(b.code)
    if(!item) return fail(410)
    if(path==='/api/pair/approve'&&admin&&!item.approved) {
      item.approved={name:String(b.name||'家庭设备').slice(0,40),profile}
      return send({ok:true})
    }
    if(path==='/api/pair/poll'&&b.secret===item.secret) {
      if(!item.approved) return send({pending:true})
      pairs.delete(b.code)
      const r=userManager.addUser(item.approved)
      return r.success?send({token:r.user.token}):fail(500)
    }
    return fail(403)
  }
  const catalogKey=hash(JSON.stringify([prefix,profile,req.headers.host,req.headers['x-forwarded-host'],req.headers['x-forwarded-proto'],req.headers['x-forwarded-for'],stamp('interface.txt'),revision]))
  const list=()=>{
    const hit=catalogs.get(catalogKey)
    if(hit?.expires>Date.now())return hit.items
    const items=channels(String(playlist(profile).content||''))
    if(catalogs.size>=12)catalogs.clear()
    catalogs.set(catalogKey,{items,expires:Date.now()+30000})
    return items
  }
  const json=(key,fn,ttl)=>{respond(req,res,key,()=>({content:JSON.stringify(fn()),contentType:'application/json;charset=utf-8'}),ttl);return true}
  switch(path) {
    case '/api/live/channels':
      return json([path,catalogKey],list,30000)
    case '/api/live/guide': {
      const key=params.get('id')
      res.route='节目预告'
      return json([path,key,stamp('playback.xml'),Math.floor(Date.now()/60000)],()=>{
        if(key) return (schedule().get(key)||[]).filter(x=>x.end>Date.now()-3600000&&x.start<Date.now()+86400000)
        return Object.fromEntries([...schedule()].map(([id,rows])=>[id,rows.filter(x=>x.end>Date.now()).slice(0,2)]))
      })
    }
    case '/api/live/stars': {
      if(!post) return send({stars})
      if(!Array.isArray(b.add)||!Array.isArray(b.remove)||![...b.add,...b.remove].every(s=>typeof s==='string'&&s.length<512)) return fail()
      const valid=new Set(list().map(c=>c.id))
      const next=[...new Set([...b.add.filter(k=>valid.has(k)),...stars.filter(k=>!b.remove.includes(k))])].slice(0,1000)
      writeJsonFileSync(dataPath('live-stars.json'),{...prefs,[profile]:next})
      prefs[profile]=next
      return send({stars:next})
    }
    case '/api/live/report': {
      if(!post||typeof b.ok!=='boolean') return fail()
      const c=list().find(c=>c.lines.some(l=>l.key===b.key))
      if(!c) return fail()
      record(b.key,c.name,'device',b.ok,Math.min(120000,Math.max(0,+b.ms||0)),/^\d{1,5}x\d{1,5}$/.test(b.resolution)?b.resolution:'')
      return send({ok:true})
    }
    case '/api/system/status': return send({...status(),warnings:warnings(),profiles,direct:true})
    case '/api/system/traffic': return send(traffic([1,7,30].includes(+params.get('days'))?+params.get('days'):7))
    case '/api/system/tasks': return send(tasks())
    case '/api/system/restore': return post&&restore(b.file)?send({ok:true}):fail()
    case '/api/system/sources': return send({checking,quality:Object.values(quality).sort((a,b)=>b.time-a.time),sources:managers.flatMap(m=>{
      const errors=m?.fetchStatus?.()||{}
      return (m?.sources?.sources||[]).map(s=>({name:s.name,enabled:s.enabled!==false,updated:s.lastUpdated,failures:errors[s.id]?.failCount||0,retry:errors[s.id]?.nextRetryAt}))
    })})
    case '/api/system/check':
      if(!post||checking||Date.now()<nextCheck) return fail(429)
      check(list(),stars).catch(()=>console.warn('线路检测中断'))
      return send({ok:true})
    case '/api/system/devices':
      if(post) {
        if(typeof b.enabled!=='boolean') return fail()
        if(!userManager.updateUser(b.id,{enabled:b.enabled,profile}).success) return fail()
      }
      return send(userManager.config.users.map(({id,name,enabled,profile,lastSeenAt,reqCount,expiresAt})=>({id,name,enabled,profile,lastSeenAt,reqCount,expiresAt})))
    case '/api/system/channels': {
      const result=edit(profile,post?b:null)
      return result?send(result):fail(409)
    }
    default:return fail(404)
  }
}

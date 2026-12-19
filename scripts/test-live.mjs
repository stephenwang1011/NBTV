import {spawn} from 'node:child_process'
import {mkdtempSync,writeFileSync,readFileSync} from 'node:fs'
import {tmpdir} from 'node:os'
import {join} from 'node:path'
import assert from 'node:assert/strict'
import {setTimeout as wait} from 'node:timers/promises'
import {xmltvTime} from '../utils/epgXmltv.js'
const dir=mkdtempSync(join(tmpdir(),'live-test-')), port=18769,base='http://127.0.0.1:'+port,pass='LocalFixture123'
const file=(n,d)=>writeFileSync(join(dir,n),d)
const env={...process.env,mdataDir:dir,IPTV_TEST_LOCAL:'1',IPTV_PASSWORD:pass,mport:String(port),mhost:base,IPTV_DIRECT_ONLY:'1'}
const child=spawn(process.execPath,['app.js'],{env,stdio:['ignore','inherit','inherit']})
const api=async(path,data,code=200)=>{
 const r=await fetch(base+path,data?{method:'POST',headers:{'content-type':'application/json'},body:JSON.stringify(data)}:{})
 assert.equal(r.status,code,path.split('/').at(-1))
 return r
}
const root='/'+pass, sys=root+'/api/system/', live=root+'/api/live/'
let browser
try {
 for(let i=0;i<60;i++){
  if(child.exitCode!=null)throw Error('server stopped')
  try {await fetch(base+'/healthz');break} catch {await wait(250)}
 }
 await api('/readyz',null,503)
 const now=Date.now()
 const names=['CCTV-1 综合','CCTV-2 财经','东方卫视','湖南卫视','北京卫视','江苏卫视','浙江卫视','广东卫视','CCTV-5 体育','上海纪实','凤凰资讯','CCTV-1 综合']
 const playlist='#EXTM3U x-tvg-url="${replace}/playback.xml"\n'+names.map((name,i)=>'#EXTINF:-1 tvg-id="'+name+'" tvg-name="'+name+'" tvg-logo="${replace}/icon-512.png" group-title="'+(name.startsWith('CCTV')?'央视':'卫视')+'",'+name+'\n${replace}/'+(i+1)+'\n').join('')
 file('interface.txt',playlist)
 file('interfaceTXT.txt','央视,#genre#\nCCTV-1,${replace}/1\n')
 file('playback.xml','<tv>'+names.slice(0,-1).map(n=>['新闻直播间','今日说法','精彩中国'].map((t,i)=>`<programme channel="${n}" start="${xmltvTime(now-1800000+i*3600000)}" stop="${xmltvTime(now+1800000+i*3600000)}"><title>${t}</title></programme>`).join('')).join('')+'</tv>')
 await api('/readyz')
 for(const path of ['/interface.m3u','/txt','/playback.xml']) {
   const r=await api(root+path)
   const tag=r.headers.get('etag')
   assert.ok(tag)
   if(path!='/txt')assert.equal(r.headers.get('content-encoding'),'gzip')
   assert.ok((await r.text()).length>10)
   assert.equal((await fetch(base+root+path,{headers:{'If-None-Match':tag}})).status,304)
 }
 const channels=await (await api(live+'channels')).json()
 assert.equal(channels.length,11)
 assert.equal(channels[0].lines.length,2)
 assert.equal((await (await api(live+'guide')).json())[names[0]][0].title,'新闻直播间')
 const {code,secret,qr}=await (await api('/api/pair/start',{})).json()
 assert.ok(qr.startsWith('data:image'))
 await api('/api/pair/approve',{code},403)
 await api(root+'/api/pair/approve',{code,name:'测试电视'})
 const {token}=await (await api('/api/pair/poll',{secret,code})).json()
 await api('/api/pair/poll',{secret,code},410)
 const device='/u/'+token
 await api(device+'/api/system/status',null,403)
 await api(device+'/player')
 const m=await (await api(device+'/interface.m3u')).text()
 assert.ok(m.includes(device)&&!m.includes(pass))
 await api(device+'/api/live/stars',{add:[channels[0].id],remove:[]})
 assert.deepEqual((await (await api(live+'stars')).json()).stars,[channels[0].id])
 const [d]=await (await api(sys+'devices')).json()
 await api(sys+'devices',{id:d.id,enabled:false})
 await api(device+'/interface.m3u',null,403)
 const {rows,revision}=await (await api(sys+'channels')).json()
 assert.ok(rows.length)
 await api(sys+'channels',{keys:[rows[0].key],revision,name:'综合测试',logo:'https://example.invalid/icon.png'})
 assert.ok((await (await api(root+'/interface.m3u')).text()).includes('综合测试'))
 for(const route of ['sources','tasks','traffic','status'])await api(sys+route)
 process.env.mdataDir=dir
 const stats=await import('../utils/liveStats.js')
 const original=playlist.repeat(4)
 file('interface.txt',original)
 file('interface.txt.bak',playlist)
 assert.equal(stats.guard('interface.txt'),false)
 assert.equal(readFileSync(join(dir,'interface.txt'),'utf8'),original)
 file('interface.txt.bak',original)
 assert.equal(stats.guard('interface.txt'),true)
 file('interface.txt','')
 assert.equal(stats.restore('interface.txt',true),true)
 assert.equal(readFileSync(join(dir,'interface.txt'),'utf8'),original)
 file('interface.txt',playlist)
 file('playback.xml.bak','<tv></tv>')
 assert.equal(stats.guard('playback.xml'),false)
 console.log('HTTP integration and recovery passed')
 if(process.argv.includes('--preview')){
   console.log('Local preview on '+base)
   await new Promise(resolve=>child.on('exit',resolve))
 }
 if(process.argv.includes('--ui')){
   const {default:puppeteer}=await import('puppeteer')
   browser=await puppeteer.launch({executablePath:'C:/Program Files/Google/Chrome/Application/chrome.exe',headless:true})
   const page=await browser.newPage()
   page.setDefaultTimeout(7500)
   const errors=[]
   page.on('pageerror',e=>errors.push(e.message))
   for(const width of [1366,390]){
    await page.setViewport({width,height:844})
    for(const route of ['player','admin']){
     await page.goto(base+root+'/'+route)
     await page.waitForSelector(route==='player'?'.station':'.metrics')
     await wait(400)
     await page.screenshot({path:join(tmpdir(),route+width+'.png')})
     assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth),true,route+width)
     if(route==='player'){
       await page.type('#q','hnws')
       assert.equal(await page.$$eval('.station',el=>el.length),1)
       await page.click('#fav')
     } else for(const [id,selector] of [[1,'#rows'],[2,'#check'],[3,'#approve'],[4,'table']]){
       await page.click('#tab'+id)
       await page.waitForSelector(selector)
     }
    }
   }
   assert.deepEqual(errors,[])
   console.log('Desktop and mobile UI passed')
 }
} finally { if(browser)await browser.close();child.kill() }

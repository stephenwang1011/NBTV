'use strict'
const $=s=>document.querySelector(s), main=$('main'), dialog=$('dialog')
const {mode,role,admin}=document.body.dataset, params=new URLSearchParams(location.search)
const esc=s=>String(s??'').replace(/[<>&"']/g,k=>'&#'+k.charCodeAt(0)+';')
const btn=(id,icon,label,cls='',show=false)=>`<button id="${id}" class="${cls}" title="${label}" aria-label="${label}">${icons[icon]}${show?label:''}</button>`
const opt=(value,name,selected=false)=>`<option value="${esc(value)}" ${selected?'selected':''}>${esc(name)}</option>`
const clock=t=>new Date(t).toLocaleTimeString('zh-CN',{hour:'2-digit',minute:'2-digit',hour12:false})
const date=t=>t?new Date(t).toLocaleString('zh-CN',{month:'2-digit',day:'2-digit',hour:'2-digit',minute:'2-digit'}):'暂无'
let timer
function toast(message) {
  const box=$('output')
  box.textContent=message
  box.hidden=false
  clearTimeout(timer)
  timer=setTimeout(()=>box.hidden=true,3200)
}
async function api(path,data) {
  const r=await fetch(path,{method:data?'POST':'GET',headers:data?{'Content-Type':'application/json'}:{},body:data?JSON.stringify(data):undefined})
  if(!r.ok) throw Error(({403:'访问受限，请确认授权',409:'内容已变化或填写有误，请刷新检查',410:'配对码已失效',429:'操作频繁，请稍后再试'})[r.status]||'请求失败 '+r.status)
  return r.json()
}
const message=e=>toast(e.message||'连接失败')
window.addEventListener('unhandledrejection',e=>message(e.reason))
$('strong').insertAdjacentHTML('afterbegin',icons.tv)
navigator.serviceWorker?.register('/sw.js').catch(()=>{})
const tools=$('aside')
async function login() {
  const code=location.hash.slice(1), approve=/^\d{8}$/.test(code)
  main.innerHTML=`<div class="login"><form><h1>${approve?'确认配对 '+code:'流光直播'}</h1>
    <input required type="password" placeholder="${approve?'管理密码':'访问密码或设备令牌'}" autocomplete="current-password">
    ${approve?'<input placeholder="设备名称" value="客厅电视" required>':'<label class="row"><input type="checkbox"> 使用设备令牌</label>'}
    <button class="primary">${icons['log-in']}${approve?'授权这台设备':'进入直播'}</button></form>
    ${approve?'':btn('pair','qr-code','扫码配对','',true)}</div>`
  $('form').onsubmit=async e=>{
    e.preventDefault()
    const [password,field]=e.target.elements
    if(!/^[\w-]{8,64}$/.test(password.value)) return toast('请检查输入')
    const prefix='/'+(field.checked?'u/':'')+password.value
    if(approve) {
      await api(prefix+'/api/pair/approve',{code,name:field.value})
      main.innerHTML='<div class="login">设备已授权</div>'
    } else {
      await api(prefix+'/api/live/stars')
      location.replace(prefix+'/player')
    }
  }
  if(!approve) $('#pair').onclick=async()=>{
    const {code,secret,qr,expires}=await api('/api/pair/start',{})
    $('.login').innerHTML=`<h1>${code}</h1><img width="220" src="${qr}"><p>有效至 ${clock(expires)}</p>`
    const poll=async()=>{
      try {
        const {token}=await api('/api/pair/poll',{code,secret})
        if(token) location.replace('/u/'+token+'/player')
        else setTimeout(poll,3000)
      } catch { $('.login').innerHTML='<a href="/watch">重新配对</a>' }
    }
    setTimeout(poll,3000)
  }
}
function initials(text) {
  const table='阿八嚓哒妸发旮哈击喀垃妈拿哦啪期然撒塌挖昔压匝'
  const collator=new Intl.Collator('zh-CN-u-co-pinyin')
  return Array.from(text.toLowerCase(),c=>{
    if(!/[\u4e00-\u9fff]/.test(c)) return c
    let i=table.length-1
    while(i&&collator.compare(c,table[i])<0)i--
    return 'abcdefghjklmnopqrstwxyz'[i]
  }).join('')
}
function library(name) {
  return new Promise((resolve,reject)=>{
    const s=document.createElement('script')
    s.src='/player-assets/'+name+'.js'
    s.onload=resolve
    s.onerror=reject
    document.head.append(s)
  })
}
async function player() {
  const profile=params.get('profile')||'default'
  const path=k=>'api/live/'+k+'?profile='+encodeURIComponent(profile)
  const [all,starsResponse]=await Promise.all([api(path('channels')),api(path('stars'))])
  let stars=starsResponse.stars,guide={},visible=[],active,engine,serial=0,waiting,tab='',tried=new Set()
  const key='history-'+Array.from(new Uint8Array(await crypto.subtle.digest('SHA-256',new TextEncoder().encode(location.pathname+profile)))).slice(0,12).join('.')
  let recent=JSON.parse(localStorage.getItem(key)||'[]')
  all.forEach((c,i)=>{c.num=i+1;c.initials=initials(c.name)})
  if(role==='admin') tools.innerHTML=`<a href="${admin}">${icons.settings} 管理</a>`
  tools.innerHTML+='<a href="/watch" title="切换设备">'+icons['log-in']+'</a>'
  main.className='viewer'
  main.innerHTML=`<section><div class="stage"><video playsinline controls></video><div id="cover"></div></div>
    <div class="tools"><b id="title"></b>${btn('star','star','收藏')}<select id="line" aria-label="线路"></select>
    <select id="quality" aria-label="清晰度" hidden></select><span class="end"></span>${btn('wide','panel-right','剧场模式','wideBtn')}${btn('pip','picture-in-picture-2','画中画')}${btn('full','maximize','全屏')}</div>
    <div id="info"></div><div id="guideBox"><h2>节目单</h2><div id="schedule"></div></div></section>
    <div class="list"><label>${icons.search}<input id="q" type="search" placeholder="频道、首字母或节目"></label>
    <div class="tabs">${btn('all','list-video','全部','on',true)}${btn('fav','star','收藏','',true)}${btn('recent','history','最近','',true)}
    <select id="group" aria-label="分类"><option value="">分类</option>${[...new Set(all.map(c=>c.group))].map(g=>opt(g,g)).join('')}</select></div>
    <div id="items"></div></div>`
  const v=$('video'),cover=$('#cover'),items=$('#items'),line=$('#line'),q=$('#q'),quality=$('#quality')
  const programs=c=>guide[c.epg]||[]
  const now=c=>programs(c).find(x=>x.start<=Date.now()&&x.end>Date.now())
  const logo=c=>/^https?:\/\//.test(c.logo)?`<img loading="lazy" alt="${c.num}" src="${esc(c.logo)}">`:`<i>${String(c.num).padStart(3,'0')}</i>`
  items.addEventListener('error',e=>{if(e.target.tagName==='IMG')e.target.outerHTML='<i>'+esc(e.target.alt)+'</i>'},true)
  function draw() {
    const term=q.value.toLowerCase().trim(),group=$('#group').value
    const order=tab==='fav'?stars:tab==='recent'?recent:null
    visible=all.filter(c=>(!group||c.group===group)&&(!order||order.includes(c.id))&&(!term||
      [c.name,c.initials,c.num,...programs(c).map(p=>p.title)].join(' ').toLowerCase().includes(term)))
    if(order)visible.sort((a,b)=>order.indexOf(a.id)-order.indexOf(b.id))
    items.innerHTML=visible.map((c,i)=>`<div class="station" data-i="${i}"><button data-act="play" class="${active===c?'on':''}">${logo(c)}<span><b>${esc(c.name)}</b><small>${esc(now(c)?.title||c.group)}${c.lines.length>1?' · '+c.lines.length+' 线':''}</small></span></button>
      ${tab==='fav'?'<button data-act="top" title="置顶">'+icons['arrow-up-to-line']+'</button>':''}
      <button data-act="star" title="收藏" class="${stars.includes(c.id)?'star':''}">${icons.star}</button></div>`).join('')||'<p class="dim">暂无匹配频道</p>'
    $('#star').classList.toggle('star',stars.includes(active?.id))
  }
  async function favorite(c,top=false) {
    if(!c?.id)return
    const remove=!top&&stars.includes(c.id)
    stars=(await api(path('stars'),{add:remove?[]:[c.id],remove:remove?[c.id]:[]})).stars
    draw()
  }
  function info() {
    if(!active)return
    const p=now(active),next=programs(active).find(x=>x.start>Date.now())
    $('#info').innerHTML=`<div class="row"><em>${esc(p?.title||active.group)}</em><small class="end" id="diag"></small></div>
      ${p?'<progress max="'+(p.end-p.start)+'" value="'+(Date.now()-p.start)+'"></progress>':''}
      ${next?'<small>接下来　'+clock(next.start)+'　'+esc(next.title)+'</small>':''}`
  }
  async function schedule(c) {
    $('#schedule').textContent='加载中…'
    const rows=c.epg?await api(path('guide')+'&id='+encodeURIComponent(c.epg)):[]
    if(active===c) $('#schedule').innerHTML=rows.map(p=>`<div class="program"><time>${clock(p.start)}</time>${esc(p.title)}${p.start<=Date.now()&&p.end>Date.now()?'<em>正在播出</em>':''}</div>`).join('')||'<small>暂无节目预告</small>'
  }
  function select(c,start=true) {
    if(!c)return
    active=c
    document.title=c.name+' · 流光直播'
    $('#title').textContent=c.name
    $('#star').hidden=!c.id
    line.innerHTML=c.lines.map((l,i)=>opt(i,'线路 '+(i+1))).join('')
    info()
    schedule(c)
    draw()
    if(start) play(0)
    else {
      cover.innerHTML=`${logo(c)}<b>${esc(c.name)}</b>${btn('start','circle-play','播放')}`
      $('#start').onclick=()=>play(0)
    }
  }
  function stop() {
    clearTimeout(waiting)
    engine?.destroy()
    engine=null
    v.onerror=v.onwaiting=v.onplaying=null
    v.removeAttribute('src')
    v.load()
    quality.hidden=true
  }
  async function play(i,auto=false) {
    const id=++serial,c=active,l=c.lines[i],start=Date.now()
    stop()
    if(!auto) tried.clear()
    tried.add(i)
    line.value=i
    cover.textContent='连接中…'
    let started=false
    const report=ok=>l.key&&api(path('report'),{key:l.key,ok,ms:Date.now()-start,resolution:v.videoWidth?v.videoWidth+'x'+v.videoHeight:''}).catch(()=>{})
    function fail(reason='浏览器无法直连，可能受跨域、格式或源站限制') {
      if(id!==serial)return
      serial++
      report(false)
      stop()
      const next=c.lines.findIndex((_,j)=>!tried.has(j))
      if(next>=0)return play(next,true)
      cover.innerHTML='<small>'+esc(reason)+'</small>'+btn('retry','refresh-cw','重试','button',true)
      $('#retry').onclick=()=>play(i)
    }
    const wait=()=>{clearTimeout(waiting);waiting=setTimeout(()=>fail('线路超时'),16000)}
    v.onwaiting=wait
    v.onerror=()=>fail()
    v.onplaying=()=>{
      if(serial!==id)return
      clearTimeout(waiting)
      cover.innerHTML=''
      if(!started) {
        started=true
        report(true)
        if(c.id) {
          recent=[c.id,...recent.filter(x=>x!==c.id)].slice(0,20)
          localStorage.setItem(key,JSON.stringify(recent))
          draw()
        }
      }
    }
    wait()
    try {
      const url=new URL(l.url,location.href)
      if(!/^https?:$/.test(url.protocol)||location.protocol==='https:'&&url.protocol==='http:')return fail('浏览器限制 HTTP 直播，请切换 HTTPS 线路或使用安卓端')
      const flv=/\.flv\b/i.test(url.href)
      if(flv) {
        if(!window.mpegts)await library('mpegts')
        if(serial!==id)return
        engine=mpegts.createPlayer({type:'flv',isLive:true,url:url.href})
        engine.on(mpegts.Events.ERROR,()=>fail())
        engine.attachMediaElement(v)
        engine.load()
      } else if(!/\.(mp4|webm|mp3|aac|ogg)\b/i.test(url.pathname)&&!v.canPlayType('application/vnd.apple.mpegurl')) {
        if(!window.Hls)await library('hls.min')
        if(serial!==id)return
        if(!Hls.isSupported())return fail('浏览器不支持 HLS')
        const h=engine=new Hls({maxBufferLength:18,backBufferLength:15})
        h.on(Hls.Events.ERROR,(_,data)=>{if(data.fatal)fail()})
        h.on(Hls.Events.MANIFEST_PARSED,()=>{
          quality.hidden=h.levels.length<2
          quality.innerHTML=opt(-1,'自动')+h.levels.map((x,j)=>opt(j,x.height?x.height+'P':Math.round(x.bitrate/1000)+' kbps')).join('')
          quality.onchange=()=>h.currentLevel=+quality.value
        })
        h.loadSource(url.href)
        h.attachMedia(v)
      } else v.src=url.href
      await v.play()
    } catch(e) {
      if(serial!==id)return
      if(e.name==='NotAllowedError') {
        clearTimeout(waiting)
        cover.innerHTML=btn('resume','circle-play','播放')
        $('#resume').onclick=()=>v.play()
      } else fail()
    }
  }
  items.onclick=e=>{
    const button=e.target.closest('button')
    if(!button)return
    const c=visible[button.parentElement.dataset.i]
    button.dataset.act==='play'?select(c):favorite(c,button.dataset.act==='top')
  }
  q.oninput=draw
  $('#group').onchange=draw
  for(const name of ['all','fav','recent']) $('#'+name).onclick=()=>{
    tab=name
    for(const b of document.querySelectorAll('.tabs button'))b.classList.toggle('on',b.id===name)
    $('#group').value=''
    draw()
  }
  line.onchange=()=>play(+line.value)
  $('#star').onclick=()=>favorite(active)
  $('#wide').onclick=()=>document.body.classList.toggle('wide')
  $('#pip').hidden=!document.pictureInPictureEnabled
  $('#pip').onclick=()=>document.pictureInPictureElement?document.exitPictureInPicture():v.requestPictureInPicture()
  $('#full').onclick=()=>document.fullscreenElement?document.exitFullscreen():v.requestFullscreen?v.requestFullscreen():v.webkitEnterFullscreen?.()
  let digits='',timeout
  document.onkeydown=e=>{
    if(/INPUT|SELECT|TEXTAREA/.test(e.target.tagName)||e.metaKey||e.ctrlKey||e.altKey)return
    const k=e.key.toLowerCase()
    if(/^\d$/.test(k)){
      digits+=k
      toast(digits)
      clearTimeout(timeout)
      timeout=setTimeout(()=>{select(all[+digits-1]);digits=''},1000)
    }else if(['arrowup','arrowdown'].includes(k))select(visible[(visible.indexOf(active)+(k==='arrowup'?-1:1)+visible.length)%visible.length])
    else if(['arrowleft','arrowright'].includes(k))v.volume=Math.min(1,Math.max(0,v.volume+(k==='arrowleft'?-.1:.1)))
    else if(k==='m')v.muted=!v.muted
    else if(k===' ')v.paused?(v.currentSrc?v.play():play(0)):v.pause()
    else if(['s','f','p'].includes(k))$('#'+({s:'star',f:'full',p:'pip'})[k]).click()
    else return
    e.preventDefault()
  }
  const url=params.get('url')
  if(url)select({name:params.get('name')||'直播',group:'直连',lines:[{url}]})
  else if(all.length)select(all.find(c=>c.id===recent[0])||all[0],false)
  else {cover.textContent='暂无可播放频道';draw()}
  const update=async()=>{
    guide=await api(path('guide'))
    stars=(await api(path('stars'))).stars
    info();draw()
    if(active)schedule(active)
  }
  await update()
  setInterval(()=>{if(!document.hidden)update()},60000)
  setInterval(()=>{
    if(!$('#diag'))return
    const buffer=v.buffered.length?v.buffered.end(v.buffered.length-1)-v.currentTime:0
    $('#diag').textContent=v.videoWidth?v.videoWidth+' × '+v.videoHeight+' · 缓冲 '+Math.max(0,buffer).toFixed(1)+' 秒':''
  },1000)
}

const bytes=n=>n>=1048576?(n/1048576).toFixed(2)+' MB':n>=1024?(n/1024).toFixed(1)+' KB':n+' B'
const table=(heads,rows)=>`<div class="scroll"><table><thead><tr>${heads.map(h=>'<th>'+h+'</th>').join('')}</tr></thead><tbody>${rows.map(r=>'<tr>'+r.map(x=>'<td>'+x+'</td>').join('')+'</tr>').join('')}</tbody></table>${rows.length?'':'<p class="dim">暂无记录</p>'}</div>`
const metrics=data=>'<div class="metrics">'+Object.entries(data).map(([k,v])=>`<div><small>${k}</small><b>${v}</b></div>`).join('')+'</div>'
async function dashboard() {
  const tabs=[['layout-dashboard','概览'],['list-video','频道'],['radio','线路'],['tablet-smartphone','设备'],['history','任务']]
  let tab=0,days=7,profile='default',seq=0
  const get=(key,data)=>api('api/system/'+key+'?profile='+profile,data)
  $('nav').innerHTML=tabs.map(([i,t],n)=>btn('tab'+n,i,t,'',true)).join('')
  tools.innerHTML=`<a href="player">${icons['circle-play']}观看</a><a href="?advanced=1">${icons.settings}高级设置</a>`
  tabs.forEach((_,n)=>$('#tab'+n).onclick=()=>{tab=n;render()})
  async function render() {
    const id=++seq
    const s=await get('status')
    if(id!==seq)return
    tabs.forEach((_,n)=>$('#tab'+n).classList.toggle('on',tab===n))
    const profiles=p=>s.profiles.map(x=>opt(x.id,x.name,x.id===p)).join('')
    main.innerHTML=`<div class="tools"><h1>${tabs[tab][1]}</h1><span class="${s.ready?'green':'warn'}">直连 · ${s.ready?'已就绪':'等待订阅'}</span><span class="end"></span>
      ${[1,3].includes(tab)?'<select id="profile">'+profiles(profile)+'</select>':''}
      ${btn('refresh','refresh-cw','刷新')}</div><article></article>`
    $('#refresh').onclick=render
    if($('#profile'))$('#profile').onchange=e=>{profile=e.target.value;render()}
    const box=$('article')
    if(!tab) {
      const rows=await api('api/system/traffic?days='+days)
      if(id!==seq)return
      const sum=k=>rows.reduce((n,r)=>n+(r[k]||0),0)
      const peak=Math.max(1,...rows.map(r=>r.out||0))
      const breakdown=k=>{
        const out=new Map()
        for(const row of rows)for(const [name,v] of Object.entries(row[k]||{})){
          const t=out.get(name)||{bytes:0,requests:0}
          t.bytes+=v.bytes??v
          t.requests+=v.requests||0
          out.set(name,t)
        }
        return table([k==='devices'?'设备':k==='incoming'?'已计量上游':'响应类型','数据量','请求数'],[...out].map(([n,v])=>[esc(n),bytes(v.bytes),v.requests||'—']))
      }
      box.innerHTML=s.warnings.map(x=>'<p class="warn">'+esc(x.title)+'</p>').join('')+
        metrics({'直连条目':s.count,'列表更新':date(s.updated),'节目单更新':date(s.epg),'内存占用':bytes(s.memory)})+
        `<div class="row"><h2>服务流量</h2><select class="end" id="days">${[1,7,30].map(n=>opt(n,n===1?'今天':'近 '+n+' 天',n===days)).join('')}</select></div>
        <div class="chart">${rows.reverse().map((r,i)=>`<div class="bar" title="${r.date} · ${bytes(r.out||0)}" style="height:${100*(r.out||0)/peak}%"><small>${days<30||i%5===0?r.date.slice(5):''}</small></div>`).join('')}</div>`+
        metrics({'响应正文':bytes(sum('out')),'压缩与协商节省':bytes(sum('saved')),'服务缓存命中':sum('hits'),'未变更 304':sum('validated')})+
        breakdown('routes')+'<h2>访问设备</h2>'+breakdown('devices')+'<h2>资源下载</h2>'+breakdown('incoming')
      $('#days').onchange=e=>{days=+e.target.value;render()}
    } else if(tab===1) {
      const {rows,revision}=await get('channels')
      if(id!==seq)return
      const counts=new Map(),selected=new Set()
      for(const r of rows)counts.set(r.name,(counts.get(r.name)||0)+1)
      box.innerHTML=`<div class="tools"><input type="search" placeholder="名称或分组"><select id="filter"><option>全部</option><option>多线路</option><option>手动隐藏</option></select>
        ${btn('enable','check','启用','button',true)}${btn('hide','x','隐藏','button',true)}<small></small>
        <a class="end" download="live.m3u" href="interface.m3u?profile=${profile}">${icons.download}M3U</a><a download="live.txt" href="txt?profile=${profile}">${icons.download}TXT</a></div><div id="rows"></div>`
      async function save(keys,patch) {
        if(!keys.length)return toast('请先选择频道')
        await get('channels',{revision,keys,...patch})
        dialog.close()
        toast('频道设置已保存')
        render()
      }
      $('#enable').onclick=()=>save([...selected],{hidden:false})
      $('#hide').onclick=()=>save([...selected],{hidden:true})
      function draw() {
        const term=$('article input').value.toLowerCase(),f=$('#filter').selectedIndex
        const hits=rows.filter(c=>(c.name+c.group).toLowerCase().includes(term)&&(!f||f===1&&counts.get(c.name)>1||f===2&&c.hidden))
        if(f===1)hits.sort((a,b)=>a.name.localeCompare(b.name))
        const update=()=>$('article small').textContent='已选 '+selected.size+' / '+hits.length
        update()
        $('#rows').innerHTML=table(['<input id="bulk" type="checkbox">','频道','分组','同名线路','手动隐藏','操作'],hits.map((c,i)=>[
          `<input type="checkbox" data-index="${i}" ${selected.has(c.key)?'checked':''}>`,esc(c.name),esc(c.group),counts.get(c.name),c.hidden?'是':'否',btn('e'+i,'pencil','编辑')+btn('t'+i,'arrow-up-to-line','组内置顶')]))
        $('#bulk').onchange=e=>{hits.forEach(c=>e.target.checked?selected.add(c.key):selected.delete(c.key));draw()}
        $('tbody').onchange=e=>{const c=hits[e.target.dataset.index];e.target.checked?selected.add(c.key):selected.delete(c.key);update()}
        $('tbody').onclick=e=>{
          const b=e.target.closest('button')
          if(!b)return
          const c=hits[+b.id.slice(1)]
          if(b.id.startsWith('t'))return save([c.key],{first:true})
          dialog.innerHTML=`<form><label>频道名称<input name="name" required value="${esc(c.name)}"></label><label>分组<input required name="group" value="${esc(c.group)}"></label>
          <label>自定义台标<input type="url" name="logo" placeholder="HTTPS 或留空" value="${esc(c.logo)}"></label><div class="row">${btn('save','check','保存','primary',true)}${btn('cancel','x','取消','',true)}</div></form>`
          $('#cancel').onclick=e=>{e.preventDefault();dialog.close()}
          $('form').onsubmit=e=>{e.preventDefault();save([c.key],Object.fromEntries(new FormData(e.target))).catch(err=>{dialog.close();message(err)})}
          dialog.showModal()
        }
      }
      $('article input').oninput=draw
      $('#filter').onchange=draw
      draw()
    } else if(tab===2) {
      const d=await get('sources')
      if(id!==seq)return
      const health=h=>h?(h.ok?'<em>成功</em>':'<span class="warn">失败</span>')+' · '+h.ms+' ms · '+date(h.time):'未测'
      box.innerHTML=btn('check','activity',d.checking?'检测中':'检测常看线路','button',true)+'<h2>线路记录</h2>'+
        table(['频道','评分','服务器 HEAD','设备播放','分辨率','设备连续失败','设备最近成功'],d.quality.map(x=>[esc(x.name),x.score,health(x.server),health(x.device),esc(x.device?.resolution)||'—',x.device?.failures??'—',date(x.device?.lastSuccess)]))+
        '<h2>来源</h2>'+table(['名称','状态','更新','连续失败','下次重试'],d.sources.map(x=>[esc(x.name),x.enabled?'启用':'停用',date(x.updated),x.failures,date(x.retry)]))
      $('#check').disabled=d.checking
      $('#check').onclick=async()=>{await get('check',{});render()}
      if(d.checking)setTimeout(()=>{if(seq===id)render()},4000)
    } else if(tab===3) {
      const devices=await get('devices')
      if(id!==seq)return
      box.innerHTML=`<form class="tools"><input pattern="[0-9]{8}" placeholder="8 位配对码" required><input placeholder="设备名称" required>${btn('approve','qr-code','确认配对','primary',true)}</form>`+
        table(['设备','最近访问','请求','到期','频道配置','状态'],devices.map((d,i)=>[esc(d.name),date(d.lastSeenAt),d.reqCount,date(d.expiresAt),`<select id="d${i}">${profiles(d.profile||'default')}</select>`,btn('power'+i,'power',d.enabled?'停用':'启用',d.enabled?'':'warn',true)]))
      $('form').onsubmit=async e=>{
        e.preventDefault()
        const [code,name]=e.target.elements
        await api('api/pair/approve?profile='+profile,{code:code.value,name:name.value})
        e.target.reset()
        toast('配对已确认，等待设备领取')
        setTimeout(()=>{if(id===seq)render()},4500)
      }
      devices.forEach((d,i)=>{
        const change=async enabled=>{await api('api/system/devices?profile='+$('#d'+i).value,{id:d.id,enabled});render()}
        $('#power'+i).onclick=()=>change(!d.enabled)
        $('#d'+i).onchange=()=>change(d.enabled)
      })
    } else {
      const d=await get('tasks')
      if(id!==seq)return
      box.innerHTML='<div class="tools">'+d.backups.map((f,i)=>btn('restore'+i,'archive-restore','恢复'+(f==='interface.txt'?'订阅':'节目单'),'button',true)).join('')+'</div>'+
        table(['时间','文件','结果','新条数','旧条数'],d.events.map(x=>[date(x.time),esc(x.name),esc(x.status),x.count,x.previous]))
      d.backups.forEach((file,i)=>$('#restore'+i).onclick=async()=>{
        if(confirm('用上次备份覆盖 '+file+'？')){await get('restore',{file});render()}
      })
    }
  }
  await render()
}
;(mode==='admin'?dashboard:mode==='login'?login:player)().catch(e=>{main.textContent=e.message;message(e)})

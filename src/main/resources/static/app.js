const $ = id => document.getElementById(id)
const path = '/api/matches/demo/'
const backend = document.documentElement.dataset.backend || location.origin
let session = JSON.parse(localStorage.session || 'null')
let balls = [], chats = [], questions = [], leaders = [], tab = 0, timer, alerts = false
const dialog = document.querySelector('dialog')
const speech = window.SpeechRecognition || window.webkitSpeechRecognition
if ('serviceWorker' in navigator) navigator.serviceWorker.register('/sw.js')

function toast(message) {
  $('toast').textContent = message
  $('toast').hidden = false
  clearTimeout(timer)
  timer = setTimeout(() => $('toast').hidden = true, 3500)
}
async function api(url, data) {
  const response = await fetch(backend + (url.startsWith('/') ? url : path + url), {
    method: data ? 'POST' : 'GET',
    headers: {'Content-Type':'application/json', Authorization:session ? 'Bearer '+session.token : ''},
    body: JSON.stringify(data)
  })
  const result = await response.json()
  if (response.status === 401 && session) signOut()
  if (!response.ok) throw Error(result.message || 'Request failed')
  return result
}
function signOut() {
  localStorage.removeItem('session')
  session = null
  account()
}
function account() {
  $('account').textContent = session ? 'Sign out' : 'Sign in'
  if (balls.length) render()
}
account()
$('account').onclick = () => session ? signOut() : dialog.showModal()
$('close').onclick = () => dialog.close()
const nameInput = $('auth').elements.namedItem('name')
$('switch').onclick = () => {
  nameInput.hidden = !nameInput.hidden
  nameInput.required = !nameInput.hidden
  dialog.querySelector('h2').textContent = nameInput.hidden ? 'Sign in' : 'Create account'
  $('switch').textContent = nameInput.hidden ? 'Create account' : 'Sign in instead'
}
$('auth').onsubmit = async e => {
  e.preventDefault()
  try {
    session = await api('/api/auth/'+(nameInput.hidden?'login':'signup'),Object.fromEntries(new FormData(e.target)))
    localStorage.session = JSON.stringify(session)
    account()
    dialog.close()
    e.target.reset()
    toast('Welcome, '+session.user.name)
  } catch(error) { dialog.querySelector('p').textContent = error.message }
}
function element(tag, text) {
  const node = document.createElement(tag)
  node.textContent = text
  return node
}
function chip(b) {
  const el = element('em',b.result)
  el.dataset.r = b.result
  return el
}
function render() {
  const b = balls.at(-1)
  localStorage.scorecard=JSON.stringify(balls)
  window.dispatchEvent(new CustomEvent('score',{detail:b}))
  $('teams').textContent = b.team+' vs '+(b.target?'Mumbai':'Chennai')
  $('total').textContent = b.total+'/'+b.wickets
  $('overs').textContent = b.overs+' / 5 overs'
  $('detail').textContent = 'CRR '+b.runRate.toFixed(2)+'  ·  '+(b.ended ? (b.target ? b.total>=b.target?'Chennai win':b.total===b.target-1?'Tie':'Mumbai win' : 'Innings complete') : b.target ? 'Need '+(b.target-b.total)+' from '+(30-b.legalBalls) : 'Mumbai batting first')
  $('recent').replaceChildren('Over '+b.over,...balls.filter(x=>x.innings===b.innings && x.over===b.over).map(chip))
  $('feed').replaceChildren(...balls.slice(-14).reverse().map(x=>{
    const row = element('article','')
    row.append(element('small',(x.over-1)+'.'+x.ball),chip(x),element('span',x.commentary))
    const replay=element('button','▶')
    replay.className='quiet replay'
    replay.setAttribute('aria-label','Replay delivery '+x.seq)
    replay.onclick=()=>window.dispatchEvent(new CustomEvent('replay',{detail:x}))
    row.append(replay)
    return row
  }))
  if (document.documentElement.dataset.preview) return
  const next = b.ended || b.over===5
  const innings = b.innings+Number(next), over = next?1:b.over+1
  const key = session?.user.id+'-'+innings+'-'+over
  $('question').textContent = 'Runs in over '+over+'?'+(next?' · Next innings':'')
  if ($('choices').dataset.key===key) return
  $('choices').dataset.key = key
  $('choices').replaceChildren(...['0-5','6-10','11+'].map(bucket=>{
    const btn = element('button',bucket)
    btn.disabled = !!localStorage[key]
    btn.classList.toggle('picked',localStorage[key]===bucket)
    btn.onclick = async ()=>{
      if (!session) return dialog.showModal()
      try {
        await api('predictions',{innings,over,bucket})
        localStorage[key]=bucket
        $('choices').dataset.key=''
        render()
        toast('Prediction locked')
        leaders=await api('leaderboard')
        panel()
      } catch(e){toast(e.message)}
    }
    return btn
  }))
}
function panel() {
  const log=$('stream')
  const input=$('send').querySelector('input')
  Array.from($('tabs').children).forEach((btn,i)=>{
    btn.classList.toggle('on',tab===i)
    btn.setAttribute('aria-pressed',tab===i)
    btn.onclick=()=>{tab=i;input.value='';panel()}
  })
  $('send').style.display=tab===2?'none':'flex'
  $('voice').hidden=!speech || tab!==1
  input.placeholder=tab?'Ask about the score…':'Join the conversation…'
  input.maxLength=tab?240:300
  const rows=[chats,questions,leaders][tab]
  log.replaceChildren(...rows.map((x,i)=>{
    const p=element('p','')
    p.append(element('b',tab===2?(i+1)+'. '+x.name:x.name),'  ',tab===2?x.points+' pts':x.text)
    return p
  }))
  if (!rows.length) log.textContent=['Be the first to cheer for your team.','Try “Who is the top scorer?” or “What is the run rate?”','No predictions yet. Make the first pick.'][tab]
  if(tab!==2) log.scrollTop=log.scrollHeight
}
$('voice').onclick=()=>{
  const mic=new speech()
  mic.lang='en-IN'
  mic.onresult=e=>{$('send').querySelector('input').value=e.results[0][0].transcript}
  mic.onerror=()=>toast('Microphone unavailable')
  mic.start()
}
$('send').onsubmit=async e=>{
  e.preventDefault()
  if(!tab && !session) return dialog.showModal()
  const input=e.target.querySelector('input'), text=input.value
  input.value=''
  try {
    if(tab===1){
      const row={name:text,text:'Checking scorecard…'}
      questions.push(row)
      panel()
      try { row.text=(await api('ask',{question:text})).answer }
      catch {row.text='Could not reach the match.'}
      panel()
    } else await api('chat',{text})
  } catch(error){input.value=text;toast(error.message)}
}
$('alerts').onclick=async()=>{
  if(!('Notification' in window) || await Notification.requestPermission()!=='granted') return toast('Browser notifications unavailable')
  alerts=!alerts
  $('alerts').textContent=alerts?'✓ Alerts on':'♧ Wicket alerts'
}
function refresh() {
  api('summary').then(detail=>window.dispatchEvent(new CustomEvent('recap',{detail}))).catch(()=>{})
  Promise.all([api('chat'),api('leaderboard')]).then(([c,l])=>{
    chats=[...new Map([...c,...chats].map(x=>[x._id,x])).values()].sort((a,b)=>a.time-b.time).slice(-50)
    leaders=l
    panel()
  }).catch(e=>toast(e.message))
}
async function connect(){
  try {
    if(!balls.length){
      const [match]=await api('/api/matches')
      balls=(await api('balls?since='+Math.max(0,match.score.seq-20))).balls
      if(!match.ai) $('tabs').children[1].title='Local scorecard answers'
      render()
    }
    const socket=new WebSocket(backend.replace(/^http/,'ws')+'/ws?matchId=demo&since='+balls.at(-1).seq)
    socket.onopen=()=>{$('status').textContent='● Live · Demo';refresh()}
    socket.onclose=retry
    socket.onmessage=e=>{
      const x=JSON.parse(e.data)
      if(x.type==='ball'){
        if(x.seq<=balls.at(-1).seq) return
        if(x.seq!==balls.at(-1).seq+1) return socket.close()
        balls=balls.slice(-29).concat(x)
        render()
        if(alerts && x.wicket && Date.now()-x.time<5000) new Notification(x.commentary)
      } else if(x.type==='summary'){
        window.dispatchEvent(new CustomEvent('recap',{detail:x}))
      } else if(x.type==='commentary'){
        const b=balls.find(b=>b.seq===x.seq)
        if(b){b.commentary=x.commentary;render()}
      } else if(x.type==='chat'){
        if(!chats.some(c=>c._id===x._id)) chats=chats.slice(-49).concat(x)
        if(!tab) panel()
      } else if(x.type==='leaderboard'){leaders=x.rows;if(tab===2) panel()}
    }
  } catch {retry()}
}
function retry(){
  if (!balls.length && localStorage.scorecard) {
    balls=JSON.parse(localStorage.scorecard)
    render()
  }
  $('status').textContent=balls.length?'Offline · Saved score':'Reconnecting…'
  setTimeout(connect,1800)
}
function preview() {
  $('account').hidden = true
  $('tabs').parentElement.hidden = true
  $('alerts').hidden = true
  $('status').textContent = 'Sample innings'
  $('predict').replaceChildren(element('h2','Explore the match'),
    element('p','Select a delivery to replay it, change the camera angle, or expand the scorecard.'),
    element('small','This preview plays in your browser. Sign-in, chat, predictions and AI will be available when the server connects.'))
  const sequence = [1,0,4,2,1,6,0,1,2,4,1,0,6,2,1,0,4,0,1,1,2,4,0,6,0,2,4,1,6,1]
  let striker = 0, total = 0
  const scores = {Rao:0,Gill:0}
  const sample = sequence.map((runs,i)=>{
    const name = Object.keys(scores)[striker]
    total += runs
    scores[name] += runs
    const seq = i+1
    if (runs%2) striker ^= 1
    if (seq%6===0) striker ^= 1
    return {seq,innings:1,team:'Mumbai',target:0,total,wickets:0,runs,legal:true,
      over:Math.floor(i/6)+1,ball:i%6+1,overs:Math.floor(seq/6)+'.'+seq%6,
      ended:seq===30,runRate:total*6/seq,result:String(runs),scores:{...scores},
      commentary:runs ? name+' scores '+runs+(runs===1?' run.':' runs.') : 'Dot ball to '+name+'.'}
  })
  let count=12
  function advance(){
    balls=sample.slice(0,count)
    render()
    count=count===sample.length?1:count+1
  }
  advance()
  setInterval(advance,2500)
}
if (document.documentElement.dataset.preview) preview()
else { panel(); connect() }

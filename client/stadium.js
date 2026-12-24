import { createApp, ref, computed, onMounted } from 'vue/dist/vue.esm-bundler.js'
import * as T from 'three'
import { OrbitControls } from 'three/examples/jsm/controls/OrbitControls.js'

function stadium(host) {
  const scene = new T.Scene()
  const camera = new T.PerspectiveCamera(36, 1, .1, 250)
  const renderer = new T.WebGLRenderer({antialias:true,alpha:true})
  renderer.setPixelRatio(Math.min(devicePixelRatio,2))
  host.append(renderer.domElement)
  const orbit = new OrbitControls(camera,renderer.domElement)
  orbit.enablePan=false
  orbit.minDistance=28
  orbit.maxDistance=82
  orbit.maxPolarAngle=Math.PI*.46
  const views=[[26,32,44],[0,13,36],[0,65,.1]]
  function view(i){
    camera.position.set(...views[i])
    orbit.update()
  }
  view(0)
  new ResizeObserver(()=>{
    camera.aspect=host.clientWidth/host.clientHeight
    camera.updateProjectionMatrix()
    renderer.setSize(host.clientWidth,host.clientHeight)
  }).observe(host)
  scene.add(new T.HemisphereLight(0xffffff,0xb494ff,2))
  const sun=new T.DirectionalLight(0xffeacd,2.1)
  sun.position.set(15,30,10)
  scene.add(sun)
  function mesh(shape,color,x,y,z){
    const obj=new T.Mesh(shape,new T.MeshStandardMaterial({color}))
    obj.position.set(x,y,z)
    scene.add(obj)
    return obj
  }
  const box=(w,h,d,...args)=>mesh(new T.BoxGeometry(w,h,d),...args)
  for(let i=0;i<7;i++){
    const r=18+i*1.15
    const ring=mesh(new T.TorusGeometry(r,.79,8,96),[0x232156,0x7870df,0x493e99,0xffc369,0x291947,0x7365b8,0xb9adff][i],0,i*.76,0)
    ring.rotation.x=Math.PI/2
  }
  for(let i=0;i<8;i++){
    const r=18-i*2
    mesh(new T.CylinderGeometry(r,r,.24,96),i%2?0x38a87c:0x31966f,0,i*.012,0)
  }
  for(let i=0;i<6;i++){
    const angle=i*Math.PI/3
    const x=23*Math.sin(angle),z=23*Math.cos(angle)
    box(.24,8,.24,0x342451,x,6,z)
    box(3.7,1.55,.44,0xfffada,x,10,z).rotation.y=angle
  }
  box(3,.18,15,0xd69f60,0,.23,0)
  for(const s of [-1,1]){
    box(3,.04,.1,0xffffff,0,.34,s*5.6)
    for(const x of [-.32,0,.32]) box(.1,1,.1,0xffda69,x,.82,s*6.6)
  }
  const ball=mesh(new T.SphereGeometry(.39,20,16),0xff2044,0,1,0)
  ball.material.emissive.setHex(0x970019)
  const shadow=mesh(new T.CircleGeometry(.4,24),0x243744,0,.38,0)
  shadow.rotation.x=-Math.PI/2
  let start=0,b
  function play(delivery){
    b=delivery
    start=performance.now()
  }
  renderer.setAnimationLoop(now=>{
    if(document.hidden || !b) return
    const t=matchMedia('(prefers-reduced-motion: reduce)').matches?1:Math.min(1,(now-start)/1800)
    const f=Math.min(t*2,1),u=Math.max(0,t*2-1)
    const wide=!b.legal
    const dx=wide?2:b.wicket?0:.38
    const power=b.runs===6?21:b.runs===4?17:b.runs*4+1
    const angle=(b.seq%2?1:-1)*(.65+(b.seq%6)*.21)
    const y=f<.72?2.7-2.7*(f/.72)**2:1.05*(1-((f-.98)/.26)**2)
    const miss=b.wicket||wide
    ball.position.set(dx*f+(miss?0:Math.sin(angle)*power*u),
      .76+Math.max(0,y*(1-u))+(miss?0:4*u*(1-u)*(b.runs===6?10:b.runs===4?2:.45)),
      -7+13.2*f+(miss?(wide?7:0):-Math.cos(angle)*power)*u)
    shadow.position.set(ball.position.x,.38,ball.position.z)
    renderer.render(scene,camera)
  })
  return {view,play}
}

createApp({
  setup(){
    const live=ref(null),selected=ref(null),recap=ref(null),angle=ref(0),available=ref(true)
    const current=computed(()=>selected.value||live.value)
    let pitch
    function show(b){
      selected.value=b
      if(current.value) pitch?.play(current.value)
    }
    function cycle(){
      angle.value=(angle.value+1)%3
      pitch?.view(angle.value)
    }
    function summary(report){
      if(report.innings && (!recap.value || report.innings>=recap.value.innings)) recap.value=report
    }
    onMounted(()=>{
      try { pitch=stadium(document.querySelector('#pitch')) }
      catch {available.value=false}
      window.addEventListener('score',e=>{
        live.value=e.detail
        if(!selected.value) show(null)
      })
      window.addEventListener('replay',e=>{
        show(e.detail)
        document.querySelector('#hero').scrollIntoView({block:'center'})
      })
      window.addEventListener('recap',e=>summary(e.detail))
      if(localStorage.scorecard) live.value=JSON.parse(localStorage.scorecard).at(-1)
      show(null)
      if (!document.documentElement.dataset.preview)
        fetch((document.documentElement.dataset.backend || '')+'/api/matches/demo/summary').then(r=>r.json()).then(summary).catch(()=>{})
    })
    return {current,selected,recap,angle,available,cycle,show}
  },
  template:`
    <Teleport to="#hero">
      <div v-show="available" id="pitch" aria-label="Illustrative 3D stadium. Drag to rotate"></div>
      <div class="controls" v-if="available && current">
        <button @click="cycle">{{ ['Orbit','Pitch','Aerial'][angle] }} ↻</button>
        <button @click="show(current)">▶ Replay {{current.over-1}}.{{current.ball}}</button>
        <button v-if="selected" @click="show(null)">Go live</button>
      </div>
    </Teleport>
    <section v-if="current" class="stats">
      <label>{{selected?'REPLAY':'LIVE'}} · {{current.team.toUpperCase()}} · {{current.overs}} OV</label>
      <h2>{{current.commentary}}</h2>
      <details>
        <summary>Batting scorecard</summary>
        <div class="row" v-for="(runs,name) in current.scores" :key="name"><span>{{name}}</span><b>{{runs}}</b></div>
      </details>
    </section>
    <section v-if="recap" class="stats">
      <label>{{recap.ai?'AI PICKS':'HIGHLIGHTS'}} · INNINGS {{recap.innings}}</label>
      <h2>{{recap.summary}}</h2>
      <div v-for="(fact,i) in recap.highlights" :key="i" class="fact"><em>{{i+1}}</em>{{fact}}</div>
    </section>
  `
}).mount('#analysis')

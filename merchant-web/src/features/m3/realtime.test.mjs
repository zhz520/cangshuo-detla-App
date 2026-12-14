import assert from 'node:assert/strict'
import test from 'node:test'
import { startSignals } from './realtime.ts'

function clock() {
  let now=0, next=0
  const timers=new Map()
  function schedule(f, wait, repeat) {
    const id=++next
    timers.set(id,{f,at:now+wait,wait,repeat})
    return id
  }
  return {
    setTimeout:(f,wait)=>schedule(f,wait,false),
    setInterval:(f,wait)=>schedule(f,wait,true),
    clearTimeout:id=>timers.delete(id),
    clearInterval:id=>timers.delete(id),
    advance(ms) {
      const end=now+ms
      for (;;) {
        const job=[...timers.entries()].filter(([,t])=>t.at<=end).sort((a,b)=>a[1].at-b[1].at)[0]
        if(!job) break
        const [id,t]=job
        now=t.at
        if(t.repeat) t.at+=t.wait
        else timers.delete(id)
        t.f()
      }
      now=end
    },
    size:()=>timers.size,
  }
}

class Wire extends EventTarget {
  readyState=1
  sent=[]
  send(body){this.sent.push(body)}
  close(){this.readyState=3;this.dispatchEvent(new Event('close'))}
  receive(data){this.dispatchEvent(new MessageEvent('message',{data}))}
}
const settle=()=>new Promise(resolve=>setImmediate(resolve))
const message=id=>JSON.stringify({type:'MESSAGE',conversationId:'81',messageId:id})

test('waits for PONG, then replays through HTTP and never renders raw frames',async()=>{
  const life=new AbortController(), wire=new Wire(), tick=clock()
  const calls=[]
  startSignals({ room:'81',signal:life.signal,clock:tick,open:async()=>wire,
    onStatus:state=>calls.push(state),onFrame:frame=>calls.push(frame.messageId),
    onPolling:()=>calls.push('fetch-after-cursor'),onDenied:()=>false })
  await settle()
  assert.deepEqual(wire.sent,['PING'])
  wire.receive(message('13'))
  assert.deepEqual(calls,['connecting'])
  wire.receive('PONG')
  wire.receive(message('14'))
  assert.deepEqual(calls,['connecting','online','fetch-after-cursor','14'])
  life.abort()
  wire.receive(message('15'))
  assert.equal(calls.at(-1),'14')
  assert.equal(wire.readyState,3)
  assert.equal(tick.size(),0)
})

test('closes on heartbeat deadline, polls during backoff, and only revives after new PONG',async()=>{
  const life=new AbortController(), tick=clock()
  const wires=[],calls=[]
  startSignals({ room:'81',signal:life.signal,clock:tick,
    async open(){const wire=new Wire();wires.push(wire);return wire},
    onStatus:s=>calls.push(s),onFrame:f=>calls.push(f.messageId),
    onPolling:()=>calls.push('fetch-after-cursor'),onDenied:()=>false })
  await settle()
  tick.advance(5999)
  assert.equal(wires.length,1)
  assert.equal(wires[0].readyState,1)
  tick.advance(1)
  assert.equal(wires[0].readyState,3)
  assert.deepEqual(calls,['connecting','recovering','fetch-after-cursor'])
  tick.advance(1499); await settle()
  assert.equal(wires.length,1)
  tick.advance(1); await settle()
  assert.equal(wires.length,2)
  assert.deepEqual(wires[1].sent,['PING'])
  wires[0].receive('PONG')
  assert.equal(calls.includes('online'),false)
  wires[1].receive('PONG')
  assert.deepEqual(calls.slice(-2),['online','fetch-after-cursor'])
  tick.advance(12000)
  assert.deepEqual(wires[1].sent,['PING','PING'])
  life.abort()
})

const http = require('node:http');
const fs = require('node:fs');
const assert = require('node:assert/strict');
const {Chess} = require('../../../target/validation/web/node_modules/chess.js');
const [port, prefix] = process.argv.slice(2);
const agent = new http.Agent({keepAlive:true, maxSockets:16});
const ids = new Set();
const cache = new Map();
const openings = ['e2e4','d2d4','c2c4','g1f3','b1c3','g2g3','b2b3','e2e3'];
const now = () => process.hrtime.bigint();
function call(path='', data, method='POST', status=200) {
  return new Promise((resolve,reject) => {
    const body = data === undefined ? '' : JSON.stringify(data);
    const start = now();
    const req = http.request({host:'127.0.0.1',port,path:'/api/games'+path,method,agent,
      headers:{'Content-Type':'application/json','Content-Length':Buffer.byteLength(body)}},res=>{
      let text='';
      res.on('data',s=>text+=s);
      res.on('end',()=>{
        const us=Number(now()-start)/1000;
        try {
          assert.equal(res.statusCode,status,text);
          resolve([text?JSON.parse(text):null,us]);
        } catch(e) { reject(e); }
      });
    });
    req.setTimeout(15000,()=>req.destroy(new Error('timeout')));
    req.on('error',reject);
    req.end(body);
  });
}
const body = u => ({from:u.slice(0,2),to:u.slice(2,4),promotion:u.slice(4)||undefined});
function validate(old,next,u,ai) {
  assert.equal(next.id,old.id);
  assert.equal(next.moveHistory.length,old.moveHistory.length+1);
  assert.equal(next.moveHistory.at(-1).uci,u);
  assert.equal(next.moveHistory.at(-1).ai,ai);
  if (ai) assert.equal(next.aiStats.depth,old.depth);
  const key = old.fen+' '+u;
  if (!cache.has(key)) {
    const board = new Chess(old.fen);
    board.move(body(u));
    cache.set(key,board.fen({forceEnpassantSquare:true}));
  }
  // The two FEN serializers can differ on an unreachable en passant square.
  const canonical = fen => fen.replace(/ [a-h][36] /,' - ');
  assert.equal(canonical(next.fen),canonical(cache.get(key)));
}
async function create(d) {
  const [g,t] = await call('',d===2?{}:{depth:d},'POST',201);
  assert(!ids.has(g.id)); ids.add(g.id);
  assert.equal(g.depth,d); assert.equal(g.moveHistory.length,0); assert.equal(g.fen,new Chess().fen());
  return [g,t];
}
async function cycle(i,d) {
  const [g,a] = await create(d);
  const path='/'+g.id, u=openings[i%openings.length];
  const [m,b] = await call(path+'/moves',body(u));
  validate(g,m,u,false);
  assert(m.aiTurn);
  const [r,c] = await call(path+'/ai');
  const reply = r.moveHistory.at(-1).uci;
  validate(m,r,reply,true);
  assert.equal(r.moveHistory[0].uci,u);
  const [undo,e] = await call(path+'/undo');
  assert.equal(undo.id,g.id); assert.equal(undo.fen,g.fen); assert.equal(undo.moveHistory.length,0);
  const [,f] = await call(path,undefined,'DELETE',204);
  return [d,u,reply,a,b,c,e,f];
}
async function batch(w,n) {
  let index = 0;
  const rows = [];
  await Promise.all(Array.from({length:w},async()=>{
    while(index<n) {
      const i = index++;
      const d = [1,2,3,2][i%4];
      rows.push(await cycle(Math.floor(i/4)+(i%4===3?1:0),d));
    }
  }));
  assert.equal(rows.length,n);
  return rows;
}
async function longGame(d,seed) {
  let [g]=await create(d);
  const path='/'+g.id;
  let endgame=false;
  try {
    for (let turn=1;turn<=(d===3?12:60) && g.status==='IN_PROGRESS';turn++) {
      const board = new Chess(g.fen);
      const moves = board.moves({verbose:true});
      const value = {q:9,r:5,b:3,n:3,p:1,k:0};
      const score = m => (m.captured?100+value[m.captured]*10-value[m.piece]:0)
          + (m.promotion?60:0) + (m.san.endsWith('+')?3:0) + (m.piece==='p'?2:0);
      const ranked=moves.map((m,j)=>[m,score(m)+((j*13+seed*37+turn*7)%53)/53]).sort((a,b)=>b[1]-a[1]);
      let u=ranked[0][0].lan;
      if(turn===1) u=openings[seed];
      const [m,h]=await call(path+'/moves',body(u));
      validate(g,m,u,false);
      if(!m.aiTurn) break;
      const count=m.fen.split(' ')[0].replace(/[^a-zA-Z]/g,'').length;
      const stage=count<=12?'endgame':(turn>=9?'middle':'early');
      const [r,ns]=await call(path+'/ai');
      const reply=r.moveHistory.at(-1).uci;
      validate(m,r,reply,true);
      fs.appendFileSync(prefix+'-games.csv',[d,seed,turn,count,stage,u,reply,h,ns,r.status].join(',')+'\n');
      if(stage==='endgame') endgame=true;
      g=r;
    }
  } finally { await call(path,undefined,'DELETE',204); }
  return endgame;
}
(async()=>{
  for(const depth of [0,4]) await call('',{depth},'POST',400);
  const [test]=await create(2);
  await call('/'+test.id+'/moves',body('e2e5'),'POST',400);
  await call('/'+test.id,undefined,'DELETE',204);
  await call('/'+test.id,undefined,'GET',404);
  fs.writeFileSync(prefix+'-requests.csv','workers,depth,human,reply,create_us,move_us,ai_us,undo_us,delete_us\n');
  fs.writeFileSync(prefix+'-batches.csv','workers,start_ms,end_ms,requests,seconds,errors,timeouts\n');
  await batch(4,64);
  for (const w of [1,4,8,16]) {
    await batch(w,32);
    const epoch=Date.now(), t=now();
    const rows=await batch(w,640);
    const seconds=Number(now()-t)/1e9;
    fs.appendFileSync(prefix+'-batches.csv',[w,epoch,Date.now(),rows.length*5,seconds,0,0].join(',')+'\n');
    fs.appendFileSync(prefix+'-requests.csv',rows.map(r=>[w,...r].join(',')).join('\n')+'\n');
  }
  fs.writeFileSync(prefix+'-games.csv','depth,seed,turn,pieces,stage,human,reply,move_us,ai_us,status\n');
  for (const d of [1,2,3]) {
    for(let seed=0;seed<(d===3?1:5);seed++) if(await longGame(d,seed)) break;
  }
  console.log(prefix,ids.size,'unique sessions, all validations passed');
})().catch(e=>{console.error(e);process.exitCode=1}).finally(()=>agent.destroy());

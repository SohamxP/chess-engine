// Place in web/scripts/. Runs the actual production analysis modules, no Java server.
import { createServer } from 'vite';
import { chromium } from '@playwright/test';
import { Chess } from 'chess.js';
import { execFileSync } from 'node:child_process';
import { mkdirSync, readFileSync, writeFileSync, existsSync } from 'node:fs';
import { resolve, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';
import { createHash } from 'node:crypto';
import os from 'node:os';

const web = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const root = resolve(web, '..');
const opts = Object.fromEntries(process.argv.slice(2).map(arg => {
  const m = /^--([^=]+)=(.*)$/.exec(arg);
  if (!m) throw new Error(`Expected --name=value: ${arg}`);
  return [m[1], m[2]];
}));
const runs = Number(opts.runs ?? 3);
const limitMs = Number(opts.timeout ?? 600000);
if (!Number.isInteger(runs) || runs < 1 || runs > 20 || !Number.isFinite(limitMs) || limitMs < 1000) throw new Error('Invalid runs/timeout');
const out = resolve(root, opts.out ?? `docs/performance/phase04a/run-${new Date().toISOString().replace(/[:.]/g, '-')}`);
if (existsSync(out)) throw new Error(`Refusing to overwrite ${out}`);
mkdirSync(out, { recursive: true });
const git = (...args) => execFileSync('git', args, {cwd:root, encoding:'utf8'}).trim();
const sha = x => createHash('sha256').update(x).digest('hex');
const json = (name,data) => writeFileSync(resolve(out,name), JSON.stringify(data,null,2)+'\n');
const opening = ['e4','e5','Nf3','Nc6','Bb5','a6','Ba4','Nf6','O-O','Be7','Re1','b5','Bb3','d6','c3','O-O','h3'];
function fixture(name, plies, seed) {
  // Legal deterministic synthetic traces, not claimed to be human games.
  for(let attempt=0;attempt<200;attempt++) {
    const chess=new Chess(), initialFen=chess.fen(), moveHistory=[];
    let state=(seed+attempt)>>>0;
    const random=()=>{state=(Math.imul(state,1664525)+1013904223)>>>0;return state/4294967296;};
    while(moveHistory.length<plies && !chess.isGameOver()) {
      let m;
      if(moveHistory.length<opening.length) m=chess.move(opening[moveHistory.length]);
      else {
        const all=chess.moves({verbose:true});
        // Favor non-captures sometimes to keep the long trace from ending too early.
        const quiet=all.filter(x=>!x.captured && !x.promotion);
        const pool=quiet.length && random()<0.65 ? quiet:all;
        const x=pool[Math.floor(random()*pool.length)];
        m=chess.move({from:x.from,to:x.to,...(x.promotion?{promotion:x.promotion}:{})});
      }
      moveHistory.push({ply:moveHistory.length+1,white:m.color==='w',ai:m.color!=='w',uci:m.from+m.to+(m.promotion??''),san:m.san,fen:chess.fen()});
    }
    if(moveHistory.length===plies) return makeGame(name,chess,initialFen,moveHistory);
  }
  throw new Error(`Could not generate ${name}`);
}
function makeGame(name,chess,initialFen,moveHistory){return {id:name,initialFen,fen:chess.fen(),status:chess.isCheckmate()?'CHECKMATE':chess.isStalemate()?'STALEMATE':'IMPORTED_UNFINISHED',whiteToMove:chess.turn()==='w',inCheck:chess.isCheck(),humanWhite:true,depth:2,aiTurn:false,canUndo:false,canClaimThreefold:false,canClaimFifty:false,legalMoves:[],moveHistory,lastMove:null,aiStats:null};}
function pgnFixture(path){const chess=new Chess();chess.loadPgn(readFileSync(path,'utf8'));const history=chess.history({verbose:true});if(!history.length)throw new Error(`Empty PGN: ${path}`);return makeGame(path,chess,history[0].before,history.map((m,i)=>({ply:i+1,white:m.color==='w',ai:m.color!=='w',uci:m.from+m.to+(m.promotion??''),san:m.san,fen:m.after})));}
const allGames=opts.pgn?opts.pgn.split(',').map(p=>pgnFixture(resolve(root,p))):[fixture('short-24ply',24,41),fixture('medium-80ply',80,73),fixture('long-150ply',150,113)];
const games=opts.fixture?allGames.filter(g=>g.id===opts.fixture):allGames;
if(!games.length)throw new Error('No matching fixture');
json('fixtures.json',games);
const metadata={commit:git('rev-parse','HEAD'),gitStatus:git('status','--short'),node:process.version,platform:os.platform(),arch:os.arch(),cpu:os.cpus()[0]?.model,logicalCPUs:os.cpus().length,totalMemory:os.totalmem(),runs,limitMs,fixturesSha256:sha(JSON.stringify(games)),packageLockSha256:sha(readFileSync(resolve(web,'package-lock.json'))),sourceBlobs:Object.fromEntries(['analysis.ts','analysisCache.ts','review.ts'].map(p=>[p,sha(readFileSync(resolve(web,'src',p)))])),mode:'Vite dev module harness, headless Chromium; not UI rendering or production bundle'};
json('environment.json',metadata);
execFileSync(process.execPath,[resolve(web,'scripts/copy-stockfish.mjs')],{cwd:web,stdio:'inherit'});
metadata.engineFiles=Object.fromEntries(['stockfish-19-lite-single.js','stockfish-19-lite-single.wasm'].map(p=>[p,sha(readFileSync(resolve(web,'public/engine',p)))]));
const server=await createServer({root:web,server:{host:'127.0.0.1',port:Number(opts.port??5199),strictPort:true},plugins:[{name:'phase04a-harness',configureServer(s){s.middlewares.use('/__phase04a',(_req,res)=>{res.setHeader('Content-Type','text/html');res.end('<!doctype html><title>PlySense analysis benchmark</title>');});}}]});
let browser;
const rows=[];
function persist(){json('results.json',rows);}
async function measure(page,game,label,rep,diagnostic=false,cancel=false){
  let watchdog;
  const work=page.evaluate(async ({game,label,rep,diagnostic,cancel,limitMs})=>{
    const {analyzeGame}=await import('/src/analysis.ts');
    const {buildReviewedMoves}=await import('/src/review.ts');
    const cache=await import('/src/analysisCache.ts');
    const counters={workersCreated:0,workersTerminated:0,readyMs:[],searches:[],idb:[],gets:0,puts:0};
    const NativeWorker=window.Worker;
    const txOriginal=IDBDatabase.prototype.transaction;
    const getOriginal=IDBObjectStore.prototype.get, putOriginal=IDBObjectStore.prototype.put;
    if(diagnostic){
      window.Worker=class extends NativeWorker{
        constructor(...args){super(...args);counters.workersCreated++;const start=performance.now();let go=null;let fen=null;this.addEventListener('message',e=>{if(typeof e.data!=='string')return;for(const line of e.data.split(/\r?\n/)){if(line.trim()==='readyok')counters.readyMs.push(performance.now()-start);if(line.startsWith('bestmove ')&&go){counters.searches.push({...go,ms:performance.now()-go.at});go=null;}}});this._benchPost=msg=>{if(typeof msg==='string'){if(msg.startsWith('position fen '))fen=msg.slice(13);if(msg.startsWith('go depth '))go={depth:Number(msg.slice(9)),fen,at:performance.now()};}return NativeWorker.prototype.postMessage.call(this,msg);};}
        postMessage(msg){return this._benchPost(msg);}
        terminate(){counters.workersTerminated++;return super.terminate();}
      };
      IDBDatabase.prototype.transaction=function(...args){const tx=txOriginal.apply(this,args);if(this.name==='plyforge-analysis-cache-v1'){const t=performance.now();for(const event of ['complete','abort','error'])tx.addEventListener(event,()=>counters.idb.push({mode:tx.mode,event,ms:performance.now()-t}),{once:true});}return tx;};
      IDBObjectStore.prototype.get=function(...args){if(this.transaction.db.name==='plyforge-analysis-cache-v1')counters.gets++;return getOriginal.apply(this,args);};
      IDBObjectStore.prototype.put=function(...args){if(this.transaction.db.name==='plyforge-analysis-cache-v1')counters.puts++;return putOriginal.apply(this,args);};
    }
    let first=null,scanEnd=null,last=null,updates=0,error=null,evaluations=null,reviewed=null;
    const ctrl=new AbortController();const start=performance.now();let abortedAt=null;
    const timer=setTimeout(()=>{abortedAt=performance.now()-start;ctrl.abort();},limitMs);
    const heapBefore=performance.memory?.usedJSHeapSize??null;
    try{
      evaluations=await analyzeGame(game,ctrl.signal,(_partial,_total,p)=>{const elapsed=performance.now()-start;updates++;if(first===null)first=elapsed;if(p.phase==='verify'&&scanEnd===null)scanEnd=elapsed;last={...p};if(cancel&&p.phase==='scan'&&p.scanned>=1&&!ctrl.signal.aborted){abortedAt=elapsed;ctrl.abort();}});
    }catch(e){error=String(e);}
    finally{clearTimeout(timer);window.Worker=NativeWorker;IDBDatabase.prototype.transaction=txOriginal;IDBObjectStore.prototype.get=getOriginal;IDBObjectStore.prototype.put=putOriginal;}
    const elapsedMs=performance.now()-start;
    const heapAfter=performance.memory?.usedJSHeapSize??null;
    if(evaluations)reviewed=buildReviewedMoves(game.moveHistory,evaluations).map(x=>({grade:x.grade,pendingVerification:x.pendingVerification,lossCp:x.lossCp,betterMove:x.betterMove}));
    let durableCount=null;try{durableCount=(await cache.exportCachedEvaluations()).length;}catch{}
    return {game:game.id,plies:game.moveHistory.length,label,rep,diagnostic,elapsedMs,firstProgressMs:first,scanEndMs:scanEnd,progressUpdates:updates,last,error,abortedAt,abortSettledMs:abortedAt===null?null:elapsedMs-abortedAt,durableCount,heapBefore,heapAfter,counters:diagnostic?counters:null,evaluations,reviewed};
  },{game,label,rep,diagnostic,cancel,limitMs});
  let result;
  try { result=await Promise.race([work,new Promise((_,reject)=>{watchdog=setTimeout(()=>reject(new Error('Outer watchdog expired; browser page closed')),limitMs+15000);})]); }
  catch(e){result={game:game.id,plies:game.moveHistory.length,label,rep,diagnostic,error:String(e),outerWatchdog:true};await page.close().catch(()=>{});}
  finally{clearTimeout(watchdog);}
  rows.push(result);persist();console.log(`${game.id} ${label} ${rep}: ${result.error??result.elapsedMs.toFixed(1)+'ms'}; pending=${result.last?.pending??'n/a'}`);return result;
}
try{
  await server.listen();browser=await chromium.launch({headless:true});metadata.browser=browser.version();json('environment.json',metadata);
  const url=`http://127.0.0.1:${Number(opts.port??5199)}/__phase04a`;
  for(const game of games){
    for(let rep=1;rep<=runs;rep++){
      const ctx=await browser.newContext();try{const page=await ctx.newPage();await page.goto(url);const cold=await measure(page,game,'cold',rep);if(cold.error)continue;await page.reload();const warm=await measure(page,game,'warm-reload',rep);if(!warm.error)await measure(page,game,'warm-memory',rep);}finally{await ctx.close();}
    }
    // Separate diagnostic run: instrumentation is never included in timing summaries.
    const ctx=await browser.newContext();try{const page=await ctx.newPage();await page.goto(url);const cold=await measure(page,game,'diag-cold',1,true);if(!cold.error){await page.reload();await measure(page,game,'diag-warm-reload',1,true);}}finally{await ctx.close();}
  }
  // Cancel after first saved scan position, reload the document, resume from durable cache.
  const ctx=await browser.newContext();try{const page=await ctx.newPage();await page.goto(url);await measure(page,games[0],'cancel',1,true,true);if(!page.isClosed()){await page.reload();await measure(page,games[0],'resume',1,true);}}finally{await ctx.close();}
}finally{await browser?.close();await server.close();persist();}
const quantile=(arr,p)=>{const valid=arr.filter(Number.isFinite).sort((a,b)=>a-b);return valid[Math.ceil(p*valid.length)-1]??null;};
const summaries=[];
for(const game of games)for(const label of ['cold','warm-reload','warm-memory']){
  const all=rows.filter(r=>r.game===game.id&&r.label===label),ok=all.filter(r=>!r.error&&r.last?.phase==='complete'&&r.evaluations?.length===game.moveHistory.length+1);
  summaries.push({game:game.id,label,attempted:all.length,completed:ok.length,p50Ms:quantile(ok.map(r=>r.elapsedMs),.5),p95Ms:quantile(ok.map(r=>r.elapsedMs),.95),firstProgressP50Ms:quantile(ok.map(r=>r.firstProgressMs),.5),pending:ok.map(r=>r.last.pending),cached:ok.map(r=>r.last.cached),durableCount:ok.map(r=>r.durableCount)});
}
json('summary.json',summaries);console.log(JSON.stringify(summaries,null,2));console.log(`Evidence: ${out}`);

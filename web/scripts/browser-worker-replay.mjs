// Diagnostic only. Place in web/scripts/. No production source modifications.
import { createServer } from 'vite';
import { chromium } from '@playwright/test';
import { execFileSync } from 'node:child_process';
import { mkdirSync, readFileSync, writeFileSync, existsSync } from 'node:fs';
import { resolve, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';
import { createHash } from 'node:crypto';
import os from 'node:os';
const web=resolve(dirname(fileURLToPath(import.meta.url)),'..'), root=resolve(web,'..');
const opts=Object.fromEntries(process.argv.slice(2).map(a=>{const m=/^--([^=]+)=(.*)$/.exec(a);if(!m)throw Error(`Expected --name=value: ${a}`);return [m[1],m[2]];}));
if(!opts.baseline)throw Error('Provide --baseline=docs/performance/phase04a/run-... (directory)');
const dir=resolve(root,opts.baseline), load=n=>JSON.parse(readFileSync(resolve(dir,n),'utf8'));
const source=load('environment.json'), raw=load('results.json'), fixtures=load('fixtures.json');
const sha=x=>createHash('sha256').update(x).digest('hex');
const runs=Number(opts.runs??3), port=Number(opts.port??5200);
if(!Number.isInteger(runs)||runs<1||runs>20)throw Error('Invalid runs');
const git=(...a)=>execFileSync('git',a,{cwd:root,encoding:'utf8'}).trim();
const meta={commit:git('rev-parse','HEAD'),gitStatus:git('status','--short'),node:process.version,cpu:os.cpus()[0]?.model,arch:os.arch(),platform:os.platform(),runs,baseline:dir,baselineResultsSha256:sha(readFileSync(resolve(dir,'results.json'))),fixturesSha256:sha(JSON.stringify(fixtures)),packageLockSha256:sha(readFileSync(resolve(web,'package-lock.json'))),sourceBlobs:Object.fromEntries(['analysis.ts','analysisCache.ts','review.ts'].map(p=>[p,sha(readFileSync(resolve(web,'src',p)))]))};
for(const k of ['fixturesSha256','packageLockSha256'])if(meta[k]!==source[k])throw Error(`Baseline mismatch: ${k}`);
for(const [k,v] of Object.entries(meta.sourceBlobs))if(source.sourceBlobs[k]!==v)throw Error(`Baseline source mismatch: ${k}`);
execFileSync(process.execPath,[resolve(web,'scripts/copy-stockfish.mjs')],{cwd:web,stdio:'inherit'});
meta.engineFiles=Object.fromEntries(Object.keys(source.engineFiles).map(p=>[p,sha(readFileSync(resolve(web,'public/engine',p)))]));
for(const [k,v] of Object.entries(meta.engineFiles))if(source.engineFiles[k]!==v)throw Error(`Engine mismatch: ${k}`);
const jobs=raw.filter(x=>x.label==='diag-cold'&&!x.error&&x.counters?.searches?.length).map(x=>{
 const game=fixtures.find(g=>g.id===x.game);if(!game)throw Error(`Missing fixture ${x.game}`);
 const fens=[game.initialFen,...game.moveHistory.map(m=>m.fen)];
 const expected=new Map();
 for(let i=0;i<fens.length;i++){const v=x.evaluations[i];for(const score of [v.shallow??v,...(v.shallow?[v]:[])]){const {cp,mate,bestMove,depth}=score;const key=`${depth}|${fens[i]}`;const value={cp,mate,bestMove,depth};if(expected.has(key)&&JSON.stringify(expected.get(key))!==JSON.stringify(value))throw Error(`Conflicting baseline evaluation ${key}`);expected.set(key,value);}}
 const searches=x.counters.searches.map(({fen,depth})=>{const score=expected.get(`${depth}|${fen}`);if(!score)throw Error(`Missing expected score for ${depth}|${fen}`);return {fen,depth,expected:score};});
 if(searches.some(j=>![10,16].includes(j.depth)))throw Error('Unexpected depth');
 return {game:x.game,searches};
}).filter(j=>!opts.fixture||j.game===opts.fixture);
if(!jobs.length)throw Error('No diagnostic workload');
const out=resolve(root,opts.out??`docs/performance/phase04b/replay-${new Date().toISOString().replace(/[:.]/g,'-')}`);
if(existsSync(out))throw Error(`Output exists: ${out}`);mkdirSync(out,{recursive:true});
const json=(n,x)=>writeFileSync(resolve(out,n),JSON.stringify(x,null,2)+'\n');
json('environment.json',meta);json('workload.json',jobs);
const server=await createServer({root:web,server:{host:'127.0.0.1',port,strictPort:true},plugins:[{name:'worker-replay',configureServer(s){s.middlewares.use('/__worker_replay',(_req,res)=>{res.setHeader('Content-Type','text/html');res.end('<!doctype html><title>Worker replay diagnostic</title>');});}}]});
const rows=[];let browser;
async function measure(job,rep,count){
 const ctx=await browser.newContext();let row;
 try{const page=await ctx.newPage();await page.goto(`http://127.0.0.1:${port}/__worker_replay`);
 row=await page.evaluate(async({job,count,rep})=>{
  const {parseUciScore}=await import('/src/review.ts');
  const workers=[],results=Array(job.searches.length).fill(null),readyMs=[];
  let start=performance.now(),scanMs=null,deepMs=null,error=null,terminated=0;
  function exchange(w,commands,accept,timeout){return new Promise((resolve,reject)=>{
   let done=false;const timer=setTimeout(()=>finish(Error('UCI deadline')),timeout);
   function finish(err,value){if(done)return;done=true;clearTimeout(timer);w.removeEventListener('message',msg);w.removeEventListener('error',fail);if(err)reject(err);else resolve(value);}
   function fail(){finish(Error('Worker error'));}
   function msg(e){if(typeof e.data!=='string')return;try{for(const line of e.data.split(/\r?\n/)){const value=accept(line);if(value!==undefined){finish(null,value);return;}}}catch(err){finish(err);}}
   w.addEventListener('message',msg);w.addEventListener('error',fail);try{for(const cmd of commands)w.postMessage(cmd);}catch(err){finish(err);}
  });}
  async function create(){const t=performance.now(),w=new Worker('/engine/stockfish-19-lite-single.js');workers.push(w);await exchange(w,['uci'],l=>l.trim()==='uciok'?true:undefined,30000);await exchange(w,['setoption name Hash value 8','isready'],l=>l.trim()==='readyok'?true:undefined,30000);readyMs.push(performance.now()-t);return w;}
  async function search(w,j,i){let latest={cp:null,mate:null,bestMove:null,depth:0};const t=performance.now();const score=await exchange(w,['position fen '+j.fen,'go depth '+j.depth],line=>{const s=parseUciScore(line,j.fen.split(' ')[1]==='w');if(s&&s.depth>=latest.depth)latest=s;if(line.startsWith('bestmove ')){const best=/^bestmove ([a-h][1-8][a-h][1-8][qrbn]?)/.exec(line)?.[1]??null;return {...latest,bestMove:best??latest.bestMove};}},j.depth===16?65000:45000);results[i]={score,ms:performance.now()-t};}
  try{const w=await create();const base=[],deep=[];for(let i=0;i<job.searches.length;i++)(job.searches[i].depth===10?base:deep).push(i);for(const i of base)await search(w,job.searches[i],i);scanMs=performance.now()-start;const ds=performance.now();
   if(count===1){for(const i of deep)await search(w,job.searches[i],i);}else{
    // Static round-robin assignment; first worker retains its depth-10 history.
    // Second worker starts concurrently with first deep lane. No workload reduction.
    const lane=(async()=>{for(let k=0;k<deep.length;k+=2){const i=deep[k];await search(w,job.searches[i],i);}})();
    const lane2=(async()=>{if(deep.length<2)return;const other=await create();for(let k=1;k<deep.length;k+=2){const i=deep[k];await search(other,job.searches[i],i);}})();
    const settled=await Promise.allSettled([lane,lane2]);const failed=settled.find(x=>x.status==='rejected');if(failed)throw failed.reason;
   }deepMs=performance.now()-ds;
  }catch(e){error=String(e);}finally{for(const w of workers){w.terminate();terminated++;}}
  const elapsedMs=performance.now()-start;
  const differences=[];for(let i=0;i<results.length;i++){const actual=results[i]?.score,expected=job.searches[i].expected;if(!actual||['cp','mate','bestMove','depth'].some(k=>actual[k]!==expected[k]))differences.push({index:i,fen:job.searches[i].fen,depth:job.searches[i].depth,expected,actual:actual??null});}
  return {game:job.game,rep,workers:count,elapsedMs,scanMs,deepMs,readyMs,created:workers.length,terminated,requested:results.length,completed:results.filter(Boolean).length,error,differences,results};
 },{job,count,rep});
 }catch(e){row={game:job.game,rep,workers:count,error:String(e)};}finally{await ctx.close();}
 rows.push(row);json('results.json',rows);console.log(`${job.game} rep=${rep} workers=${count}: ${row.error??row.elapsedMs.toFixed(1)+'ms'}; score differences=${row.differences?.length??'n/a'}`);
}
try{await server.listen();browser=await chromium.launch({headless:true});meta.browser=browser.version();json('environment.json',meta);if(meta.browser!==source.browser)throw Error('Chromium version differs from baseline');for(const job of jobs)for(let rep=1;rep<=runs;rep++)for(const count of rep%2?[1,2]:[2,1])await measure(job,rep,count);}finally{await browser?.close();await server.close();json('results.json',rows);}
const median=a=>{a=a.sort((a,b)=>a-b);return a.length?a.length%2?a[(a.length-1)/2]:(a[a.length/2-1]+a[a.length/2])/2:null;};
const summary=jobs.map(j=>{const groups=[1,2].map(workers=>{const all=rows.filter(r=>r.game===j.game&&r.workers===workers),ok=all.filter(r=>!r.error&&r.completed===r.requested);return {workers,attempted:all.length,completed:ok.length,medianTotalMs:median(ok.map(r=>r.elapsedMs)),medianDeepMs:median(ok.map(r=>r.deepMs)),differences:ok.map(r=>r.differences.length),depth16Differences:ok.map(r=>r.differences.filter(d=>d.depth===16).length)};});return {game:j.game,searches:j.searches.length,groups};});json('summary.json',summary);console.log(JSON.stringify(summary,null,2));console.log(`Evidence: ${out}`);

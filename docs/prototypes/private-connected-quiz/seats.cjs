'use strict';
const {createHash}=require('node:crypto');
const CATALOG_VERSION='pilot-v1';
const questions=require('./quiz.cjs').questions;
const valid=x=>typeof x==='string'&&/^[A-Za-z0-9_-]{1,64}$/.test(x);
const deny=code=>{throw Object.assign(new Error(code),{code});};
function room({mode, seats=2, host, invited=[], roster, seed='pilot'}={}) {
 if(!['offline','online'].includes(mode)||!Number.isInteger(seats)||seats<2||seats>10||!valid(seed)) deny('BAD_ROOM');
 const online=mode==='online', authorized=x=>valid(x)&&!x.startsWith('bot_')&&online&&typeof roster==='function'&&roster(x)===true;
 if(!Array.isArray(invited)||invited.length>=seats||new Set(invited).size!==invited.length) deny('BAD_INVITES');
 if(online&&(!authorized(host)||invited.some(x=>x===host||!authorized(x)))) deny('MEMBERSHIP_REQUIRED');
 if(!online&&(host!==undefined||invited.length)) deny('OFFLINE_NO_ACCOUNTS');
 const owner=online?host:'local', allowed=new Set(invited), players=new Map([[owner,{type:'human',score:0}]]);
 const submissions=new Map(), receipts=new Map();
 let status='lobby', index=0;
 function actor(u) {
   const id=online?u?.id:'local';
   if(online&&!authorized(id)) deny('MEMBERSHIP_REQUIRED');
   if(online&&[...players].some(([pid,p])=>p.type==='human'&&!authorized(pid))) deny('MATCH_UNAVAILABLE');
   return id;
 }
 function view(id) {
   if(!players.has(id)) deny('MATCH_UNAVAILABLE');
   const x={status,catalog:CATALOG_VERSION,index,answered:submissions.has(id),seats:[...players].map(([id,p])=>({id,type:p.type,...(status==='finished'?{score:p.score}:{})}))};
   const q=questions[index];
   if(status==='playing') x.question={id:q.id,prompt:q.prompt,options:[...q.options]};
   if(status==='finished') x.review=questions.map(q=>({questionId:q.id,correctChoice:q.answer}));
   return x;
 }
 function fillBots() {
   for(const [id,p] of players) if(p.type==='bot') {
     const q=questions[index];
     const n=createHash('sha256').update(JSON.stringify([seed,CATALOG_VERSION,id,q.id])).digest().readUInt32BE(0);
     submissions.set(id,n%q.options.length);
   }
 }
 return {
   join(u) {
     const id=actor(u);
     if(players.has(id)) return view(id);
     if(!allowed.has(id)||status!=='lobby'||players.size>=seats) deny('MATCH_UNAVAILABLE');
     players.set(id,{type:'human',score:0});
     return view(id);
   },
   start(u,{fill=false}={}) {
     const id=actor(u);
     if(id!==owner||status!=='lobby') deny('MATCH_UNAVAILABLE');
     if(typeof fill!=='boolean'||(players.size!==seats&&!fill)) deny('ROOM_NOT_FULL');
     for(let i=players.size+1;i<=seats;i++) players.set('bot_'+i,{type:'bot',score:0});
     status='playing'; fillBots(); return view(id);
   },
   state(u){return view(actor(u));},
   answer(u,{questionId,choice,requestId}={}) {
     const id=actor(u); if(!players.has(id)) deny('MATCH_UNAVAILABLE');
     if(!valid(questionId)||!valid(requestId)||!Number.isInteger(choice)) deny('BAD_ANSWER');
     const key=JSON.stringify([id,requestId]), prior=receipts.get(key);
     if(prior){if(prior.questionId!==questionId||prior.choice!==choice) deny('REQUEST_CONFLICT');return view(id);}
     const q=questions[index];
     if(status!=='playing'||!q||q.id!==questionId||choice<0||choice>=q.options.length) deny('BAD_ANSWER');
     if(submissions.has(id)) deny('ALREADY_ANSWERED');
     submissions.set(id,choice); receipts.set(key,{questionId,choice});
     if(submissions.size===players.size) {
       for(const [pid,c] of submissions) if(c===q.answer) players.get(pid).score++;
       submissions.clear();
       if(++index===questions.length) status='finished'; else fillBots();
     }
     return view(id);
   }
 };
}
module.exports={room,CATALOG_VERSION};

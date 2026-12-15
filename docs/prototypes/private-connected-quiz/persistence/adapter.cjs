'use strict';
const {randomUUID}=require('node:crypto');
const {room,CATALOG_VERSION}=require('../seats.cjs');
function fail(code){throw Object.assign(Error(code),{code});}
function memoryRepository(rows=new Map()){
 // Serializes all transactions in the isolated fixture; callers cannot mutate committed rows.
 let tail=Promise.resolve();
 return { transact(id,fn){
  const work=tail.then(async()=>{
   const prior=rows.get(id);
   const {row,result}=await fn(prior&&structuredClone(prior));
   if(row)rows.set(id,structuredClone(row));return result;
  });
  tail=work.catch(()=>{});return work;
 }};
}
function persistence({repo,eligible,now=Date.now}){
 if(typeof eligible!=='function'||typeof repo?.transact!=='function')throw TypeError('Trusted dependencies required');
 const build=(row, roster=()=>true)=>{
  if(row.catalog!==CATALOG_VERSION)fail('MATCH_UNAVAILABLE');
  const game=room({mode:'online',host:row.host,invited:row.invited,seats:row.seats,roster,seed:row.seed});
  for(const e of row.events)game[e.op]({id:e.actor},e.body);
  return game;
 };
 function authorized(id){return typeof id==='string'&&/^[A-Za-z0-9_-]{1,64}$/.test(id)&&!id.startsWith('bot_');}
 async function rosterFor(ids){
  const active=new Set();
  for(const id of new Set(ids))if(authorized(id)&&await eligible(id)===true)active.add(id);
  return id=>active.has(id);
 }
 async function create(actor,{invited,seats}={}){
  if(!Array.isArray(invited)||invited.length>9||!Number.isInteger(seats))fail('BAD_ROOM');
  const id=randomUUID();
  return repo.transact(id,async()=>{
   const roster=await rosterFor([actor,...invited]);
   const row={id,catalog:CATALOG_VERSION,host:actor,invited:[...invited],seats,seed:id,events:[],expires:now()+300000};
   return {row,result:{id,...build(row,roster).state({id:actor})}};
  });
 }
 async function act(actor,id,op,body={}){
  if(!['state','join','start','answer'].includes(op))fail('MATCH_UNAVAILABLE');
  return repo.transact(id,async(row)=>{
   if(!row||![row.host,...row.invited].includes(actor)||row.expires<=now())fail('MATCH_UNAVAILABLE');
   const participants=[row.host,...row.events.filter(e=>e.op==='join').map(e=>e.actor)];
   const roster=await rosterFor([actor,...participants]);
   if(!roster(actor)||!participants.every(roster))fail('MATCH_UNAVAILABLE');
   // Replay historical events from trusted durable rows. The roster above gates every new operation.
   // Previously invited but never joined accounts may be revoked without blocking current players.
   const game=build(row);
   const prior=game.state.bind(game);
   const allowedBody=op==='answer'?{questionId:body.questionId,choice:body.choice,requestId:body.requestId}:op==='start'?{fill:body.fill??false}:{};
   const previous=op==='answer'&&row.events.find(e=>e.op==='answer'&&e.actor===actor&&e.body.requestId===allowedBody.requestId);
   if(previous&&(previous.body.questionId!==allowedBody.questionId||previous.body.choice!==allowedBody.choice))fail('REQUEST_CONFLICT');
   const already=op==='join'&&participants.includes(actor);
   const result=op==='state'||already||previous?prior({id:actor}):game[op]({id:actor},allowedBody);
   if(op!=='state'&&!already&&!previous){row.events.push({op,actor,body:allowedBody});if(op==='start')row.expires=now()+3600000;}
   return {row:op==='state'||already||previous?undefined:row,result:{id,...result}};
  });
 }
 return {create,act};
}
module.exports={memoryRepository,persistence};

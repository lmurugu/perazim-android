const test=require('node:test'),a=require('node:assert/strict'),{once}=require('node:events');
const {memoryRepository,persistence}=require('./adapter.cjs'),{httpFixture}=require('./http-fixture.cjs');
const members=new Set(['a','b','c']);const eligible=async id=>members.has(id);const code=code=>({code});
test('rebuild from rows, transactional concurrent submissions, idempotency',async()=>{
 const rows=new Map(), client=()=>persistence({repo:memoryRepository(rows),eligible});const one=client();
 const {id}=await one.create('a',{invited:['b'],seats:2});await one.act('b',id,'join');await one.act('a',id,'start');
 const two=client(), payload={questionId:'q1',choice:0,requestId:'x'};
 await Promise.all([two.act('a',id,'answer',payload),two.act('a',id,'answer',payload),two.act('b',id,'answer',payload)]);
 a.equal((await one.act('a',id,'state')).index,1);
 a.equal(rows.get(id).events.length,4);
 await a.rejects(two.act('a',id,'answer',{...payload,choice:1}),code('REQUEST_CONFLICT'));
 await a.rejects(two.act('c',id,'state'),code('MATCH_UNAVAILABLE'));
});
test('revocation and expiry are rechecked against persisted rooms',async()=>{
 let clock=0;const roster=new Set(members);const x=persistence({repo:memoryRepository(),eligible:async id=>roster.has(id),now:()=>clock});const {id}=await x.create('a',{invited:['b'],seats:2});
 await x.act('b',id,'join');roster.delete('b');await a.rejects(x.act('a',id,'state'),code('MATCH_UNAVAILABLE'));roster.add('b');
 clock=300001;await a.rejects(x.act('a',id,'start'),code('MATCH_UNAVAILABLE'));
});
test('private HTTP snapshots through an ephemeral loopback fixture',async t=>{
 const store=persistence({repo:memoryRepository(),eligible});const server=httpFixture(store,async req=>({fixture_a:'a',fixture_b:'b',fixture_c:'c'}[req.headers.authorization]));
 server.listen(0,'127.0.0.1');await once(server,'listening');t.after(()=>server.close());
 const base='http://127.0.0.1:'+server.address().port;
 const send=(path,user,body)=>fetch(base+path,{headers:user?{authorization:'fixture_'+user}:{},method:body?'POST':'GET',...(body?{body:JSON.stringify(body)}:{})});
 a.equal((await send('/matches',null,{})).status,401);
 const res=await send('/matches','a',{seats:2,invited:['b']});a.equal(res.status,201);const {id}=await res.json();
 a.equal((await send('/matches/'+id,'c')).status,404);
 a.equal((await send('/matches/'+id+'/join','b',{})).status,200);
 const first=await send('/matches/'+id+'/start','a',{});a.equal(first.headers.get('cache-control'),'no-store');const state=await first.json();
 a.equal(state.question.prompt,'Who built the ark?');a.equal(state.question.answer,undefined);a.equal(state.review,undefined);
});

const test=require('node:test'),a=require('node:assert/strict'),{room}=require('./seats.cjs');
const code=code=>({code}), member=i=>({id:'u'+i}), roster=x=>/^u(10|[0-9])$/.test(x), invited=Array.from({length:10},(_,i)=>member(i+1).id);
test('offline 2–10 seats, no account/roster, replayable bots and same catalog',()=>{
 for(let n=2;n<=10;n++) {
  const play=()=>{const x=room({mode:'offline',seats:n,roster:()=>{throw Error('external call');}});x.start(null,{fill:true});for(let i=0;i<3;i++){const v=x.state();a.equal(v.seats.length,n); a.equal(v.catalog,'pilot-v1');a.equal(v.question.answer,undefined);a.equal(v.review,undefined);x.answer(null,{questionId:v.question.id,choice:[0,1,0][i],requestId:'r'+i});} return x.state();};
  a.deepEqual(play(),play());a.equal(play().seats[0].score,3);a.ok(play().seats.slice(1).every(s=>s.type==='bot'));
 }
 a.throws(()=>room({mode:'offline',host:'u0'}),code('OFFLINE_NO_ACCOUNTS'));
});
test('ten humans can consent and 11th is refused; invite not consent',()=>{
 const x=room({mode:'online',seats:10,host:'u0',invited:invited.slice(0,9),roster}); a.throws(()=>x.start(member(0)),code('ROOM_NOT_FULL'));
 for(let i=1;i<10;i++)x.join(member(i));
 a.throws(()=>x.join(member(10)),code('MATCH_UNAVAILABLE')); a.throws(()=>room({mode:'online',seats:11,host:'u0',roster}),code('BAD_ROOM'));
 a.equal(x.start(member(0)).seats.length,10);
});
test('bot fill is deliberate, no impersonation, late humans and nonmembers denied',()=>{
 const x=room({mode:'online',seats:4,host:'u0',invited:invited.slice(0,2),roster});
 x.join(member(1)); const s=x.start(member(0),{fill:true});a.deepEqual(s.seats.map(x=>x.type),['human','human','bot','bot']);
 a.throws(()=>x.join(member(2)),code('MATCH_UNAVAILABLE'));a.throws(()=>x.state({id:'bot_3'}),code('MEMBERSHIP_REQUIRED'));a.throws(()=>x.state(null),code('MEMBERSHIP_REQUIRED'));
});
test('all humans answer before advancing; idempotency and revocation fail closed',()=>{
 let revoke=false;const x=room({mode:'online',seats:3,host:'u0',invited:['u1'],roster:id=>roster(id)&&!(revoke&&id==='u1')});x.join(member(1));x.start(member(0),{fill:true});
 const v={questionId:'q1',choice:0,requestId:'a'};x.answer(member(0),v);
 a.equal(x.state(member(0)).answered,true);a.equal(x.answer(member(0),v).index,0);a.throws(()=>x.answer(member(0),{...v,choice:1}),code('REQUEST_CONFLICT'));a.throws(()=>x.answer(member(0),{...v,requestId:'b'}),code('ALREADY_ANSWERED'));a.equal(x.answer(member(1),v).index,1);
 a.equal(x.answer(member(0),v).index,1);revoke=true;a.throws(()=>x.state(member(0)),code('MATCH_UNAVAILABLE'));
});

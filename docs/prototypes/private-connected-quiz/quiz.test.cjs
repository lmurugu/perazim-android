const test=require('node:test'), a=require('node:assert/strict');
const {makeQuiz}=require('./quiz.cjs');
const A={id:'a'},B={id:'b'},C={id:'c'};
const has=(code)=>({code});
const setup=()=>{const roster=new Set(['a','b','c']);let clock=1;const q=makeQuiz({isMember:id=>roster.has(id),now:()=>clock});const id=q.invite(A,'b').id;return {q,id,roster,advance:()=>clock+=300001};};
test('outsiders, signed-out, invalid invite and challenger accept denied',()=>{const {q,id}=setup();a.throws(()=>q.state(C,id),has('MATCH_UNAVAILABLE'));a.throws(()=>q.state(null,id),has('SIGN_IN_REQUIRED'));a.throws(()=>q.accept(A,id),has('MATCH_UNAVAILABLE'));a.throws(()=>q.invite(A,'a'),has('INVITEE_UNAVAILABLE'));a.throws(()=>q.invite(A,'bad/id'),has('INVITEE_UNAVAILABLE'));});
test('private invitation expires and nonmembers fail closed',()=>{const {q,id,advance}=setup();advance();a.throws(()=>q.accept(B,id),has('MATCH_UNAVAILABLE'));});
test('same question order, no answer disclosure until final, reconnect and server scoring',()=>{
  const {q,id}=setup();q.accept(B,id);
  for(let i=0;i<3;i++){const x=q.state(A,id), y=q.state(B,id);a.deepEqual(x.question,y.question);a.equal(x.review,undefined);a.equal(x.question.answer,undefined); const v={questionId:x.question.id,choice:[0,1,0][i],requestId:'a'+i};q.answer(A,id,v);a.equal(q.state(A,id).answered,true);q.answer(A,id,v);a.throws(()=>q.answer(A,id,{...v,choice:1-v.choice}),has('REQUEST_CONFLICT'));a.throws(()=>q.answer(A,id,{...v,requestId:'different'}),has('ALREADY_ANSWERED'));q.answer(B,id,{...v,choice:1-v.choice,requestId:'b'+i});a.equal(q.answer(A,id,v).questionIndex,i+1);}
  a.deepEqual(q.state(B,id).scores,[{playerId:'a',score:3},{playerId:'b',score:0}]);a.equal(q.state(A,id).review.length,3);
});
test('member revocation blocks existing route and proceeding opponent',()=>{const {q,id,roster}=setup();q.accept(B,id);roster.delete('b');a.throws(()=>q.state(B,id),has('SIGN_IN_REQUIRED'));a.throws(()=>q.state(A,id),has('MATCH_UNAVAILABLE'));});
test('untrusted roster responses and out-of-range or stale questions deny',()=>{a.throws(()=>makeQuiz({isMember:()=>Promise.resolve(true)}).invite(A,'b'),has('SIGN_IN_REQUIRED'));const {q,id}=setup();q.accept(B,id);a.throws(()=>q.answer(A,id,{questionId:'q2',choice:0,requestId:'k'}),has('BAD_ANSWER'));a.throws(()=>q.answer(A,id,{questionId:'q1',choice:99,requestId:'k'}),has('BAD_ANSWER'));});

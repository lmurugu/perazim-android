'use strict';
const {randomUUID} = require('node:crypto');
const questions = Object.freeze([
  {id:'q1', prompt:'Who built the ark?', options:['Noah','Samuel'], answer:0},
  {id:'q2', prompt:'Where was Jesus born?', options:['Nazareth','Bethlehem'], answer:1},
  {id:'q3', prompt:'Who faced Goliath?', options:['David','Solomon'], answer:0},
]);
function makeQuiz({isMember, now=Date.now}={}) {
  if(typeof isMember!=='function') throw new TypeError('A trusted roster is required');
  const matches=new Map();
  const valid=id=>typeof id==='string'&&/^[A-Za-z0-9_-]{1,64}$/.test(id);
  const err=(code)=>{throw Object.assign(new Error(code),{code});};
  const checked=id=>valid(id)&&isMember(id)===true;
  const member=user=>{if(!checked(user?.id)) err('SIGN_IN_REQUIRED'); return user.id;};
  function match(user,id) {
    const player=member(user), row=matches.get(id);
    if(!row || !row.players.includes(player) || (row.status==='invited' && row.expiry<=now())) err('MATCH_UNAVAILABLE');
    if(!row.players.every(checked)) err('MATCH_UNAVAILABLE');
    return [row,player];
  }
  function view(row,p) {
    const stage={id:row.id,status:row.status,questionIndex:row.step,canAccept:row.status==='invited'&&p===row.players[1],answered:row.answers.has(p)};
    if(row.status==='playing') {
      const q=questions[row.step]; stage.question={id:q.id,prompt:q.prompt,options:[...q.options]};
    }
    if(row.status==='finished') {
      stage.scores=row.players.map(id=>({playerId:id,score:row.scores.get(id)}));
      stage.review=questions.map(q=>({questionId:q.id,correctChoice:q.answer}));
    }
    return stage;
  }
  return {
    invite(user,target) {
      const host=member(user);
      if(host===target || !checked(target)) err('INVITEE_UNAVAILABLE');
      for(const [id,m] of matches) if(m.status==='invited' && m.expiry<=now()) matches.delete(id);
      if(matches.size>=256 || [...matches.values()].some(m=>m.status!=='finished'&&m.players.includes(host)&&m.players.includes(target))) err('MATCH_LIMIT');
      const row={id:randomUUID(),players:[host,target],status:'invited',expiry:now()+300000,step:0,answers:new Map(),receipts:new Map(),scores:new Map([[host,0],[target,0]])};
      matches.set(row.id,row); return view(row,host);
    },
    accept(user,id) {
      const [row,p]=match(user,id);
      if(p!==row.players[1]) err('MATCH_UNAVAILABLE');
      if(row.status==='invited') row.status='playing';
      return view(row,p);
    },
    state(user,id) {const [row,p]=match(user,id);return view(row,p);},
    answer(user,id,{questionId,choice,requestId}={}) {
      const [row,p]=match(user,id);
      if(!valid(requestId)||!valid(questionId)||!Number.isInteger(choice)) err('BAD_ANSWER');
      const key=JSON.stringify([p,requestId]), prior=row.receipts.get(key);
      if(prior){
        if(prior.questionId!==questionId||prior.choice!==choice) err('REQUEST_CONFLICT');
        return view(row,p);
      }
      const q=questions[row.step];
      if(row.status!=='playing'||!q||q.id!==questionId|| choice<0||choice>=q.options.length) err('BAD_ANSWER');
      if(row.answers.has(p)) err('ALREADY_ANSWERED');
      row.answers.set(p,choice);
      row.receipts.set(key,{questionId,choice});
      if(row.answers.size===2) {
        for(const [player,answer] of row.answers) if(answer===q.answer) row.scores.set(player,row.scores.get(player)+1);
        row.answers.clear();
        if(++row.step===questions.length) row.status='finished';
      }
      return view(row,p);
    }
  };
}
module.exports={makeQuiz,questions:Object.freeze(questions.map(q=>Object.freeze({...q,options:Object.freeze([...q.options])})))};

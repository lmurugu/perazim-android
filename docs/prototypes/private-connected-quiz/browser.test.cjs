const test=require('node:test'),a=require('node:assert/strict'),{newBrowserQuiz}=require('./browser-quiz.js'),{room}=require('./seats.cjs');
require('./browser-fixture.js');
test('browser fixture simulation: all eight paths match exact offline candidate scores',()=>{
 for(let mask=0;mask<8;mask++){
  const b=newBrowserQuiz(quizFixture), s=room({mode:'offline',seats:2,seed:quizFixture.seed}); s.start(null,{fill:true});
  for(let i=0;i<3;i++){
   const snap=b.state(),choice=(mask>>i)&1;
   a.deepEqual(snap.question,s.state().question);a.equal(b.answer('wrong',choice),false);
   a.equal(b.answer(snap.question.id,choice),true);a.equal(b.answer(snap.question.id,choice),false);
   s.answer(null,{questionId:snap.question.id,choice,requestId:'r'+i});
  }
  const [player,bot]=s.state().seats;
  a.deepEqual(b.state(),{finished:true,player:player.score,bot:bot.score});
 }
});

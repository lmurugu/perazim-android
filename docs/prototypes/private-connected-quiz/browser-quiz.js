'use strict';
function newBrowserQuiz(fixture){
 let index=0, player=0, bot=0;
 return {
  state(){
   const q=fixture.questions[index];
   if(!q)return {finished:true,player,bot};
   return {finished:false,question:{id:q.id,prompt:q.prompt,options:[...q.options]},round:index+1,total:fixture.questions.length};
  },
  answer(questionId,choice){
   const q=fixture.questions[index];
   if(!q||questionId!==q.id||!Number.isInteger(choice)||choice<0||choice>=q.options.length)return false;
   if(q.answer===choice)player++;
   if(q.answer===q.botChoice)bot++;
   index++;return true;
  }
 };
}
if(typeof module!=='undefined')module.exports={newBrowserQuiz};
if(typeof document!=='undefined'){
 const button=document.getElementById('play'), status=document.getElementById('status'), answers=document.getElementById('answers');
 let match;
 function render(){
  const s=match.state();
  answers.replaceChildren();
  if(s.finished){
   status.textContent='Final score: You '+s.player+' · App bot '+s.bot;
   button.textContent='Play again';
   button.hidden=false;button.focus();return;
  }
  button.hidden=true;
  status.textContent='Question '+s.round+' of '+s.total+': '+s.question.prompt;
  s.question.options.forEach((label,i)=>{
   const opt=document.createElement('button');opt.type='button';opt.textContent=label;
   opt.addEventListener('click',()=>{if(match.answer(s.question.id,i))render();});
   answers.append(opt);
  });
  answers.firstElementChild.focus();
 }
 button.addEventListener('click',()=>{match=newBrowserQuiz(globalThis.quizFixture);render();});
}

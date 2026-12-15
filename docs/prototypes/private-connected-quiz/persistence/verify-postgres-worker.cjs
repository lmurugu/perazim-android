'use strict';
const fs=require('node:fs'),assert=require('node:assert/strict');
const {Pool}=require(require.resolve('pg',{paths:[process.env.HOME+'/Android/app/server']}));
const repo=require('./postgres.draft.cjs'),{persistence}=require('./adapter.cjs');
const env=process.env;
assert.match(env.QUIZ_PG_SOCKET,/^\/tmp\/perazim-quiz-pg\.[a-zA-Z0-9]+\/socket$/);
assert.equal(env.QUIZ_PG_PORT,'59779');assert.equal(env.QUIZ_PG_USER,'quiz_fixture');assert.equal(env.QUIZ_PG_DB,'quiz_fixture');
assert.equal(env.QUIZ_PG_STATE,env.QUIZ_PG_SOCKET.replace(/socket$/,'match'));
assert.ok((fs.statSync(env.QUIZ_PG_SOCKET).mode&0o077)===0);
const config={host:env.QUIZ_PG_SOCKET,port:Number(env.QUIZ_PG_PORT),user:env.QUIZ_PG_USER,database:env.QUIZ_PG_DB,ssl:false,max:3};
const pool=new Pool(config),secondPool=new Pool(config),members=new Set(['alpha','beta','outsider']);
const client=p=>persistence({repo:repo(p,{isolatedPilot:true}),eligible:id=>members.has(id)});
const one=client(pool), two=client(secondPool);
(async()=>{
  try{
   const safety=(await pool.query("select current_database() db, current_user username, current_setting('listen_addresses') addresses, current_setting('unix_socket_directories') socket, inet_server_addr() ip")).rows[0];
   assert.deepEqual(safety,{db:config.database,username:config.user,addresses:'',socket:config.host,ip:null});
   if(process.argv[2]==='before'){
     const {id}=await one.create('alpha',{invited:['beta'],seats:2});
     await one.act('beta',id,'join');await one.act('alpha',id,'start');
     const payload={questionId:'q1',choice:0,requestId:'r1'};
     await Promise.all([one.act('alpha',id,'answer',payload),two.act('alpha',id,'answer',payload)]);
     assert.equal((await two.act('alpha',id,'state')).answered,true);
     assert.equal((await two.act('beta',id,'state')).index,0);
     const proof=await pool.query("select state,pg_postmaster_start_time() started from pilot_private_quiz_matches where id=$1",[id]);
     assert.equal(proof.rows[0].state.events.filter(e=>e.op==='answer').length,1);
     fs.writeFileSync(env.QUIZ_PG_STATE,JSON.stringify({id,started:proof.rows[0].started}),{mode:0o600});
     console.log('PASS: independent PostgreSQL clients deduplicate a concurrent receipt.');
   }else{
     assert.equal(process.argv[2],'after');
     const {id,started}=JSON.parse(fs.readFileSync(env.QUIZ_PG_STATE));
     const check=(await pool.query('select pg_postmaster_start_time() started')).rows[0];
     assert.notEqual(check.started.toISOString(),started);
     const x=await two.act('alpha',id,'state');assert.equal(x.answered,true);assert.equal(x.index,0);assert.equal(x.question.answer,undefined);
     await assert.rejects(one.act('outsider',id,'state'),{code:'MATCH_UNAVAILABLE'});
     assert.equal((await one.act('beta',id,'answer',{questionId:'q1',choice:1,requestId:'b1'})).index,1);
     assert.equal((await two.act('alpha',id,'answer',{questionId:'q1',choice:0,requestId:'r1'})).index,1);
     members.delete('beta');await assert.rejects(one.act('alpha',id,'state'),{code:'MATCH_UNAVAILABLE'});
     console.log('PASS: same snapshot after confirmed cluster and adapter restart, outsider and revoked membership denial, and single round advance.');
   }
  }finally{await Promise.all([pool.end(),secondPool.end()]);}
})().catch(error=>{console.error(error);process.exitCode=1;});

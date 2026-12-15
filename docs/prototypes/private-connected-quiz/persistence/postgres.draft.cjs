'use strict';
// Parameterized, caller-supplied isolated pool. This adapter never runs migrations.
module.exports=function isolatedPostgresRepository(pool,{isolatedPilot}={}){
 if(isolatedPilot!==true)throw Error('Explicit isolated pilot database required');
 return {async transact(id,fn){
  if(typeof id!=='string'||!/^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/.test(id))
   throw Object.assign(Error('MATCH_UNAVAILABLE'),{code:'MATCH_UNAVAILABLE'});
  const client=await pool.connect();
  try{
   await client.query('BEGIN');
   // Lock the key even before a row exists. All service writers must use the same lock.
   await client.query("SELECT pg_advisory_xact_lock(hashtextextended('perazim-pilot-quiz:' || $1::text, 0))",[id]);
   const result=await client.query('SELECT state FROM pilot_private_quiz_matches WHERE id = $1 FOR UPDATE',[id]);
   const {row,result:output}=await fn(result.rows[0]?.state);
   if(row)await client.query(
    'INSERT INTO pilot_private_quiz_matches (id,state,expires_at) VALUES ($1,$2::jsonb,to_timestamp($3::double precision / 1000)) ON CONFLICT (id) DO UPDATE SET state=EXCLUDED.state, expires_at=EXCLUDED.expires_at',
    [id,JSON.stringify(row),row.expires]);
   await client.query('COMMIT');return output;
  }catch(e){try{await client.query('ROLLBACK');}catch{} throw e;}
  finally{client.release();}
 }};
};

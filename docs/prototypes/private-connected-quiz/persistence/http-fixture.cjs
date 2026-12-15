'use strict';
const http=require('node:http');
function httpFixture(store, authenticate){
 return http.createServer(async(req,res)=>{
  const send=(status,data)=>{res.writeHead(status,{'Content-Type':'application/json','Cache-Control':'no-store'});res.end(JSON.stringify(data));};
  try {
   const actor=await authenticate(req);
   if(!actor)return send(401,{code:'SIGN_IN_REQUIRED'});
   const pathname=new URL(req.url,'http://localhost').pathname;
   const found=/^\/matches\/([0-9a-f-]{36})(?:\/(join|start|answer))?$/.exec(pathname);
   const create=req.method==='POST'&&pathname==='/matches';
   const action=found&&(req.method==='GET'&&!found[2]?'state':req.method==='POST'&&found[2]);
   if(!create&&!action)return send(404,{code:'MATCH_UNAVAILABLE'});
   let body={};
   if(create||action!=='state'){
    let raw='';
    for await(const c of req){raw+=c;if(Buffer.byteLength(raw)>4096)return send(413,{code:'BAD_REQUEST'});}
    try{body=JSON.parse(raw||'{}');if(!body||typeof body!=='object'||Array.isArray(body))throw Error();}catch{return send(400,{code:'BAD_REQUEST'});}
   }
   send(create?201:200,create?await store.create(actor,body):await store.act(actor,found[1],action,body));
  }catch(e){
   const code=e?.code;
   if(['MATCH_UNAVAILABLE','MEMBERSHIP_REQUIRED'].includes(code))return send(404,{code:'MATCH_UNAVAILABLE'});
   if(['BAD_ROOM','BAD_INVITES','BAD_ANSWER','REQUEST_CONFLICT','ALREADY_ANSWERED','ROOM_NOT_FULL'].includes(code))return send(409,{code});
   send(500,{code:'UNAVAILABLE'});
  }
 });
}
module.exports={httpFixture};

const fs=require('node:fs'),{createHash}=require('node:crypto'),{questions}=require('./quiz.cjs'),{CATALOG_VERSION}=require('./seats.cjs');
const seed='pilot';
const fixture=questions.map(q=>({...q,botChoice:createHash('sha256').update(JSON.stringify([seed,CATALOG_VERSION,'bot_2',q.id])).digest().readUInt32BE(0)%q.options.length}));
fs.writeFileSync('browser-fixture.js',"globalThis.quizFixture = "+JSON.stringify({catalog:CATALOG_VERSION,seed,questions:fixture})+";\n");
